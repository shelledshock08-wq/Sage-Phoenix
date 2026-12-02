package com.example.audio

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.Process
import com.example.model.VoiceConfig
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Pure-Kotlin low-latency real-time male-to-female voice DSP engine:
 * - Hardware AcousticEchoCanceler + NoiseSuppressor (VOICE_COMMUNICATION source)
 * - 205 Hz male chest-resonance high-pass filter
 * - Dual-window Hann overlap-add granular pitch shifter (+4 to +10 semitones, default +7.5st)
 * - 3-band feminine vocal-tract formant resonance filter bank (1.15 kHz, 2.75 kHz, 5.8 kHz airy shelf)
 * - High-headroom loudness boost (+6 to +18 dB, default +12 dB) + soft-knee compressor & tanh limiter
 * - Simultaneous live AudioTrack playback and PCM tee for synchronized MP4 video recording
 */
class MtfVoiceDspEngine(
    private val onLevelsUpdated: (inputDb: Float, outputDb: Float) -> Unit,
    private val onError: (String) -> Unit
) {

    companion object {
        const val SAMPLE_RATE = 24000
        private const val CHUNK_SAMPLES = 256 // ~10.6 ms chunks for ultra-low latency
        private const val RING_SIZE = 2048
        private const val RING_MASK = RING_SIZE - 1
        private const val GRAIN_LEN = 512f // ~21.3 ms pitch grain window
    }

    private val configRef = AtomicReference(VoiceConfig())
    private val running = AtomicBoolean(false)
    private val monitorOutputEnabled = AtomicBoolean(false)
    private val pcmRecordingSinkRef = AtomicReference<((ShortArray, Int) -> Unit)?>(null)

    private var workerThread: Thread? = null

    fun updateConfig(config: VoiceConfig) {
        configRef.set(config)
    }

    fun setPcmRecordingSink(sink: ((ShortArray, Int) -> Unit)?) {
        pcmRecordingSinkRef.set(sink)
    }

    fun start(enableLiveSpeakerMonitor: Boolean) {
        monitorOutputEnabled.set(enableLiveSpeakerMonitor)
        if (running.getAndSet(true)) return

        workerThread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            runAudioLoop()
        }, "VelourMtfVoiceDSP").apply {
            isDaemon = true
            start()
        }
    }

    fun setLiveMonitorEnabled(enabled: Boolean) {
        monitorOutputEnabled.set(enabled)
        if (!enabled && pcmRecordingSinkRef.get() == null) {
            stop()
        } else if (enabled && !running.get()) {
            start(enableLiveSpeakerMonitor = true)
        }
    }

    fun stop() {
        running.set(false)
        monitorOutputEnabled.set(false)
        try {
            workerThread?.join(350)
        } catch (_: InterruptedException) {
        }
        workerThread = null
        onLevelsUpdated(-60f, -60f)
    }

    @SuppressLint("MissingPermission")
    private fun runAudioLoop() {
        val minRecBytes = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(CHUNK_SAMPLES * 4)

        val minPlayBytes = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(CHUNK_SAMPLES * 4)

        var recorder: AudioRecord? = null
        var player: AudioTrack? = null
        var aec: AcousticEchoCanceler? = null
        var ns: NoiseSuppressor? = null

        try {
            recorder = AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minRecBytes * 2
            )

            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                onError("Microphone could not initialize for real-time voice.")
                running.set(false)
                return
            }

            val sessionId = recorder.audioSessionId
            if (AcousticEchoCanceler.isAvailable()) {
                aec = AcousticEchoCanceler.create(sessionId)?.apply {
                    enabled = configRef.get().echoCancellation
                }
            }
            if (NoiseSuppressor.isAvailable()) {
                ns = NoiseSuppressor.create(sessionId)?.apply {
                    enabled = true
                }
            }

            val trackBuilder = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(SAMPLE_RATE)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minPlayBytes)
                .setTransferMode(AudioTrack.MODE_STREAM)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                trackBuilder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            }

            player = trackBuilder.build().apply {
                setVolume(AudioTrack.getMaxVolume())
            }

            recorder.startRecording()
            player.play()

            // DSP state buffers
            val inPcm = ShortArray(CHUNK_SAMPLES)
            val outPcm = ShortArray(CHUNK_SAMPLES)
            val ring = FloatArray(RING_SIZE)
            var writeIdx = 0
            var phase = 0f

            // Filter stages calibrated for male-to-female vocal tract transformation
            val chestHp = BiquadFilter()
            val formant1 = BiquadFilter()
            val formant2 = BiquadFilter()
            val airyShelf = BiquadFilter()

            var lastChestCut = -1f
            var lastFormant = -1f
            var lastAec = configRef.get().echoCancellation

            var gateEnv = 0f
            var compEnv = 0.02f
            var levelCounter = 0
            var smoothInDb = -60f
            var smoothOutDb = -60f

            while (running.get()) {
                val readCount = recorder.read(inPcm, 0, CHUNK_SAMPLES)
                if (readCount <= 0) continue

                val cfg = configRef.get()
                if (cfg.echoCancellation != lastAec) {
                    lastAec = cfg.echoCancellation
                    try {
                        aec?.enabled = lastAec
                    } catch (_: Throwable) {
                    }
                }

                // Update biquad coefficients smoothly when sliders move
                if (abs(cfg.chestResonanceCut - lastChestCut) > 0.01f) {
                    lastChestCut = cfg.chestResonanceCut
                    val cutoffHz = 130f + lastChestCut * 110f // ~225 Hz default cuts male chest rumble
                    chestHp.setHighPass(SAMPLE_RATE.toFloat(), cutoffHz, 0.78f)
                }
                if (abs(cfg.formantBrighten - lastFormant) > 0.01f) {
                    lastFormant = cfg.formantBrighten
                    formant1.setPeakingEq(SAMPLE_RATE.toFloat(), 1150f, 1.35f, 3.8f * lastFormant)
                    formant2.setPeakingEq(SAMPLE_RATE.toFloat(), 2750f, 1.25f, 6.2f * lastFormant)
                    airyShelf.setHighShelf(SAMPLE_RATE.toFloat(), 5600f, 0.707f, 3.6f * lastFormant)
                }

                val pitchRatio = 2.0.pow(cfg.pitchSemitones.toDouble() / 12.0).toFloat()
                val phaseStep = (pitchRatio - 1.0f) / GRAIN_LEN
                val boostLinear = 10.0.pow(cfg.loudnessBoostDb.toDouble() / 20.0).toFloat()
                val gateThresh = cfg.noiseGateThreshold

                var inSqSum = 0.0
                var outSqSum = 0.0

                for (i in 0 until readCount) {
                    val raw = inPcm[i] / 32768f
                    inSqSum += (raw * raw).toDouble()

                    // 1. Adaptive smooth noise gate (suppresses room noise & speaker bleed)
                    val absRaw = abs(raw)
                    val targetGate = if (absRaw >= gateThresh) 1f else (absRaw / max(0.001f, gateThresh)) * 0.15f
                    val gateCoeff = if (targetGate > gateEnv) 0.22f else 0.006f
                    gateEnv += (targetGate - gateEnv) * gateCoeff
                    val gated = raw * gateEnv

                    // 2. Strip heavy male low-end chest boominess before pitch shifting
                    val hpSample = chestHp.process(gated)

                    // 3. Dual-window Hann overlap-add granular pitch shifter
                    ring[writeIdx] = hpSample

                    val ph1 = phase
                    val ph2 = (phase + 0.5f) % 1.0f
                    val delay1 = GRAIN_LEN * (1f - ph1) + 4f
                    val delay2 = GRAIN_LEN * (1f - ph2) + 4f

                    val w1 = 0.5f * (1f - cos(2.0 * PI * ph1).toFloat())
                    val w2 = 0.5f * (1f - cos(2.0 * PI * ph2).toFloat())

                    val s1 = readInterpolated(ring, writeIdx, delay1)
                    val s2 = readInterpolated(ring, writeIdx, delay2)
                    val pitched = s1 * w1 + s2 * w2

                    writeIdx = (writeIdx + 1) and RING_MASK
                    phase += phaseStep
                    if (phase >= 1f) phase -= 1f
                    if (phase < 0f) phase += 1f

                    // 4. Feminine vocal-tract formant brightening & airy clarity
                    var shaped = formant1.process(pitched)
                    shaped = formant2.process(shaped)
                    shaped = airyShelf.process(shaped)

                    // 5. High-headroom Loudness Maximizer + soft-knee RMS compressor + tanh limiter
                    val absShaped = abs(shaped)
                    val envCoeff = if (absShaped > compEnv) 0.04f else 0.003f
                    compEnv += (absShaped - compEnv) * envCoeff

                    val boosted = shaped * boostLinear
                    // Gentle automatic leveling keeps output noticeably louder than raw input without clipping
                    val compGain = if (compEnv * boostLinear > 0.42f) {
                        (0.42f + (compEnv * boostLinear - 0.42f) * 0.28f) / max(0.001f, compEnv * boostLinear)
                    } else {
                        1.0f
                    }
                    val limited = tanh((boosted * compGain * 1.18f).toDouble()).toFloat() * 0.96f

                    outSqSum += (limited * limited).toDouble()
                    outPcm[i] = (limited * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                }

                // Live speaker output when monitor toggle is ON
                if (monitorOutputEnabled.get()) {
                    player.write(outPcm, 0, readCount, AudioTrack.WRITE_NON_BLOCKING)
                }

                // Tee exact transformed feminine PCM to video recorder when recording
                pcmRecordingSinkRef.get()?.invoke(outPcm, readCount)

                // Publish live In dB -> Out dB telemetry ~15 times per second
                levelCounter++
                if (levelCounter >= 6) {
                    levelCounter = 0
                    val inRms = sqrt(inSqSum / readCount).toFloat().coerceAtLeast(1e-4f)
                    val outRms = sqrt(outSqSum / readCount).toFloat().coerceAtLeast(1e-4f)
                    val inDb = (20f * log10(inRms)).coerceIn(-60f, 0f)
                    val outDb = (20f * log10(outRms)).coerceIn(-60f, 0f)
                    smoothInDb = smoothInDb * 0.55f + inDb * 0.45f
                    smoothOutDb = smoothOutDb * 0.55f + outDb * 0.45f
                    onLevelsUpdated(smoothInDb, smoothOutDb)
                }
            }
        } catch (t: Throwable) {
            onError("Voice engine stopped: ${t.localizedMessage ?: "audio error"}")
        } finally {
            try {
                aec?.release()
                ns?.release()
                recorder?.stop()
                recorder?.release()
                player?.stop()
                player?.release()
            } catch (_: Throwable) {
            }
            running.set(false)
        }
    }

    private fun readInterpolated(ring: FloatArray, writeIdx: Int, delaySamples: Float): Float {
        val readPos = writeIdx - delaySamples
        val idx0 = (kotlin.math.floor(readPos).toInt()) and RING_MASK
        val idx1 = (idx0 + 1) and RING_MASK
        val frac = readPos - kotlin.math.floor(readPos)
        return ring[idx0] * (1f - frac) + ring[idx1] * frac
    }

    private class BiquadFilter {
        private var b0 = 1f
        private var b1 = 0f
        private var b2 = 0f
        private var a1 = 0f
        private var a2 = 0f
        private var z1 = 0f
        private var z2 = 0f

        fun setHighPass(sampleRate: Float, freqHz: Float, q: Float) {
            val w0 = (2.0 * PI * freqHz / sampleRate).toFloat()
            val cosW0 = cos(w0)
            val alpha = sin(w0) / (2f * q)
            val a0 = 1f + alpha
            b0 = ((1f + cosW0) * 0.5f) / a0
            b1 = (-(1f + cosW0)) / a0
            b2 = ((1f + cosW0) * 0.5f) / a0
            a1 = (-2f * cosW0) / a0
            a2 = (1f - alpha) / a0
        }

        fun setPeakingEq(sampleRate: Float, freqHz: Float, q: Float, gainDb: Float) {
            val a = 10.0.pow(gainDb.toDouble() / 40.0).toFloat()
            val w0 = (2.0 * PI * freqHz / sampleRate).toFloat()
            val cosW0 = cos(w0)
            val alpha = sin(w0) / (2f * q)
            val a0 = 1f + alpha / a
            b0 = (1f + alpha * a) / a0
            b1 = (-2f * cosW0) / a0
            b2 = (1f - alpha * a) / a0
            a1 = (-2f * cosW0) / a0
            a2 = (1f - alpha / a) / a0
        }

        fun setHighShelf(sampleRate: Float, freqHz: Float, q: Float, gainDb: Float) {
            val a = 10.0.pow(gainDb.toDouble() / 40.0).toFloat()
            val w0 = (2.0 * PI * freqHz / sampleRate).toFloat()
            val cosW0 = cos(w0)
            val sinW0 = sin(w0)
            val alpha = sinW0 / (2f * q)
            val twoSqrtAAlpha = 2f * sqrt(a) * alpha
            val a0 = (a + 1f) - (a - 1f) * cosW0 + twoSqrtAAlpha
            b0 = (a * ((a + 1f) + (a - 1f) * cosW0 + twoSqrtAAlpha)) / a0
            b1 = (-2f * a * ((a - 1f) + (a + 1f) * cosW0)) / a0
            b2 = (a * ((a + 1f) + (a - 1f) * cosW0 - twoSqrtAAlpha)) / a0
            a1 = (2f * ((a - 1f) - (a + 1f) * cosW0)) / a0
            a2 = ((a + 1f) - (a - 1f) * cosW0 - twoSqrtAAlpha) / a0
        }

        fun process(input: Float): Float {
            val out = input * b0 + z1
            z1 = input * b1 - out * a1 + z2
            z2 = input * b2 - out * a2
            return out
        }
    }
}
