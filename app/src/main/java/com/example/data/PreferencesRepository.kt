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
import com.example.core.model.AiEnhancementLevel
import com.example.core.model.ColorProfile
import com.example.core.model.GridOverlay
import com.example.core.model.HdrStrength
import com.example.core.model.ScopeMode
import com.example.core.model.StabilizationLevel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.ranzorrPrefs: DataStore<Preferences> by preferencesDataStore(name = "ranzorr_settings")

data class PersistedPreferences(
    val colorProfile: ColorProfile = ColorProfile.VIVID,
    val hdrStrength: HdrStrength = HdrStrength.BALANCED,
    val stabilizationLevel: StabilizationLevel = StabilizationLevel.STANDARD,
    val aiEnhancement: AiEnhancementLevel = AiEnhancementLevel.NATURAL,
    val gridOverlay: GridOverlay = GridOverlay.THIRDS,
    val scopeMode: ScopeMode = ScopeMode.LUMA_HIST,
    val shutterRule180: Boolean = true,
    val activeLutId: String = "none",
    val lutIntensity: Float = 1.0f,
    val lutEnabled: Boolean = false,
    val videoBitrateMbps: Int = 50
)

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val COLOR_PROFILE = stringPreferencesKey("color_profile")
        val HDR_STRENGTH = stringPreferencesKey("hdr_strength")
        val STABILIZATION = stringPreferencesKey("stabilization")
        val AI_ENHANCEMENT = stringPreferencesKey("ai_enhancement")
        val GRID_OVERLAY = stringPreferencesKey("grid_overlay")
        val SCOPE_MODE = stringPreferencesKey("scope_mode")
        val SHUTTER_180 = booleanPreferencesKey("shutter_180")
        val ACTIVE_LUT_ID = stringPreferencesKey("active_lut_id")
        val LUT_INTENSITY = floatPreferencesKey("lut_intensity")
        val LUT_ENABLED = booleanPreferencesKey("lut_enabled")
        val VIDEO_BITRATE = intPreferencesKey("video_bitrate")
    }

    val preferencesFlow: Flow<PersistedPreferences> = context.ranzorrPrefs.data.map { prefs ->
        PersistedPreferences(
            colorProfile = prefs[Keys.COLOR_PROFILE]?.let { safeEnum(it, ColorProfile.VIVID) } ?: ColorProfile.VIVID,
            hdrStrength = prefs[Keys.HDR_STRENGTH]?.let { safeEnum(it, HdrStrength.BALANCED) } ?: HdrStrength.BALANCED,
            stabilizationLevel = prefs[Keys.STABILIZATION]?.let { safeEnum(it, StabilizationLevel.STANDARD) } ?: StabilizationLevel.STANDARD,
            aiEnhancement = prefs[Keys.AI_ENHANCEMENT]?.let { safeEnum(it, AiEnhancementLevel.NATURAL) } ?: AiEnhancementLevel.NATURAL,
            gridOverlay = prefs[Keys.GRID_OVERLAY]?.let { safeEnum(it, GridOverlay.THIRDS) } ?: GridOverlay.THIRDS,
            scopeMode = prefs[Keys.SCOPE_MODE]?.let { safeEnum(it, ScopeMode.LUMA_HIST) } ?: ScopeMode.LUMA_HIST,
            shutterRule180 = prefs[Keys.SHUTTER_180] ?: true,
            activeLutId = prefs[Keys.ACTIVE_LUT_ID] ?: "none",
            lutIntensity = prefs[Keys.LUT_INTENSITY] ?: 1.0f,
            lutEnabled = prefs[Keys.LUT_ENABLED] ?: false,
            videoBitrateMbps = prefs[Keys.VIDEO_BITRATE] ?: 50
        )
    }

    suspend fun saveColorProfile(profile: ColorProfile) {
        context.ranzorrPrefs.edit { it[Keys.COLOR_PROFILE] = profile.name }
    }

    suspend fun saveHdrStrength(strength: HdrStrength) {
        context.ranzorrPrefs.edit { it[Keys.HDR_STRENGTH] = strength.name }
    }

    suspend fun saveStabilization(level: StabilizationLevel) {
        context.ranzorrPrefs.edit { it[Keys.STABILIZATION] = level.name }
    }

    suspend fun saveAiEnhancement(level: AiEnhancementLevel) {
        context.ranzorrPrefs.edit { it[Keys.AI_ENHANCEMENT] = level.name }
    }

    suspend fun saveGridOverlay(overlay: GridOverlay) {
        context.ranzorrPrefs.edit { it[Keys.GRID_OVERLAY] = overlay.name }
    }

    suspend fun saveScopeMode(scope: ScopeMode) {
        context.ranzorrPrefs.edit { it[Keys.SCOPE_MODE] = scope.name }
    }

    suspend fun saveShutterRule180(enabled: Boolean) {
        context.ranzorrPrefs.edit { it[Keys.SHUTTER_180] = enabled }
    }

    suspend fun saveLutState(lutId: String, enabled: Boolean, intensity: Float) {
        context.ranzorrPrefs.edit {
            it[Keys.ACTIVE_LUT_ID] = lutId
            it[Keys.LUT_ENABLED] = enabled
            it[Keys.LUT_INTENSITY] = intensity
        }
    }

    suspend fun saveVideoBitrate(mbps: Int) {
        context.ranzorrPrefs.edit { it[Keys.VIDEO_BITRATE] = mbps }
    }

    private inline fun <reified T : Enum<T>> safeEnum(name: String, fallback: T): T =
        runCatching { enumValueOf<T>(name) }.getOrDefault(fallback)
}
