package com.example.ai

import android.util.Base64
import com.example.domain.model.AIAnswer
import com.example.domain.model.AIError
import com.example.domain.model.AIModelInfo
import com.example.domain.model.AIProviderType
import com.example.domain.model.ModelTier
import com.example.domain.model.QuestionRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException

/**
 * OpenAI and Custom OpenAI-Compatible API adapter.
 */
open class OpenAICompatibleProvider(
    override val providerType: AIProviderType = AIProviderType.OPENAI,
    private val client: OkHttpClient = SafeHttpClientFactory.create()
) : AIProvider {

    override suspend fun listSupportedModels(
        apiKey: String,
        baseUrl: String
    ): Result<List<AIModelInfo>> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext Result.failure(AIError.ApiKeyMissing(providerType))
        }
        runCatching {
            val cleanBase = SafeHttpClientFactory.validateHttpsBaseUrl(baseUrl)
            val request = Request.Builder()
                .url("$cleanBase/models")
                .header("Authorization", "Bearer $apiKey")
                .get()
                .build()

            client.executeCancellable(request).use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw mapHttpError(response.code, response.header("Retry-After"), body)
                }
                val data = JSONObject(body).optJSONArray("data") ?: JSONArray()
                val models = mutableListOf<AIModelInfo>()
                for (i in 0 until data.length()) {
                    val item = data.optJSONObject(i) ?: continue
                    val id = item.optString("id").trim()
                    if (id.isEmpty()) continue
                    if (providerType == AIProviderType.OPENAI &&
                        !(id.startsWith("gpt-") || id.startsWith("o1") || id.startsWith("o3") || id.startsWith("o4"))
                    ) {
                        continue
                    }
                    models.add(
                        AIModelInfo(
                            id = id,
                            displayName = id,
                            providerType = providerType,
                            supportsVision = id.contains("4o") || id.contains("vision"),
                            supportsThinking = id.startsWith("o"),
                            tier = when {
                                id.contains("mini") || id.contains("nano") -> ModelTier.FAST_LOW_LATENCY
                                id.startsWith("o") -> ModelTier.HIGH_THINKING
                                else -> ModelTier.BALANCED
                            }
                        )
                    )
                }
                models.sortedBy { it.id }
            }
        }
    }

    override suspend fun testConnection(
        apiKey: String,
        modelId: String,
        baseUrl: String
    ): Result<String> = listSupportedModels(apiKey, baseUrl).map { list ->
        "Connected to ${providerType.displayName}. Discovered ${list.size} available models."
    }

    override suspend fun solveQuestion(
        request: QuestionRequest,
        apiKey: String,
        modelId: String,
        baseUrl: String
    ): Result<AIAnswer> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext Result.failure(AIError.ApiKeyMissing(providerType))
        }
        val started = System.currentTimeMillis()
        runCatching {
            val cleanBase = SafeHttpClientFactory.validateHttpsBaseUrl(baseUrl)
            val userContent: Any = if (request.imageBytes != null && request.imageBytes.isNotEmpty()) {
                val b64 = Base64.encodeToString(request.imageBytes, Base64.NO_WRAP)
                JSONArray()
                    .put(JSONObject().put("type", "text").put("text", AstraPromptBuilder.buildUserPrompt(request)))
                    .put(
                        JSONObject()
                            .put("type", "image_url")
                            .put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$b64"))
                    )
            } else {
                AstraPromptBuilder.buildUserPrompt(request)
            }

            val payload = JSONObject()
                .put("model", modelId.ifBlank { providerType.defaultModel })
                .put("temperature", 0.1)
                .put("response_format", JSONObject().put("type", "json_object"))
                .put(
                    "messages",
                    JSONArray()
                        .put(
                            JSONObject()
                                .put("role", "system")
                                .put("content", AstraPromptBuilder.buildSystemInstruction(request.language))
                        )
                        .put(
                            JSONObject()
                                .put("role", "user")
                                .put("content", userContent)
                        )
                )

            val httpReq = Request.Builder()
                .url("$cleanBase/chat/completions")
                .header("Authorization", "Bearer $apiKey")
                .header("Content-Type", "application/json")
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()

            client.executeCancellable(httpReq).use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw mapHttpError(response.code, response.header("Retry-After"), body)
                }
                val root = JSONObject(body)
                val choices = root.optJSONArray("choices")
                val content = choices?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
                    .orEmpty()
                val usage = root.optJSONObject("usage")
                AIResponseParser.parseStructuredAnswer(
                    rawContent = content,
                    fallbackQuestionId = request.questionId,
                    promptTokens = usage?.optInt("prompt_tokens", 0) ?: 0,
                    completionTokens = usage?.optInt("completion_tokens", 0) ?: 0,
                    latencyMs = System.currentTimeMillis() - started
                ).getOrThrow()
            }
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = {
                val mapped = when (it) {
                    is AIError -> it
                    is SocketTimeoutException -> AIError.Timeout()
                    is IOException -> AIError.NetworkFailure(it.localizedMessage ?: "Network error")
                    else -> AIError.NetworkFailure(it.localizedMessage ?: "Provider failure")
                }
                Result.failure(mapped)
            }
        )
    }

    private fun mapHttpError(code: Int, retryAfter: String?, body: String): AIError {
        val message = runCatching {
            JSONObject(body).optJSONObject("error")?.optString("message").orEmpty()
        }.getOrDefault("").ifBlank { body.take(180) }
        return when (code) {
            401, 403 -> AIError.InvalidApiKey(providerType)
            429 -> AIError.RateLimited(retryAfter?.toLongOrNull())
            else -> AIError.ProviderUnavailable(code, message)
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}

class CustomProvider(
    client: OkHttpClient = SafeHttpClientFactory.create()
) : OpenAICompatibleProvider(AIProviderType.CUSTOM, client)

/**
 * Anthropic Claude Messages API adapter using user's Keystore-protected API key.
 */
class ClaudeProvider(
    private val client: OkHttpClient = SafeHttpClientFactory.create()
) : AIProvider {

    override val providerType: AIProviderType = AIProviderType.CLAUDE

    override suspend fun listSupportedModels(
        apiKey: String,
        baseUrl: String
    ): Result<List<AIModelInfo>> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext Result.failure(AIError.ApiKeyMissing(AIProviderType.CLAUDE))
        }
        runCatching {
            val cleanBase = SafeHttpClientFactory.validateHttpsBaseUrl(baseUrl)
            val request = Request.Builder()
                .url("$cleanBase/models")
                .header("x-api-key", apiKey)
                .header("anthropic-version", ANTHROPIC_VERSION)
                .get()
                .build()

            client.executeCancellable(request).use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw mapHttpError(response.code, response.header("Retry-After"), body)
                }
                val data = JSONObject(body).optJSONArray("data") ?: JSONArray()
                val models = mutableListOf<AIModelInfo>()
                for (i in 0 until data.length()) {
                    val item = data.optJSONObject(i) ?: continue
                    val id = item.optString("id").trim()
                    if (id.isEmpty()) continue
                    models.add(
                        AIModelInfo(
                            id = id,
                            displayName = item.optString("display_name").ifBlank { id },
                            providerType = AIProviderType.CLAUDE,
                            supportsVision = true,
                            supportsThinking = id.contains("3-7") || id.contains("4"),
                            tier = if (id.contains("haiku")) ModelTier.FAST_LOW_LATENCY else ModelTier.BALANCED
                        )
                    )
                }
                models
            }
        }
    }

    override suspend fun testConnection(
        apiKey: String,
        modelId: String,
        baseUrl: String
    ): Result<String> = listSupportedModels(apiKey, baseUrl).map { list ->
        "Connected to Anthropic Claude. Discovered ${list.size} available models."
    }

    override suspend fun solveQuestion(
        request: QuestionRequest,
        apiKey: String,
        modelId: String,
        baseUrl: String
    ): Result<AIAnswer> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext Result.failure(AIError.ApiKeyMissing(AIProviderType.CLAUDE))
        }
        val started = System.currentTimeMillis()
        runCatching {
            val cleanBase = SafeHttpClientFactory.validateHttpsBaseUrl(baseUrl)
            val contentArray = JSONArray().apply {
                if (request.imageBytes != null && request.imageBytes.isNotEmpty()) {
                    put(
                        JSONObject()
                            .put("type", "image")
                            .put(
                                "source",
                                JSONObject()
                                    .put("type", "base64")
                                    .put("media_type", "image/jpeg")
                                    .put("data", Base64.encodeToString(request.imageBytes, Base64.NO_WRAP))
                            )
                    )
                }
                put(JSONObject().put("type", "text").put("text", AstraPromptBuilder.buildUserPrompt(request)))
            }

            val payload = JSONObject()
                .put("model", modelId.ifBlank { AIProviderType.CLAUDE.defaultModel })
                .put("max_tokens", 1024)
                .put("system", AstraPromptBuilder.buildSystemInstruction(request.language))
                .put(
                    "messages",
                    JSONArray().put(
                        JSONObject()
                            .put("role", "user")
                            .put("content", contentArray)
                    )
                )

            val httpReq = Request.Builder()
                .url("$cleanBase/messages")
                .header("x-api-key", apiKey)
                .header("anthropic-version", ANTHROPIC_VERSION)
                .header("Content-Type", "application/json")
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()

            client.executeCancellable(httpReq).use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw mapHttpError(response.code, response.header("Retry-After"), body)
                }
                val root = JSONObject(body)
                val blocks = root.optJSONArray("content")
                val sb = StringBuilder()
                if (blocks != null) {
                    for (i in 0 until blocks.length()) {
                        val b = blocks.optJSONObject(i) ?: continue
                        if (b.optString("type") == "text") sb.append(b.optString("text"))
                    }
                }
                val usage = root.optJSONObject("usage")
                AIResponseParser.parseStructuredAnswer(
                    rawContent = sb.toString(),
                    fallbackQuestionId = request.questionId,
                    promptTokens = usage?.optInt("input_tokens", 0) ?: 0,
                    completionTokens = usage?.optInt("output_tokens", 0) ?: 0,
                    latencyMs = System.currentTimeMillis() - started
                ).getOrThrow()
            }
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = {
                val mapped = when (it) {
                    is AIError -> it
                    is SocketTimeoutException -> AIError.Timeout()
                    is IOException -> AIError.NetworkFailure(it.localizedMessage ?: "Network error")
                    else -> AIError.NetworkFailure(it.localizedMessage ?: "Claude failure")
                }
                Result.failure(mapped)
            }
        )
    }

    private fun mapHttpError(code: Int, retryAfter: String?, body: String): AIError {
        val message = runCatching {
            JSONObject(body).optJSONObject("error")?.optString("message").orEmpty()
        }.getOrDefault("").ifBlank { body.take(180) }
        return when (code) {
            401, 403 -> AIError.InvalidApiKey(AIProviderType.CLAUDE)
            429 -> AIError.RateLimited(retryAfter?.toLongOrNull())
            else -> AIError.ProviderUnavailable(code, message)
        }
    }

    companion object {
        private const val ANTHROPIC_VERSION = "2023-06-01"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
