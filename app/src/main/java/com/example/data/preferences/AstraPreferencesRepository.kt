package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.BuildConfig
import com.example.domain.model.AIProviderType
import com.example.domain.model.ScanZone
import com.example.domain.model.SelectionMode
import com.example.ui.theme.ThemePreference
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.astraDataStore: DataStore<Preferences> by preferencesDataStore(name = "astra_settings")

data class AstraPreferences(
    val activeProvider: AIProviderType = AIProviderType.GEMINI,
    val selectedModelByProvider: Map<String, String> = mapOf(
        AIProviderType.GEMINI.id to AIProviderType.GEMINI.defaultModel,
        AIProviderType.OPENAI.id to AIProviderType.OPENAI.defaultModel,
        AIProviderType.CLAUDE.id to AIProviderType.CLAUDE.defaultModel,
        AIProviderType.CUSTOM.id to AIProviderType.CUSTOM.defaultModel
    ),
    val customBaseUrl: String = AIProviderType.CUSTOM.defaultBaseUrl,
    val highThinkingEnabled: Boolean = false,
    val includeImageInput: Boolean = false,
    val defaultLanguage: String = "English",
    val themePreference: ThemePreference = ThemePreference.DARK,
    val selectionMode: SelectionMode = SelectionMode.MANUAL,
    val overlayAutoShow: Boolean = false,
    val overlayX: Int = 24,
    val overlayY: Int = 220,
    val redactSensitiveData: Boolean = true,
    val saveImageHistory: Boolean = false,
    val privacyAccepted: Boolean = false,
    val githubOwnerRepo: String = BuildConfig.DEFAULT_GITHUB_REPO,
    val scanZone: ScanZone = ScanZone(),
    val scanZoomFactor: Float = 1.5f,
    val hapticFeedbackEnabled: Boolean = true,
    val soundEffectsEnabled: Boolean = true,
    val lastUpdateCheckedAt: Long = 0L
) {
    val activeModelId: String
        get() = selectedModelByProvider[activeProvider.id] ?: activeProvider.defaultModel
}

class AstraPreferencesRepository(private val context: Context) {

    private object Keys {
        val ACTIVE_PROVIDER = stringPreferencesKey("active_provider")
        val MODEL_GEMINI = stringPreferencesKey("model_gemini")
        val MODEL_OPENAI = stringPreferencesKey("model_openai")
        val MODEL_CLAUDE = stringPreferencesKey("model_claude")
        val MODEL_CUSTOM = stringPreferencesKey("model_custom")
        val CUSTOM_BASE_URL = stringPreferencesKey("custom_base_url")
        val HIGH_THINKING = booleanPreferencesKey("high_thinking")
        val INCLUDE_IMAGE_INPUT = booleanPreferencesKey("include_image_input")
        val DEFAULT_LANGUAGE = stringPreferencesKey("default_language")
        val THEME = stringPreferencesKey("theme")
        val SELECTION_MODE = stringPreferencesKey("selection_mode")
        val OVERLAY_AUTO_SHOW = booleanPreferencesKey("overlay_auto_show")
        val OVERLAY_X = intPreferencesKey("overlay_x")
        val OVERLAY_Y = intPreferencesKey("overlay_y")
        val REDACT_SENSITIVE = booleanPreferencesKey("redact_sensitive")
        val SAVE_IMAGE_HISTORY = booleanPreferencesKey("save_image_history")
        val PRIVACY_ACCEPTED = booleanPreferencesKey("privacy_accepted")
        val GITHUB_REPO = stringPreferencesKey("github_owner_repo")
        val SCAN_ZONE_ENABLED = booleanPreferencesKey("scan_zone_enabled")
        val SCAN_ZONE_LEFT = floatPreferencesKey("scan_zone_left")
        val SCAN_ZONE_TOP = floatPreferencesKey("scan_zone_top")
        val SCAN_ZONE_RIGHT = floatPreferencesKey("scan_zone_right")
        val SCAN_ZONE_BOTTOM = floatPreferencesKey("scan_zone_bottom")
        val SCAN_ZOOM_FACTOR = floatPreferencesKey("scan_zoom_factor")
        val HAPTIC_FEEDBACK = booleanPreferencesKey("haptic_feedback_enabled")
        val SOUND_EFFECTS = booleanPreferencesKey("sound_effects_enabled")
        val LAST_UPDATE_CHECKED_AT = longPreferencesKey("last_update_checked_at")
    }

    val preferencesFlow: Flow<AstraPreferences> = context.astraDataStore.data.map { prefs ->
        val provider = AIProviderType.fromId(prefs[Keys.ACTIVE_PROVIDER] ?: AIProviderType.GEMINI.id)
        AstraPreferences(
            activeProvider = provider,
            selectedModelByProvider = mapOf(
                AIProviderType.GEMINI.id to (prefs[Keys.MODEL_GEMINI] ?: AIProviderType.GEMINI.defaultModel),
                AIProviderType.OPENAI.id to (prefs[Keys.MODEL_OPENAI] ?: AIProviderType.OPENAI.defaultModel),
                AIProviderType.CLAUDE.id to (prefs[Keys.MODEL_CLAUDE] ?: AIProviderType.CLAUDE.defaultModel),
                AIProviderType.CUSTOM.id to (prefs[Keys.MODEL_CUSTOM] ?: AIProviderType.CUSTOM.defaultModel)
            ),
            customBaseUrl = prefs[Keys.CUSTOM_BASE_URL] ?: AIProviderType.CUSTOM.defaultBaseUrl,
            highThinkingEnabled = prefs[Keys.HIGH_THINKING] ?: false,
            includeImageInput = prefs[Keys.INCLUDE_IMAGE_INPUT] ?: false,
            defaultLanguage = prefs[Keys.DEFAULT_LANGUAGE] ?: "English",
            themePreference = runCatching {
                ThemePreference.valueOf(prefs[Keys.THEME] ?: ThemePreference.DARK.name)
            }.getOrDefault(ThemePreference.DARK),
            selectionMode = runCatching {
                SelectionMode.valueOf(prefs[Keys.SELECTION_MODE] ?: SelectionMode.MANUAL.name)
            }.getOrDefault(SelectionMode.MANUAL),
            overlayAutoShow = prefs[Keys.OVERLAY_AUTO_SHOW] ?: false,
            overlayX = prefs[Keys.OVERLAY_X] ?: 24,
            overlayY = prefs[Keys.OVERLAY_Y] ?: 220,
            redactSensitiveData = prefs[Keys.REDACT_SENSITIVE] ?: true,
            saveImageHistory = prefs[Keys.SAVE_IMAGE_HISTORY] ?: false,
            privacyAccepted = prefs[Keys.PRIVACY_ACCEPTED] ?: false,
            githubOwnerRepo = resolveGithubRepo(prefs[Keys.GITHUB_REPO]),
            scanZone = ScanZone(
                enabled = prefs[Keys.SCAN_ZONE_ENABLED] ?: false,
                left = prefs[Keys.SCAN_ZONE_LEFT] ?: 0.06f,
                top = prefs[Keys.SCAN_ZONE_TOP] ?: 0.18f,
                right = prefs[Keys.SCAN_ZONE_RIGHT] ?: 0.94f,
                bottom = prefs[Keys.SCAN_ZONE_BOTTOM] ?: 0.72f
            ).sanitized(),
            scanZoomFactor = (prefs[Keys.SCAN_ZOOM_FACTOR] ?: 1.5f).coerceIn(1.0f, 2.5f),
            hapticFeedbackEnabled = prefs[Keys.HAPTIC_FEEDBACK] ?: true,
            soundEffectsEnabled = prefs[Keys.SOUND_EFFECTS] ?: true,
            lastUpdateCheckedAt = prefs[Keys.LAST_UPDATE_CHECKED_AT] ?: 0L
        )
    }

    private fun resolveGithubRepo(saved: String?): String {
        val buildDefault = BuildConfig.DEFAULT_GITHUB_REPO.trim()
        val trimmed = saved?.trim().orEmpty()
        return when {
            trimmed.isEmpty() -> buildDefault
            trimmed.equals(LEGACY_PLACEHOLDER_REPO, ignoreCase = true) && buildDefault.isNotEmpty() -> buildDefault
            else -> trimmed
        }
    }

    suspend fun setActiveProvider(provider: AIProviderType) {
        context.astraDataStore.edit { it[Keys.ACTIVE_PROVIDER] = provider.id }
    }

    suspend fun setModelForProvider(provider: AIProviderType, modelId: String) {
        val clean = modelId.trim()
        if (clean.isEmpty()) return
        context.astraDataStore.edit { prefs ->
            when (provider) {
                AIProviderType.GEMINI -> prefs[Keys.MODEL_GEMINI] = clean
                AIProviderType.OPENAI -> prefs[Keys.MODEL_OPENAI] = clean
                AIProviderType.CLAUDE -> prefs[Keys.MODEL_CLAUDE] = clean
                AIProviderType.CUSTOM -> prefs[Keys.MODEL_CUSTOM] = clean
            }
        }
    }

    suspend fun setCustomBaseUrl(url: String) {
        context.astraDataStore.edit { it[Keys.CUSTOM_BASE_URL] = url.trim() }
    }

    suspend fun setHighThinkingEnabled(enabled: Boolean) {
        context.astraDataStore.edit { it[Keys.HIGH_THINKING] = enabled }
    }

    suspend fun setIncludeImageInput(enabled: Boolean) {
        context.astraDataStore.edit { it[Keys.INCLUDE_IMAGE_INPUT] = enabled }
    }

    suspend fun setDefaultLanguage(language: String) {
        context.astraDataStore.edit { it[Keys.DEFAULT_LANGUAGE] = language }
    }

    suspend fun setTheme(theme: ThemePreference) {
        context.astraDataStore.edit { it[Keys.THEME] = theme.name }
    }

    suspend fun setSelectionMode(mode: SelectionMode) {
        context.astraDataStore.edit { it[Keys.SELECTION_MODE] = mode.name }
    }

    suspend fun setOverlayPosition(x: Int, y: Int) {
        context.astraDataStore.edit {
            it[Keys.OVERLAY_X] = x
            it[Keys.OVERLAY_Y] = y
        }
    }

    suspend fun setOverlayAutoShow(enabled: Boolean) {
        context.astraDataStore.edit { it[Keys.OVERLAY_AUTO_SHOW] = enabled }
    }

    suspend fun setRedactSensitiveData(enabled: Boolean) {
        context.astraDataStore.edit { it[Keys.REDACT_SENSITIVE] = enabled }
    }

    suspend fun setSaveImageHistory(enabled: Boolean) {
        context.astraDataStore.edit { it[Keys.SAVE_IMAGE_HISTORY] = enabled }
    }

    suspend fun setPrivacyAccepted(accepted: Boolean) {
        context.astraDataStore.edit { it[Keys.PRIVACY_ACCEPTED] = accepted }
    }

    suspend fun setGithubOwnerRepo(repo: String) {
        context.astraDataStore.edit { it[Keys.GITHUB_REPO] = repo.trim() }
    }

    suspend fun setScanZone(zone: ScanZone) {
        val safe = zone.sanitized()
        context.astraDataStore.edit {
            it[Keys.SCAN_ZONE_ENABLED] = safe.enabled
            it[Keys.SCAN_ZONE_LEFT] = safe.left
            it[Keys.SCAN_ZONE_TOP] = safe.top
            it[Keys.SCAN_ZONE_RIGHT] = safe.right
            it[Keys.SCAN_ZONE_BOTTOM] = safe.bottom
        }
    }

    suspend fun setScanZoomFactor(zoom: Float) {
        context.astraDataStore.edit {
            it[Keys.SCAN_ZOOM_FACTOR] = zoom.coerceIn(1.0f, 2.5f)
        }
    }

    suspend fun setHapticFeedbackEnabled(enabled: Boolean) {
        context.astraDataStore.edit { it[Keys.HAPTIC_FEEDBACK] = enabled }
    }

    suspend fun setSoundEffectsEnabled(enabled: Boolean) {
        context.astraDataStore.edit { it[Keys.SOUND_EFFECTS] = enabled }
    }

    suspend fun setLastUpdateCheckedAt(timestampMs: Long) {
        context.astraDataStore.edit { it[Keys.LAST_UPDATE_CHECKED_AT] = timestampMs }
    }

    suspend fun clearAll() {
        context.astraDataStore.edit { it.clear() }
    }

    companion object {
        private const val LEGACY_PLACEHOLDER_REPO = "meyastra/astra-ai-answer"
    }
}
