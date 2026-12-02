package com.example.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.BodyConfig
import com.example.model.HairConfig
import com.example.model.MakeupConfig
import com.example.model.SkinHairRemovalConfig
import com.example.model.StudioTab
import com.example.model.SwatchOption
import com.example.model.TransformConfig
import com.example.model.VelourCatalog
import com.example.model.VoiceConfig
import com.example.ui.theme.AlabasterMuted
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.PearlMint
import com.example.ui.theme.RoseSilk
import com.example.ui.theme.SubtleDivider
import com.example.ui.theme.VelvetGlass
import com.example.ui.theme.VelvetGlassBorder
import com.example.ui.theme.VelvetSurfaceElevated
import kotlin.math.roundToInt

@Composable
fun StudioDrawer(
    config: TransformConfig,
    activeTab: StudioTab,
    voiceInputDb: Float,
    voiceOutputDb: Float,
    onSelectTab: (StudioTab) -> Unit,
    onUpdateSkin: ((SkinHairRemovalConfig) -> SkinHairRemovalConfig) -> Unit,
    onUpdateHair: ((HairConfig) -> HairConfig) -> Unit,
    onUpdateMakeup: ((MakeupConfig) -> MakeupConfig) -> Unit,
    onUpdateBody: ((BodyConfig) -> BodyConfig) -> Unit,
    onUpdateVoice: ((VoiceConfig) -> VoiceConfig) -> Unit,
    onToggleVoiceMonitor: () -> Unit,
    onResetTab: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
            .background(VelvetGlass.copy(alpha = 0.93f))
            .border(
                width = 1.dp,
                color = VelvetGlassBorder,
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
            )
            .navigationBarsPadding()
            .padding(horizontal = 18.dp, vertical = 14.dp)
            .testTag("studio_drawer")
    ) {
        // Header row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.studio_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    onClick = onResetTab,
                    modifier = Modifier.testTag("studio_reset_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RestartAlt,
                        contentDescription = null,
                        tint = ChampagneGold,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.studio_reset),
                        style = MaterialTheme.typography.labelMedium,
                        color = ChampagneGold
                    )
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("studio_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.cd_hide_hud),
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        // Category tab pills
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            StudioTab.entries.forEach { tab ->
                val selected = tab == activeTab
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .clip(RoundedCornerShape(19.dp))
                        .background(if (selected) RoseSilk else VelvetSurfaceElevated)
                        .clickable { onSelectTab(tab) }
                        .testTag("studio_tab_${tab.name.lowercase()}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) ObsidianBg else MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // Scrollable sliders section kept compact so the upper mirror remains live & visible
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(260.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when (activeTab) {
                StudioTab.SKIN -> {
                    StudioSliderRow(
                        label = "Facial Hair & Stubble Erasure",
                        valueText = "${(config.skin.facialHairRemoval * 100).roundToInt()}%",
                        value = config.skin.facialHairRemoval,
                        valueRange = 0f..1f,
                        testTag = "slider_facial_hair_removal",
                        onValueChange = { v -> onUpdateSkin { it.copy(facialHairRemoval = v) } }
                    )
                    StudioSliderRow(
                        label = "Beard Shadow Neutralizer",
                        valueText = "${(config.skin.beardShadowCancel * 100).roundToInt()}%",
                        value = config.skin.beardShadowCancel,
                        valueRange = 0f..1f,
                        testTag = "slider_beard_shadow",
                        onValueChange = { v -> onUpdateSkin { it.copy(beardShadowCancel = v) } }
                    )
                    StudioSliderRow(
                        label = "Body Hair Removal (Chest, Neck & Arms)",
                        valueText = "${(config.skin.bodyHairRemoval * 100).roundToInt()}%",
                        value = config.skin.bodyHairRemoval,
                        valueRange = 0f..1f,
                        testTag = "slider_body_hair_removal",
                        onValueChange = { v -> onUpdateSkin { it.copy(bodyHairRemoval = v) } }
                    )
                    StudioSliderRow(
                        label = "Porcelain Skin Smoothness",
                        valueText = "${(config.skin.porcelainSmoothness * 100).roundToInt()}%",
                        value = config.skin.porcelainSmoothness,
                        valueRange = 0f..1f,
                        testTag = "slider_porcelain_smooth",
                        onValueChange = { v -> onUpdateSkin { it.copy(porcelainSmoothness = v) } }
                    )
                }

                StudioTab.HAIR -> {
                    ToggleRow(
                        label = "Medium-Long Layered Hair",
                        checked = config.hair.enabled,
                        testTag = "toggle_hair_enabled",
                        onCheckedChange = { on -> onUpdateHair { it.copy(enabled = on) } }
                    )
                    SwatchRow(
                        title = "Hair Shade",
                        swatches = VelourCatalog.hairSwatches,
                        selectedArgb = config.hair.colorArgb,
                        onSelect = { sw ->
                            onUpdateHair {
                                it.copy(
                                    colorArgb = sw.primaryArgb,
                                    highlightArgb = sw.highlightArgb
                                )
                            }
                        }
                    )
                    StudioSliderRow(
                        label = "Hair Length (Shoulder to Mid-Back)",
                        valueText = "${(config.hair.length * 100).roundToInt()}%",
                        value = config.hair.length,
                        valueRange = 0.35f..1f,
                        testTag = "slider_hair_length",
                        onValueChange = { v -> onUpdateHair { it.copy(length = v) } }
                    )
                    StudioSliderRow(
                        label = "Crown Volume & Fullness",
                        valueText = "${(config.hair.volume * 100).roundToInt()}%",
                        value = config.hair.volume,
                        valueRange = 0.2f..1f,
                        testTag = "slider_hair_volume",
                        onValueChange = { v -> onUpdateHair { it.copy(volume = v) } }
                    )
                    StudioSliderRow(
                        label = "Soft Wave Flow",
                        valueText = "${(config.hair.waveIntensity * 100).roundToInt()}%",
                        value = config.hair.waveIntensity,
                        valueRange = 0f..1f,
                        testTag = "slider_hair_wave",
                        onValueChange = { v -> onUpdateHair { it.copy(waveIntensity = v) } }
                    )
                }

                StudioTab.MAKEUP -> {
                    ToggleRow(
                        label = "Feminine Makeup & Glow",
                        checked = config.makeup.enabled,
                        testTag = "toggle_makeup_enabled",
                        onCheckedChange = { on -> onUpdateMakeup { it.copy(enabled = on) } }
                    )
                    SwatchRow(
                        title = "Lip Shade",
                        swatches = VelourCatalog.lipSwatches,
                        selectedArgb = config.makeup.lipColorArgb,
                        onSelect = { sw -> onUpdateMakeup { it.copy(lipColorArgb = sw.primaryArgb) } }
                    )
                    StudioSliderRow(
                        label = "Lip Tint & Gloss",
                        valueText = "${(config.makeup.lipIntensity * 100).roundToInt()}%",
                        value = config.makeup.lipIntensity,
                        valueRange = 0f..1f,
                        testTag = "slider_lip_intensity",
                        onValueChange = { v -> onUpdateMakeup { it.copy(lipIntensity = v) } }
                    )
                    StudioSliderRow(
                        label = "Winged Liner & Full Lashes",
                        valueText = "${(config.makeup.eyeLinerAndLashes * 100).roundToInt()}%",
                        value = config.makeup.eyeLinerAndLashes,
                        valueRange = 0f..1f,
                        testTag = "slider_eye_glam",
                        onValueChange = { v -> onUpdateMakeup { it.copy(eyeLinerAndLashes = v) } }
                    )
                    StudioSliderRow(
                        label = "Arched Brow Lift",
                        valueText = "${(config.makeup.browArchLift * 100).roundToInt()}%",
                        value = config.makeup.browArchLift,
                        valueRange = 0f..1f,
                        testTag = "slider_brow_lift",
                        onValueChange = { v -> onUpdateMakeup { it.copy(browArchLift = v) } }
                    )
                    StudioSliderRow(
                        label = "Rosy Cheek Blush",
                        valueText = "${(config.makeup.blushIntensity * 100).roundToInt()}%",
                        value = config.makeup.blushIntensity,
                        valueRange = 0f..1f,
                        testTag = "slider_blush",
                        onValueChange = { v -> onUpdateMakeup { it.copy(blushIntensity = v) } }
                    )
                }

                StudioTab.BODY -> {
                    ToggleRow(
                        label = "Male-to-Female Body Sculpt",
                        checked = config.body.enabled,
                        testTag = "toggle_body_enabled",
                        onCheckedChange = { on -> onUpdateBody { it.copy(enabled = on) } }
                    )
                    StudioSliderRow(
                        label = "Feminine Chest & Bust Contour",
                        valueText = "${(config.body.chestContour * 100).roundToInt()}%",
                        value = config.body.chestContour,
                        valueRange = 0f..1f,
                        testTag = "slider_chest_contour",
                        onValueChange = { v -> onUpdateBody { it.copy(chestContour = v) } }
                    )
                    StudioSliderRow(
                        label = "Hourglass Waist Cinch",
                        valueText = "${(config.body.waistHourglass * 100).roundToInt()}%",
                        value = config.body.waistHourglass,
                        valueRange = 0f..1f,
                        testTag = "slider_waist_cinch",
                        onValueChange = { v -> onUpdateBody { it.copy(waistHourglass = v) } }
                    )
                    StudioSliderRow(
                        label = "Wider Feminine Hips",
                        valueText = "${(config.body.hipCurveWidth * 100).roundToInt()}%",
                        value = config.body.hipCurveWidth,
                        valueRange = 0f..1f,
                        testTag = "slider_hip_width",
                        onValueChange = { v -> onUpdateBody { it.copy(hipCurveWidth = v) } }
                    )
                    StudioSliderRow(
                        label = "Lower-Body & Glute Curve",
                        valueText = "${(config.body.lowerBodyCurve * 100).roundToInt()}%",
                        value = config.body.lowerBodyCurve,
                        valueRange = 0f..1f,
                        testTag = "slider_lower_body_curve",
                        onValueChange = { v -> onUpdateBody { it.copy(lowerBodyCurve = v) } }
                    )
                    StudioSliderRow(
                        label = "Male Shoulder Narrowing",
                        valueText = "${(config.body.shoulderNarrow * 100).roundToInt()}%",
                        value = config.body.shoulderNarrow,
                        valueRange = 0f..1f,
                        testTag = "slider_shoulder_narrow",
                        onValueChange = { v -> onUpdateBody { it.copy(shoulderNarrow = v) } }
                    )
                    StudioSliderRow(
                        label = "Jawline & Chin Feminization",
                        valueText = "${(config.body.jawFeminize * 100).roundToInt()}%",
                        value = config.body.jawFeminize,
                        valueRange = 0f..1f,
                        testTag = "slider_jaw_feminize",
                        onValueChange = { v -> onUpdateBody { it.copy(jawFeminize = v) } }
                    )
                }

                StudioTab.VOICE -> {
                    ToggleRow(
                        label = "Live Real-Time Feminine Voice",
                        checked = config.voice.enabled,
                        testTag = "toggle_voice_live",
                        onCheckedChange = { onToggleVoiceMonitor() }
                    )
                    VoiceLevelComparisonCard(
                        isEnabled = config.voice.enabled,
                        inputDb = voiceInputDb,
                        outputDb = voiceOutputDb,
                        boostDb = config.voice.loudnessBoostDb
                    )
                    StudioSliderRow(
                        label = "Loudness Boost (Louder than Input)",
                        valueText = "+${config.voice.loudnessBoostDb.roundToInt()} dB",
                        value = config.voice.loudnessBoostDb,
                        valueRange = 6f..18f,
                        accent = PearlMint,
                        testTag = "slider_voice_boost",
                        onValueChange = { v -> onUpdateVoice { it.copy(loudnessBoostDb = v) } }
                    )
                    StudioSliderRow(
                        label = "Male-to-Female Pitch Shift",
                        valueText = "+${String.format("%.1f", config.voice.pitchSemitones)} st",
                        value = config.voice.pitchSemitones,
                        valueRange = 4f..10f,
                        testTag = "slider_voice_pitch",
                        onValueChange = { v -> onUpdateVoice { it.copy(pitchSemitones = v) } }
                    )
                    StudioSliderRow(
                        label = "Feminine Vocal Resonance",
                        valueText = "${(config.voice.formantBrighten * 100).roundToInt()}%",
                        value = config.voice.formantBrighten,
                        valueRange = 0f..1f,
                        testTag = "slider_voice_formant",
                        onValueChange = { v -> onUpdateVoice { it.copy(formantBrighten = v) } }
                    )
                    StudioSliderRow(
                        label = "Male Chest-Bass Cut",
                        valueText = "${(config.voice.chestResonanceCut * 100).roundToInt()}%",
                        value = config.voice.chestResonanceCut,
                        valueRange = 0f..1f,
                        testTag = "slider_voice_chest_cut",
                        onValueChange = { v -> onUpdateVoice { it.copy(chestResonanceCut = v) } }
                    )
                    ToggleRow(
                        label = "Hardware Echo Cancellation",
                        checked = config.voice.echoCancellation,
                        testTag = "toggle_voice_aec",
                        onCheckedChange = { on -> onUpdateVoice { it.copy(echoCancellation = on) } }
                    )
                }
            }
        }
    }
}

@Composable
private fun VoiceLevelComparisonCard(
    isEnabled: Boolean,
    inputDb: Float,
    outputDb: Float,
    boostDb: Float
) {
    val inNorm = ((inputDb + 60f) / 60f).coerceIn(0f, 1f)
    val outNorm = ((outputDb + 60f) / 60f).coerceIn(0f, 1f)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(VelvetSurfaceElevated)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = null,
                    tint = if (isEnabled) PearlMint else AlabasterMuted,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (isEnabled) "Live Output Boosted" else "Tap switch to hear live voice",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isEnabled) PearlMint else AlabasterMuted
                )
            }
            Text(
                text = "+${boostDb.roundToInt()} dB",
                style = MaterialTheme.typography.labelLarge,
                color = ChampagneGold
            )
        }
        LevelMeterBar(label = "Original Mic", fraction = inNorm, db = inputDb, color = AlabasterMuted)
        LevelMeterBar(label = "Her Voice Out", fraction = outNorm, db = outputDb, color = PearlMint)
    }
}

@Composable
private fun LevelMeterBar(label: String, fraction: Float, db: Float, color: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = AlabasterMuted,
            modifier = Modifier.width(78.dp)
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(7.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(SubtleDivider)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .height(7.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(color)
            )
        }
        Text(
            text = "${db.roundToInt()} dB",
            style = MaterialTheme.typography.labelSmall,
            color = color,
            modifier = Modifier.width(42.dp)
        )
    }
}

@Composable
private fun ToggleRow(
    label: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
            colors = SwitchDefaults.colors(
                checkedThumbColor = ObsidianBg,
                checkedTrackColor = RoseSilk
            )
        )
    }
}

@Composable
private fun SwatchRow(
    title: String,
    swatches: List<SwatchOption>,
    selectedArgb: Int,
    onSelect: (SwatchOption) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = AlabasterMuted
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(swatches) { sw ->
                val isSelected = sw.primaryArgb == selectedArgb
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onSelect(sw) }
                        .padding(4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Color(sw.primaryArgb))
                            .border(
                                width = if (isSelected) 2.5.dp else 1.dp,
                                color = if (isSelected) ChampagneGold else SubtleDivider,
                                shape = CircleShape
                            )
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = sw.name.substringBefore(" "),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isSelected) ChampagneGold else AlabasterMuted
                    )
                }
            }
        }
    }
}

@Composable
private fun StudioSliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    testTag: String,
    accent: Color = RoseSilk,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelMedium,
                color = accent
            )
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
            modifier = Modifier.testTag(testTag),
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = SubtleDivider
            )
        )
    }
}
