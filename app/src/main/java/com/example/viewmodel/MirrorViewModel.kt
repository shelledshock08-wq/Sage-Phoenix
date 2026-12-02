package com.example.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.viewModelScope
import com.example.audio.MtfVoiceDspEngine
import com.example.data.PreferencesRepository
import com.example.media.FilteredVideoRecorder
import com.example.media.MediaCaptureManager
import com.example.model.BodyConfig
import com.example.model.CaptureMediaItem
import com.example.model.CaptureMode
import com.example.model.HairConfig
import com.example.model.MakeupConfig
import com.example.model.PersonaPreset
import com.example.model.SkinHairRemovalConfig
import com.example.model.StudioTab
import com.example.model.TrackedAnchorState
import com.example.model.TrackingMode
import com.example.model.TransformConfig
import com.example.model.VelourCatalog
import com.example.model.VoiceConfig
import com.example.vision.CameraMirrorPipeline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class AppScreen {
    MIRROR,
    GALLERY
}

data class MirrorUiState(
    val activeScreen: AppScreen = AppScreen.MIRROR,
    val activePresetId: String = VelourCatalog.presets.first().id,
    val isCustomModified: Boolean = false,
    val personaName: String = VelourCatalog.presets.first().defaultPersonaName,
    val config: TransformConfig = VelourCatalog.presets.first().config,
    val isHudVisible: Boolean = true,
    val isStudioOpen: Boolean = false,
    val activeStudioTab: StudioTab = StudioTab.BODY,
    val isRenameDialogOpen: Boolean = false,
    val isFrontCamera: Boolean = true,
    val isRingLightEnabled: Boolean = false,
    val showRoleplayCues: Boolean = false,
    val activeCueIndex: Int = 0,
    val isCompareRawHeld: Boolean = false,
    val isPhotoTestMode: Boolean = false,
    val captureMode: CaptureMode = CaptureMode.PHOTO,
    val isRecording: Boolean = false,
    val recordingDurationMs: Long = 0L,
    val shutterFlashPulse: Boolean = false,
    val trackingMode: TrackingMode = TrackingMode.SEARCHING,
    val ambientLuma: Float = 0.5f,
    val hasCameraFrame: Boolean = false,
    val voiceInputDb: Float = -60f,
    val voiceOutputDb: Float = -60f,
    val galleryItems: List<CaptureMediaItem> = emptyList(),
    val selectedGalleryItem: CaptureMediaItem? = null,
    val statusBanner: String? = null
)

class MirrorViewModel(application: Application) : AndroidViewModel(application) {

    private val prefsRepo = PreferencesRepository(application)
    val mediaManager = MediaCaptureManager(application)

    private val _uiState = MutableStateFlow(MirrorUiState())
    val uiState: StateFlow<MirrorUiState> = _uiState.asStateFlow()

    // Dedicated high-frequency StateFlow for rendered mirror bitmaps so UI chrome doesn't over-recompose
    private val _mirrorFrame = MutableStateFlow<Bitmap?>(null)
    val mirrorFrame: StateFlow<Bitmap?> = _mirrorFrame.asStateFlow()

    private var cameraPipeline: CameraMirrorPipeline? = null
    private var voiceEngine: MtfVoiceDspEngine? = null
    private var activeRecorder: FilteredVideoRecorder? = null

    private var hudAutoFadeJob: Job? = null
    private var recordingTimerJob: Job? = null
    private var statusClearJob: Job? = null
    private var persistJob: Job? = null

    private var lastLifecycleOwner: LifecycleOwner? = null
    private var hasAudioPermission = false

    init {
        viewModelScope.launch {
            val stored = prefsRepo.prefsFlow.first()
            _uiState.update { cur ->
                cur.copy(
                    activePresetId = stored.activePresetId,
                    personaName = stored.personaName,
                    isRingLightEnabled = stored.ringLightEnabled,
                    showRoleplayCues = stored.showRoleplayCues,
                    config = stored.config
                )
            }
            cameraPipeline?.updateConfig(stored.config)
            voiceEngine?.updateConfig(stored.config.voice)
        }
        refreshGallery()
    }

    fun updateAudioPermissionStatus(granted: Boolean) {
        hasAudioPermission = granted
    }

    fun startCamera(lifecycleOwner: LifecycleOwner) {
        lastLifecycleOwner = lifecycleOwner
        val pipeline = cameraPipeline ?: CameraMirrorPipeline(
            context = getApplication(),
            onFrameRendered = { bmp, anchor ->
                _mirrorFrame.value = bmp
                val st = _uiState.value
                if (!st.hasCameraFrame || st.trackingMode != anchor.mode ||
                    kotlin.math.abs(st.ambientLuma - anchor.ambientLuma) > 0.04f
                ) {
                    _uiState.update {
                        it.copy(
                            hasCameraFrame = true,
                            trackingMode = anchor.mode,
                            ambientLuma = anchor.ambientLuma
                        )
                    }
                }
            },
            onCameraError = { msg -> showBanner(msg) }
        ).also { cameraPipeline = it }

        pipeline.updateConfig(_uiState.value.config)
        pipeline.start(lifecycleOwner, _uiState.value.isFrontCamera)
        scheduleHudAutoFade()
    }

    fun stopCamera() {
        cameraPipeline?.stop()
    }

    fun flipCamera() {
        if (_uiState.value.isPhotoTestMode) {
            exitPhotoTestMode()
            return
        }
        val nextFront = !_uiState.value.isFrontCamera
        _uiState.update { it.copy(isFrontCamera = nextFront) }
        lastLifecycleOwner?.let { owner ->
            cameraPipeline?.start(owner, nextFront)
        }
        scheduleHudAutoFade()
    }

    fun loadPhotoForTest(uri: android.net.Uri) {
        viewModelScope.launch {
            val decoded = withContext(Dispatchers.IO) {
                try {
                    val app = getApplication<Application>()
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                        val src = android.graphics.ImageDecoder.createSource(app.contentResolver, uri)
                        android.graphics.ImageDecoder.decodeBitmap(src) { decoder, _, _ ->
                            decoder.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
                            decoder.isMutableRequired = false
                        }
                    } else {
                        @Suppress("DEPRECATION")
                        android.provider.MediaStore.Images.Media.getBitmap(app.contentResolver, uri)
                    }
                } catch (_: Throwable) {
                    null
                }
            }
            if (decoded != null) {
                _uiState.update {
                    it.copy(
                        isPhotoTestMode = true,
                        isHudVisible = true,
                        captureMode = CaptureMode.PHOTO
                    )
                }
                cameraPipeline?.loadStaticPhoto(decoded)
                showBanner("Photo loaded — adjust sliders or compare")
            } else {
                showBanner("Could not read selected photo")
            }
        }
    }

    fun exitPhotoTestMode() {
        cameraPipeline?.clearStaticPhoto()
        _uiState.update { it.copy(isPhotoTestMode = false, isHudVisible = true) }
        scheduleHudAutoFade()
    }

    fun onMirrorTapped() {
        val st = _uiState.value
        if (st.isStudioOpen) {
            _uiState.update { it.copy(isStudioOpen = false) }
            scheduleHudAutoFade()
            return
        }
        val nextVisible = !st.isHudVisible
        _uiState.update { it.copy(isHudVisible = nextVisible) }
        if (nextVisible) {
            scheduleHudAutoFade()
        } else {
            hudAutoFadeJob?.cancel()
        }
    }

    fun scheduleHudAutoFade() {
        hudAutoFadeJob?.cancel()
        hudAutoFadeJob = viewModelScope.launch {
            delay(4800L)
            val st = _uiState.value
            if (st.activeScreen == AppScreen.MIRROR &&
                !st.isStudioOpen &&
                !st.isRenameDialogOpen &&
                !st.isRecording
            ) {
                _uiState.update { it.copy(isHudVisible = false) }
            }
        }
    }

    fun selectPreset(preset: PersonaPreset) {
        val currentVoiceEnabled = _uiState.value.config.voice.enabled
        val nextConfig = preset.config.copy(
            voice = preset.config.voice.copy(enabled = currentVoiceEnabled)
        )
        _uiState.update {
            it.copy(
                activePresetId = preset.id,
                isCustomModified = false,
                personaName = preset.defaultPersonaName,
                config = nextConfig
            )
        }
        applyAndPersistConfig(nextConfig)
        scheduleHudAutoFade()
    }

    fun setStudioOpen(open: Boolean) {
        _uiState.update { it.copy(isStudioOpen = open, isHudVisible = true) }
        if (!open) scheduleHudAutoFade() else hudAutoFadeJob?.cancel()
    }

    fun selectStudioTab(tab: StudioTab) {
        _uiState.update { it.copy(activeStudioTab = tab) }
    }

    fun updateSkinConfig(transform: (SkinHairRemovalConfig) -> SkinHairRemovalConfig) {
        val next = _uiState.value.config.copy(skin = transform(_uiState.value.config.skin))
        _uiState.update { it.copy(config = next, isCustomModified = true) }
        applyAndPersistConfig(next)
    }

    fun updateHairConfig(transform: (HairConfig) -> HairConfig) {
        val next = _uiState.value.config.copy(hair = transform(_uiState.value.config.hair))
        _uiState.update { it.copy(config = next, isCustomModified = true) }
        applyAndPersistConfig(next)
    }

    fun updateMakeupConfig(transform: (MakeupConfig) -> MakeupConfig) {
        val next = _uiState.value.config.copy(makeup = transform(_uiState.value.config.makeup))
        _uiState.update { it.copy(config = next, isCustomModified = true) }
        applyAndPersistConfig(next)
    }

    fun updateBodyConfig(transform: (BodyConfig) -> BodyConfig) {
        val next = _uiState.value.config.copy(body = transform(_uiState.value.config.body))
        _uiState.update { it.copy(config = next, isCustomModified = true) }
        applyAndPersistConfig(next)
    }

    fun updateVoiceConfig(transform: (VoiceConfig) -> VoiceConfig) {
        val nextVoice = transform(_uiState.value.config.voice)
        val next = _uiState.value.config.copy(voice = nextVoice)
        _uiState.update { it.copy(config = next, isCustomModified = true) }
        applyAndPersistConfig(next)
    }

    fun resetActiveStudioTab() {
        val base = VelourCatalog.presets.firstOrNull { it.id == _uiState.value.activePresetId }?.config
            ?: VelourCatalog.presets.first().config
        val cur = _uiState.value.config
        val next = when (_uiState.value.activeStudioTab) {
            StudioTab.SKIN -> cur.copy(skin = base.skin)
            StudioTab.HAIR -> cur.copy(hair = base.hair)
            StudioTab.MAKEUP -> cur.copy(makeup = base.makeup)
            StudioTab.BODY -> cur.copy(body = base.body)
            StudioTab.VOICE -> cur.copy(voice = base.voice.copy(enabled = cur.voice.enabled))
        }
        _uiState.update { it.copy(config = next) }
        applyAndPersistConfig(next)
        showBanner("Reset ${_uiState.value.activeStudioTab.label} to preset")
    }

    fun toggleVoiceMonitor(hasPermission: Boolean) {
        hasAudioPermission = hasPermission
        if (!hasPermission) {
            showBanner("Allow microphone access to activate real-time feminine voice")
            return
        }
        val nextEnabled = !_uiState.value.config.voice.enabled
        val nextConfig = _uiState.value.config.copy(
            voice = _uiState.value.config.voice.copy(enabled = nextEnabled)
        )
        _uiState.update { it.copy(config = nextConfig) }
        val engine = getOrCreateVoiceEngine()
        engine.updateConfig(nextConfig.voice)
        engine.setLiveMonitorEnabled(nextEnabled)
        showBanner(
            if (nextEnabled) "Live feminine voice active (+${nextConfig.voice.loudnessBoostDb.toInt()} dB)"
            else "Live voice monitor paused"
        )
        scheduleHudAutoFade()
    }

    fun toggleRingLight() {
        val next = !_uiState.value.isRingLightEnabled
        _uiState.update { it.copy(isRingLightEnabled = next) }
        persistCurrentState()
        scheduleHudAutoFade()
    }

    fun toggleRoleplayCues() {
        val next = !_uiState.value.showRoleplayCues
        _uiState.update { it.copy(showRoleplayCues = next) }
        persistCurrentState()
        scheduleHudAutoFade()
    }

    fun nextRoleplayCue() {
        val count = VelourCatalog.roleplayCues.size
        _uiState.update { it.copy(activeCueIndex = (it.activeCueIndex + 1) % count) }
    }

    fun prevRoleplayCue() {
        val count = VelourCatalog.roleplayCues.size
        _uiState.update { it.copy(activeCueIndex = (it.activeCueIndex - 1 + count) % count) }
    }

    fun setCompareRawHeld(held: Boolean) {
        _uiState.update { it.copy(isCompareRawHeld = held) }
        cameraPipeline?.setBypassFilter(held)
    }

    fun setRenameDialogOpen(open: Boolean) {
        _uiState.update { it.copy(isRenameDialogOpen = open, isHudVisible = true) }
        if (!open) scheduleHudAutoFade() else hudAutoFadeJob?.cancel()
    }

    fun updatePersonaName(name: String) {
        val clean = name.trim().take(24).ifEmpty { "Claire" }
        _uiState.update { it.copy(personaName = clean, isRenameDialogOpen = false) }
        persistCurrentState()
        scheduleHudAutoFade()
    }

    fun setCaptureMode(mode: CaptureMode) {
        if (_uiState.value.isRecording) return
        _uiState.update { it.copy(captureMode = mode) }
        scheduleHudAutoFade()
    }

    fun capturePhoto() {
        val snapshot = cameraPipeline?.getLatestSnapshotCopy()
        if (snapshot == null) {
            showBanner("Mirror is warming up—try again in a moment")
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(shutterFlashPulse = true) }
            delay(130L)
            _uiState.update { it.copy(shutterFlashPulse = false) }
            val uri = mediaManager.savePhoto(snapshot)
            if (uri != null) {
                showBanner("Saved to Private Captures")
                refreshGallery()
            } else {
                showBanner("Could not save photo")
            }
        }
    }

    fun toggleVideoRecording(hasAudioPerm: Boolean) {
        hasAudioPermission = hasAudioPerm
        if (_uiState.value.isRecording) {
            stopVideoRecording()
        } else {
            startVideoRecording()
        }
    }

    private fun startVideoRecording() {
        val frame = _mirrorFrame.value
        val w = frame?.width ?: 720
        val h = frame?.height ?: 960
        val tempFile = File(getApplication<Application>().cacheDir, "velour_rec_${System.currentTimeMillis()}.mp4")
        val includeAudio = hasAudioPermission

        val recorder = FilteredVideoRecorder(
            outputFile = tempFile,
            width = w,
            height = h,
            includeAudio = includeAudio
        )
        if (!recorder.start()) {
            showBanner("Unable to start video recording")
            return
        }

        activeRecorder = recorder
        if (frame != null && !frame.isRecycled) {
            viewModelScope.launch(Dispatchers.Default) {
                recorder.pushVideoFrame(frame)
            }
        }
        cameraPipeline?.setVideoFrameSink { bmp ->
            recorder.pushVideoFrame(bmp)
        }

        if (includeAudio) {
            val engine = getOrCreateVoiceEngine()
            engine.updateConfig(_uiState.value.config.voice)
            engine.setPcmRecordingSink { pcm, count ->
                recorder.pushAudioPcm(pcm, count)
            }
            // Run the MTF voice DSP during recording even if live speaker monitor was muted
            engine.start(enableLiveSpeakerMonitor = _uiState.value.config.voice.enabled)
        }

        val recStartMs = SystemClock.elapsedRealtime()
        _uiState.update {
            it.copy(
                isRecording = true,
                recordingDurationMs = 0L,
                isStudioOpen = false,
                isHudVisible = true
            )
        }
        hudAutoFadeJob?.cancel()

        recordingTimerJob?.cancel()
        recordingTimerJob = viewModelScope.launch {
            while (_uiState.value.isRecording) {
                _uiState.update { it.copy(recordingDurationMs = SystemClock.elapsedRealtime() - recStartMs) }
                delay(150L)
            }
        }
    }

    fun stopVideoRecording() {
        val recorder = activeRecorder ?: return
        activeRecorder = null
        recordingTimerJob?.cancel()
        cameraPipeline?.setVideoFrameSink(null)
        voiceEngine?.setPcmRecordingSink(null)
        if (!_uiState.value.config.voice.enabled) {
            voiceEngine?.stop()
        }

        _uiState.update { it.copy(isRecording = false, recordingDurationMs = 0L) }
        scheduleHudAutoFade()

        viewModelScope.launch {
            val file = withContext(Dispatchers.IO) { recorder.stop() }
            val uri = mediaManager.publishVideoToMediaStore(file)
            if (uri != null) {
                showBanner("Video with feminine voice saved")
                refreshGallery()
            } else {
                showBanner("Recording was too short to save")
            }
        }
    }

    fun openGallery() {
        refreshGallery()
        _uiState.update {
            it.copy(
                activeScreen = AppScreen.GALLERY,
                isStudioOpen = false,
                selectedGalleryItem = null
            )
        }
    }

    fun closeGallery() {
        _uiState.update {
            it.copy(
                activeScreen = AppScreen.MIRROR,
                selectedGalleryItem = null,
                isHudVisible = true
            )
        }
        scheduleHudAutoFade()
    }

    fun selectGalleryItem(item: CaptureMediaItem?) {
        _uiState.update { it.copy(selectedGalleryItem = item) }
    }

    fun deleteGalleryItem(item: CaptureMediaItem) {
        viewModelScope.launch {
            val deleted = mediaManager.deleteMedia(item.uri)
            if (deleted) {
                _uiState.update { it.copy(selectedGalleryItem = null) }
                refreshGallery()
                showBanner("Capture deleted")
            }
        }
    }

    fun refreshGallery() {
        viewModelScope.launch {
            val items = mediaManager.loadCapturedMedia()
            _uiState.update { it.copy(galleryItems = items) }
        }
    }

    private fun getOrCreateVoiceEngine(): MtfVoiceDspEngine {
        return voiceEngine ?: MtfVoiceDspEngine(
            onLevelsUpdated = { inDb, outDb ->
                _uiState.update { it.copy(voiceInputDb = inDb, voiceOutputDb = outDb) }
            },
            onError = { msg ->
                _uiState.update {
                    it.copy(config = it.config.copy(voice = it.config.voice.copy(enabled = false)))
                }
                showBanner(msg)
            }
        ).also { voiceEngine = it }
    }

    private fun applyAndPersistConfig(config: TransformConfig) {
        cameraPipeline?.updateConfig(config)
        voiceEngine?.updateConfig(config.voice)
        persistCurrentState()
    }

    private fun persistCurrentState() {
        persistJob?.cancel()
        persistJob = viewModelScope.launch {
            delay(250L)
            val st = _uiState.value
            prefsRepo.saveState(
                presetId = st.activePresetId,
                personaName = st.personaName,
                ringLightEnabled = st.isRingLightEnabled,
                showRoleplayCues = st.showRoleplayCues,
                config = st.config
            )
        }
    }

    private fun showBanner(message: String) {
        statusClearJob?.cancel()
        _uiState.update { it.copy(statusBanner = message) }
        statusClearJob = viewModelScope.launch {
            delay(2600L)
            _uiState.update { it.copy(statusBanner = null) }
        }
    }

    override fun onCleared() {
        super.onCleared()
        if (_uiState.value.isRecording) {
            try {
                activeRecorder?.stop()
            } catch (_: Throwable) {
            }
        }
        voiceEngine?.stop()
        cameraPipeline?.release()
    }
}
