package com.example.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class ScreenBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
    val centerX: Int get() = left + width / 2
    val centerY: Int get() = top + height / 2
}

@Serializable
data class OcrTextBlock(
    val text: String,
    val bounds: ScreenBounds,
    val confidence: Float = 0.85f,
    val languageCode: String? = null
)

@Serializable
enum class QuestionType(val displayName: String) {
    SINGLE_CHOICE("Single Choice"),
    MULTIPLE_CHOICE("Multiple Select"),
    TRUE_FALSE("True / False"),
    FILL_IN_THE_BLANK("Fill in the Blank"),
    MATHEMATICS("Mathematics"),
    GRAMMAR("Grammar"),
    READING_COMPREHENSION("Reading Comprehension"),
    GENERAL_KNOWLEDGE("General Knowledge"),
    UNKNOWN("Unclassified")
}

@Serializable
data class AnswerChoice(
    val id: String,
    val label: String,
    val text: String,
    val bounds: ScreenBounds,
    val displayOrder: Int = 0
)

@Serializable
data class DetectedQuestion(
    val id: String,
    val questionText: String,
    val choices: List<AnswerChoice>,
    val questionType: QuestionType,
    val questionNumber: String? = null,
    val detectedLanguage: String? = "en",
    val screenWidth: Int = 0,
    val screenHeight: Int = 0,
    val captureTimestamp: Long = System.currentTimeMillis(),
    val ocrConfidence: Float = 0f,
    val fingerprint: String = "",
    val rawOcrText: String = "",
    val isIncomplete: Boolean = false,
    val incompletenessReason: String? = null
)

@Serializable
enum class SelectionMode(val displayName: String) {
    MANUAL("Manual Mode"),
    AUTO("Assisted Copy")
}

@Serializable
enum class VerificationStatus(val displayName: String) {
    ELIGIBLE_FOR_AUTO("Verified (High Confidence)"),
    MANUAL_CONFIRMATION_REQUIRED("Manual Confirmation"),
    RESCAN_REQUIRED("Low Confidence — Rescan"),
    INVALID_AI_RESPONSE("Rejected — Invalid Choice"),
    QUESTION_CHANGED("Stale — Question Changed"),
    INCOMPLETE_QUESTION("Incomplete Question")
}

@Serializable
data class VerifiedAnswer(
    val questionId: String,
    val providerId: String,
    val modelId: String,
    val selectedChoiceIds: List<String>,
    val answerText: String,
    val explanation: String,
    val confidence: Float,
    val requiresReview: Boolean,
    val verificationStatus: VerificationStatus,
    val verificationNotes: List<String> = emptyList(),
    val autoSelectionAllowed: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

data class HistoryRecord(
    val questionId: String,
    val questionText: String,
    val questionType: QuestionType,
    val language: String,
    val ocrConfidence: Float,
    val choices: List<AnswerChoice>,
    val selectedChoiceIds: List<String>,
    val answerText: String,
    val explanation: String,
    val confidence: Float,
    val verificationStatus: VerificationStatus,
    val selectionMode: SelectionMode,
    val providerName: String,
    val modelName: String,
    val createdAt: Long,
    val screenshotPath: String? = null
)
