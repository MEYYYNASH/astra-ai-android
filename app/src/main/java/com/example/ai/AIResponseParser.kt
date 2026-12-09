package com.example.ai

import com.example.domain.model.AIAnswer
import com.example.domain.model.AIError
import org.json.JSONArray
import org.json.JSONObject

/**
 * Strictly parses structured AI JSON payloads into domain AIAnswer instances.
 * Rejects malformed JSON or missing required fields rather than guessing.
 */
object AIResponseParser {

    fun parseStructuredAnswer(
        rawContent: String,
        fallbackQuestionId: String,
        promptTokens: Int = 0,
        completionTokens: Int = 0,
        latencyMs: Long = 0L
    ): Result<AIAnswer> {
        val cleaned = extractJsonObject(rawContent)
            ?: return Result.failure(AIError.MalformedResponse("Response did not contain a JSON object."))

        return runCatching {
            val json = JSONObject(cleaned)
            val questionId = json.optString("question_id").ifBlank { fallbackQuestionId }

            val choiceIds = mutableListOf<String>()
            val idsNode = json.opt("selected_choice_ids")
            when (idsNode) {
                is JSONArray -> {
                    for (i in 0 until idsNode.length()) {
                        val value = idsNode.optString(i).trim()
                        if (value.isNotEmpty()) choiceIds.add(value)
                    }
                }
                is String -> {
                    if (idsNode.isNotBlank()) choiceIds.add(idsNode.trim())
                }
            }

            val answerText = json.optString("answer_text").trim()
            val explanation = json.optString("explanation").trim()
            if (explanation.isBlank() && answerText.isBlank()) {
                throw AIError.MalformedResponse("Both answer_text and explanation were empty.")
            }

            val rawConfidence = json.optDouble("confidence", Double.NaN)
            if (rawConfidence.isNaN() || rawConfidence.isInfinite()) {
                throw AIError.MalformedResponse("Missing or invalid numeric confidence field.")
            }
            val normalizedConfidence = when {
                rawConfidence > 1.0 && rawConfidence <= 100.0 -> (rawConfidence / 100.0).toFloat()
                else -> rawConfidence.toFloat().coerceIn(0f, 1f)
            }

            val requiresReview = json.optBoolean("requires_review", normalizedConfidence < 0.90f)

            AIAnswer(
                questionId = questionId,
                selectedChoiceIds = choiceIds,
                answerText = answerText,
                explanation = explanation.ifBlank { "No detailed explanation provided." },
                confidence = normalizedConfidence,
                requiresReview = requiresReview,
                promptTokens = promptTokens,
                completionTokens = completionTokens,
                latencyMs = latencyMs
            )
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { err ->
                if (err is AIError) Result.failure(err)
                else Result.failure(AIError.MalformedResponse(err.message ?: "JSON parse failure"))
            }
        )
    }

    private fun extractJsonObject(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.startsWith("{") && trimmed.endsWith("}")) return trimmed
        val firstBrace = trimmed.indexOf('{')
        val lastBrace = trimmed.lastIndexOf('}')
        if (firstBrace >= 0 && lastBrace > firstBrace) {
            return trimmed.substring(firstBrace, lastBrace + 1)
        }
        return null
    }
}
