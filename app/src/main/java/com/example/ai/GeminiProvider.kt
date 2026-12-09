package com.example.ai

import android.util.Base64
import com.example.domain.model.AIAnswer
import com.example.domain.model.AIError
import com.example.domain.model.AIModelInfo
import com.example.domain.model.AIProviderType
import com.example.domain.model.ModelTier
import com.example.domain.model.QuestionRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Google Gemini BYOK provider using the user's own Keystore-protected Gemini API key.
 * - Authenticates via `x-goog-api-key` header (never query string URL).
 * - Dynamically discovers all models supported by the user's key via `GET /v1beta/models`.
 * - Supports low-latency responses (`gemini-3.1-flash-lite`) and high-thinking reasoning
 *   (`gemini-4-carbon` with `thinkingLevel: "HIGH"` and no `maxOutputTokens`).
 */
class GeminiProvider(
    private val client: OkHttpClient = SafeHttpClientFactory.create()
) : AIProvider {

    override val providerType: AIProviderType = AIProviderType.GEMINI

    override suspend fun listSupportedModels(
        apiKey: String,
        baseUrl: String
    ): Result<List<AIModelInfo>> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext Result.failure(AIError.ApiKeyMissing(AIProviderType.GEMINI))
        }
        runCatching {
            val cleanBase = SafeHttpClientFactory.validateHttpsBaseUrl(baseUrl)
            val request = Request.Builder()
                .url("$cleanBase/v1beta/models?pageSize=100")
                .header("x-goog-api-key", apiKey)
                .get()
                .build()

            client.executeCancellable(request).use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw mapHttpError(response.code, response.header("Retry-After"), body)
                }
                parseModelsList(body)
            }
        }
    }

    override suspend fun testConnection(
        apiKey: String,
        modelId: String,
        baseUrl: String
    ): Result<String> {
        val modelsResult = listSupportedModels(apiKey, baseUrl)
        return modelsResult.map { models ->
            val cleanModel = modelId.removePrefix("models/")
            val found = models.any { it.id.equals(cleanModel, ignoreCase = true) }
            if (found) {
                "Connected! Found ${models.size} supported models. '$cleanModel' is available on your key."
            } else {
                "Key verified (${models.size} models discovered). Select a supported model from the list below."
            }
        }
    }

    override suspend fun solveQuestion(
        request: QuestionRequest,
        apiKey: String,
        modelId: String,
        baseUrl: String
    ): Result<AIAnswer> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext Result.failure(AIError.ApiKeyMissing(AIProviderType.GEMINI))
        }
        val started = System.currentTimeMillis()
        runCatching {
            val cleanBase = SafeHttpClientFactory.validateHttpsBaseUrl(baseUrl)
            val cleanModel = modelId.removePrefix("models/").ifBlank { AIProviderType.GEMINI.defaultModel }
            val payload = buildGenerateContentPayload(request, cleanModel)

            val httpReq = Request.Builder()
                .url("$cleanBase/v1beta/models/$cleanModel:generateContent")
                .header("x-goog-api-key", apiKey)
                .header("Content-Type", "application/json")
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()

            client.executeCancellable(httpReq).use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw mapHttpError(response.code, response.header("Retry-After"), body)
                }
                val root = JSONObject(body)
                val candidates = root.optJSONArray("candidates")
                val firstCandidate = candidates?.optJSONObject(0)
                    ?: throw AIError.MalformedResponse("Gemini returned no candidates.")
                val parts = firstCandidate.optJSONObject("content")?.optJSONArray("parts")
                    ?: throw AIError.MalformedResponse("Gemini candidate contained no parts.")

                val textBuilder = StringBuilder()
                for (i in 0 until parts.length()) {
                    val part = parts.optJSONObject(i) ?: continue
                    if (!part.optBoolean("thought", false)) {
                        val txt = part.optString("text")
                        if (txt.isNotEmpty()) textBuilder.append(txt)
                    }
                }

                val usage = root.optJSONObject("usageMetadata")
                val promptTokens = usage?.optInt("promptTokenCount", 0) ?: 0
                val completionTokens = usage?.optInt("candidatesTokenCount", 0) ?: 0

                AIResponseParser.parseStructuredAnswer(
                    rawContent = textBuilder.toString(),
                    fallbackQuestionId = request.questionId,
                    promptTokens = promptTokens,
                    completionTokens = completionTokens,
                    latencyMs = System.currentTimeMillis() - started
                ).getOrThrow()
            }
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { Result.failure(mapThrowable(it)) }
        )
    }

    private fun buildGenerateContentPayload(request: QuestionRequest, modelId: String): JSONObject {
        val parts = JSONArray().apply {
            put(JSONObject().put("text", AstraPromptBuilder.buildUserPrompt(request)))
            if (request.imageBytes != null && request.imageBytes.isNotEmpty()) {
                val base64 = Base64.encodeToString(request.imageBytes, Base64.NO_WRAP)
                put(
                    JSONObject().put(
                        "inlineData",
                        JSONObject()
                            .put("mimeType", "image/jpeg")
                            .put("data", base64)
                    )
                )
            }
        }

        val responseSchema = JSONObject()
            .put("type", "OBJECT")
            .put(
                "properties",
                JSONObject()
                    .put("question_id", JSONObject().put("type", "STRING"))
                    .put(
                        "selected_choice_ids",
                        JSONObject()
                            .put("type", "ARRAY")
                            .put("items", JSONObject().put("type", "STRING"))
                    )
                    .put("answer_text", JSONObject().put("type", "STRING"))
                    .put("explanation", JSONObject().put("type", "STRING"))
                    .put("confidence", JSONObject().put("type", "NUMBER"))
                    .put("requires_review", JSONObject().put("type", "BOOLEAN"))
            )
            .put(
                "required",
                JSONArray(listOf("question_id", "selected_choice_ids", "answer_text", "explanation", "confidence", "requires_review"))
            )

        val generationConfig = JSONObject()
            .put("responseMimeType", "application/json")
            .put("responseSchema", responseSchema)

        val useHighThinking = request.highThinking || modelId.equals("gemini-4-carbon", ignoreCase = true)
        if (useHighThinking) {
            // For high thinking queries (such as gemini-4-carbon), enable HIGH thinking without setting maxOutputTokens.
            generationConfig.put(
                "thinkingConfig",
                JSONObject().put("thinkingLevel", "HIGH")
            )
        } else {
            generationConfig.put("temperature", 0.1)
        }

        return JSONObject()
            .put(
                "systemInstruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(
                        JSONObject().put("text", AstraPromptBuilder.buildSystemInstruction(request.language))
                    )
                )
            )
            .put(
                "contents",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put("parts", parts)
                )
            )
            .put("generationConfig", generationConfig)
    }

    internal fun parseModelsList(rawJson: String): List<AIModelInfo> {
        val root = JSONObject(rawJson)
        val array = root.optJSONArray("models") ?: return defaultCuratedGeminiModels()
        val parsed = mutableListOf<AIModelInfo>()

        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val methods = item.optJSONArray("supportedGenerationMethods")
            var supportsGenerate = false
            if (methods != null) {
                for (m in 0 until methods.length()) {
                    if (methods.optString(m) == "generateContent") {
                        supportsGenerate = true
                        break
                    }
                }
            }
            if (!supportsGenerate) continue

            val rawName = item.optString("name")
            val id = rawName.removePrefix("models/").trim()
            if (id.isEmpty() || id.contains("embedding", ignoreCase = true) || id.contains("aqa", ignoreCase = true)) {
                continue
            }
            val displayName = item.optString("displayName").ifBlank { id }
            val description = item.optString("description")
            val inputLimit = item.optInt("inputTokenLimit", 0).takeIf { it > 0 }
            val outputLimit = item.optInt("outputTokenLimit", 0).takeIf { it > 0 }

            val lower = id.lowercase()
            val tier = when {
                lower.contains("flash-lite") || lower.contains("lite") -> ModelTier.FAST_LOW_LATENCY
                lower.contains("carbon") || lower.contains("pro") || lower.contains("thinking") -> ModelTier.HIGH_THINKING
                else -> ModelTier.BALANCED
            }

            parsed.add(
                AIModelInfo(
                    id = id,
                    displayName = displayName,
                    providerType = AIProviderType.GEMINI,
                    description = description,
                    supportsVision = true,
                    supportsThinking = tier == ModelTier.HIGH_THINKING || lower.contains("gemini-3") || lower.contains("gemini-4") || lower.contains("gemini-2.5"),
                    inputTokenLimit = inputLimit,
                    outputTokenLimit = outputLimit,
                    tier = tier
                )
            )
        }
        return parsed.sortedWith(
            compareBy<AIModelInfo> {
                when {
                    it.id.contains("3.1-flash-lite", ignoreCase = true) -> 0
                    it.id.contains("4-carbon", ignoreCase = true) -> 1
                    it.tier == ModelTier.FAST_LOW_LATENCY -> 2
                    it.tier == ModelTier.BALANCED -> 3
                    else -> 4
                }
            }.thenByDescending { it.id }
        )
    }

    private fun mapHttpError(code: Int, retryAfter: String?, body: String): AIError {
        val message = runCatching {
            JSONObject(body).optJSONObject("error")?.optString("message").orEmpty()
        }.getOrDefault("").ifBlank { body.take(180) }

        return when (code) {
            401, 403 -> AIError.InvalidApiKey(AIProviderType.GEMINI)
            429 -> AIError.RateLimited(retryAfter?.toLongOrNull())
            else -> AIError.ProviderUnavailable(code, message.ifBlank { "Request failed" })
        }
    }

    private fun mapThrowable(t: Throwable): AIError = when (t) {
        is AIError -> t
        is SocketTimeoutException -> AIError.Timeout()
        is IOException -> AIError.NetworkFailure(t.localizedMessage ?: "Connection lost")
        else -> AIError.NetworkFailure(t.localizedMessage ?: "Unexpected AI error")
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun defaultCuratedGeminiModels(): List<AIModelInfo> = listOf(
            AIModelInfo(
                id = "gemini-3.1-flash-lite",
                displayName = "Gemini 3.1 Flash-Lite",
                providerType = AIProviderType.GEMINI,
                description = "Ultra-low-latency model for fast interactive question solving.",
                supportsVision = true,
                supportsThinking = true,
                tier = ModelTier.FAST_LOW_LATENCY
            ),
            AIModelInfo(
                id = "gemini-4-carbon",
                displayName = "Gemini 4 Carbon (High Thinking)",
                providerType = AIProviderType.GEMINI,
                description = "High-thinking reasoning model for complex math, STEM, and comprehension.",
                supportsVision = true,
                supportsThinking = true,
                tier = ModelTier.HIGH_THINKING
            )
        )
    }
}

internal suspend fun OkHttpClient.executeCancellable(request: Request): Response =
    suspendCancellableCoroutine { cont ->
        val call = newCall(request)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (!cont.isCancelled) cont.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                cont.resume(response)
            }
        })
    }
