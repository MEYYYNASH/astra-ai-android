package com.example.assistant

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import com.example.domain.model.DetectedQuestion
import com.example.domain.model.VerifiedAnswer

sealed interface SelectionResult {
    data class VerifiedSuccess(val message: String) : SelectionResult
    data class FallbackToManual(val reason: String) : SelectionResult
}

/**
 * Coordinates Play-Protect-safe assisted answer actions (copying verified answer text
 * to clipboard and guiding user selection without requiring AccessibilityService).
 */
class SelectionCoordinator(private val context: Context) {

    fun executeAssistedCopyIfEligible(
        question: DetectedQuestion,
        answer: VerifiedAnswer
    ): SelectionResult {
        if (!answer.autoSelectionAllowed) {
            return SelectionResult.FallbackToManual(
                "Verification policy requires manual review (${answer.verificationStatus.displayName})."
            )
        }
        val targetText = if (answer.selectedChoiceIds.isNotEmpty()) {
            answer.selectedChoiceIds.mapNotNull { id ->
                question.choices.firstOrNull { it.id == id }?.let { "${it.label}. ${it.text}" }
            }.joinToString(", ").ifBlank { answer.answerText }
        } else {
            answer.answerText
        }

        if (targetText.isBlank()) {
            return SelectionResult.FallbackToManual("No verified answer text available to copy.")
        }

        return runCatching {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Astra Verified Answer", targetText))
            SelectionResult.VerifiedSuccess("Copied verified answer to clipboard: $targetText")
        }.getOrElse {
            SelectionResult.FallbackToManual("Unable to access clipboard; select $targetText manually.")
        }
    }
}
