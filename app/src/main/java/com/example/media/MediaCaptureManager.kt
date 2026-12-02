package com.example.media

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.view.Surface
import com.example.audio.MtfVoiceDspEngine
import com.example.model.CaptureMediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Play-policy-compliant MediaStore photo & transformed-voice MP4 video capture manager.
 * Zero broad storage permissions required.
 */
class MediaCaptureManager(private val context: Context) {

    private val timestampFormat = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)

    suspend fun savePhoto(bitmap: Bitmap): Uri? = withContext(Dispatchers.IO) {
        val fileName = "Velour_${timestampFormat.format(Date())}.jpg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Velour")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }

        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext null

        try {
            resolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 94, out)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            uri
        } catch (_: Throwable) {
            try {
                resolver.delete(uri, null, null)
            } catch (_: Throwable) {
            }
            null
        }
    }

    suspend fun publishVideoToMediaStore(tempFile: File): Uri? = withContext(Dispatchers.IO) {
        if (!tempFile.exists() || tempFile.length() < 1024L) {
            tempFile.delete()
            return@withContext null
        }

        val fileName = "Velour_${timestampFormat.format(Date())}.mp4"
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Velour")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }

        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
        if (uri == null) {
            tempFile.delete()
            return@withContext null
        }

        try {
            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(tempFile).use { input ->
                    input.copyTo(out)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            uri
        } catch (_: Throwable) {
            try {
                resolver.delete(uri, null, null)
            } catch (_: Throwable) {
            }
            null
        } finally {
            tempFile.delete()
        }
    }

    suspend fun loadCapturedMedia(): List<CaptureMediaItem> = withContext(Dispatchers.IO) {
        val items = mutableListOf<CaptureMediaItem>()
        val resolver = context.contentResolver

        // Query Velour photos
        val imgProjection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.DATE_ADDED
        )
        try {
            resolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                imgProjection,
                "${MediaStore.Images.Media.DISPLAY_NAME} LIKE ?",
                arrayOf("Velour_%"),
                "${MediaStore.Images.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    items.add(
                        CaptureMediaItem(
                            id = id,
                            uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id),
                            displayName = cursor.getString(nameCol) ?: "Velour Photo",
                            isVideo = false,
                            dateAddedSec = cursor.getLong(dateCol)
                        )
                    )
                }
            }
        } catch (_: Throwable) {
        }

        // Query Velour videos
        val vidProjection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DATE_ADDED,
            MediaStore.Video.Media.DURATION
        )
        try {
            resolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                vidProjection,
                "${MediaStore.Video.Media.DISPLAY_NAME} LIKE ?",
                arrayOf("Velour_%"),
                "${MediaStore.Video.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    items.add(
                        CaptureMediaItem(
                            id = id,
                            uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id),
                            displayName = cursor.getString(nameCol) ?: "Velour Video",
                            isVideo = true,
                            dateAddedSec = cursor.getLong(dateCol),
                            durationMs = cursor.getLong(durCol)
                        )
                    )
                }
            }
        } catch (_: Throwable) {
        }

        items.sortedByDescending { it.dateAddedSec }
    }

    suspend fun deleteMedia(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.delete(uri, null, null) > 0
        } catch (_: Throwable) {
            false
        }
    }

    fun createShareIntent(item: CaptureMediaItem): Intent {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = if (item.isVideo) "video/mp4" else "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, item.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(intent, "Share ${item.displayName}")
    }
}

/**
 * Synchronized H.264 + AAC MP4 recorder that encodes the live composited MTF mirror frames
 * together with the live boosted feminine voice PCM output from MtfVoiceDspEngine.
 * Buffers early encoded packets until all active tracks report their output format and
 * verifies written sample counts before calling MediaMuxer.stop().
 */
class FilteredVideoRecorder(
    private val outputFile: File,
    width: Int,
    height: Int,
    private val includeAudio: Boolean
) {
    private class PendingSample(
        val data: ByteArray,
        val ptsUs: Long,
        val flags: Int
    )

    private val encWidth = ((width / 16) * 16).coerceAtLeast(320)
    private val encHeight = ((height / 16) * 16).coerceAtLeast(480)

    private val isRecording = AtomicBoolean(false)
    private val videoLock = Any()
    private val audioLock = Any()
    private val muxerLock = Any()

    private var videoCodec: MediaCodec? = null
    private var inputSurface: Surface? = null
    private var audioCodec: MediaCodec? = null
    private var muxer: MediaMuxer? = null

    private var videoFormatReady: MediaFormat? = null
    private var audioFormatReady: MediaFormat? = null
    private var videoTrackIndex = -1
    private var audioTrackIndex = -1
    private var muxerStarted = false

    private var startTimeNs = 0L
    private var lastVideoPtsUs = -1L
    private var lastAudioPtsUs = -1L
    private var totalAudioSamplesFed = 0L
    private var videoSamplesWritten = 0
    private var audioSamplesWritten = 0

    private val pendingVideo = ArrayDeque<PendingSample>()
    private val pendingAudio = ArrayDeque<PendingSample>()

    private val videoBufferInfo = MediaCodec.BufferInfo()
    private val audioBufferInfo = MediaCodec.BufferInfo()

    fun start(): Boolean {
        return try {
            val videoFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, encWidth, encHeight).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, 3_600_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, 30)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }

            videoCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).apply {
                configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                inputSurface = createInputSurface()
                start()
            }

            if (includeAudio) {
                val audioFormat = MediaFormat.createAudioFormat(
                    MediaFormat.MIMETYPE_AUDIO_AAC,
                    MtfVoiceDspEngine.SAMPLE_RATE,
                    1
                ).apply {
                    setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                    setInteger(MediaFormat.KEY_BIT_RATE, 96_000)
                    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
                }

                audioCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
                    configure(audioFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                    start()
                }
            }

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            startTimeNs = SystemClock.elapsedRealtimeNanos()
            lastVideoPtsUs = -1L
            lastAudioPtsUs = -1L
            totalAudioSamplesFed = 0L
            videoSamplesWritten = 0
            audioSamplesWritten = 0
            isRecording.set(true)
            true
        } catch (_: Throwable) {
            releaseResources(validOutput = false)
            false
        }
    }

    fun pushVideoFrame(bitmap: Bitmap) {
        if (!isRecording.get() || bitmap.isRecycled) return
        synchronized(videoLock) {
            if (!isRecording.get()) return
            val surface = inputSurface ?: return
            try {
                val canvas = surface.lockCanvas(null)
                try {
                    val destRect = Rect(0, 0, canvas.width, canvas.height)
                    canvas.drawBitmap(bitmap, null, destRect, null)
                } finally {
                    surface.unlockCanvasAndPost(canvas)
                }
                drainVideoEncoderLocked(endOfStream = false)
            } catch (_: Throwable) {
            }
        }
    }

    fun pushAudioPcm(samples: ShortArray, count: Int) {
        if (!isRecording.get() || !includeAudio || count <= 0) return
        synchronized(audioLock) {
            if (!isRecording.get()) return
            feedAudioSamplesLocked(samples, count)
            drainAudioEncoderLocked(endOfStream = false)
        }
    }

    fun stop(): File {
        if (isRecording.getAndSet(false)) {
            synchronized(videoLock) {
                try {
                    videoCodec?.signalEndOfInputStream()
                    drainVideoEncoderLocked(endOfStream = true)
                } catch (_: Throwable) {
                }
            }
            if (includeAudio) {
                synchronized(audioLock) {
                    try {
                        val codec = audioCodec
                        if (codec != null) {
                            // If recording was brief and audio hasn't filled one AAC frame yet, pad silence cleanly
                            if (totalAudioSamplesFed < 1024L) {
                                val silence = ShortArray(1024)
                                feedAudioSamplesLocked(silence, silence.size)
                                drainAudioEncoderLocked(endOfStream = false)
                            }
                            val idx = codec.dequeueInputBuffer(15_000)
                            if (idx >= 0) {
                                val ptsUs = (totalAudioSamplesFed * 1_000_000L) / MtfVoiceDspEngine.SAMPLE_RATE
                                codec.queueInputBuffer(idx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            }
                            drainAudioEncoderLocked(endOfStream = true)
                        }
                    } catch (_: Throwable) {
                    }
                }
            }
        }

        // If audio never produced output format/samples but video did, fall back to clean video-only muxing
        var validOutput = false
        synchronized(muxerLock) {
            if (!muxerStarted && videoFormatReady != null && pendingVideo.isNotEmpty()) {
                try {
                    videoTrackIndex = muxer?.addTrack(videoFormatReady!!) ?: -1
                    audioTrackIndex = -1
                    if (videoTrackIndex >= 0) {
                        muxer?.start()
                        muxerStarted = true
                        flushPendingLocked()
                    }
                } catch (_: Throwable) {
                }
            }
            val videoOk = videoTrackIndex < 0 || videoSamplesWritten > 0
            val audioOk = audioTrackIndex < 0 || audioSamplesWritten > 0
            validOutput = muxerStarted && (videoSamplesWritten > 0) && videoOk && audioOk
        }

        releaseResources(validOutput = validOutput)
        if (!validOutput && outputFile.exists()) {
            outputFile.delete()
        }
        return outputFile
    }

    private fun feedAudioSamplesLocked(samples: ShortArray, count: Int) {
        val codec = audioCodec ?: return
        try {
            var offset = 0
            while (offset < count) {
                val inputIdx = codec.dequeueInputBuffer(3_000)
                if (inputIdx < 0) break
                val buf: ByteBuffer = codec.getInputBuffer(inputIdx) ?: break
                buf.clear()
                val maxSamples = minOf(count - offset, buf.remaining() / 2)
                for (i in 0 until maxSamples) {
                    val s = samples[offset + i].toInt()
                    buf.put((s and 0xFF).toByte())
                    buf.put(((s shr 8) and 0xFF).toByte())
                }
                val ptsUs = (totalAudioSamplesFed * 1_000_000L) / MtfVoiceDspEngine.SAMPLE_RATE
                totalAudioSamplesFed += maxSamples
                offset += maxSamples
                codec.queueInputBuffer(inputIdx, 0, maxSamples * 2, ptsUs, 0)
            }
        } catch (_: Throwable) {
        }
    }

    private fun drainVideoEncoderLocked(endOfStream: Boolean) {
        val codec = videoCodec ?: return
        var emptyAttempts = 0
        val timeoutUs = if (endOfStream) 15_000L else 0L

        while (true) {
            val status = codec.dequeueOutputBuffer(videoBufferInfo, timeoutUs)
            when {
                status == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream) break
                    emptyAttempts++
                    if (emptyAttempts >= 12) break
                }
                status == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    synchronized(muxerLock) {
                        if (videoFormatReady == null) {
                            videoFormatReady = codec.outputFormat
                            maybeStartMuxerLocked()
                        }
                    }
                }
                status >= 0 -> {
                    emptyAttempts = 0
                    val encoded = codec.getOutputBuffer(status)
                    val isConfig = (videoBufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    if (encoded != null && videoBufferInfo.size > 0 && !isConfig) {
                        val rawPts = ((SystemClock.elapsedRealtimeNanos() - startTimeNs) / 1000L).coerceAtLeast(0L)
                        val ptsUs = if (rawPts <= lastVideoPtsUs) lastVideoPtsUs + 1000L else rawPts
                        lastVideoPtsUs = ptsUs

                        encoded.position(videoBufferInfo.offset)
                        encoded.limit(videoBufferInfo.offset + videoBufferInfo.size)

                        synchronized(muxerLock) {
                            if (muxerStarted && videoTrackIndex >= 0) {
                                videoBufferInfo.presentationTimeUs = ptsUs
                                muxer?.writeSampleData(videoTrackIndex, encoded, videoBufferInfo)
                                videoSamplesWritten++
                            } else if (pendingVideo.size < 90) {
                                val bytes = ByteArray(videoBufferInfo.size)
                                encoded.get(bytes)
                                pendingVideo.addLast(PendingSample(bytes, ptsUs, videoBufferInfo.flags))
                            }
                        }
                    }
                    codec.releaseOutputBuffer(status, false)
                    if ((videoBufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                }
            }
        }
    }

    private fun drainAudioEncoderLocked(endOfStream: Boolean) {
        val codec = audioCodec ?: return
        var emptyAttempts = 0
        val timeoutUs = if (endOfStream) 15_000L else 0L

        while (true) {
            val status = codec.dequeueOutputBuffer(audioBufferInfo, timeoutUs)
            when {
                status == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream) break
                    emptyAttempts++
                    if (emptyAttempts >= 10) break
                }
                status == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    synchronized(muxerLock) {
                        if (audioFormatReady == null) {
                            audioFormatReady = codec.outputFormat
                            maybeStartMuxerLocked()
                        }
                    }
                }
                status >= 0 -> {
                    emptyAttempts = 0
                    val encoded = codec.getOutputBuffer(status)
                    val isConfig = (audioBufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    if (encoded != null && audioBufferInfo.size > 0 && !isConfig) {
                        val rawPts = audioBufferInfo.presentationTimeUs.coerceAtLeast(0L)
                        val ptsUs = if (rawPts <= lastAudioPtsUs) lastAudioPtsUs + 1000L else rawPts
                        lastAudioPtsUs = ptsUs

                        encoded.position(audioBufferInfo.offset)
                        encoded.limit(audioBufferInfo.offset + audioBufferInfo.size)

                        synchronized(muxerLock) {
                            if (muxerStarted && audioTrackIndex >= 0) {
                                audioBufferInfo.presentationTimeUs = ptsUs
                                muxer?.writeSampleData(audioTrackIndex, encoded, audioBufferInfo)
                                audioSamplesWritten++
                            } else if (pendingAudio.size < 120) {
                                val bytes = ByteArray(audioBufferInfo.size)
                                encoded.get(bytes)
                                pendingAudio.addLast(PendingSample(bytes, ptsUs, audioBufferInfo.flags))
                            }
                        }
                    }
                    codec.releaseOutputBuffer(status, false)
                    if ((audioBufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                }
            }
        }
    }

    private fun maybeStartMuxerLocked() {
        if (muxerStarted) return
        val vFmt = videoFormatReady ?: return
        val aFmt = audioFormatReady
        if (includeAudio && aFmt == null) return

        val m = muxer ?: return
        videoTrackIndex = m.addTrack(vFmt)
        if (includeAudio && aFmt != null) {
            audioTrackIndex = m.addTrack(aFmt)
        }
        m.start()
        muxerStarted = true
        flushPendingLocked()
    }

    private fun flushPendingLocked() {
        val m = muxer ?: return
        val info = MediaCodec.BufferInfo()

        if (videoTrackIndex >= 0) {
            while (pendingVideo.isNotEmpty()) {
                val sample = pendingVideo.removeFirst()
                info.set(0, sample.data.size, sample.ptsUs, sample.flags)
                m.writeSampleData(videoTrackIndex, ByteBuffer.wrap(sample.data), info)
                videoSamplesWritten++
            }
        } else {
            pendingVideo.clear()
        }

        if (audioTrackIndex >= 0) {
            while (pendingAudio.isNotEmpty()) {
                val sample = pendingAudio.removeFirst()
                info.set(0, sample.data.size, sample.ptsUs, sample.flags)
                m.writeSampleData(audioTrackIndex, ByteBuffer.wrap(sample.data), info)
                audioSamplesWritten++
            }
        } else {
            pendingAudio.clear()
        }
    }

    private fun releaseResources(validOutput: Boolean) {
        synchronized(muxerLock) {
            try {
                if (muxerStarted && validOutput) {
                    muxer?.stop()
                }
            } catch (_: Throwable) {
            }
            try {
                muxer?.release()
            } catch (_: Throwable) {
            }
            muxer = null
            muxerStarted = false
            pendingVideo.clear()
            pendingAudio.clear()
        }
        synchronized(videoLock) {
            try {
                videoCodec?.stop()
                videoCodec?.release()
            } catch (_: Throwable) {
            }
            videoCodec = null
            try {
                inputSurface?.release()
            } catch (_: Throwable) {
            }
            inputSurface = null
        }
        synchronized(audioLock) {
            try {
                audioCodec?.stop()
                audioCodec?.release()
            } catch (_: Throwable) {
            }
            audioCodec = null
        }
    }
}
