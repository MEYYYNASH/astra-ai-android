package com.example.domain.verification

import com.example.domain.model.AIAnswer
import com.example.domain.model.AIProviderType
import com.example.domain.model.DetectedQuestion
import com.example.domain.model.QuestionType
import com.example.domain.model.VerificationStatus
import com.example.domain.model.VerifiedAnswer

/**
 * Independent verification engine that validates AI answers against OCR-detected choices,
 * question completeness, screen fingerprint identity, and Astra's confidence policy.
 *
 * Confidence policy (never sole authorization for automatic clicks):
 * - >= 90%: Eligible for Auto Selection ONLY IF every independent validation check passes.
 * - 70%–89%: Manual confirmation required.
 * - < 70%: Request another scan or manual review.
 */
class AnswerVerificationEngine {

    fun verify(
        question: DetectedQuestion,
        aiAnswer: AIAnswer,
        providerType: AIProviderType,
        modelId: String,
        currentScreenFingerprint: String? = question.fingerprint
    ): VerifiedAnswer {
        val notes = mutableListOf<String>()

        // 1. Check screen / question identity change
        if (!currentScreenFingerprint.isNullOrBlank() &&
            question.fingerprint.isNotBlank() &&
            currentScreenFingerprint != question.fingerprint
        ) {
            notes.add("Visible question changed since capture. Stale AI answer rejected.")
            return buildVerified(
                question, aiAnswer, providerType, modelId,
                selectedIds = emptyList(),
                status = VerificationStatus.QUESTION_CHANGED,
                notes = notes,
                autoAllowed = false
            )
        }

        // 2. Check OCR completeness
        if (question.isIncomplete) {
            notes.add(question.incompletenessReason ?: "Question or choices appear incomplete.")
            return buildVerified(
                question, aiAnswer, providerType, modelId,
                selectedIds = emptyList(),
                status = VerificationStatus.INCOMPLETE_QUESTION,
                notes = notes,
                autoAllowed = false
            )
        }
        if (question.ocrConfidence < MIN_OCR_CONFIDENCE_FOR_AUTO) {
            notes.add("OCR confidence (${(question.ocrConfidence * 100).toInt()}%) is below auto-selection threshold.")
        }

        // 3. Map & validate AI-returned choice IDs strictly against OCR-detected choices
        val validChoiceMap = question.choices.associateBy { it.id.uppercase() }
        val normalizedSelectedIds = mutableListOf<String>()
        val invalidIds = mutableListOf<String>()

        for (rawId in aiAnswer.selectedChoiceIds) {
            val cleaned = rawId.trim().uppercase()
            val matched = validChoiceMap[cleaned]
                ?: question.choices.firstOrNull { it.label.equals(cleaned, ignoreCase = true) }
            if (matched != null) {
                if (matched.id !in normalizedSelectedIds) {
                    normalizedSelectedIds.add(matched.id)
                }
            } else {
                invalidIds.add(rawId)
            }
        }

        if (invalidIds.isNotEmpty()) {
            notes.add("AI returned choice ID(s) not found on screen: ${invalidIds.joinToString(", ")}.")
            return buildVerified(
                question, aiAnswer, providerType, modelId,
                selectedIds = emptyList(),
                status = VerificationStatus.INVALID_AI_RESPONSE,
                notes = notes,
                autoAllowed = false
            )
        }

        // 4. Validate choice selection requirements by QuestionType
        val hasChoicesOnScreen = question.choices.isNotEmpty()
        if (hasChoicesOnScreen && normalizedSelectedIds.isEmpty()) {
            notes.add("AI did not select any of the ${question.choices.size} detected choices.")
            return buildVerified(
                question, aiAnswer, providerType, modelId,
                selectedIds = emptyList(),
                status = VerificationStatus.INVALID_AI_RESPONSE,
                notes = notes,
                autoAllowed = false
            )
        }

        if ((question.questionType == QuestionType.SINGLE_CHOICE || question.questionType == QuestionType.TRUE_FALSE) &&
            normalizedSelectedIds.size > 1
        ) {
            notes.add("Single-choice question received ${normalizedSelectedIds.size} choices; manual confirmation required.")
        }

        // 5. Check choice uniqueness (duplicate option text creates ambiguity)
        val distinctTexts = question.choices.map { it.text.trim().lowercase() }.toSet()
        val hasDuplicateChoiceText = distinctTexts.size < question.choices.size
        if (hasDuplicateChoiceText) {
            notes.add("Multiple choices share identical text; automatic clicking blocked.")
        }

        // 6. Check AI uncertainty / review flag
        if (aiAnswer.requiresReview) {
            notes.add("AI flagged this question as ambiguous or requiring manual review.")
        }
        if (aiAnswer.explanation.isBlank()) {
            notes.add("Missing AI explanation.")
        }

        // 7. Apply Confidence Policy + Independent Validation Gates
        val confidence = aiAnswer.confidence.coerceIn(0f, 1f)
        val singleSelectViolation = (question.questionType == QuestionType.SINGLE_CHOICE ||
            question.questionType == QuestionType.TRUE_FALSE) && normalizedSelectedIds.size != 1

        val allIndependentChecksPassed = !question.isIncomplete &&
            question.ocrConfidence >= MIN_OCR_CONFIDENCE_FOR_AUTO &&
            !hasDuplicateChoiceText &&
            !aiAnswer.requiresReview &&
            !singleSelectViolation &&
            hasChoicesOnScreen &&
            normalizedSelectedIds.isNotEmpty() &&
            aiAnswer.explanation.isNotBlank()

        val (status, autoAllowed) = when {
            confidence < MANUAL_CONFIDENCE_FLOOR -> {
                notes.add("Confidence (${(confidence * 100).toInt()}%) is below 70%; rescan recommended.")
                VerificationStatus.RESCAN_REQUIRED to false
            }
            confidence < AUTO_CONFIDENCE_FLOOR -> {
                notes.add("Confidence (${(confidence * 100).toInt()}%) is in 70–89% range; manual confirmation required.")
                VerificationStatus.MANUAL_CONFIRMATION_REQUIRED to false
            }
            allIndependentChecksPassed -> {
                VerificationStatus.ELIGIBLE_FOR_AUTO to true
            }
            else -> {
                VerificationStatus.MANUAL_CONFIRMATION_REQUIRED to false
            }
        }

        val resolvedAnswerText = if (normalizedSelectedIds.isNotEmpty()) {
            normalizedSelectedIds.mapNotNull { id ->
                question.choices.firstOrNull { it.id == id }?.let { "${it.label}. ${it.text}" }
            }.joinToString(" | ").ifBlank { aiAnswer.answerText }
        } else {
            aiAnswer.answerText
        }

        return buildVerified(
            question = question,
            aiAnswer = aiAnswer.copy(answerText = resolvedAnswerText),
            providerType = providerType,
            modelId = modelId,
            selectedIds = normalizedSelectedIds,
            status = status,
            notes = notes,
            autoAllowed = autoAllowed
        )
    }

    private fun buildVerified(
        question: DetectedQuestion,
        aiAnswer: AIAnswer,
        providerType: AIProviderType,
        modelId: String,
        selectedIds: List<String>,
        status: VerificationStatus,
        notes: List<String>,
        autoAllowed: Boolean
    ): VerifiedAnswer = VerifiedAnswer(
        questionId = question.id,
        providerId = providerType.id,
        modelId = modelId,
        selectedChoiceIds = selectedIds,
        answerText = aiAnswer.answerText,
        explanation = aiAnswer.explanation,
        confidence = aiAnswer.confidence.coerceIn(0f, 1f),
        requiresReview = !autoAllowed || aiAnswer.requiresReview,
        verificationStatus = status,
        verificationNotes = notes,
        autoSelectionAllowed = autoAllowed
    )

    companion object {
        const val AUTO_CONFIDENCE_FLOOR = 0.90f
        const val MANUAL_CONFIDENCE_FLOOR = 0.70f
        const val MIN_OCR_CONFIDENCE_FOR_AUTO = 0.65f
    }
}
