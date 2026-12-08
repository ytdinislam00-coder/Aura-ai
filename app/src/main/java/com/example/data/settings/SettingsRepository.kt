package com.example.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.theme.AppThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "aura_settings")

enum class AppLanguage {
    BENGALI,
    ENGLISH
}

enum class VoiceLanguage(val bcp47: String) {
    BENGALI("bn-BD"),
    ENGLISH("en-US")
}

enum class AiPersona {
    BALANCED,
    CREATIVE,
    TECHNICAL,
    CONCISE
}

data class UserSettings(
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val appLanguage: AppLanguage = AppLanguage.BENGALI,
    val voiceLanguage: VoiceLanguage = VoiceLanguage.BENGALI,
    val noiseShieldEnabled: Boolean = true,
    val ultraNoiseFocusMic: Boolean = false,
    val noiseSensitivity: Float = 0.75f,
    val autoSpeakReplies: Boolean = true,
    val ttsSpeechRate: Float = 1.0f,
    val ttsPitch: Float = 1.0f,
    val aiPersona: AiPersona = AiPersona.BALANCED,
    val fastModelOnly: Boolean = false,
    val liveAutoAttachCamera: Boolean = true,
    val defaultBackCamera: Boolean = true
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val APP_LANGUAGE = stringPreferencesKey("app_language")
        val VOICE_LANGUAGE = stringPreferencesKey("voice_language")
        val NOISE_SHIELD = booleanPreferencesKey("noise_shield")
        val ULTRA_NOISE_FOCUS_MIC = booleanPreferencesKey("ultra_noise_focus_mic")
        val NOISE_SENSITIVITY = floatPreferencesKey("noise_sensitivity")
        val AUTO_SPEAK = booleanPreferencesKey("auto_speak")
        val TTS_RATE = floatPreferencesKey("tts_rate")
        val TTS_PITCH = floatPreferencesKey("tts_pitch")
        val AI_PERSONA = stringPreferencesKey("ai_persona")
        val FAST_MODEL_ONLY = booleanPreferencesKey("fast_model_only")
        val LIVE_AUTO_CAMERA = booleanPreferencesKey("live_auto_camera")
        val DEFAULT_BACK_CAMERA = booleanPreferencesKey("default_back_camera")
    }

    val settingsFlow: Flow<UserSettings> = context.dataStore.data.map { prefs ->
        UserSettings(
            themeMode = prefs[Keys.THEME_MODE]?.let { runCatching { AppThemeMode.valueOf(it) }.getOrNull() }
                ?: AppThemeMode.DARK,
            appLanguage = prefs[Keys.APP_LANGUAGE]?.let { runCatching { AppLanguage.valueOf(it) }.getOrNull() }
                ?: AppLanguage.BENGALI,
            voiceLanguage = prefs[Keys.VOICE_LANGUAGE]?.let { runCatching { VoiceLanguage.valueOf(it) }.getOrNull() }
                ?: VoiceLanguage.BENGALI,
            noiseShieldEnabled = prefs[Keys.NOISE_SHIELD] ?: true,
            ultraNoiseFocusMic = prefs[Keys.ULTRA_NOISE_FOCUS_MIC] ?: false,
            noiseSensitivity = prefs[Keys.NOISE_SENSITIVITY] ?: 0.75f,
            autoSpeakReplies = prefs[Keys.AUTO_SPEAK] ?: true,
            ttsSpeechRate = prefs[Keys.TTS_RATE] ?: 1.0f,
            ttsPitch = prefs[Keys.TTS_PITCH] ?: 1.0f,
            aiPersona = prefs[Keys.AI_PERSONA]?.let { runCatching { AiPersona.valueOf(it) }.getOrNull() }
                ?: AiPersona.BALANCED,
            fastModelOnly = prefs[Keys.FAST_MODEL_ONLY] ?: false,
            liveAutoAttachCamera = prefs[Keys.LIVE_AUTO_CAMERA] ?: true,
            defaultBackCamera = prefs[Keys.DEFAULT_BACK_CAMERA] ?: true
        )
    }

    suspend fun updateThemeMode(mode: AppThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun updateAppLanguage(language: AppLanguage) {
        context.dataStore.edit { it[Keys.APP_LANGUAGE] = language.name }
    }

    suspend fun updateVoiceLanguage(language: VoiceLanguage) {
        context.dataStore.edit { it[Keys.VOICE_LANGUAGE] = language.name }
    }

    suspend fun updateNoiseShield(enabled: Boolean) {
        context.dataStore.edit { it[Keys.NOISE_SHIELD] = enabled }
    }

    suspend fun updateUltraNoiseFocusMic(enabled: Boolean) {
        context.dataStore.edit { it[Keys.ULTRA_NOISE_FOCUS_MIC] = enabled }
    }

    suspend fun updateNoiseSensitivity(value: Float) {
        context.dataStore.edit { it[Keys.NOISE_SENSITIVITY] = value.coerceIn(0.1f, 1.0f) }
    }

    suspend fun updateAutoSpeakReplies(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_SPEAK] = enabled }
    }

    suspend fun updateTtsRate(rate: Float) {
        context.dataStore.edit { it[Keys.TTS_RATE] = rate.coerceIn(0.6f, 1.6f) }
    }

    suspend fun updateTtsPitch(pitch: Float) {
        context.dataStore.edit { it[Keys.TTS_PITCH] = pitch.coerceIn(0.7f, 1.4f) }
    }

    suspend fun updateAiPersona(persona: AiPersona) {
        context.dataStore.edit { it[Keys.AI_PERSONA] = persona.name }
    }

    suspend fun updateFastModelOnly(enabled: Boolean) {
        context.dataStore.edit { it[Keys.FAST_MODEL_ONLY] = enabled }
    }

    suspend fun updateLiveAutoAttachCamera(enabled: Boolean) {
        context.dataStore.edit { it[Keys.LIVE_AUTO_CAMERA] = enabled }
    }

    suspend fun updateDefaultBackCamera(isBack: Boolean) {
        context.dataStore.edit { it[Keys.DEFAULT_BACK_CAMERA] = isBack }
    }
}
