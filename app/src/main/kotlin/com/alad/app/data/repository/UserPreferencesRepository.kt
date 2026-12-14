package com.alad.app.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "alad_settings")

class UserPreferencesRepository(private val context: Context) {

    companion object {
        val WS_URL = stringPreferencesKey("ws_url")
        val API_KEY = stringPreferencesKey("api_key")
        val GROQ_API_KEY = stringPreferencesKey("groq_api_key")
        val TRANSLATION_ENGINE = stringPreferencesKey("translation_engine")
        val SOURCE_LANG = stringPreferencesKey("source_lang")
        val TARGET_LANG = stringPreferencesKey("target_lang")
        val TARGET_DIALECT = stringPreferencesKey("target_dialect")
        val VOLUME_RATIO = floatPreferencesKey("volume_ratio") // Dubbing volume
        val IS_DUBBING_MUTED = booleanPreferencesKey("is_dubbing_muted")
        val ORIGINAL_VOLUME = floatPreferencesKey("original_volume")
        val IS_ORIGINAL_MUTED = booleanPreferencesKey("is_original_muted")
        val VOICE_PERSONA = stringPreferencesKey("voice_persona")
        val DUBBING_MODE = stringPreferencesKey("dubbing_mode")
        val SHOW_DUAL_SUBTITLES = booleanPreferencesKey("show_dual_subtitles")
        val TRANSLATION_DELAY_MS = intPreferencesKey("translation_delay_ms")
        val BACKGROUND_TRANSPARENCY = floatPreferencesKey("background_transparency")
        val SUBTITLE_LINES = intPreferencesKey("subtitle_lines")
        val SUBTITLE_FONT_SIZE = floatPreferencesKey("subtitle_font_size")
        val SUBTITLE_TEXT_ALPHA = floatPreferencesKey("subtitle_text_alpha")
        val SUBTITLE_DISPLAY_MODE = stringPreferencesKey("subtitle_display_mode")
        val UNFILTERED_MODE = booleanPreferencesKey("unfiltered_mode")

        const val MODE_HYBRID = "HYBRID"               // Voice dubbing + Live subtitles
        const val MODE_AUDIO_ONLY = "AUDIO_ONLY"       // Voice dubbing only
        const val MODE_SUBTITLE_ONLY = "SUBTITLE_ONLY" // Live subtitles only (silent mode)
        const val VOICE_AUTO = "AUTO"

        const val ENGINE_GEMINI = "GEMINI"
        const val ENGINE_GROQ = "GROQ"
    }

    val wsUrlFlow: Flow<String> = context.dataStore.data.map { it[WS_URL] ?: "ws://192.168.1.100:8000/ws/dub" }.distinctUntilChanged()
    val apiKeyFlow: Flow<String> = context.dataStore.data.map { it[API_KEY] ?: "" }.distinctUntilChanged()
    val groqApiKeyFlow: Flow<String> = context.dataStore.data.map { it[GROQ_API_KEY] ?: "" }.distinctUntilChanged()
    val translationEngineFlow: Flow<String> = context.dataStore.data.map {
        val v = it[TRANSLATION_ENGINE] ?: ENGINE_GEMINI
        if (v != ENGINE_GROQ) ENGINE_GEMINI else v
    }.distinctUntilChanged()
    val sourceLangFlow: Flow<String> = context.dataStore.data.map { it[SOURCE_LANG] ?: "en" }.distinctUntilChanged()
    val targetLangFlow: Flow<String> = context.dataStore.data.map { it[TARGET_LANG] ?: "ar" }.distinctUntilChanged()
    val targetDialectFlow: Flow<String> = context.dataStore.data.map { it[TARGET_DIALECT] ?: "" }.distinctUntilChanged()
    val volumeRatioFlow: Flow<Float> = context.dataStore.data.map { it[VOLUME_RATIO] ?: 1.0f }.distinctUntilChanged()
    val isDubbingMutedFlow: Flow<Boolean> = context.dataStore.data.map { it[IS_DUBBING_MUTED] ?: false }.distinctUntilChanged()
    val originalVolumeFlow: Flow<Float> = context.dataStore.data.map { it[ORIGINAL_VOLUME] ?: 0.30f }.distinctUntilChanged()
    val isOriginalMutedFlow: Flow<Boolean> = context.dataStore.data.map { it[IS_ORIGINAL_MUTED] ?: false }.distinctUntilChanged()
    val voicePersonaFlow: Flow<String> = context.dataStore.data.map { VOICE_AUTO }.distinctUntilChanged()
    val dubbingModeFlow: Flow<String> = context.dataStore.data.map { it[DUBBING_MODE] ?: MODE_HYBRID }.distinctUntilChanged()
    val showDualSubtitlesFlow: Flow<Boolean> = context.dataStore.data.map { it[SHOW_DUAL_SUBTITLES] ?: true }.distinctUntilChanged()
    val translationDelayFlow: Flow<Int> = context.dataStore.data.map { it[TRANSLATION_DELAY_MS] ?: 0 }.distinctUntilChanged()
    val backgroundTransparencyFlow: Flow<Float> = context.dataStore.data.map { it[BACKGROUND_TRANSPARENCY] ?: 0f }.distinctUntilChanged()
    val subtitleLinesFlow: Flow<Int> = context.dataStore.data.map { it[SUBTITLE_LINES] ?: 3 }.distinctUntilChanged()
    val subtitleFontSizeFlow: Flow<Float> = context.dataStore.data.map { it[SUBTITLE_FONT_SIZE] ?: 16f }.distinctUntilChanged()
    val subtitleTextAlphaFlow: Flow<Float> = context.dataStore.data.map { it[SUBTITLE_TEXT_ALPHA] ?: 1f }.distinctUntilChanged()
    val subtitleDisplayModeFlow: Flow<String> = context.dataStore.data.map { it[SUBTITLE_DISPLAY_MODE] ?: "BOTH" }.distinctUntilChanged()
    val unfilteredModeFlow: Flow<Boolean> = context.dataStore.data.map { it[UNFILTERED_MODE] ?: true }.distinctUntilChanged()

    suspend fun updateWsUrl(url: String) { context.dataStore.edit { it[WS_URL] = url } }
    suspend fun updateApiKey(key: String) { context.dataStore.edit { it[API_KEY] = key } }
    suspend fun updateGroqApiKey(key: String) { context.dataStore.edit { it[GROQ_API_KEY] = key } }
    suspend fun updateTranslationEngine(engine: String) { context.dataStore.edit { it[TRANSLATION_ENGINE] = engine } }
    suspend fun updateSourceLang(lang: String) { context.dataStore.edit { it[SOURCE_LANG] = lang } }
    suspend fun updateTargetLang(lang: String) { context.dataStore.edit { it[TARGET_LANG] = lang } }
    suspend fun updateTargetDialect(dialect: String) { context.dataStore.edit { it[TARGET_DIALECT] = dialect } }
    suspend fun updateVolumeRatio(ratio: Float) { context.dataStore.edit { it[VOLUME_RATIO] = ratio } }
    suspend fun updateDubbingMuted(muted: Boolean) { context.dataStore.edit { it[IS_DUBBING_MUTED] = muted } }
    suspend fun updateOriginalVolume(volume: Float) { context.dataStore.edit { it[ORIGINAL_VOLUME] = volume } }
    suspend fun updateOriginalMuted(muted: Boolean) { context.dataStore.edit { it[IS_ORIGINAL_MUTED] = muted } }
    suspend fun updateVoicePersona(voice: String) { context.dataStore.edit { it[VOICE_PERSONA] = VOICE_AUTO } }
    suspend fun updateDubbingMode(mode: String) { context.dataStore.edit { it[DUBBING_MODE] = mode } }
    suspend fun updateShowDualSubtitles(show: Boolean) { context.dataStore.edit { it[SHOW_DUAL_SUBTITLES] = show } }
    suspend fun updateTranslationDelay(value: Int) { context.dataStore.edit { it[TRANSLATION_DELAY_MS] = value.coerceIn(0, 5000) } }
    suspend fun updateBackgroundTransparency(value: Float) { context.dataStore.edit { it[BACKGROUND_TRANSPARENCY] = value.coerceIn(0f, 100f) } }
    suspend fun updateSubtitleLines(value: Int) { context.dataStore.edit { it[SUBTITLE_LINES] = value.coerceIn(1, 8) } }
    suspend fun updateSubtitleFontSize(value: Float) { context.dataStore.edit { it[SUBTITLE_FONT_SIZE] = value.coerceIn(10f, 32f) } }
    suspend fun updateSubtitleTextAlpha(value: Float) { context.dataStore.edit { it[SUBTITLE_TEXT_ALPHA] = value.coerceIn(0f, 1f) } }
    suspend fun updateSubtitleDisplayMode(value: String) { context.dataStore.edit { it[SUBTITLE_DISPLAY_MODE] = value } }
    suspend fun updateUnfilteredMode(enabled: Boolean) { context.dataStore.edit { it[UNFILTERED_MODE] = enabled } }
}
