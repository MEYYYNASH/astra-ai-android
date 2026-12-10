package com.example.assistant

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.example.ai.AIProviderManager
import com.example.capture.ScreenCaptureForegroundService
import com.example.capture.ScreenCaptureManager
import com.example.core.feedback.AstraFeedbackEngine
import com.example.core.security.CredentialVault
import com.example.data.preferences.AstraPreferences
import com.example.data.preferences.AstraPreferencesRepository
import com.example.data.repository.HistoryRepository
import com.example.domain.model.AIError
import com.example.domain.model.AssistantStage
import com.example.domain.model.AssistantUiState
import com.example.domain.model.DetectedQuestion
import com.example.domain.model.HistoryRecord
import com.example.domain.model.SelectionMode
import com.example.domain.model.VerificationStatus
import com.example.domain.model.VerifiedAnswer
import com.example.domain.verification.AnswerVerificationEngine
import com.example.ocr.ImagePreprocessor
import com.example.ocr.OCRManager
import com.example.ocr.OcrPipelineResult
import com.example.overlay.FloatingAssistantController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Orchestrates the complete Astra AI Answer pipeline:
 * Capture / Screenshot Import -> OCR -> Question Detection -> BYOK Key Lock Check ->
 * Multi-Provider AI Solving -> Independent Verification -> Room Persistence -> Manual/Auto Selection.
 */
class AssistantController(
    private val context: Context,
    private val screenCaptureManager: ScreenCaptureManager,
    private val ocrManager: OCRManager,
    private val aiProviderManager: AIProviderManager,
    private val verificationEngine: AnswerVerificationEngine,
    private val historyRepository: HistoryRepository,
    private val preferencesRepository: AstraPreferencesRepository,
    private val credentialVault: CredentialVault,
    private val floatingAssistantController: FloatingAssistantController,
    private val selectionCoordinator: SelectionCoordinator = SelectionCoordinator(context),
    private val feedbackEngine: AstraFeedbackEngine = AstraFeedbackEngine(context)
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _uiState = MutableStateFlow(AssistantUiState())
    val uiState: StateFlow<AssistantUiState> = _uiState.asStateFlow()

    private var activeSessionId: String? = null
    private var activeAnalysisJob: Job? = null

    init {
        scope.launch {
            combine(
                preferencesRepository.preferencesFlow,
                credentialVault.configuredProviders,
                screenCaptureManager.state,
                floatingAssistantController.isRunning
            ) { prefs, configuredKeys, captureState, overlayRunning ->
                val unlocked = configuredKeys.contains(prefs.activeProvider.id)
                QuadState(prefs, unlocked, captureState.isActive, captureState.isPaused, overlayRunning, captureState.lastError)
            }.collect { combined ->
                _uiState.update { current ->
                    val nextStage = when {
                        !combined.isAiUnlocked && (current.stage == AssistantStage.IDLE || current.stage == AssistantStage.LOCKED_NO_KEY) ->
                            AssistantStage.LOCKED_NO_KEY
                        combined.isAiUnlocked && current.stage == AssistantStage.LOCKED_NO_KEY ->
                            AssistantStage.IDLE
                        else -> current.stage
                    }
                    current.copy(
                        stage = nextStage,
                        isCaptureActive = combined.captureActive,
                        isCapturePaused = combined.capturePaused,
                        isOverlayActive = combined.overlayRunning,
                        selectionMode = combined.prefs.selectionMode,
                        isAiUnlocked = combined.isAiUnlocked,
                        activeProvider = combined.prefs.activeProvider,
                        activeModelId = combined.prefs.activeModelId,
                        errorMessage = combined.captureError ?: current.errorMessage
                    )
                }
            }
        }
    }

    fun onCaptureStarted() {
        scope.launch {
            val prefs = preferencesRepository.preferencesFlow.first()
            activeSessionId = historyRepository.startSession(
                selectionMode = prefs.selectionMode,
                providerType = prefs.activeProvider,
                modelId = prefs.activeModelId
            )
            _uiState.update {
                it.copy(
                    ocrStatus = "Screen capture active (on-demand). Tap Scan when a question is visible.",
                    errorMessage = null
                )
            }
        }
    }

    fun stopCapture() {
        activeAnalysisJob?.cancel()
        ScreenCaptureForegroundService.stop(context)
        screenCaptureManager.stopSession()
        onCaptureStoppedExternally()
    }

    fun onCaptureStoppedExternally() {
        scope.launch {
            activeSessionId?.let { historyRepository.endSession(it, "STOPPED") }
            activeSessionId = null
            _uiState.update {
                it.copy(
                    isCaptureActive = false,
                    isCapturePaused = false,
                    stage = if (it.isAiUnlocked) AssistantStage.IDLE else AssistantStage.LOCKED_NO_KEY,
                    ocrStatus = "Screen capture stopped."
                )
            }
        }
    }

    fun togglePauseCapture() {
        if (_uiState.value.isCapturePaused) {
            screenCaptureManager.resumeSession()
        } else {
            screenCaptureManager.pauseSession()
        }
    }

    fun toggleSelectionMode() {
        scope.launch {
            val next = if (_uiState.value.selectionMode == SelectionMode.MANUAL) {
                SelectionMode.AUTO
            } else {
                SelectionMode.MANUAL
            }
            preferencesRepository.setSelectionMode(next)
        }
    }

    fun scanActiveScreen(forceRescan: Boolean = false) {
        activeAnalysisJob?.cancel()
        activeAnalysisJob = scope.launch {
            _uiState.update {
                it.copy(
                    stage = AssistantStage.SCANNING,
                    ocrStatus = "Capturing frame from active screen...",
                    errorMessage = null,
                    selectionOutcome = null
                )
            }
            val prefs = preferencesRepository.preferencesFlow.first()
            feedbackEngine.playScanCapture(prefs)
            val frameResult = try {
                // Temporarily hide overlay & scan zone borders for ~90ms so they never contaminate OCR!
                if (floatingAssistantController.isRunning.value) {
                    floatingAssistantController.setHiddenForCapture(true)
                    delay(90L)
                }
                screenCaptureManager.captureSingleFrame()
            } finally {
                floatingAssistantController.setHiddenForCapture(false)
            }
            val bitmap = frameResult.getOrElse { err ->
                feedbackEngine.playError(prefs)
                _uiState.update {
                    it.copy(
                        stage = AssistantStage.ERROR,
                        ocrStatus = "Capture failed",
                        errorMessage = err.localizedMessage ?: "Start screen capture first or import a screenshot."
                    )
                }
                return@launch
            }
            try {
                runPipelineOnBitmap(bitmap, forceRescan = forceRescan)
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
            }
        }
    }

    fun analyzeImportedScreenshot(uri: Uri) {
        activeAnalysisJob?.cancel()
        activeAnalysisJob = scope.launch {
            _uiState.update {
                it.copy(
                    stage = AssistantStage.SCANNING,
                    ocrStatus = "Loading screenshot for on-device OCR...",
                    errorMessage = null,
                    selectionOutcome = null
                )
            }
            val bitmap = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream)
                    }
                }.getOrNull()
            }
            if (bitmap == null) {
                _uiState.update {
                    it.copy(
                        stage = AssistantStage.ERROR,
                        ocrStatus = "Failed to decode screenshot",
                        errorMessage = "Could not open the selected image. Choose another PNG/JPEG screenshot."
                    )
                }
                return@launch
            }
            val prefs = preferencesRepository.preferencesFlow.first()
            feedbackEngine.playScanCapture(prefs)
            try {
                runPipelineOnBitmap(bitmap, forceRescan = true)
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
            }
        }
    }

    /**
     * Allows running the exact same verification & AI pipeline against a detected question
     * (for retrying after adding an API key, switching models, or testing from the Local Test Quiz).
     */
    fun solveDetectedQuestion(question: DetectedQuestion, bypassCache: Boolean = true) {
        activeAnalysisJob?.cancel()
        activeAnalysisJob = scope.launch {
            runAiAndVerification(question = question, imageBytes = null, savedScreenshotPath = null, bypassCache = bypassCache)
        }
    }

    fun retryCurrentQuestion() {
        val current = _uiState.value.detectedQuestion ?: return
        solveDetectedQuestion(current, bypassCache = true)
    }

    fun loadHistoryRecord(record: HistoryRecord) {
        val detected = DetectedQuestion(
            id = record.questionId,
            questionText = record.questionText,
            choices = record.choices,
            questionType = record.questionType,
            detectedLanguage = record.language,
            captureTimestamp = record.createdAt,
            ocrConfidence = record.ocrConfidence
        )
        val verified = VerifiedAnswer(
            questionId = record.questionId,
            providerId = record.providerName,
            modelId = record.modelName,
            selectedChoiceIds = record.selectedChoiceIds,
            answerText = record.answerText,
            explanation = record.explanation,
            confidence = record.confidence,
            requiresReview = record.verificationStatus != VerificationStatus.ELIGIBLE_FOR_AUTO,
            verificationStatus = record.verificationStatus,
            autoSelectionAllowed = record.verificationStatus == VerificationStatus.ELIGIBLE_FOR_AUTO,
            createdAt = record.createdAt
        )
        _uiState.update {
            it.copy(
                stage = AssistantStage.ANSWER_FOUND,
                detectedQuestion = detected,
                verifiedAnswer = verified,
                errorMessage = null,
                selectionOutcome = null
            )
        }
    }

    fun cancelActiveRequest() {
        activeAnalysisJob?.cancel()
        _uiState.update {
            it.copy(
                stage = if (it.isAiUnlocked) AssistantStage.IDLE else AssistantStage.LOCKED_NO_KEY,
                aiStatus = "Request cancelled"
            )
        }
    }

    fun triggerSelectionFromOverlay() {
        val question = _uiState.value.detectedQuestion ?: return
        val answer = _uiState.value.verifiedAnswer ?: return
        if (_uiState.value.selectionMode == SelectionMode.MANUAL) {
            markManualSelectionConfirmed()
            return
        }
        attemptAutoSelection(question, answer)
    }

    fun markManualSelectionConfirmed() {
        val ans = _uiState.value.verifiedAnswer ?: return
        _uiState.update {
            it.copy(
                stage = AssistantStage.COMPLETED,
                selectionOutcome = "Manual mode confirmed: select ${ans.answerText} in the quiz screen."
            )
        }
    }

    fun attemptAutoSelection(question: DetectedQuestion, answer: com.example.domain.model.VerifiedAnswer) {
        scope.launch {
            _uiState.update {
                it.copy(
                    stage = AssistantStage.SELECTING,
                    selectionOutcome = "Copying verified answer to clipboard..."
                )
            }
            when (val res = selectionCoordinator.executeAssistedCopyIfEligible(question, answer)) {
                is SelectionResult.VerifiedSuccess -> {
                    val prefs = preferencesRepository.preferencesFlow.first()
                    feedbackEngine.playAnswerCopied(prefs)
                    _uiState.update {
                        it.copy(
                            stage = AssistantStage.COMPLETED,
                            selectionOutcome = res.message
                        )
                    }
                }
                is SelectionResult.FallbackToManual -> {
                    _uiState.update {
                        it.copy(
                            stage = AssistantStage.AWAITING_CONFIRMATION,
                            selectionOutcome = "Manual mode: ${res.reason}"
                        )
                    }
                }
            }
        }
    }

    private suspend fun runPipelineOnBitmap(bitmap: Bitmap, forceRescan: Boolean) {
        val prefs = preferencesRepository.preferencesFlow.first()
        val ocrResult = ocrManager.analyzeBitmap(
            bitmap = bitmap,
            forceRescan = forceRescan,
            scanZone = prefs.scanZone,
            zoomFactor = prefs.scanZoomFactor
        )

        val question = when (ocrResult) {
            is OcrPipelineResult.Failed -> {
                _uiState.update {
                    it.copy(
                        stage = AssistantStage.ERROR,
                        ocrStatus = "OCR error",
                        errorMessage = ocrResult.message
                    )
                }
                return
            }

            is OcrPipelineResult.UnchangedScreen -> {
                _uiState.update {
                    it.copy(
                        stage = if (it.verifiedAnswer != null) AssistantStage.ANSWER_FOUND else AssistantStage.IDLE,
                        ocrStatus = "Screen unchanged — reusing previous OCR detection (tap Retry to force)."
                    )
                }
                return
            }

            is OcrPipelineResult.Detected -> ocrResult.question
        }

        val savedPath = if (prefs.saveImageHistory) saveOptInScreenshot(bitmap, question.id) else null
        val imageBytes = if (prefs.includeImageInput) {
            ImagePreprocessor.compressForAi(bitmap, scanZone = prefs.scanZone)
        } else {
            null
        }
        val zoneSummary = if (prefs.scanZone.enabled) "Zone" else "Full"

        _uiState.update {
            it.copy(
                detectedQuestion = question,
                verifiedAnswer = null,
                lastImagePath = savedPath,
                ocrStatus = "Detected ${question.questionType.displayName} • ${question.choices.size} choices • $zoneSummary ${"%.1f".format(prefs.scanZoomFactor)}x • OCR ${(question.ocrConfidence * 100).toInt()}%"
            )
        }

        if (question.isIncomplete) {
            _uiState.update {
                it.copy(
                    stage = AssistantStage.AWAITING_CONFIRMATION,
                    aiStatus = "Incomplete question detected",
                    errorMessage = question.incompletenessReason ?: "Question or choices appear incomplete. Reposition and rescan."
                )
            }
            return
        }

        runAiAndVerification(
            question = question,
            imageBytes = imageBytes,
            savedScreenshotPath = savedPath,
            bypassCache = forceRescan
        )
    }

    private suspend fun runAiAndVerification(
        question: DetectedQuestion,
        imageBytes: ByteArray?,
        savedScreenshotPath: String?,
        bypassCache: Boolean
    ) {
        val prefs = preferencesRepository.preferencesFlow.first()

        // Enforce BYOK API key lock for AI solving while keeping OCR unlocked!
        if (!aiProviderManager.isProviderUnlocked(prefs.activeProvider)) {
            _uiState.update {
                it.copy(
                    stage = AssistantStage.LOCKED_NO_KEY,
                    detectedQuestion = question,
                    verifiedAnswer = null,
                    aiStatus = "Locked — ${prefs.activeProvider.displayName} API key required",
                    errorMessage = "OCR succeeded, but AI solving is locked. Add your ${prefs.activeProvider.displayName} API key in Settings to unlock AI answering."
                )
            }
            return
        }

        _uiState.update {
            it.copy(
                stage = AssistantStage.PROCESSING,
                detectedQuestion = question,
                aiStatus = "Querying ${prefs.activeProvider.displayName} (${prefs.activeModelId})...",
                errorMessage = null
            )
        }

        try {
            val aiResult = aiProviderManager.solveQuestion(
                question = question,
                prefs = prefs,
                imageBytes = imageBytes,
                bypassCache = bypassCache
            )

            aiResult.fold(
                onSuccess = { rawAnswer ->
                    val verified = verificationEngine.verify(
                        question = question,
                        aiAnswer = rawAnswer,
                        providerType = prefs.activeProvider,
                        modelId = prefs.activeModelId,
                        currentScreenFingerprint = question.fingerprint
                    )

                    historyRepository.saveAnalysis(
                        question = question,
                        answer = verified,
                        selectionMode = prefs.selectionMode,
                        sessionId = activeSessionId,
                        screenshotPath = savedScreenshotPath
                    )

                    val nextStage = when (verified.verificationStatus) {
                        VerificationStatus.ELIGIBLE_FOR_AUTO -> AssistantStage.ANSWER_FOUND
                        VerificationStatus.MANUAL_CONFIRMATION_REQUIRED -> AssistantStage.AWAITING_CONFIRMATION
                        VerificationStatus.RESCAN_REQUIRED,
                        VerificationStatus.INVALID_AI_RESPONSE,
                        VerificationStatus.QUESTION_CHANGED,
                        VerificationStatus.INCOMPLETE_QUESTION -> AssistantStage.AWAITING_CONFIRMATION
                    }

                    _uiState.update {
                        it.copy(
                            stage = nextStage,
                            verifiedAnswer = verified,
                            aiStatus = "${verified.verificationStatus.displayName} • ${rawAnswer.latencyMs}ms",
                            totalRequestsThisSession = it.totalRequestsThisSession + 1,
                            totalTokensThisSession = it.totalTokensThisSession + rawAnswer.promptTokens + rawAnswer.completionTokens,
                            errorMessage = if (verified.verificationStatus == VerificationStatus.INVALID_AI_RESPONSE) {
                                verified.verificationNotes.firstOrNull()
                            } else {
                                null
                            }
                        )
                    }

                    feedbackEngine.playAnswerReceived(prefs, highConfidence = verified.autoSelectionAllowed)

                    if (prefs.selectionMode == SelectionMode.AUTO && verified.autoSelectionAllowed) {
                        attemptAutoSelection(question, verified)
                    }
                },
                onFailure = { err ->
                    val aiErr = err as? AIError
                    feedbackEngine.playError(prefs)
                    _uiState.update {
                        it.copy(
                            stage = if (aiErr is AIError.ApiKeyMissing) AssistantStage.LOCKED_NO_KEY else AssistantStage.ERROR,
                            aiStatus = "AI request failed",
                            errorMessage = aiErr?.userMessage ?: err.localizedMessage ?: "Unknown AI error."
                        )
                    }
                }
            )
        } catch (e: CancellationException) {
            throw e
        }
    }

    private suspend fun saveOptInScreenshot(bitmap: Bitmap, questionId: String): String? =
        withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(context.filesDir, "screenshots").apply { mkdirs() }
                val outFile = File(dir, "$questionId.jpg")
                FileOutputStream(outFile).use { fos ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 75, fos)
                }
                outFile.absolutePath
            }.getOrNull()
        }

    private data class QuadState(
        val prefs: AstraPreferences,
        val isAiUnlocked: Boolean,
        val captureActive: Boolean,
        val capturePaused: Boolean,
        val overlayRunning: Boolean,
        val captureError: String?
    )
}
