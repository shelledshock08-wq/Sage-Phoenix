package com.example.model

import android.graphics.PointF
import android.net.Uri
import androidx.compose.runtime.Immutable

@Immutable
data class SkinHairRemovalConfig(
    val facialHairRemoval: Float = 1.0f,
    val beardShadowCancel: Float = 0.96f,
    val bodyHairRemoval: Float = 1.0f,
    val porcelainSmoothness: Float = 0.78f
)

@Immutable
data class HairConfig(
    val enabled: Boolean = true,
    val colorArgb: Int = 0xFF3E261C.toInt(),
    val highlightArgb: Int = 0xFF7B4E38.toInt(),
    val length: Float = 0.72f, // Medium-long shoulder to mid-chest/back
    val volume: Float = 0.74f,
    val waveIntensity: Float = 0.65f
)

@Immutable
data class MakeupConfig(
    val enabled: Boolean = true,
    val lipColorArgb: Int = 0xFFD15678.toInt(),
    val lipIntensity: Float = 0.72f,
    val eyeLinerAndLashes: Float = 0.78f,
    val blushIntensity: Float = 0.52f,
    val browArchLift: Float = 0.72f,
    val skinLuminance: Float = 0.48f
)

@Immutable
data class BodyConfig(
    val enabled: Boolean = true,
    val chestContour: Float = 0.78f,
    val waistHourglass: Float = 0.76f,
    val hipCurveWidth: Float = 0.80f,
    val lowerBodyCurve: Float = 0.78f,
    val shoulderNarrow: Float = 0.68f,
    val jawFeminize: Float = 0.74f
)

@Immutable
data class VoiceConfig(
    val enabled: Boolean = false,
    val pitchSemitones: Float = 7.5f, // Male ~115Hz -> Feminine ~220Hz
    val formantBrighten: Float = 0.85f,
    val chestResonanceCut: Float = 0.88f,
    val loudnessBoostDb: Float = 12.0f, // Clearly louder than original mic input
    val echoCancellation: Boolean = true,
    val noiseGateThreshold: Float = 0.012f
)

@Immutable
data class TransformConfig(
    val skin: SkinHairRemovalConfig = SkinHairRemovalConfig(),
    val hair: HairConfig = HairConfig(),
    val makeup: MakeupConfig = MakeupConfig(),
    val body: BodyConfig = BodyConfig(),
    val voice: VoiceConfig = VoiceConfig()
)

@Immutable
data class PersonaPreset(
    val id: String,
    val title: String,
    val defaultPersonaName: String,
    val moodLabel: String,
    val swatchPrimaryArgb: Int,
    val swatchAccentArgb: Int,
    val config: TransformConfig
)

enum class TrackingMode(val label: String) {
    FACE_AND_BODY("Full Lock"),
    POSE_HOLD("Pose Hold"),
    OCCLUSION_HOLD("Touch Hold"),
    INERTIAL_HOLD("Smooth Hold"),
    LOW_LIGHT_LOCK("Low-Light Lock"),
    SEARCHING("Locking...")
}

enum class StudioTab(val label: String) {
    SKIN("Skin"),
    HAIR("Hair"),
    MAKEUP("Makeup"),
    BODY("Curves"),
    VOICE("Voice")
}

enum class CaptureMode {
    PHOTO,
    VIDEO
}

@Immutable
data class SwatchOption(
    val name: String,
    val primaryArgb: Int,
    val highlightArgb: Int
)

@Immutable
data class RoleplayCue(
    val category: String,
    val prompt: String,
    val tip: String
)

@Immutable
data class CaptureMediaItem(
    val id: Long,
    val uri: Uri,
    val displayName: String,
    val isVideo: Boolean,
    val dateAddedSec: Long,
    val durationMs: Long = 0L
)

/**
 * Smoothed normalized [0..1] coordinate state shared between tracking and compositing.
 */
data class TrackedAnchorState(
    val hasLock: Boolean = false,
    val mode: TrackingMode = TrackingMode.SEARCHING,
    val confidence: Float = 0f,
    val faceVisibility: Float = 0f, // 1 = frontal face, fades to 0 when turned away > 55 deg
    val isOccludedByHand: Boolean = false,
    val ambientLuma: Float = 0.5f, // 0 = dark, 1 = bright

    // Head geometry (normalized 0..1 of frame)
    val headCenter: PointF = PointF(0.5f, 0.32f),
    val headRadiusX: Float = 0.14f,
    val headRadiusY: Float = 0.17f,
    val headYawDeg: Float = 0f, // positive/negative left-right turn
    val headRollDeg: Float = 0f,
    val headPitchDeg: Float = 0f,
    val hairSwayOffset: Float = 0f, // spring physics horizontal sway

    // Face contours (normalized 0..1)
    val faceOval: List<PointF> = emptyList(),
    val leftEye: List<PointF> = emptyList(),
    val rightEye: List<PointF> = emptyList(),
    val leftBrow: List<PointF> = emptyList(),
    val rightBrow: List<PointF> = emptyList(),
    val upperLipTop: List<PointF> = emptyList(),
    val upperLipBottom: List<PointF> = emptyList(),
    val lowerLipTop: List<PointF> = emptyList(),
    val lowerLipBottom: List<PointF> = emptyList(),
    val noseBridge: List<PointF> = emptyList(),
    val noseBottom: List<PointF> = emptyList(),
    val leftCheek: PointF? = null,
    val rightCheek: PointF? = null,

    // Full-body pose anchors (normalized 0..1)
    val hasBodyPose: Boolean = false,
    val hasLowerBodyPose: Boolean = false,
    val leftShoulder: PointF? = null,
    val rightShoulder: PointF? = null,
    val leftElbow: PointF? = null,
    val rightElbow: PointF? = null,
    val leftWrist: PointF? = null,
    val rightWrist: PointF? = null,
    val leftHip: PointF? = null,
    val rightHip: PointF? = null,
    val leftKnee: PointF? = null,
    val rightKnee: PointF? = null,
    val torsoYawFactor: Float = 0f // -1 left side profile, 0 front/back, +1 right side profile
)

object VelourCatalog {
    val hairSwatches = listOf(
        SwatchOption("Chestnut", 0xFF3E261C.toInt(), 0xFF7B4E38.toInt()),
        SwatchOption("Honey Blonde", 0xFFC59B5F.toInt(), 0xFFF2D8A7.toInt()),
        SwatchOption("Espresso", 0xFF211613.toInt(), 0xFF52382E.toInt()),
        SwatchOption("Copper Rose", 0xFF8C3B2B.toInt(), 0xFFD97C5B.toInt()),
        SwatchOption("Midnight", 0xFF14121A.toInt(), 0xFF3D3752.toInt()),
        SwatchOption("Rose Velvet", 0xFF7D344E.toInt(), 0xFFD6789C.toInt())
    )

    val lipSwatches = listOf(
        SwatchOption("Rose Petal", 0xFFD15678.toInt(), 0xFFF7A6BE.toInt()),
        SwatchOption("Peachy Nude", 0xFFD97E73.toInt(), 0xFFF5B8AE.toInt()),
        SwatchOption("Velvet Berry", 0xFF9E2B4F.toInt(), 0xFFE36B90.toInt()),
        SwatchOption("Cherry Gloss", 0xFFC9283E.toInt(), 0xFFFF7A8A.toInt()),
        SwatchOption("Mauve Silk", 0xFFB86B82.toInt(), 0xFFE8A9BC.toInt())
    )

    val presets = listOf(
        PersonaPreset(
            id = "everyday_her",
            title = "Everyday Her",
            defaultPersonaName = "Claire",
            moodLabel = "Natural Glow",
            swatchPrimaryArgb = 0xFF6B4230.toInt(),
            swatchAccentArgb = 0xFFF279A6.toInt(),
            config = TransformConfig(
                skin = SkinHairRemovalConfig(1.0f, 0.96f, 1.0f, 0.78f),
                hair = HairConfig(true, 0xFF3E261C.toInt(), 0xFF7B4E38.toInt(), 0.70f, 0.72f, 0.62f),
                makeup = MakeupConfig(true, 0xFFD15678.toInt(), 0.68f, 0.72f, 0.50f, 0.72f, 0.48f),
                body = BodyConfig(true, 0.76f, 0.75f, 0.80f, 0.78f, 0.68f, 0.74f),
                voice = VoiceConfig(false, 7.5f, 0.84f, 0.88f, 12.0f, true, 0.012f)
            )
        ),
        PersonaPreset(
            id = "velvet_evening",
            title = "Velvet Evening",
            defaultPersonaName = "Elena",
            moodLabel = "Soft Glam",
            swatchPrimaryArgb = 0xFF2B1B18.toInt(),
            swatchAccentArgb = 0xFFE36B90.toInt(),
            config = TransformConfig(
                skin = SkinHairRemovalConfig(1.0f, 0.98f, 1.0f, 0.84f),
                hair = HairConfig(true, 0xFF211613.toInt(), 0xFF5C3E34.toInt(), 0.82f, 0.82f, 0.78f),
                makeup = MakeupConfig(true, 0xFF9E2B4F.toInt(), 0.84f, 0.88f, 0.58f, 0.80f, 0.54f),
                body = BodyConfig(true, 0.86f, 0.84f, 0.88f, 0.86f, 0.74f, 0.80f),
                voice = VoiceConfig(false, 7.2f, 0.88f, 0.90f, 12.5f, true, 0.012f)
            )
        ),
        PersonaPreset(
            id = "golden_muse",
            title = "Golden Muse",
            defaultPersonaName = "Chloe",
            moodLabel = "Honey Blowout",
            swatchPrimaryArgb = 0xFFC59B5F.toInt(),
            swatchAccentArgb = 0xFFF2C894.toInt(),
            config = TransformConfig(
                skin = SkinHairRemovalConfig(1.0f, 0.96f, 1.0f, 0.80f),
                hair = HairConfig(true, 0xFFC59B5F.toInt(), 0xFFF2D8A7.toInt(), 0.78f, 0.84f, 0.82f),
                makeup = MakeupConfig(true, 0xFFD97E73.toInt(), 0.74f, 0.76f, 0.56f, 0.74f, 0.56f),
                body = BodyConfig(true, 0.84f, 0.80f, 0.86f, 0.84f, 0.70f, 0.76f),
                voice = VoiceConfig(false, 8.2f, 0.90f, 0.88f, 12.5f, true, 0.012f)
            )
        ),
        PersonaPreset(
            id = "copper_cozy",
            title = "Soft & Cozy",
            defaultPersonaName = "Maya",
            moodLabel = "Warm Auburn",
            swatchPrimaryArgb = 0xFF8C3B2B.toInt(),
            swatchAccentArgb = 0xFFF5B26B.toInt(),
            config = TransformConfig(
                skin = SkinHairRemovalConfig(1.0f, 0.96f, 1.0f, 0.76f),
                hair = HairConfig(true, 0xFF8C3B2B.toInt(), 0xFFD97C5B.toInt(), 0.68f, 0.76f, 0.74f),
                makeup = MakeupConfig(true, 0xFFB86B82.toInt(), 0.64f, 0.68f, 0.60f, 0.70f, 0.46f),
                body = BodyConfig(true, 0.78f, 0.76f, 0.82f, 0.80f, 0.66f, 0.72f),
                voice = VoiceConfig(false, 7.8f, 0.82f, 0.86f, 11.5f, true, 0.012f)
            )
        ),
        PersonaPreset(
            id = "midnight_silk",
            title = "Midnight Silk",
            defaultPersonaName = "Sora",
            moodLabel = "Sleek Gloss",
            swatchPrimaryArgb = 0xFF191624.toInt(),
            swatchAccentArgb = 0xFFFF7A8A.toInt(),
            config = TransformConfig(
                skin = SkinHairRemovalConfig(1.0f, 1.0f, 1.0f, 0.86f),
                hair = HairConfig(true, 0xFF14121A.toInt(), 0xFF453E5E.toInt(), 0.84f, 0.74f, 0.42f),
                makeup = MakeupConfig(true, 0xFFC9283E.toInt(), 0.82f, 0.90f, 0.52f, 0.82f, 0.52f),
                body = BodyConfig(true, 0.84f, 0.85f, 0.88f, 0.88f, 0.76f, 0.82f),
                voice = VoiceConfig(false, 8.6f, 0.92f, 0.92f, 13.0f, true, 0.012f)
            )
        )
    )

    val roleplayCues = listOf(
        RoleplayCue(
            category = "Mirror Check",
            prompt = "\"Okay, honestly... this hair actually suits me so well tonight.\"",
            tip = "Speak softly from the front of your mouth and let the pitch glide up at the end."
        ),
        RoleplayCue(
            category = "Introduction",
            prompt = "\"Hey, I'm {NAME}. Give me two minutes to finish my lip gloss and I'm ready.\"",
            tip = "Relax your shoulders, turn your head slowly, and listen to the smooth resonance."
        ),
        RoleplayCue(
            category = "Evening Mood",
            prompt = "\"Turn the lights down a little—I love how warm the mirror looks right now.\"",
            tip = "Try gentle breathiness on the first words for a silky, natural feminine cadence."
        ),
        RoleplayCue(
            category = "Confidence",
            prompt = "\"Wait—look at this silhouette from the side. I feel completely myself right now.\"",
            tip = "Step back slightly so the mirror locks onto your waist, hips, and lower curves."
        ),
        RoleplayCue(
            category = "Voice Warm-Up",
            prompt = "\"Hi there, how was your day? Tell me everything—I've got all evening.\"",
            tip = "Use light, melodic phrasing rather than pushing volume from your chest."
        )
    )
}
