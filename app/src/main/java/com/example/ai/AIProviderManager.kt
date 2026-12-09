package com.example.ai

import com.example.core.security.CredentialVault
import com.example.core.security.SensitiveDataRedactor
import com.example.data.preferences.AstraPreferences
import com.example.data.repository.AIProviderRepository
import com.example.domain.model.AIAnswer
import com.example.domain.model.AIError
import com.example.domain.model.AIModelInfo
import com.example.domain.model.AIProviderType
import com.example.domain.model.DetectedQuestion
import com.example.domain.model.QuestionRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * Provider-independent AI orchestrator enforcing BYOK API key locking,
 * dynamic model discovery for the user's own API key, request deduplication,
 * PII redaction, and usage tracking.
 */
class AIProviderManager(
    private val credentialVault: CredentialVault,
    private val providerRepository: AIProviderRepository,
    providers: List<AIProvider> = listOf(
        GeminiProvider(),
        OpenAICompatibleProvider(AIProviderType.OPENAI),
        ClaudeProvider(),
        CustomProvider()
    )
) {
    private val providerMap: Map<AIProviderType, AIProvider> = providers.associateBy { it.providerType }
    private val responseCache = ConcurrentHashMap<String, AIAnswer>()

    private val _discoveredModels = MutableStateFlow<Map<AIProviderType, List<AIModelInfo>>>(
        mapOf(AIProviderType.GEMINI to GeminiProvider.defaultCuratedGeminiModels())
    )
    val discoveredModels: StateFlow<Map<AIProviderType, List<AIModelInfo>>> = _discoveredModels.asStateFlow()

    fun isProviderUnlocked(providerType: AIProviderType): Boolean =
        credentialVault.hasApiKey(providerType.id)

    fun resolveBaseUrl(providerType: AIProviderType, prefs: AstraPreferences): String =
        if (providerType == AIProviderType.CUSTOM) prefs.customBaseUrl.ifBlank { providerType.defaultBaseUrl }
        else providerType.defaultBaseUrl

    suspend fun fetchSupportedModels(
        providerType: AIProviderType,
        prefs: AstraPreferences
    ): Result<List<AIModelInfo>> {
        val apiKey = credentialVault.getApiKey(providerType.id)
            ?: return Result.failure(AIError.ApiKeyMissing(providerType))
        val provider = providerMap[providerType]
            ?: return Result.failure(AIError.NetworkFailure("Provider adapter not registered."))
        val baseUrl = resolveBaseUrl(providerType, prefs)

        return provider.listSupportedModels(apiKey, baseUrl).onSuccess { list ->
            if (list.isNotEmpty()) {
                _discoveredModels.value = _discoveredModels.value + (providerType to list)
            }
        }
    }

    suspend fun testConnection(
        providerType: AIProviderType,
        modelId: String,
        prefs: AstraPreferences
    ): Result<String> {
        val apiKey = credentialVault.getApiKey(providerType.id)
            ?: return Result.failure(AIError.ApiKeyMissing(providerType))
        val provider = providerMap[providerType]
            ?: return Result.failure(AIError.NetworkFailure("Provider adapter not registered."))
        val baseUrl = resolveBaseUrl(providerType, prefs)

        // Also refresh discovered models on successful connection test!
        val modelsRes = provider.listSupportedModels(apiKey, baseUrl)
        modelsRes.onSuccess { list ->
            if (list.isNotEmpty()) {
                _discoveredModels.value = _discoveredModels.value + (providerType to list)
            }
        }
        return provider.testConnection(apiKey, modelId, baseUrl)
    }

    suspend fun solveQuestion(
        question: DetectedQuestion,
        prefs: AstraPreferences,
        imageBytes: ByteArray? = null,
        bypassCache: Boolean = false
    ): Result<AIAnswer> {
        val providerType = prefs.activeProvider
        val apiKey = credentialVault.getApiKey(providerType.id)
            ?: return Result.failure(AIError.ApiKeyMissing(providerType))

        val provider = providerMap[providerType]
            ?: return Result.failure(AIError.NetworkFailure("Unsupported provider."))

        val modelId = prefs.activeModelId
        val cacheKey = "${providerType.id}:$modelId:${prefs.highThinkingEnabled}:${question.fingerprint}"
        if (!bypassCache && question.fingerprint.isNotBlank()) {
            responseCache[cacheKey]?.let { cached ->
                return Result.success(cached.copy(questionId = question.id))
            }
        }

        val sanitizedQuestion = SensitiveDataRedactor.redactForAiSubmission(
            question.questionText,
            enabled = prefs.redactSensitiveData
        )
        val sanitizedChoices = question.choices.map { choice ->
            choice.copy(
                text = SensitiveDataRedactor.redactForAiSubmission(
                    choice.text,
                    enabled = prefs.redactSensitiveData
                )
            )
        }

        val request = QuestionRequest(
            questionId = question.id,
            questionText = sanitizedQuestion,
            choices = sanitizedChoices,
            questionType = question.questionType,
            language = prefs.defaultLanguage,
            ocrConfidence = question.ocrConfidence,
            imageBytes = if (prefs.includeImageInput) imageBytes else null,
            highThinking = prefs.highThinkingEnabled
        )

        val result = provider.solveQuestion(
            request = request,
            apiKey = apiKey,
            modelId = modelId,
            baseUrl = resolveBaseUrl(providerType, prefs)
        )

        result.onSuccess { answer ->
            if (question.fingerprint.isNotBlank()) {
                responseCache[cacheKey] = answer
            }
            val totalTokens = (answer.promptTokens + answer.completionTokens).coerceAtLeast(0)
            providerRepository.recordUsage(providerType, totalTokens)
        }
        return result
    }

    fun clearCache() {
        responseCache.clear()
    }
}
