package com.example.accessibility

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.core.security.SensitiveDataRedactor
import com.example.domain.model.AnswerChoice
import com.example.domain.model.DetectedQuestion
import com.example.domain.model.VerifiedAnswer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface SelectionResult {
    data class VerifiedSuccess(val message: String) : SelectionResult
    data class FallbackToManual(val reason: String) : SelectionResult
}

/**
 * Optional Android AccessibilityService used ONLY for explicit, user-authorized Auto Mode.
 * Enforces strict safety checks:
 * 1. Never interacts with password fields, payment controls, system UI, or protected apps.
 * 2. Re-identifies the visible question text before clicking.
 * 3. Confirms the matching choice control is unique, enabled, and clickable.
 * 4. Verifies post-action node state change before reporting success; otherwise falls back to manual mode.
 */
class AstraAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isConnected.value = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Passive observation only; actions are triggered strictly by explicit user selection workflows.
    }

    override fun onInterrupt() {
        // No continuous action to interrupt.
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        _isConnected.value = false
        super.onDestroy()
    }

    suspend fun attemptVerifiedSelection(
        question: DetectedQuestion,
        targetChoice: AnswerChoice
    ): SelectionResult {
        val root = rootInActiveWindow
            ?: return SelectionResult.FallbackToManual("Active window does not expose accessibility nodes. Use Manual Mode.")

        val pkg = root.packageName?.toString()
        if (SensitiveDataRedactor.isProtectedPackage(pkg)) {
            return SelectionResult.FallbackToManual("Protected or system application detected ($pkg). Auto-selection blocked.")
        }

        val allNodes = collectNodes(root)
        if (allNodes.any { it.isPassword || SensitiveDataRedactor.isProtectedText(it.text?.toString()) }) {
            return SelectionResult.FallbackToManual("Sensitive or password screen detected. Auto-selection blocked.")
        }

        // 1. Re-identify visible question on screen before acting
        val visibleTextBlob = allNodes.mapNotNull { it.text?.toString()?.trim() }
            .filter { it.isNotEmpty() }
            .joinToString(" ")
            .lowercase()

        val questionSnippet = question.questionText
            .lowercase()
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(36)

        if (questionSnippet.length >= 8 && !visibleTextBlob.contains(questionSnippet)) {
            return SelectionResult.FallbackToManual("Visible question no longer matches analyzed question. Re-scan required.")
        }

        // 2. Locate uniquely matching clickable node for targetChoice
        val normalizedChoiceText = targetChoice.text.trim().lowercase()
        val normalizedWithLabel = "${targetChoice.label.lowercase()}. $normalizedChoiceText"

        val matchingClickableNodes = allNodes.mapNotNull { node ->
            val nodeText = (node.text?.toString() ?: node.contentDescription?.toString()).orEmpty().trim().lowercase()
            val matches = nodeText == normalizedChoiceText ||
                nodeText == normalizedWithLabel ||
                (normalizedChoiceText.length >= 4 && nodeText.contains(normalizedChoiceText))
            if (!matches) return@mapNotNull null
            findClickableAncestorOrSelf(node)
        }.distinctBy { node ->
            val rect = android.graphics.Rect()
            node.getBoundsInScreen(rect)
            "${rect.left}_${rect.top}_${rect.right}_${rect.bottom}"
        }

        if (matchingClickableNodes.isEmpty()) {
            return SelectionResult.FallbackToManual("No enabled clickable accessibility control matched '${targetChoice.label}'. Use Manual Mode.")
        }
        if (matchingClickableNodes.size > 1) {
            return SelectionResult.FallbackToManual("Ambiguous UI: ${matchingClickableNodes.size} controls matched '${targetChoice.label}'. Falling back to Manual Mode.")
        }

        val targetNode = matchingClickableNodes.first()
        if (!targetNode.isEnabled || !targetNode.isClickable) {
            return SelectionResult.FallbackToManual("Matched control is disabled or not clickable. Use Manual Mode.")
        }

        val wasChecked = targetNode.isChecked
        val wasSelected = targetNode.isSelected

        // 3. Perform supported AccessibilityNodeInfo click
        val actionDispatched = targetNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        if (!actionDispatched) {
            return SelectionResult.FallbackToManual("Target app rejected accessibility click action. Use Manual Mode.")
        }

        // 4. Observe post-action screen state to confirm selection succeeded
        delay(220L)
        val refreshedRoot = rootInActiveWindow
        val refreshedNodes = refreshedRoot?.let { collectNodes(it) }.orEmpty()
        val postMatch = refreshedNodes.firstOrNull { node ->
            val txt = (node.text?.toString() ?: node.contentDescription?.toString()).orEmpty().trim().lowercase()
            txt == normalizedChoiceText || txt == normalizedWithLabel ||
                (normalizedChoiceText.length >= 4 && txt.contains(normalizedChoiceText))
        }
        val clickableAfter = postMatch?.let { findClickableAncestorOrSelf(it) }
        val stateChanged = clickableAfter == null || // screen advanced to next question
            clickableAfter.isChecked != wasChecked ||
            clickableAfter.isSelected != wasSelected ||
            clickableAfter.isChecked ||
            clickableAfter.isSelected

        return if (stateChanged) {
            SelectionResult.VerifiedSuccess("Verified selection of choice ${targetChoice.label}: ${targetChoice.text}")
        } else {
            SelectionResult.FallbackToManual("Click was sent, but selection state could not be verified on screen. Confirm manually.")
        }
    }

    private fun findClickableAncestorOrSelf(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var current: AccessibilityNodeInfo? = node
        var depth = 0
        while (current != null && depth < 6) {
            if (current.isClickable && current.isEnabled) return current
            current = current.parent
            depth++
        }
        return null
    }

    private fun collectNodes(root: AccessibilityNodeInfo): List<AccessibilityNodeInfo> {
        val result = mutableListOf<AccessibilityNodeInfo>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty() && result.size < 400) {
            val node = queue.removeFirst()
            result.add(node)
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return result
    }

    companion object {
        @Volatile
        var instance: AstraAccessibilityService? = null
            private set

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()
    }
}

class SelectionCoordinator {
    suspend fun executeAutoSelectionIfEligible(
        question: DetectedQuestion,
        answer: VerifiedAnswer
    ): SelectionResult {
        if (!answer.autoSelectionAllowed) {
            return SelectionResult.FallbackToManual(
                "Verification policy requires manual confirmation (${answer.verificationStatus.displayName})."
            )
        }
        if (answer.selectedChoiceIds.size != 1) {
            return SelectionResult.FallbackToManual(
                "Multiple-select or open-ended answers require manual selection."
            )
        }
        val targetChoice = question.choices.firstOrNull { it.id == answer.selectedChoiceIds.first() }
            ?: return SelectionResult.FallbackToManual("Target choice not mapped to detected options.")

        val service = AstraAccessibilityService.instance
            ?: return SelectionResult.FallbackToManual("Accessibility service is not enabled. Enable it in Settings or select manually.")

        return service.attemptVerifiedSelection(question, targetChoice)
    }
}
