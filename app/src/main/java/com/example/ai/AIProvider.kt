package com.example.ai

import com.example.domain.model.AIAnswer
import com.example.domain.model.AIError
import com.example.domain.model.AIModelInfo
import com.example.domain.model.AIProviderType
import com.example.domain.model.QuestionRequest
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import java.util.concurrent.TimeUnit

interface AIProvider {
    val providerType: AIProviderType

    suspend fun listSupportedModels(
        apiKey: String,
        baseUrl: String = providerType.defaultBaseUrl
    ): Result<List<AIModelInfo>>

    suspend fun testConnection(
        apiKey: String,
        modelId: String,
        baseUrl: String = providerType.defaultBaseUrl
    ): Result<String>

    suspend fun solveQuestion(
        request: QuestionRequest,
        apiKey: String,
        modelId: String,
        baseUrl: String = providerType.defaultBaseUrl
    ): Result<AIAnswer>
}

object AstraPromptBuilder {
    fun buildSystemInstruction(language: String): String = """
        You are ASTRA AI ANSWER, a precise academic and quiz question analyzer.
        You must respond ONLY with a single raw JSON object (no markdown fences, no commentary).
        Required JSON schema:
        {
          "question_id": "string matching the provided question_id",
          "selected_choice_ids": ["exact IDs from the provided choices list, e.g. \"A\""],
          "answer_text": "concise exact answer text",
          "explanation": "clear, concise explanation in $language",
          "confidence": 0.0 to 1.0 float estimate,
          "requires_review": boolean (true if ambiguous, truncated, or missing visual context)
        }
        Rules:
        - NEVER invent choice IDs that are not in the provided choices list.
        - For SINGLE_CHOICE or TRUE_FALSE, return exactly one choice ID in selected_choice_ids.
        - For MULTIPLE_CHOICE, return all correct choice IDs from the provided list.
        - For FILL_IN_THE_BLANK or open questions with no choices, return an empty selected_choice_ids array and place the exact answer in answer_text.
        - If the question is incomplete, ambiguous, or uncertain, lower confidence below 0.70 and set requires_review to true.
    """.trimIndent()

    fun buildUserPrompt(request: QuestionRequest): String {
        val sb = StringBuilder()
        sb.appendLine("question_id: ${request.questionId}")
        sb.appendLine("question_type: ${request.questionType.name}")
        sb.appendLine("language: ${request.language}")
        sb.appendLine("ocr_confidence: ${"%.2f".format(request.ocrConfidence)}")
        sb.appendLine()
        sb.appendLine("QUESTION:")
        sb.appendLine(request.questionText)
        sb.appendLine()
        if (request.choices.isNotEmpty()) {
            sb.appendLine("CHOICES (use ONLY these exact IDs in selected_choice_ids):")
            request.choices.forEach { choice ->
                sb.appendLine("- id=\"${choice.id}\" label=\"${choice.label}\": ${choice.text}")
            }
        } else {
            sb.appendLine("CHOICES: None detected (provide direct answer_text and empty selected_choice_ids).")
        }
        return sb.toString()
    }
}

object SafeHttpClientFactory {
    fun create(timeoutSeconds: Long = 35L): OkHttpClient {
        val logger = HttpLoggingInterceptor { /* Never log raw secrets or screen content */ }.apply {
            level = HttpLoggingInterceptor.Level.NONE
            redactHeader("Authorization")
            redactHeader("x-goog-api-key")
            redactHeader("x-api-key")
        }
        return OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(timeoutSeconds, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .addInterceptor(logger)
            .build()
    }

    fun validateHttpsBaseUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (!trimmed.startsWith("https://", ignoreCase = true)) {
            throw AIError.NetworkFailure("Only HTTPS endpoints are permitted for API requests.")
        }
        return trimmed
    }
}
