package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.GalleryScreen
import com.example.ui.LivingMirrorScreen
import com.example.ui.WelcomeScreen
import com.example.ui.theme.VelourTheme
import com.example.viewmodel.AppScreen
import com.example.viewmodel.MirrorViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContent {
            VelourTheme {
                VelourAppRoot(
                    onUpdateScreenBrightness = { bright ->
                        val lp = window.attributes
                        lp.screenBrightness = if (bright) 0.95f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                        window.attributes = lp
                    }
                )
            }
        }
    }
}

@Composable
private fun VelourAppRoot(
    onUpdateScreenBrightness: (Boolean) -> Unit,
    viewModel: MirrorViewModel = viewModel()
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val mirrorFrame by viewModel.mirrorFrame.collectAsStateWithLifecycle()

    fun hasCamera(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

    fun hasAudio(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    var cameraGranted by remember { mutableStateOf(hasCamera()) }
    var audioGranted by remember { mutableStateOf(hasAudio()) }
    var cameraDeniedOnce by remember { mutableStateOf(false) }

    val multiPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val cam = results[Manifest.permission.CAMERA] ?: hasCamera()
        val mic = results[Manifest.permission.RECORD_AUDIO] ?: hasAudio()
        cameraGranted = cam
        audioGranted = mic
        viewModel.updateAudioPermissionStatus(mic)
        if (!cam) {
            cameraDeniedOnce = true
        }
    }

    val audioOnlyLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        audioGranted = granted
        viewModel.updateAudioPermissionStatus(granted)
        if (granted) {
            viewModel.toggleVoiceMonitor(hasPermission = true)
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.loadPhotoForTest(uri)
        }
    }

    // Re-check permissions when returning from Android Settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                cameraGranted = hasCamera()
                audioGranted = hasAudio()
                viewModel.updateAudioPermissionStatus(audioGranted)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Boost screen brightness when Vanity Ring-Light is active
    LaunchedEffect(uiState.isRingLightEnabled, uiState.activeScreen) {
        onUpdateScreenBrightness(uiState.isRingLightEnabled && uiState.activeScreen == AppScreen.MIRROR)
    }

    // Bind / unbind CameraX pipeline cleanly with screen state and permission state
    LaunchedEffect(cameraGranted, uiState.activeScreen) {
        if (cameraGranted && uiState.activeScreen == AppScreen.MIRROR) {
            viewModel.startCamera(lifecycleOwner)
        } else {
            viewModel.stopCamera()
        }
    }

    if (!cameraGranted) {
        WelcomeScreen(
            cameraDenied = cameraDeniedOnce,
            onRequestPermissions = {
                multiPermissionLauncher.launch(
                    arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
                )
            },
            onOpenSettings = {
                val intent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", context.packageName, null)
                )
                context.startActivity(intent)
            }
        )
    } else if (uiState.activeScreen == AppScreen.GALLERY) {
        GalleryScreen(
            items = uiState.galleryItems,
            selectedItem = uiState.selectedGalleryItem,
            onSelectItem = viewModel::selectGalleryItem,
            onShareItem = { item ->
                context.startActivity(viewModel.mediaManager.createShareIntent(item))
            },
            onDeleteItem = viewModel::deleteGalleryItem,
            onBack = viewModel::closeGallery
        )
    } else {
        LivingMirrorScreen(
            uiState = uiState,
            frameBitmap = mirrorFrame,
            onMirrorTapped = viewModel::onMirrorTapped,
            onFlipCamera = viewModel::flipCamera,
            onToggleRingLight = viewModel::toggleRingLight,
            onToggleRoleplayCues = viewModel::toggleRoleplayCues,
            onPrevCue = viewModel::prevRoleplayCue,
            onNextCue = viewModel::nextRoleplayCue,
            onCompareRawChanged = viewModel::setCompareRawHeld,
            onToggleVoiceMonitor = {
                if (audioGranted) {
                    viewModel.toggleVoiceMonitor(hasPermission = true)
                } else {
                    audioOnlyLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            },
            onSelectPreset = viewModel::selectPreset,
            onSetCaptureMode = viewModel::setCaptureMode,
            onCapturePhoto = viewModel::capturePhoto,
            onToggleVideoRecording = {
                if (!audioGranted) {
                    // Request audio permission if missing so recorded video includes her voice, or record anyway
                    audioOnlyLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
                viewModel.toggleVideoRecording(hasAudioPerm = audioGranted)
            },
            onOpenGallery = viewModel::openGallery,
            onPickPhoto = {
                photoPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            },
            onExitPhotoTestMode = viewModel::exitPhotoTestMode,
            onSetStudioOpen = viewModel::setStudioOpen,
            onSelectStudioTab = viewModel::selectStudioTab,
            onUpdateSkin = viewModel::updateSkinConfig,
            onUpdateHair = viewModel::updateHairConfig,
            onUpdateMakeup = viewModel::updateMakeupConfig,
            onUpdateBody = viewModel::updateBodyConfig,
            onUpdateVoice = viewModel::updateVoiceConfig,
            onResetStudioTab = viewModel::resetActiveStudioTab,
            onOpenRenameDialog = { viewModel.setRenameDialogOpen(true) },
            onDismissRenameDialog = { viewModel.setRenameDialogOpen(false) },
            onConfirmRename = viewModel::updatePersonaName
        )
    }
}
