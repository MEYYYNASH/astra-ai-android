package com.example.feature.assistant

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.capture.ScreenCaptureForegroundService
import com.example.core.design.AiLockedBanner
import com.example.core.design.AnswerOptionRow
import com.example.core.design.GlassCard
import com.example.core.design.GlassPrimaryButton
import com.example.core.design.GlassSecondaryButton
import com.example.core.design.GlassToggleRow
import com.example.core.design.StaggeredEntrance
import com.example.core.design.checksAgreementLabel
import com.example.core.permissions.PermissionHelper
import com.example.core.permissions.PermissionSnapshot
import com.example.data.preferences.AstraPreferences
import com.example.domain.model.AssistantStage
import com.example.domain.model.AssistantUiState
import com.example.domain.model.SelectionMode
import com.example.domain.model.VerificationStatus
import com.example.ui.theme.AstraAccent
import com.example.ui.theme.LocalAstraGlass

/**
 * Solve Screen (Spec):
 * "Question X of Y · type" · question · options (AnswerOptionRow) ·
 * "Why" card with steps + "checks agree · OCR N% clear" ·
 * Next question (primary) + Rescan.
 */
@Composable
fun AssistantScreen(
    state: AssistantUiState,
    preferences: AstraPreferences,
    permissions: PermissionSnapshot,
    totalSolvedCount: Int,
    onCreateCaptureIntent: () -> Intent,
    onCaptureApproved: () -> Unit,
    onStopCapture: () -> Unit,
    onTogglePause: () -> Unit,
    onScanNow: () -> Unit,
    onForceRescan: () -> Unit,
    onImportScreenshot: (Uri) -> Unit,
    onOpenScanZoneEditor: () -> Boolean,
    onToggleScanZone: (Boolean) -> Unit,
    onResetScanZone: () -> Unit,
    onSelectScanZoom: (Float) -> Unit,
    onTriggerAutoSelect: () -> Unit,
    onRetry: () -> Unit,
    onCancelRequest: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenTestQuiz: () -> Unit,
    onRefreshPermissions: () -> Unit,
    contentPadding: PaddingValues = PaddingValues(18.dp),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val glass = LocalAstraGlass.current

    var showCaptureConsentDialog by remember { mutableStateOf(false) }
    var showCaptureTools by remember { mutableStateOf(false) }

    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            val started = ScreenCaptureForegroundService.start(context, result.resultCode, data)
            if (started) {
                onCaptureApproved()
            }
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        onRefreshPermissions()
        runCatching { mediaProjectionLauncher.launch(onCreateCaptureIntent()) }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onImportScreenshot(uri)
    }

    if (showCaptureConsentDialog) {
        AlertDialog(
            onDismissRequest = { showCaptureConsentDialog = false },
            title = { Text("Screen capture") },
            text = {
                Text(
                    "Astra captures a single frame only when you tap Scan. " +
                        "Sensitive details are masked before AI analysis, and you can stop anytime."
                )
            },
            confirmButton = {
                GlassPrimaryButton(
                    text = "Continue",
                    onClick = {
                        showCaptureConsentDialog = false
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !permissions.notificationsGranted) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            runCatching { mediaProjectionLauncher.launch(onCreateCaptureIntent()) }
                        }
                    }
                )
            },
            dismissButton = {
                TextButton(onClick = { showCaptureConsentDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    val question = state.detectedQuestion
    val answer = state.verifiedAnswer
    val isBusy = state.stage == AssistantStage.SCANNING || state.stage == AssistantStage.PROCESSING

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("assistant_screen"),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (!state.isAiUnlocked) {
            item {
                StaggeredEntrance(index = 0) {
                    AiLockedBanner(
                        provider = state.activeProvider,
                        onOpenSettings = onOpenSettings
                    )
                }
            }
        }

        if (question == null) {
            item {
                StaggeredEntrance(index = 1) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Solve",
                            style = MaterialTheme.typography.displaySmall,
                            color = glass.textPrimary
                        )
                        Text(
                            text = "Scan an active screen or import a screenshot to inspect the question and steps.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = glass.textMuted
                        )
                    }
                }
            }

            item {
                StaggeredEntrance(index = 2) {
                    GlassCard {
                        Text(
                            text = if (state.isCaptureActive) "Capture is ready" else "No question scanned yet",
                            style = MaterialTheme.typography.titleLarge,
                            color = glass.textPrimary
                        )
                        Text(
                            text = if (state.isCaptureActive) {
                                "Switch to a quiz or tap Scan now to read what is on screen."
                            } else {
                                "Start screen capture, pick an image from your gallery, or test with the practice quiz."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = glass.textMuted
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            GlassPrimaryButton(
                                text = if (state.isCaptureActive) "Scan screen" else "Start capture",
                                onClick = {
                                    if (state.isCaptureActive && !state.isCapturePaused) {
                                        onScanNow()
                                    } else {
                                        showCaptureConsentDialog = true
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("scan_screen_button")
                            )
                            GlassSecondaryButton(
                                text = "Import",
                                onClick = {
                                    photoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                modifier = Modifier.testTag("import_screenshot_button")
                            )
                        }
                        TextButton(
                            onClick = onOpenTestQuiz,
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        ) {
                            Text("Try practice quiz", color = AstraAccent)
                        }
                    }
                }
            }
        } else {
            // Spec: "Question X of Y · type"
            val totalY = totalSolvedCount.coerceAtLeast(1)
            val currentX = question.questionNumber?.toIntOrNull()?.coerceAtLeast(1) ?: totalY
            val displayY = maxOf(totalY, currentX)

            item {
                StaggeredEntrance(index = 0) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Question $currentX of $displayY · ${question.questionType.displayName}",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = glass.textMuted
                        )
                        Text(
                            text = question.questionText.ifBlank { "No question text detected." },
                            style = MaterialTheme.typography.headlineMedium,
                            color = glass.textPrimary
                        )
                    }
                }
            }

            // Options list (AnswerOptionRow)
            if (question.choices.isNotEmpty()) {
                item {
                    StaggeredEntrance(index = 1) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("answer_options_list"),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            question.choices.forEach { choice ->
                                val isCorrect = answer != null && choice.id in answer.selectedChoiceIds
                                AnswerOptionRow(
                                    label = choice.label,
                                    text = choice.text,
                                    isCorrect = isCorrect
                                )
                            }
                        }
                    }
                }
            } else if (answer != null && answer.answerText.isNotBlank()) {
                item {
                    StaggeredEntrance(index = 1) {
                        AnswerOptionRow(
                            label = "Answer",
                            text = answer.answerText,
                            isCorrect = true
                        )
                    }
                }
            }

            // Error banner if present
            if (!state.errorMessage.isNullOrBlank()) {
                item {
                    GlassCard(contentPadding = PaddingValues(16.dp)) {
                        Text(
                            text = state.errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = glass.warningText
                        )
                    }
                }
            }

            // Spec: "Why" card with steps + "checks agree · OCR N% clear"
            if (answer != null) {
                item {
                    StaggeredEntrance(index = 2) {
                        val steps = remember(answer.explanation) { parseExplanationSteps(answer.explanation) }
                        val ocrClearPct = (question.ocrConfidence * 100f).toInt().coerceIn(0, 100)
                        val checksText = answer.checksAgreementLabel()
                        val checksAgreed = answer.autoSelectionAllowed ||
                            answer.verificationStatus == VerificationStatus.ELIGIBLE_FOR_AUTO

                        GlassCard(modifier = Modifier.testTag("answer_result_card")) {
                            Text(
                                text = "Why",
                                style = MaterialTheme.typography.titleLarge,
                                color = glass.textPrimary
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                steps.forEachIndexed { idx, step ->
                                    Text(
                                        text = if (steps.size > 1) "${idx + 1}. $step" else step,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = glass.textPrimary
                                    )
                                }
                            }
                            if (answer.verificationNotes.isNotEmpty() && !checksAgreed) {
                                Text(
                                    text = answer.verificationNotes.first(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = glass.warningText
                                )
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "$checksText · OCR $ocrClearPct% clear",
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                color = if (checksAgreed) glass.successText else glass.warningText
                            )
                            if (!state.selectionOutcome.isNullOrBlank()) {
                                Text(
                                    text = state.selectionOutcome,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = glass.textMuted
                                )
                            }
                            if (preferences.selectionMode == SelectionMode.AUTO && answer.selectedChoiceIds.isNotEmpty()) {
                                GlassSecondaryButton(
                                    text = "Copy answer",
                                    onClick = onTriggerAutoSelect,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("auto_select_answer_button")
                                )
                            }
                        }
                    }
                }
            }

            // Spec: Primary "Next question" + secondary "Rescan"
            item {
                StaggeredEntrance(index = 3) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (isBusy) {
                            GlassSecondaryButton(
                                text = "Cancel",
                                onClick = onCancelRequest,
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            GlassPrimaryButton(
                                text = "Next question",
                                onClick = {
                                    if (state.isCaptureActive && !state.isCapturePaused) {
                                        onScanNow()
                                    } else {
                                        photoPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("next_question_button")
                            )
                            GlassSecondaryButton(
                                text = "Rescan",
                                onClick = {
                                    if (state.isCaptureActive && !state.isCapturePaused) {
                                        onForceRescan()
                                    } else {
                                        onRetry()
                                    }
                                },
                                modifier = Modifier.testTag("retry_answer_button")
                            )
                        }
                    }
                }
            }
        }

        // Quiet collapsible Capture, Scan Zone & OCR Zoom card
        item {
            StaggeredEntrance(index = 4) {
                val zone = preferences.scanZone
                val zoomSteps = listOf(1.0f, 1.5f, 2.0f, 2.5f)
                val summary = buildString {
                    append(if (state.isCaptureActive) "Capture active" else "Capture off")
                    append(" · ")
                    append(if (zone.enabled) "Custom zone" else "Full screen")
                    append(" · ")
                    append("${"%.1f".format(preferences.scanZoomFactor)}x")
                }

                GlassCard(contentPadding = PaddingValues(16.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable { showCaptureTools = !showCaptureTools },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Capture & scan zone",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = glass.textPrimary
                            )
                            Text(
                                text = summary,
                                style = MaterialTheme.typography.bodySmall,
                                color = glass.textMuted
                            )
                        }
                        Icon(
                            imageVector = if (showCaptureTools) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = if (showCaptureTools) "Hide capture tools" else "Show capture tools",
                            tint = glass.textMuted
                        )
                    }

                    AnimatedVisibility(
                        visible = showCaptureTools,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (!state.isCaptureActive) {
                                    GlassPrimaryButton(
                                        text = "Start capture",
                                        onClick = { showCaptureConsentDialog = true },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("start_capture_button")
                                    )
                                } else {
                                    GlassSecondaryButton(
                                        text = if (state.isCapturePaused) "Resume" else "Pause",
                                        onClick = onTogglePause,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("pause_resume_capture_button")
                                    )
                                    GlassSecondaryButton(
                                        text = "Stop",
                                        contentColor = glass.danger,
                                        borderColor = glass.danger.copy(alpha = 0.45f),
                                        onClick = onStopCapture,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("stop_capture_button")
                                    )
                                }
                            }

                            GlassToggleRow(
                                label = "Custom scan zone",
                                subtitle = "Crop to the question box before OCR",
                                checked = zone.enabled,
                                onCheckedChange = onToggleScanZone,
                                modifier = Modifier.testTag("scan_zone_toggle")
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Zoom",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = glass.textMuted
                                )
                                zoomSteps.forEach { step ->
                                    val selected = kotlin.math.abs(preferences.scanZoomFactor - step) < 0.05f
                                    Surface(
                                        shape = CircleShape,
                                        color = if (selected) AstraAccent else glass.glassFill,
                                        border = BorderStroke(
                                            1.dp,
                                            if (selected) AstraAccent else glass.glassBorder
                                        ),
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 36.dp)
                                            .clickable { onSelectScanZoom(step) }
                                            .testTag("zoom_chip_${(step * 10).toInt()}")
                                    ) {
                                        Text(
                                            text = "${"%.1f".format(step)}x",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = if (selected) Color.White else glass.textPrimary,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                GlassSecondaryButton(
                                    text = "Adjust zone on screen",
                                    onClick = {
                                        if (!PermissionHelper.hasOverlayPermission(context)) {
                                            context.startActivity(PermissionHelper.createOverlaySettingsIntent(context))
                                        } else {
                                            onOpenScanZoneEditor()
                                        }
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("edit_scan_zone_button")
                                )
                                if (zone.enabled) {
                                    GlassSecondaryButton(
                                        text = "Reset",
                                        onClick = onResetScanZone
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun parseExplanationSteps(raw: String): List<String> {
    val clean = raw.trim()
    if (clean.isEmpty()) return listOf("No explanation returned.")
    val byLine = clean.lines()
        .map { it.trim().removePrefix("- ").removePrefix("* ").removePrefix("• ").trim() }
        .filter { it.isNotBlank() }
    if (byLine.size > 1) return byLine.take(5)

    val bySentence = clean.split(Regex("(?<=[.!?])\\s+"))
        .map { it.trim() }
        .filter { it.isNotBlank() }
    return if (bySentence.size in 2..4) bySentence else listOf(clean)
}
