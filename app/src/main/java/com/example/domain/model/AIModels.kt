package com.example.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class AIProviderType(
    val id: String,
    val displayName: String,
    val defaultBaseUrl: String,
    val defaultModel: String,
    val keyHint: String
) {
    GEMINI(
        id = "gemini",
        displayName = "Google Gemini",
        defaultBaseUrl = "https://generativelanguage.googleapis.com",
        defaultModel = "gemini-3.1-flash-lite",
        keyHint = "Enter your Gemini API key from Google AI Studio"
    ),
    OPENAI(
        id = "openai",
        displayName = "OpenAI",
        defaultBaseUrl = "https://api.openai.com/v1",
        defaultModel = "gpt-4o-mini",
        keyHint = "Enter your OpenAI API key (sk-...)"
    ),
    CLAUDE(
        id = "claude",
        displayName = "Anthropic Claude",
        defaultBaseUrl = "https://api.anthropic.com/v1",
        defaultModel = "claude-3-5-sonnet-latest",
        keyHint = "Enter your Anthropic API key (sk-ant-...)"
    ),
    CUSTOM(
        id = "custom",
        displayName = "Custom Compatible API",
        defaultBaseUrl = "https://api.example.com/v1",
        defaultModel = "custom-model",
        keyHint = "Enter your Bearer API key for your HTTPS endpoint"
    );

    companion object {
        fun fromId(id: String): AIProviderType =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: GEMINI
    }
}

@Serializable
enum class ModelTier(val label: String) {
    FAST_LOW_LATENCY("Low Latency"),
    HIGH_THINKING("High Thinking"),
    BALANCED("Balanced"),
    CUSTOM("Custom")
}

@Serializable
data class AIModelInfo(
    val id: String,
    val displayName: String,
    val providerType: AIProviderType,
    val description: String = "",
    val supportsVision: Boolean = true,
    val supportsThinking: Boolean = false,
    val inputTokenLimit: Int? = null,
    val outputTokenLimit: Int? = null,
    val tier: ModelTier = ModelTier.BALANCED
)

data class ProviderConfiguration(
    val providerType: AIProviderType,
    val modelId: String,
    val baseUrl: String,
    val hasApiKey: Boolean,
    val highThinkingEnabled: Boolean = false,
    val includeImageInput: Boolean = false,
    val timeoutSeconds: Long = 35L
)

data class QuestionRequest(
    val questionId: String,
    val questionText: String,
    val choices: List<AnswerChoice>,
    val questionType: QuestionType,
    val language: String,
    val ocrConfidence: Float,
    val imageBytes: ByteArray? = null,
    val highThinking: Boolean = false
)

@Serializable
data class AIAnswer(
    val questionId: String,
    val selectedChoiceIds: List<String>,
    val answerText: String,
    val explanation: String,
    val confidence: Float,
    val requiresReview: Boolean,
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val latencyMs: Long = 0L
)

sealed class AIError(val userMessage: String, val isRetryable: Boolean = false) : Exception(userMessage) {
    class ApiKeyMissing(val providerType: AIProviderType) : AIError(
        "AI solving is locked. Add your ${providerType.displayName} API key in Settings to unlock AI features.",
        isRetryable = false
    )
    class InvalidApiKey(val providerType: AIProviderType) : AIError(
        "Your ${providerType.displayName} API key was rejected (401/403). Verify it in Settings.",
        isRetryable = false
    )
    class RateLimited(val retryAfterSeconds: Long?) : AIError(
        if (retryAfterSeconds != null) "Rate limit reached. Please wait ${retryAfterSeconds}s and retry."
        else "Provider rate limit reached (429). Wait a moment or switch providers.",
        isRetryable = true
    )
    class NetworkFailure(detail: String) : AIError("Network error: $detail", isRetryable = true)
    class Timeout : AIError("AI request timed out. Try a lower-latency model or retry.", isRetryable = true)
    class MalformedResponse(detail: String) : AIError("AI returned an invalid structured response: $detail", isRetryable = true)
    class ProviderUnavailable(code: Int, detail: String) : AIError("Provider returned HTTP $code: $detail", isRetryable = code >= 500)
}

enum class AssistantStage(val label: String, val overlayMessage: String) {
    IDLE("Ready", "ASTRA ready"),
    LOCKED_NO_KEY("AI Locked", "Add API key in Settings"),
    SCANNING("Scanning", "Reading screen..."),
    PROCESSING("Processing", "AI analyzing..."),
    ANSWER_FOUND("Answer Found", "Verified recommendation"),
    AWAITING_CONFIRMATION("Needs Review", "Manual review required"),
    SELECTING("Selecting", "Attempting accessibility click..."),
    COMPLETED("Completed", "Selection verified"),
    ERROR("Error", "Action required")
}

data class AssistantUiState(
    val stage: AssistantStage = AssistantStage.IDLE,
    val isCaptureActive: Boolean = false,
    val isCapturePaused: Boolean = false,
    val isOverlayActive: Boolean = false,
    val selectionMode: SelectionMode = SelectionMode.MANUAL,
    val isAiUnlocked: Boolean = false,
    val activeProvider: AIProviderType = AIProviderType.GEMINI,
    val activeModelId: String = AIProviderType.GEMINI.defaultModel,
    val ocrStatus: String = "Waiting for capture or screenshot import",
    val aiStatus: String = "Idle",
    val detectedQuestion: DetectedQuestion? = null,
    val verifiedAnswer: VerifiedAnswer? = null,
    val selectionOutcome: String? = null,
    val errorMessage: String? = null,
    val lastImagePath: String? = null,
    val totalRequestsThisSession: Int = 0,
    val totalTokensThisSession: Int = 0
)

data class ReleaseInfo(
    val tagName: String,
    val versionCode: Int,
    val versionName: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val apkDownloadUrl: String?,
    val apkFileName: String?,
    val apkSizeBytes: Long = 0L
)

sealed interface UpdateCheckState {
    data object Idle : UpdateCheckState
    data object Checking : UpdateCheckState
    data class UpToDate(val currentVersionName: String, val currentVersionCode: Int) : UpdateCheckState
    data class UpdateAvailable(
        val currentVersionName: String,
        val currentVersionCode: Int,
        val release: ReleaseInfo
    ) : UpdateCheckState
    data class Downloading(val progressPercent: Int) : UpdateCheckState
    data class ReadyToInstall(val filePath: String, val signatureVerified: Boolean, val detail: String) : UpdateCheckState
    data class Error(val message: String) : UpdateCheckState
}
