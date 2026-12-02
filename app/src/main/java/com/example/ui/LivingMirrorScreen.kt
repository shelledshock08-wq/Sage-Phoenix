package com.example.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.WbIncandescent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.model.BodyConfig
import com.example.model.CaptureMode
import com.example.model.HairConfig
import com.example.model.MakeupConfig
import com.example.model.PersonaPreset
import com.example.model.SkinHairRemovalConfig
import com.example.model.StudioTab
import com.example.model.TrackingMode
import com.example.model.VelourCatalog
import com.example.model.VoiceConfig
import com.example.ui.theme.AlabasterMuted
import com.example.ui.theme.AlabasterText
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.CrimsonRecord
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.PearlMint
import com.example.ui.theme.RoseSilk
import com.example.ui.theme.SubtleDivider
import com.example.ui.theme.VelvetGlass
import com.example.ui.theme.VelvetGlassBorder
import com.example.ui.theme.VelvetSurface
import com.example.ui.theme.VelvetSurfaceElevated
import com.example.ui.theme.WarmAmber
import com.example.viewmodel.MirrorUiState
import kotlin.math.max
import kotlin.math.roundToInt

@Composable
fun LivingMirrorScreen(
    uiState: MirrorUiState,
    frameBitmap: Bitmap?,
    onMirrorTapped: () -> Unit,
    onFlipCamera: () -> Unit,
    onToggleRingLight: () -> Unit,
    onToggleRoleplayCues: () -> Unit,
    onPrevCue: () -> Unit,
    onNextCue: () -> Unit,
    onCompareRawChanged: (Boolean) -> Unit,
    onToggleVoiceMonitor: () -> Unit,
    onSelectPreset: (PersonaPreset) -> Unit,
    onSetCaptureMode: (CaptureMode) -> Unit,
    onCapturePhoto: () -> Unit,
    onToggleVideoRecording: () -> Unit,
    onOpenGallery: () -> Unit,
    onPickPhoto: () -> Unit,
    onExitPhotoTestMode: () -> Unit,
    onSetStudioOpen: (Boolean) -> Unit,
    onSelectStudioTab: (StudioTab) -> Unit,
    onUpdateSkin: ((SkinHairRemovalConfig) -> SkinHairRemovalConfig) -> Unit,
    onUpdateHair: ((HairConfig) -> HairConfig) -> Unit,
    onUpdateMakeup: ((MakeupConfig) -> MakeupConfig) -> Unit,
    onUpdateBody: ((BodyConfig) -> BodyConfig) -> Unit,
    onUpdateVoice: ((VoiceConfig) -> VoiceConfig) -> Unit,
    onResetStudioTab: () -> Unit,
    onOpenRenameDialog: () -> Unit,
    onDismissRenameDialog: () -> Unit,
    onConfirmRename: (String) -> Unit
) {
    if (uiState.isStudioOpen) {
        BackHandler { onSetStudioOpen(false) }
    }

    val flashAlpha by animateFloatAsState(
        targetValue = if (uiState.shutterFlashPulse) 0.72f else 0f,
        animationSpec = tween(durationMillis = 120),
        label = "shutter_flash"
    )

    val ringLightAlpha by animateFloatAsState(
        targetValue = if (uiState.isRingLightEnabled) 0.92f
        else if (uiState.ambientLuma < 0.22f) 0.28f else 0f,
        animationSpec = tween(durationMillis = 420),
        label = "ring_light"
    )

    val tapHintDesc = stringResource(R.string.cd_hide_hud)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
    ) {
        // 1. Full-Bleed Live Mirror Canvas (tap anywhere for uninterrupted clean reflection)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .semantics { contentDescription = tapHintDesc }
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { onMirrorTapped() })
                }
                .testTag("mirror_surface")
        ) {
            if (frameBitmap != null && !frameBitmap.isRecycled) {
                LiveMirrorCanvas(bitmap = frameBitmap, modifier = Modifier.fillMaxSize())
            } else {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(color = RoseSilk, strokeWidth = 2.5.dp)
                    Text(
                        text = "Opening your mirror...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = AlabasterMuted
                    )
                }
            }
        }

        // 2. Soft Warm Vanity Ring-Light Illumination Border (active in dim rooms or when toggled)
        if (ringLightAlpha > 0.01f) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(ringLightAlpha)
            ) {
                val strokePx = 30.dp.toPx()
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.Transparent,
                            ChampagneGold.copy(alpha = 0.55f),
                            Color(0xFFFFF3E6).copy(alpha = 0.95f)
                        ),
                        center = Offset(size.width / 2f, size.height / 2f),
                        radius = max(size.width, size.height) * 0.68f
                    ),
                    style = Stroke(width = strokePx * 2f)
                )
            }
        }

        // 3. Shutter flash overlay
        if (flashAlpha > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(AlabasterText.copy(alpha = flashAlpha))
            )
        }

        // 4. Compare Raw indicator badge when held
        if (uiState.isCompareRawHeld) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(20.dp))
                    .background(VelvetGlass)
                    .border(1.dp, ChampagneGold.copy(alpha = 0.6f), RoundedCornerShape(20.dp))
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "Original Reflection",
                    style = MaterialTheme.typography.labelLarge,
                    color = ChampagneGold
                )
            }
        }

        // 5. Auto-Fading Top Whisper HUD (dissolves cleanly for uninterrupted immersion)
        AnimatedVisibility(
            visible = uiState.isHudVisible || uiState.isRecording,
            enter = fadeIn(tween(260)),
            exit = fadeOut(tween(340)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(ObsidianBg.copy(alpha = 0.68f), Color.Transparent)
                        )
                    )
                    .statusBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    // Editable Persona Identity Pill + Ambient Lock Dot
                    PersonaIdentityPill(
                        personaName = uiState.personaName,
                        trackingMode = uiState.trackingMode,
                        isRecording = uiState.isRecording,
                        recordingMs = uiState.recordingDurationMs,
                        onClick = onOpenRenameDialog
                    )

                    // Compact Vanity Tool Actions
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        VanityCircleButton(
                            active = uiState.isRingLightEnabled,
                            activeColor = ChampagneGold,
                            contentDesc = stringResource(R.string.cd_ring_light),
                            testTag = "ring_light_button",
                            onClick = onToggleRingLight
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WbIncandescent,
                                contentDescription = null,
                                tint = if (uiState.isRingLightEnabled) ObsidianBg else AlabasterText,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        VanityCircleButton(
                            active = uiState.showRoleplayCues,
                            activeColor = RoseSilk,
                            contentDesc = stringResource(R.string.cd_roleplay_cues),
                            testTag = "roleplay_cues_button",
                            onClick = onToggleRoleplayCues
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoStories,
                                contentDescription = null,
                                tint = if (uiState.showRoleplayCues) ObsidianBg else AlabasterText,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        // Press-and-hold compare button
                        val compareDesc = stringResource(R.string.cd_compare_raw)
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(if (uiState.isCompareRawHeld) ChampagneGold else VelvetGlass)
                                .border(1.dp, VelvetGlassBorder, CircleShape)
                                .semantics { contentDescription = compareDesc }
                                .pointerInput(Unit) {
                                    detectTapGestures(
                                        onPress = {
                                            onCompareRawChanged(true)
                                            tryAwaitRelease()
                                            onCompareRawChanged(false)
                                        }
                                    )
                                }
                                .testTag("compare_raw_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Visibility,
                                contentDescription = null,
                                tint = if (uiState.isCompareRawHeld) ObsidianBg else AlabasterText,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        VanityCircleButton(
                            active = false,
                            activeColor = RoseSilk,
                            contentDesc = stringResource(R.string.cd_flip_camera),
                            testTag = "flip_camera_button",
                            onClick = onFlipCamera
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Cameraswitch,
                                contentDescription = null,
                                tint = AlabasterText,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                // Live Feminine Voice Pill + Photo Test Pill
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LiveVoiceMonitorPill(
                        voiceEnabled = uiState.config.voice.enabled,
                        boostDb = uiState.config.voice.loudnessBoostDb,
                        inputDb = uiState.voiceInputDb,
                        outputDb = uiState.voiceOutputDb,
                        onClick = onToggleVoiceMonitor,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(if (uiState.isPhotoTestMode) RoseSilk.copy(alpha = 0.25f) else VelvetGlass)
                            .border(
                                width = 1.dp,
                                color = if (uiState.isPhotoTestMode) RoseSilk else VelvetGlassBorder,
                                shape = RoundedCornerShape(20.dp)
                            )
                            .clickable {
                                if (uiState.isPhotoTestMode) onExitPhotoTestMode() else onPickPhoto()
                            }
                            .padding(horizontal = 11.dp, vertical = 7.dp)
                            .testTag("pick_photo_button"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = if (uiState.isPhotoTestMode) Icons.Rounded.Close else Icons.Rounded.AddPhotoAlternate,
                            contentDescription = "Test transformation on a photo",
                            tint = if (uiState.isPhotoTestMode) RoseSilk else ChampagneGold,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (uiState.isPhotoTestMode) "Live" else "Photo",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (uiState.isPhotoTestMode) RoseSilk else AlabasterText
                        )
                    }
                }
            }
        }

        // 6. Status Confirmation Pill
        AnimatedVisibility(
            visible = uiState.statusBanner != null,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(240)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 114.dp)
        ) {
            uiState.statusBanner?.let { msg ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(VelvetGlass)
                        .border(1.dp, RoseSilk.copy(alpha = 0.55f), RoundedCornerShape(20.dp))
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.labelMedium,
                        color = AlabasterText
                    )
                }
            }
        }

        // 6b. Calm guidance pill when camera sees no person (e.g. emulator virtual room)
        AnimatedVisibility(
            visible = uiState.hasCameraFrame &&
                uiState.trackingMode == TrackingMode.SEARCHING &&
                !uiState.isStudioOpen &&
                !uiState.isRecording,
            enter = fadeIn(tween(350)),
            exit = fadeOut(tween(240)),
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 28.dp)
        ) {
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(22.dp))
                    .background(VelvetGlass.copy(alpha = 0.86f))
                    .border(1.dp, VelvetGlassBorder, RoundedCornerShape(22.dp))
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = if (uiState.isPhotoTestMode) "No person detected in this photo"
                    else "Waiting for your reflection",
                    style = MaterialTheme.typography.titleSmall,
                    color = AlabasterText
                )
                Text(
                    text = if (uiState.isPhotoTestMode) "Try a clearer portrait or full-body photo."
                    else "Step in front of your camera to activate hair, makeup & curves — or test on a photo.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = AlabasterMuted
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .background(RoseSilk)
                            .clickable(onClick = onPickPhoto)
                            .padding(horizontal = 16.dp, vertical = 9.dp)
                            .testTag("empty_state_pick_photo_button")
                    ) {
                        Text(
                            text = "Test on Photo",
                            style = MaterialTheme.typography.labelLarge,
                            color = ObsidianBg
                        )
                    }
                    if (!uiState.isPhotoTestMode) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(18.dp))
                                .background(VelvetSurfaceElevated)
                                .border(1.dp, VelvetGlassBorder, RoundedCornerShape(18.dp))
                                .clickable(onClick = onFlipCamera)
                                .padding(horizontal = 14.dp, vertical = 9.dp)
                        ) {
                            Text(
                                text = "Flip Camera",
                                style = MaterialTheme.typography.labelLarge,
                                color = ChampagneGold
                            )
                        }
                    }
                }
            }
        }

        // 7. Discreet Roleplay Cue Card (optional voice/character immersion helper)
        AnimatedVisibility(
            visible = uiState.showRoleplayCues && !uiState.isStudioOpen,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(
                    start = 16.dp,
                    end = 16.dp,
                    bottom = if (uiState.isHudVisible || uiState.isRecording) 190.dp else 26.dp
                )
        ) {
            val cue = VelourCatalog.roleplayCues[uiState.activeCueIndex % VelourCatalog.roleplayCues.size]
            RoleplayCueBar(
                category = cue.category,
                prompt = cue.prompt.replace("{NAME}", uiState.personaName),
                tip = cue.tip,
                onPrev = onPrevCue,
                onNext = onNextCue
            )
        }

        // 8. Auto-Fading Bottom Minimalist Vanity Dock
        AnimatedVisibility(
            visible = (uiState.isHudVisible || uiState.isRecording) && !uiState.isStudioOpen,
            enter = fadeIn(tween(260)) + slideInVertically { it / 3 },
            exit = fadeOut(tween(320)) + slideOutVertically { it / 3 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, ObsidianBg.copy(alpha = 0.86f))
                        )
                    )
                    .navigationBarsPadding()
                    .padding(bottom = 14.dp, top = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Persona Switcher Strip
                if (!uiState.isRecording) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(VelourCatalog.presets, key = { it.id }) { preset ->
                            val selected = preset.id == uiState.activePresetId
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(if (selected) RoseSilk.copy(alpha = 0.22f) else VelvetGlass)
                                    .border(
                                        width = if (selected) 1.5.dp else 1.dp,
                                        color = if (selected) RoseSilk else VelvetGlassBorder,
                                        shape = RoundedCornerShape(20.dp)
                                    )
                                    .clickable { onSelectPreset(preset) }
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                                    .testTag("preset_${preset.id}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(12.dp)
                                        .clip(CircleShape)
                                        .background(
                                            Brush.linearGradient(
                                                listOf(
                                                    Color(preset.swatchPrimaryArgb),
                                                    Color(preset.swatchAccentArgb)
                                                )
                                            )
                                        )
                                )
                                Text(
                                    text = preset.title,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) AlabasterText else AlabasterMuted
                                )
                            }
                        }
                    }
                }

                // Photo / Video Mode Switcher
                if (!uiState.isRecording) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(VelvetGlass)
                            .border(1.dp, VelvetGlassBorder, RoundedCornerShape(16.dp))
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        CaptureModePill(
                            label = "Photo",
                            selected = uiState.captureMode == CaptureMode.PHOTO,
                            testTag = "mode_photo_button",
                            onClick = { onSetCaptureMode(CaptureMode.PHOTO) }
                        )
                        CaptureModePill(
                            label = "Video + Voice",
                            selected = uiState.captureMode == CaptureMode.VIDEO,
                            testTag = "mode_video_button",
                            onClick = { onSetCaptureMode(CaptureMode.VIDEO) }
                        )
                    }
                }

                // Bottom Capture Action Row: Gallery | Capture Ring | Transform Studio
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 28.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    // Private Capture Gallery Thumbnail
                    val latestMedia = uiState.galleryItems.firstOrNull()
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(VelvetGlass)
                            .border(1.dp, VelvetGlassBorder, RoundedCornerShape(16.dp))
                            .clickable(enabled = !uiState.isRecording) { onOpenGallery() }
                            .testTag("open_gallery_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        if (latestMedia != null) {
                            AsyncImage(
                                model = latestMedia.uri,
                                contentDescription = stringResource(R.string.cd_open_gallery),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.PhotoLibrary,
                                contentDescription = stringResource(R.string.cd_open_gallery),
                                tint = ChampagneGold,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    // Center Discreet Capture Ring
                    val isVideoMode = uiState.captureMode == CaptureMode.VIDEO
                    val shutterDesc = if (isVideoMode) stringResource(R.string.cd_shutter_video)
                    else stringResource(R.string.cd_shutter_photo)
                    Box(
                        modifier = Modifier
                            .size(76.dp)
                            .clip(CircleShape)
                            .border(
                                width = 3.dp,
                                color = if (uiState.isRecording) CrimsonRecord else ChampagneGold,
                                shape = CircleShape
                            )
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                if (isVideoMode || uiState.isRecording) {
                                    onToggleVideoRecording()
                                } else {
                                    onCapturePhoto()
                                }
                            }
                            .semantics { contentDescription = shutterDesc }
                            .testTag("shutter_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(if (uiState.isRecording) 28.dp else 60.dp)
                                .clip(RoundedCornerShape(if (uiState.isRecording) 8.dp else 30.dp))
                                .background(
                                    when {
                                        uiState.isRecording -> CrimsonRecord
                                        isVideoMode -> RoseSilk
                                        else -> AlabasterText
                                    }
                                )
                        )
                    }

                    // Transform Studio Drawer Trigger
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(VelvetGlass)
                            .border(1.dp, RoseSilk.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                            .clickable(enabled = !uiState.isRecording) { onSetStudioOpen(true) }
                            .testTag("open_studio_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = stringResource(R.string.cd_open_studio),
                            tint = RoseSilk,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
        }

        // 9. Compact Translucent Transform Studio Drawer
        AnimatedVisibility(
            visible = uiState.isStudioOpen,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            StudioDrawer(
                config = uiState.config,
                activeTab = uiState.activeStudioTab,
                voiceInputDb = uiState.voiceInputDb,
                voiceOutputDb = uiState.voiceOutputDb,
                onSelectTab = onSelectStudioTab,
                onUpdateSkin = onUpdateSkin,
                onUpdateHair = onUpdateHair,
                onUpdateMakeup = onUpdateMakeup,
                onUpdateBody = onUpdateBody,
                onUpdateVoice = onUpdateVoice,
                onToggleVoiceMonitor = onToggleVoiceMonitor,
                onResetTab = onResetStudioTab,
                onClose = { onSetStudioOpen(false) }
            )
        }
    }

    // 10. Persona Rename Dialog
    if (uiState.isRenameDialogOpen) {
        var draftName by remember(uiState.personaName) { mutableStateOf(uiState.personaName) }
        AlertDialog(
            onDismissRequest = onDismissRenameDialog,
            containerColor = VelvetSurface,
            title = {
                Text(
                    text = "Name Your Reflection",
                    style = MaterialTheme.typography.titleMedium,
                    color = AlabasterText
                )
            },
            text = {
                OutlinedTextField(
                    value = draftName,
                    onValueChange = { draftName = it.take(24) },
                    singleLine = true,
                    label = { Text("Feminine persona name") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("persona_name_input")
                )
            },
            confirmButton = {
                TextButton(
                    onClick = { onConfirmRename(draftName) },
                    modifier = Modifier.testTag("persona_name_save")
                ) {
                    Text("Save", color = RoseSilk)
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissRenameDialog) {
                    Text("Cancel", color = AlabasterMuted)
                }
            }
        )
    }
}

@Composable
private fun LiveMirrorCanvas(bitmap: Bitmap, modifier: Modifier = Modifier) {
    val imageBmp = remember(bitmap) { bitmap.asImageBitmap() }
    Canvas(modifier = modifier) {
        val canvasW = size.width
        val canvasH = size.height
        val bmpW = imageBmp.width.toFloat()
        val bmpH = imageBmp.height.toFloat()
        if (bmpW <= 0f || bmpH <= 0f || canvasW <= 0f || canvasH <= 0f) return@Canvas

        // Aspect-fill (CenterCrop) into the full-bleed mirror viewport
        val scale = max(canvasW / bmpW, canvasH / bmpH)
        val dstW = (bmpW * scale).roundToInt()
        val dstH = (bmpH * scale).roundToInt()
        val offsetX = ((canvasW - dstW) / 2f).roundToInt()
        val offsetY = ((canvasH - dstH) / 2f).roundToInt()

        drawImage(
            image = imageBmp,
            dstOffset = IntOffset(offsetX, offsetY),
            dstSize = IntSize(dstW, dstH)
        )
    }
}

@Composable
private fun PersonaIdentityPill(
    personaName: String,
    trackingMode: TrackingMode,
    isRecording: Boolean,
    recordingMs: Long,
    onClick: () -> Unit
) {
    val dotColor = when {
        isRecording -> CrimsonRecord
        trackingMode == TrackingMode.FACE_AND_BODY || trackingMode == TrackingMode.LOW_LIGHT_LOCK -> PearlMint
        trackingMode == TrackingMode.POSE_HOLD || trackingMode == TrackingMode.OCCLUSION_HOLD ||
            trackingMode == TrackingMode.INERTIAL_HOLD -> ChampagneGold
        else -> WarmAmber
    }

    val statusText = if (isRecording) {
        val sec = (recordingMs / 1000L).coerceAtLeast(0L)
        String.format("REC %02d:%02d", sec / 60L, sec % 60L)
    } else {
        trackingMode.label
    }

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(22.dp))
            .background(VelvetGlass)
            .border(1.dp, VelvetGlassBorder, RoundedCornerShape(22.dp))
            .clickable(enabled = !isRecording, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("persona_identity_pill"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(9.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = personaName,
                    style = MaterialTheme.typography.titleSmall,
                    color = AlabasterText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Rounded.Edit,
                    contentDescription = stringResource(R.string.cd_edit_persona_name),
                    tint = AlabasterMuted,
                    modifier = Modifier.size(12.dp)
                )
            }
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelSmall,
                color = dotColor
            )
        }
    }
}

@Composable
private fun LiveVoiceMonitorPill(
    voiceEnabled: Boolean,
    boostDb: Float,
    inputDb: Float,
    outputDb: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(if (voiceEnabled) PearlMint.copy(alpha = 0.18f) else VelvetGlass)
            .border(
                width = 1.dp,
                color = if (voiceEnabled) PearlMint.copy(alpha = 0.7f) else VelvetGlassBorder,
                shape = RoundedCornerShape(20.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp)
            .testTag("voice_monitor_pill"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = if (voiceEnabled) Icons.Rounded.GraphicEq else Icons.Rounded.MicOff,
            contentDescription = stringResource(R.string.cd_voice_toggle),
            tint = if (voiceEnabled) PearlMint else AlabasterMuted,
            modifier = Modifier.size(16.dp)
        )
        if (voiceEnabled) {
            Text(
                text = "Her Voice +${boostDb.roundToInt()} dB  •  ${inputDb.roundToInt()} → ${outputDb.roundToInt()} dB",
                style = MaterialTheme.typography.labelMedium,
                color = PearlMint
            )
        } else {
            Text(
                text = "Tap for Live Feminine Voice (+${boostDb.roundToInt()} dB)",
                style = MaterialTheme.typography.labelMedium,
                color = AlabasterMuted
            )
        }
    }
}

@Composable
private fun RoleplayCueBar(
    category: String,
    prompt: String,
    tip: String,
    onPrev: () -> Unit,
    onNext: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(VelvetGlass.copy(alpha = 0.86f))
            .border(1.dp, ChampagneGold.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
            .padding(horizontal = 6.dp, vertical = 10.dp)
            .testTag("roleplay_cue_card"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onPrev, modifier = Modifier.size(48.dp)) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                contentDescription = "Previous cue",
                tint = ChampagneGold
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = category.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = ChampagneGold
            )
            Text(
                text = prompt,
                style = MaterialTheme.typography.bodyMedium,
                color = AlabasterText
            )
            Text(
                text = tip,
                style = MaterialTheme.typography.labelSmall,
                color = AlabasterMuted
            )
        }
        IconButton(onClick = onNext, modifier = Modifier.size(48.dp)) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = "Next cue",
                tint = ChampagneGold
            )
        }
    }
}

@Composable
private fun VanityCircleButton(
    active: Boolean,
    activeColor: Color,
    contentDesc: String,
    testTag: String,
    onClick: () -> Unit,
    icon: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(if (active) activeColor else VelvetGlass)
            .border(1.dp, VelvetGlassBorder, CircleShape)
            .clickable(onClick = onClick)
            .semantics { contentDescription = contentDesc }
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        icon()
    }
}

@Composable
private fun CaptureModePill(
    label: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(13.dp))
            .background(if (selected) VelvetSurfaceElevated else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .testTag(testTag)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) ChampagneGold else AlabasterMuted
        )
    }
}
