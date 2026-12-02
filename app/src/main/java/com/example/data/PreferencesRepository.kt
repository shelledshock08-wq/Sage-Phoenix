package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.BodyConfig
import com.example.model.HairConfig
import com.example.model.MakeupConfig
import com.example.model.SkinHairRemovalConfig
import com.example.model.TransformConfig
import com.example.model.VelourCatalog
import com.example.model.VoiceConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.velourDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "velour_mirror_prefs"
)

data class StoredMirrorPrefs(
    val activePresetId: String,
    val personaName: String,
    val ringLightEnabled: Boolean,
    val showRoleplayCues: Boolean,
    val config: TransformConfig
)

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val ACTIVE_PRESET_ID = stringPreferencesKey("active_preset_id")
        val PERSONA_NAME = stringPreferencesKey("persona_name")
        val RING_LIGHT = booleanPreferencesKey("ring_light")
        val SHOW_CUES = booleanPreferencesKey("show_cues")

        val FACIAL_HAIR_REMOVAL = floatPreferencesKey("facial_hair_removal")
        val BEARD_SHADOW_CANCEL = floatPreferencesKey("beard_shadow_cancel")
        val BODY_HAIR_REMOVAL = floatPreferencesKey("body_hair_removal")
        val PORCELAIN_SMOOTH = floatPreferencesKey("porcelain_smooth")

        val HAIR_ENABLED = booleanPreferencesKey("hair_enabled")
        val HAIR_COLOR = intPreferencesKey("hair_color")
        val HAIR_HIGHLIGHT = intPreferencesKey("hair_highlight")
        val HAIR_LENGTH = floatPreferencesKey("hair_length")
        val HAIR_VOLUME = floatPreferencesKey("hair_volume")
        val HAIR_WAVE = floatPreferencesKey("hair_wave")

        val MAKEUP_ENABLED = booleanPreferencesKey("makeup_enabled")
        val LIP_COLOR = intPreferencesKey("lip_color")
        val LIP_INTENSITY = floatPreferencesKey("lip_intensity")
        val EYE_LINER_LASHES = floatPreferencesKey("eye_liner_lashes")
        val BLUSH = floatPreferencesKey("blush")
        val BROW_ARCH = floatPreferencesKey("brow_arch")
        val SKIN_LUMINANCE = floatPreferencesKey("skin_luminance")

        val BODY_ENABLED = booleanPreferencesKey("body_enabled")
        val CHEST_CONTOUR = floatPreferencesKey("chest_contour")
        val WAIST_HOURGLASS = floatPreferencesKey("waist_hourglass")
        val HIP_CURVE_WIDTH = floatPreferencesKey("hip_curve_width")
        val LOWER_BODY_CURVE = floatPreferencesKey("lower_body_curve")
        val SHOULDER_NARROW = floatPreferencesKey("shoulder_narrow")
        val JAW_FEMINIZE = floatPreferencesKey("jaw_feminize")

        val VOICE_PITCH = floatPreferencesKey("voice_pitch")
        val VOICE_FORMANT = floatPreferencesKey("voice_formant")
        val VOICE_CHEST_CUT = floatPreferencesKey("voice_chest_cut")
        val VOICE_BOOST_DB = floatPreferencesKey("voice_boost_db")
        val VOICE_AEC = booleanPreferencesKey("voice_aec")
    }

    private val defaultPreset = VelourCatalog.presets.first()

    val prefsFlow: Flow<StoredMirrorPrefs> = context.velourDataStore.data.map { p ->
        val d = defaultPreset.config
        StoredMirrorPrefs(
            activePresetId = p[Keys.ACTIVE_PRESET_ID] ?: defaultPreset.id,
            personaName = p[Keys.PERSONA_NAME] ?: defaultPreset.defaultPersonaName,
            ringLightEnabled = p[Keys.RING_LIGHT] ?: false,
            showRoleplayCues = p[Keys.SHOW_CUES] ?: false,
            config = TransformConfig(
                skin = SkinHairRemovalConfig(
                    facialHairRemoval = p[Keys.FACIAL_HAIR_REMOVAL] ?: d.skin.facialHairRemoval,
                    beardShadowCancel = p[Keys.BEARD_SHADOW_CANCEL] ?: d.skin.beardShadowCancel,
                    bodyHairRemoval = p[Keys.BODY_HAIR_REMOVAL] ?: d.skin.bodyHairRemoval,
                    porcelainSmoothness = p[Keys.PORCELAIN_SMOOTH] ?: d.skin.porcelainSmoothness
                ),
                hair = HairConfig(
                    enabled = p[Keys.HAIR_ENABLED] ?: d.hair.enabled,
                    colorArgb = p[Keys.HAIR_COLOR] ?: d.hair.colorArgb,
                    highlightArgb = p[Keys.HAIR_HIGHLIGHT] ?: d.hair.highlightArgb,
                    length = p[Keys.HAIR_LENGTH] ?: d.hair.length,
                    volume = p[Keys.HAIR_VOLUME] ?: d.hair.volume,
                    waveIntensity = p[Keys.HAIR_WAVE] ?: d.hair.waveIntensity
                ),
                makeup = MakeupConfig(
                    enabled = p[Keys.MAKEUP_ENABLED] ?: d.makeup.enabled,
                    lipColorArgb = p[Keys.LIP_COLOR] ?: d.makeup.lipColorArgb,
                    lipIntensity = p[Keys.LIP_INTENSITY] ?: d.makeup.lipIntensity,
                    eyeLinerAndLashes = p[Keys.EYE_LINER_LASHES] ?: d.makeup.eyeLinerAndLashes,
                    blushIntensity = p[Keys.BLUSH] ?: d.makeup.blushIntensity,
                    browArchLift = p[Keys.BROW_ARCH] ?: d.makeup.browArchLift,
                    skinLuminance = p[Keys.SKIN_LUMINANCE] ?: d.makeup.skinLuminance
                ),
                body = BodyConfig(
                    enabled = p[Keys.BODY_ENABLED] ?: d.body.enabled,
                    chestContour = p[Keys.CHEST_CONTOUR] ?: d.body.chestContour,
                    waistHourglass = p[Keys.WAIST_HOURGLASS] ?: d.body.waistHourglass,
                    hipCurveWidth = p[Keys.HIP_CURVE_WIDTH] ?: d.body.hipCurveWidth,
                    lowerBodyCurve = p[Keys.LOWER_BODY_CURVE] ?: d.body.lowerBodyCurve,
                    shoulderNarrow = p[Keys.SHOULDER_NARROW] ?: d.body.shoulderNarrow,
                    jawFeminize = p[Keys.JAW_FEMINIZE] ?: d.body.jawFeminize
                ),
                voice = VoiceConfig(
                    enabled = false, // Never auto-blast live mic before user turns it on
                    pitchSemitones = p[Keys.VOICE_PITCH] ?: d.voice.pitchSemitones,
                    formantBrighten = p[Keys.VOICE_FORMANT] ?: d.voice.formantBrighten,
                    chestResonanceCut = p[Keys.VOICE_CHEST_CUT] ?: d.voice.chestResonanceCut,
                    loudnessBoostDb = p[Keys.VOICE_BOOST_DB] ?: d.voice.loudnessBoostDb,
                    echoCancellation = p[Keys.VOICE_AEC] ?: d.voice.echoCancellation
                )
            )
        )
    }

    suspend fun saveState(
        presetId: String,
        personaName: String,
        ringLightEnabled: Boolean,
        showRoleplayCues: Boolean,
        config: TransformConfig
    ) {
        context.velourDataStore.edit { p ->
            p[Keys.ACTIVE_PRESET_ID] = presetId
            p[Keys.PERSONA_NAME] = personaName
            p[Keys.RING_LIGHT] = ringLightEnabled
            p[Keys.SHOW_CUES] = showRoleplayCues

            p[Keys.FACIAL_HAIR_REMOVAL] = config.skin.facialHairRemoval
            p[Keys.BEARD_SHADOW_CANCEL] = config.skin.beardShadowCancel
            p[Keys.BODY_HAIR_REMOVAL] = config.skin.bodyHairRemoval
            p[Keys.PORCELAIN_SMOOTH] = config.skin.porcelainSmoothness

            p[Keys.HAIR_ENABLED] = config.hair.enabled
            p[Keys.HAIR_COLOR] = config.hair.colorArgb
            p[Keys.HAIR_HIGHLIGHT] = config.hair.highlightArgb
            p[Keys.HAIR_LENGTH] = config.hair.length
            p[Keys.HAIR_VOLUME] = config.hair.volume
            p[Keys.HAIR_WAVE] = config.hair.waveIntensity

            p[Keys.MAKEUP_ENABLED] = config.makeup.enabled
            p[Keys.LIP_COLOR] = config.makeup.lipColorArgb
            p[Keys.LIP_INTENSITY] = config.makeup.lipIntensity
            p[Keys.EYE_LINER_LASHES] = config.makeup.eyeLinerAndLashes
            p[Keys.BLUSH] = config.makeup.blushIntensity
            p[Keys.BROW_ARCH] = config.makeup.browArchLift
            p[Keys.SKIN_LUMINANCE] = config.makeup.skinLuminance

            p[Keys.BODY_ENABLED] = config.body.enabled
            p[Keys.CHEST_CONTOUR] = config.body.chestContour
            p[Keys.WAIST_HOURGLASS] = config.body.waistHourglass
            p[Keys.HIP_CURVE_WIDTH] = config.body.hipCurveWidth
            p[Keys.LOWER_BODY_CURVE] = config.body.lowerBodyCurve
            p[Keys.SHOULDER_NARROW] = config.body.shoulderNarrow
            p[Keys.JAW_FEMINIZE] = config.body.jawFeminize

            p[Keys.VOICE_PITCH] = config.voice.pitchSemitones
            p[Keys.VOICE_FORMANT] = config.voice.formantBrighten
            p[Keys.VOICE_CHEST_CUT] = config.voice.chestResonanceCut
            p[Keys.VOICE_BOOST_DB] = config.voice.loudnessBoostDb
            p[Keys.VOICE_AEC] = config.voice.echoCancellation
        }
    }
}
