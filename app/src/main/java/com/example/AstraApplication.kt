package com.example

import android.app.Application
import android.content.Context
import com.example.ai.AIProviderManager
import com.example.assistant.AssistantController
import com.example.assistant.SelectionCoordinator
import com.example.capture.ScreenCaptureManager
import com.example.core.feedback.AstraFeedbackEngine
import com.example.core.security.CredentialVault
import com.example.core.security.EncryptedKeystoreVault
import com.example.core.update.ApkDownloader
import com.example.core.update.ApkInstaller
import com.example.core.update.GitHubReleaseRepository
import com.example.core.update.UpdateChecker
import com.example.data.local.AstraDatabase
import com.example.data.preferences.AstraPreferencesRepository
import com.example.data.repository.AIProviderRepository
import com.example.data.repository.HistoryRepository
import com.example.domain.verification.AnswerVerificationEngine
import com.example.ocr.OCRManager
import com.example.overlay.FloatingAssistantController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Manual Constructor Injection dependency container keeping all Android services
 * behind clean, testable interfaces.
 */
class AstraAppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val initScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: AstraDatabase = AstraDatabase.create(appContext)
    val preferencesRepository = AstraPreferencesRepository(appContext)
    val credentialVault: CredentialVault = EncryptedKeystoreVault(appContext)

    val historyRepository = HistoryRepository(
        historyDao = database.questionHistoryDao(),
        sessionDao = database.sessionDao()
    )
    val aiProviderRepository = AIProviderRepository(database.aiProviderDao())

    val ocrManager = OCRManager()
    val aiProviderManager = AIProviderManager(
        credentialVault = credentialVault,
        providerRepository = aiProviderRepository
    )
    val verificationEngine = AnswerVerificationEngine()
    val screenCaptureManager = ScreenCaptureManager(appContext)
    val floatingAssistantController = FloatingAssistantController()
    val selectionCoordinator = SelectionCoordinator(appContext)
    val feedbackEngine = AstraFeedbackEngine(appContext)

    val assistantController = AssistantController(
        context = appContext,
        screenCaptureManager = screenCaptureManager,
        ocrManager = ocrManager,
        aiProviderManager = aiProviderManager,
        verificationEngine = verificationEngine,
        historyRepository = historyRepository,
        preferencesRepository = preferencesRepository,
        credentialVault = credentialVault,
        floatingAssistantController = floatingAssistantController,
        selectionCoordinator = selectionCoordinator,
        feedbackEngine = feedbackEngine
    )

    val gitHubReleaseRepository = GitHubReleaseRepository()
    val updateChecker = UpdateChecker(gitHubReleaseRepository)
    val apkDownloader = ApkDownloader()
    val apkInstaller = ApkInstaller()

    init {
        initScope.launch {
            aiProviderRepository.ensureDefaultProviders()
        }
    }
}

class AstraApplication : Application() {
    lateinit var container: AstraAppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AstraAppContainer(this)
    }
}
