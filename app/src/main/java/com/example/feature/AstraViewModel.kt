package com.example.feature

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AstraAppContainer
import com.example.core.permissions.PermissionHelper
import com.example.core.permissions.PermissionSnapshot
import com.example.core.update.ApkDownloader
import com.example.data.local.AIProviderEntity
import com.example.data.preferences.AstraPreferences
import com.example.domain.model.AIModelInfo
import com.example.domain.model.AIProviderType
import com.example.domain.model.AssistantUiState
import com.example.domain.model.DetectedQuestion
import com.example.domain.model.HistoryRecord
import com.example.domain.model.QuestionType
import com.example.domain.model.ReleaseInfo
import com.example.domain.model.ScanZone
import com.example.domain.model.SelectionMode
import com.example.domain.model.UpdateCheckState
import com.example.ui.theme.ThemePreference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

data class SettingsActionFeedback(
    val isLoading: Boolean = false,
    val message: String? = null,
    val isError: Boolean = false
)

class AstraViewModel(
    private val container: AstraAppContainer,
    private val appContext: Context
) : ViewModel() {

    val preferences: StateFlow<AstraPreferences> = container.preferencesRepository.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AstraPreferences())

    val configuredProviderIds: StateFlow<Set<String>> = container.credentialVault.configuredProviders

    val assistantState: StateFlow<AssistantUiState> = container.assistantController.uiState

    val discoveredModels: StateFlow<Map<AIProviderType, List<AIModelInfo>>> =
        container.aiProviderManager.discoveredModels

    val providerStats: StateFlow<List<AIProviderEntity>> = container.aiProviderRepository.providersFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val totalQuestionsCount: StateFlow<Int> = container.historyRepository.totalQuestionsCount
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val recentQuestions: StateFlow<List<HistoryRecord>> = container.historyRepository.recentRecords(5)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedTypeFilter = MutableStateFlow<QuestionType?>(null)
    val selectedTypeFilter: StateFlow<QuestionType?> = _selectedTypeFilter.asStateFlow()

    val filteredHistory: StateFlow<List<HistoryRecord>> = combine(
        container.historyRepository.allRecords,
        _searchQuery,
        _selectedTypeFilter
    ) { records, query, typeFilter ->
        val q = query.trim().lowercase()
        records.filter { rec ->
            val matchesType = typeFilter == null || rec.questionType == typeFilter
            val matchesQuery = q.isEmpty() ||
                rec.questionText.lowercase().contains(q) ||
                rec.answerText.lowercase().contains(q) ||
                rec.explanation.lowercase().contains(q)
            matchesType && matchesQuery
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _permissions = MutableStateFlow(PermissionHelper.snapshot(appContext))
    val permissions: StateFlow<PermissionSnapshot> = _permissions.asStateFlow()

    private val _settingsFeedback = MutableStateFlow(SettingsActionFeedback())
    val settingsFeedback: StateFlow<SettingsActionFeedback> = _settingsFeedback.asStateFlow()

    private val _updateState = MutableStateFlow<UpdateCheckState>(UpdateCheckState.Idle)
    val updateState: StateFlow<UpdateCheckState> = _updateState.asStateFlow()

    fun refreshPermissions() {
        _permissions.value = PermissionHelper.snapshot(appContext)
    }

    fun getMaskedKeyHint(providerType: AIProviderType): String? =
        container.credentialVault.getMaskedKeyHint(providerType.id)

    fun saveApiKeyAndDiscoverModels(providerType: AIProviderType, rawApiKey: String) {
        viewModelScope.launch {
            val trimmed = rawApiKey.trim()
            if (trimmed.isEmpty()) {
                _settingsFeedback.value = SettingsActionFeedback(
                    message = "Please enter a non-empty API key.",
                    isError = true
                )
                return@launch
            }
            container.credentialVault.saveApiKey(providerType.id, trimmed)
            _settingsFeedback.value = SettingsActionFeedback(
                isLoading = true,
                message = "Key encrypted in Android Keystore. Fetching models supported by your key..."
            )
            val prefs = container.preferencesRepository.preferencesFlow.first()
            container.aiProviderManager.fetchSupportedModels(providerType, prefs).fold(
                onSuccess = { models ->
                    if (models.isNotEmpty()) {
                        val currentModel = prefs.selectedModelByProvider[providerType.id]
                        val stillValid = models.any { it.id.equals(currentModel, ignoreCase = true) }
                        if (!stillValid) {
                            val bestModel = models.first().id
                            container.preferencesRepository.setModelForProvider(providerType, bestModel)
                            container.aiProviderRepository.updateProviderSelection(
                                providerType,
                                bestModel,
                                container.aiProviderManager.resolveBaseUrl(providerType, prefs)
                            )
                        }
                    }
                    _settingsFeedback.value = SettingsActionFeedback(
                        isLoading = false,
                        message = "Key saved securely! Loaded ${models.size} models supported by your ${providerType.displayName} key.",
                        isError = false
                    )
                },
                onFailure = { err ->
                    _settingsFeedback.value = SettingsActionFeedback(
                        isLoading = false,
                        message = "Key saved in Keystore, but model discovery failed: ${err.localizedMessage}",
                        isError = true
                    )
                }
            )
        }
    }

    fun deleteApiKey(providerType: AIProviderType) {
        container.credentialVault.deleteApiKey(providerType.id)
        container.aiProviderManager.clearCache()
        _settingsFeedback.value = SettingsActionFeedback(
            message = "Removed ${providerType.displayName} API key. AI solving for this provider is now locked.",
            isError = false
        )
    }

    fun fetchModelsForActiveProvider() {
        viewModelScope.launch {
            val prefs = container.preferencesRepository.preferencesFlow.first()
            _settingsFeedback.value = SettingsActionFeedback(isLoading = true, message = "Loading supported models...")
            container.aiProviderManager.fetchSupportedModels(prefs.activeProvider, prefs).fold(
                onSuccess = { models ->
                    _settingsFeedback.value = SettingsActionFeedback(
                        message = "Loaded ${models.size} models supported by your ${prefs.activeProvider.displayName} key."
                    )
                },
                onFailure = { err ->
                    _settingsFeedback.value = SettingsActionFeedback(
                        message = err.localizedMessage ?: "Failed to load models.",
                        isError = true
                    )
                }
            )
        }
    }

    fun testActiveProviderConnection() {
        viewModelScope.launch {
            val prefs = container.preferencesRepository.preferencesFlow.first()
            _settingsFeedback.value = SettingsActionFeedback(isLoading = true, message = "Testing connection...")
            container.aiProviderManager.testConnection(
                providerType = prefs.activeProvider,
                modelId = prefs.activeModelId,
                prefs = prefs
            ).fold(
                onSuccess = { msg ->
                    _settingsFeedback.value = SettingsActionFeedback(message = msg, isError = false)
                },
                onFailure = { err ->
                    _settingsFeedback.value = SettingsActionFeedback(
                        message = err.localizedMessage ?: "Connection test failed.",
                        isError = true
                    )
                }
            )
        }
    }

    fun selectProvider(providerType: AIProviderType) {
        viewModelScope.launch {
            container.preferencesRepository.setActiveProvider(providerType)
            val prefs = container.preferencesRepository.preferencesFlow.first()
            container.aiProviderRepository.updateProviderSelection(
                providerType,
                prefs.activeModelId,
                container.aiProviderManager.resolveBaseUrl(providerType, prefs)
            )
            if (container.credentialVault.hasApiKey(providerType.id)) {
                container.aiProviderManager.fetchSupportedModels(providerType, prefs)
            }
        }
    }

    fun selectModel(providerType: AIProviderType, modelId: String) {
        viewModelScope.launch {
            container.preferencesRepository.setModelForProvider(providerType, modelId)
            val prefs = container.preferencesRepository.preferencesFlow.first()
            container.aiProviderRepository.updateProviderSelection(
                providerType,
                modelId,
                container.aiProviderManager.resolveBaseUrl(providerType, prefs)
            )
            // Automatically enable High Thinking mode when selecting gemini-4-carbon
            if (modelId.equals("gemini-4-carbon", ignoreCase = true)) {
                container.preferencesRepository.setHighThinkingEnabled(true)
            }
        }
    }

    fun setCustomBaseUrl(url: String) {
        viewModelScope.launch { container.preferencesRepository.setCustomBaseUrl(url) }
    }

    fun setHighThinkingEnabled(enabled: Boolean) {
        viewModelScope.launch { container.preferencesRepository.setHighThinkingEnabled(enabled) }
    }

    fun setIncludeImageInput(enabled: Boolean) {
        viewModelScope.launch { container.preferencesRepository.setIncludeImageInput(enabled) }
    }

    fun setDefaultLanguage(language: String) {
        viewModelScope.launch { container.preferencesRepository.setDefaultLanguage(language) }
    }

    fun setTheme(theme: ThemePreference) {
        viewModelScope.launch { container.preferencesRepository.setTheme(theme) }
    }

    fun setSelectionMode(mode: SelectionMode) {
        viewModelScope.launch { container.preferencesRepository.setSelectionMode(mode) }
    }

    fun setRedactSensitiveData(enabled: Boolean) {
        viewModelScope.launch { container.preferencesRepository.setRedactSensitiveData(enabled) }
    }

    fun setSaveImageHistory(enabled: Boolean) {
        viewModelScope.launch { container.preferencesRepository.setSaveImageHistory(enabled) }
    }

    fun setGithubOwnerRepo(repo: String) {
        viewModelScope.launch { container.preferencesRepository.setGithubOwnerRepo(repo) }
    }

    fun setHapticFeedbackEnabled(enabled: Boolean) {
        viewModelScope.launch {
            container.preferencesRepository.setHapticFeedbackEnabled(enabled)
            if (enabled) {
                val prefs = container.preferencesRepository.preferencesFlow.first()
                container.feedbackEngine.playZoneLocked(prefs.copy(hapticFeedbackEnabled = true, soundEffectsEnabled = false))
            }
        }
    }

    fun setSoundEffectsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            container.preferencesRepository.setSoundEffectsEnabled(enabled)
            if (enabled) {
                val prefs = container.preferencesRepository.preferencesFlow.first()
                container.feedbackEngine.playZoneLocked(prefs.copy(hapticFeedbackEnabled = false, soundEffectsEnabled = true))
            }
        }
    }

    // Assistant actions
    fun createScreenCaptureIntent() = container.screenCaptureManager.createConsentIntent()
    fun onCaptureSessionApproved() = container.assistantController.onCaptureStarted()
    fun stopCapture() = container.assistantController.stopCapture()
    fun togglePauseCapture() = container.assistantController.togglePauseCapture()
    fun scanActiveScreen(forceRescan: Boolean = false) = container.assistantController.scanActiveScreen(forceRescan)
    fun analyzeScreenshotUri(uri: Uri) = container.assistantController.analyzeImportedScreenshot(uri)
    fun solveDetectedQuestion(question: DetectedQuestion) = container.assistantController.solveDetectedQuestion(question)
    fun openHistoryRecordInSolve(record: HistoryRecord) = container.assistantController.loadHistoryRecord(record)
    fun retryCurrentQuestion() = container.assistantController.retryCurrentQuestion()
    fun cancelActiveRequest() = container.assistantController.cancelActiveRequest()
    fun confirmManualSelection() = container.assistantController.markManualSelectionConfirmed()
    fun triggerAutoSelection() {
        val state = assistantState.value
        val q = state.detectedQuestion ?: return
        val a = state.verifiedAnswer ?: return
        container.assistantController.attemptAutoSelection(q, a)
    }

    fun setScanZoneEnabled(enabled: Boolean) {
        viewModelScope.launch {
            val current = preferences.value.scanZone
            container.preferencesRepository.setScanZone(current.copy(enabled = enabled))
            if (!enabled) {
                container.floatingAssistantController.setEditingScanZone(false)
            }
        }
    }

    fun resetScanZone() {
        viewModelScope.launch {
            container.preferencesRepository.setScanZone(ScanZone(enabled = true))
        }
    }

    fun setScanZoomFactor(zoom: Float) {
        viewModelScope.launch {
            container.preferencesRepository.setScanZoomFactor(zoom)
        }
    }

    fun startFloatingOverlay(): Boolean = container.floatingAssistantController.startOverlay(appContext, openZoneEditor = false)
    fun openScanZoneEditor(): Boolean {
        val current = preferences.value.scanZone
        if (!current.enabled) {
            viewModelScope.launch {
                container.preferencesRepository.setScanZone(current.copy(enabled = true))
            }
        }
        return container.floatingAssistantController.startOverlay(appContext, openZoneEditor = true)
    }
    fun stopFloatingOverlay() = container.floatingAssistantController.stopOverlay(appContext)

    // History actions
    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun updateTypeFilter(type: QuestionType?) {
        _selectedTypeFilter.value = type
    }

    fun deleteHistoryRecord(record: HistoryRecord) {
        viewModelScope.launch {
            container.historyRepository.deleteRecord(record.questionId, record.screenshotPath)
        }
    }

    fun clearAllHistory() {
        viewModelScope.launch {
            container.historyRepository.clearAllHistory(File(appContext.filesDir, "screenshots"))
        }
    }

    fun clearAllApplicationData() {
        viewModelScope.launch {
            container.assistantController.stopCapture()
            container.floatingAssistantController.stopOverlay(appContext)
            container.credentialVault.clearAll()
            container.aiProviderManager.clearCache()
            container.historyRepository.clearAllHistory(File(appContext.filesDir, "screenshots"))
            container.aiProviderRepository.resetUsage()
            container.preferencesRepository.clearAll()
            _settingsFeedback.value = SettingsActionFeedback(
                message = "Cleared all local history, preferences, and encrypted API credentials."
            )
        }
    }

    // GitHub Update Checker actions
    fun checkForUpdates(repoOverride: String? = null) {
        viewModelScope.launch {
            val rawRepo = repoOverride ?: preferences.value.githubOwnerRepo
            val normalized = container.gitHubReleaseRepository.normalizeOwnerRepo(rawRepo)
            if (normalized.isNotBlank() && normalized != preferences.value.githubOwnerRepo) {
                container.preferencesRepository.setGithubOwnerRepo(normalized)
            }
            _updateState.value = UpdateCheckState.Checking
            val result = container.updateChecker.checkForUpdates(rawRepo)
            container.preferencesRepository.setLastUpdateCheckedAt(System.currentTimeMillis())
            _updateState.value = result
        }
    }

    fun canRequestPackageInstalls(): Boolean =
        container.apkInstaller.canRequestPackageInstalls(appContext)

    fun createInstallUnknownAppsIntent() =
        container.apkInstaller.createInstallUnknownAppsIntent(appContext)

    fun installDownloadedApk(filePath: String): Boolean =
        container.apkInstaller.launchSystemInstaller(appContext, filePath)

    fun downloadReleaseApk(release: ReleaseInfo) {
        viewModelScope.launch {
            _updateState.value = UpdateCheckState.Downloading(0)
            container.apkDownloader.downloadApk(appContext, release).collect { res ->
                res.fold(
                    onSuccess = { status ->
                        when (status) {
                            is ApkDownloader.DownloadStatus.Progress ->
                                _updateState.value = UpdateCheckState.Downloading(status.percent)
                            is ApkDownloader.DownloadStatus.Completed -> {
                                val verification = container.apkInstaller.verifyApkSigningIdentity(
                                    appContext,
                                    status.filePath
                                )
                                _updateState.value = UpdateCheckState.ReadyToInstall(
                                    filePath = status.filePath,
                                    signatureVerified = verification.matchesInstalledApp,
                                    detail = verification.detail
                                )
                            }
                        }
                    },
                    onFailure = { err ->
                        _updateState.value = UpdateCheckState.Error(err.localizedMessage ?: "Download failed.")
                    }
                )
            }
        }
    }

    fun openReleasePage(url: String) {
        container.apkInstaller.openReleasePageInBrowser(appContext, url)
    }

    companion object {
        fun factory(container: AstraAppContainer, context: Context): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return AstraViewModel(container, context.applicationContext) as T
                }
            }
    }
}
