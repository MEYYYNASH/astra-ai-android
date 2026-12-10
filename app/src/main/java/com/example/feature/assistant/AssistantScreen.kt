package com.example.feature.assistant

import android.Manifest
import android.app.Activity
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.ImageSearch
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.capture.ScreenCaptureForegroundService
import com.example.core.design.AiLockedBanner
import com.example.core.design.AnswerResultCard
import com.example.core.design.StatusPill
import com.example.core.permissions.PermissionHelper
import com.example.core.permissions.PermissionSnapshot
import com.example.data.preferences.AstraPreferences
import com.example.domain.model.AssistantStage
import com.example.domain.model.AssistantUiState
import com.example.domain.model.SelectionMode
import com.example.ui.theme.AstraError
import com.example.ui.theme.AstraInfo
import com.example.ui.theme.AstraSuccess
import com.example.ui.theme.AstraWarning

@Composable
fun AssistantScreen(
    state: AssistantUiState,
    preferences: AstraPreferences,
    permissions: PermissionSnapshot,
    onCreateCaptureIntent: () -> android.content.Intent,
    onCaptureApproved: () -> Unit,
    onStopCapture: () -> Unit,
    onTogglePause: () -> Unit,
    onScanNow: () -> Unit,
    onImportScreenshot: (android.net.Uri) -> Unit,
    onSelectMode: (SelectionMode) -> Unit,
    onStartOverlay: () -> Boolean,
    onOpenScanZoneEditor: () -> Boolean,
    onStopOverlay: () -> Unit,
    onToggleScanZone: (Boolean) -> Unit,
    onResetScanZone: () -> Unit,
    onSelectScanZoom: (Float) -> Unit,
    onConfirmManual: () -> Unit,
    onTriggerAutoSelect: () -> Unit,
    onRetry: () -> Unit,
    onCancelRequest: () -> Unit,
    onOpenSettings: () -> Unit,
    onRefreshPermissions: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showCaptureConsentDialog by remember { mutableStateOf(false) }
    var showOverlayDisclosureDialog by remember { mutableStateOf(false) }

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

    // Zero-permission Android Photo Picker (Play-policy compliant)
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onImportScreenshot(uri)
    }

    if (showCaptureConsentDialog) {
        AlertDialog(
            onDismissRequest = { showCaptureConsentDialog = false },
            title = { Text("Screen Capture Disclosure") },
            text = {
                Text(
                    "Astra uses Android's official MediaProjection consent to capture a single frame ONLY when you tap Scan. " +
                        "A persistent notification stays visible while active, and you can press Stop at any time. " +
                        "Sensitive patterns (emails, cards, tokens) are redacted before AI analysis."
                )
            },
            confirmButton = {
                Button(onClick = {
                    showCaptureConsentDialog = false
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !permissions.notificationsGranted) {
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        mediaProjectionLauncher.launch(onCreateCaptureIntent())
                    }
                }) {
                    Text("Continue to System Prompt")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCaptureConsentDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showOverlayDisclosureDialog) {
        AlertDialog(
            onDismissRequest = { showOverlayDisclosureDialog = false },
            title = { Text("Enable Floating Assistant?") },
            text = {
                Text(
                    "The floating bubble displays over other quiz apps so you can trigger scans and view verified answers without switching apps. " +
                        "You can drag, minimize, pause, or close it immediately."
                )
            },
            confirmButton = {
                Button(onClick = {
                    showOverlayDisclosureDialog = false
                    if (!PermissionHelper.hasOverlayPermission(context)) {
                        context.startActivity(PermissionHelper.createOverlaySettingsIntent(context))
                    } else {
                        onStartOverlay()
                    }
                }) {
                    Text(if (permissions.overlayGranted) "Launch Bubble" else "Grant Overlay Permission")
                }
            },
            dismissButton = {
                TextButton(onClick = { showOverlayDisclosureDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("assistant_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "AI Screen Assistant",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "${state.activeProvider.displayName} • ${state.activeModelId}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                StatusPill(
                    label = state.stage.label,
                    color = when (state.stage) {
                        AssistantStage.ANSWER_FOUND, AssistantStage.COMPLETED -> AstraSuccess
                        AssistantStage.LOCKED_NO_KEY, AssistantStage.AWAITING_CONFIRMATION -> AstraWarning
                        AssistantStage.ERROR -> AstraError
                        else -> AstraInfo
                    }
                )
            }
        }

        // Prominent BYOK Lock Banner if no API key configured
        if (!state.isAiUnlocked) {
            item {
                AiLockedBanner(
                    provider = state.activeProvider,
                    onOpenSettings = onOpenSettings
                )
            }
        }

        // Capture & Screenshot Controls Card
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Capture Controls (On-Demand)",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (!state.isCaptureActive) {
                            Button(
                                onClick = { showCaptureConsentDialog = true },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("start_capture_button"),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(Icons.Filled.ScreenShare, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Start Capture")
                            }
                        } else {
                            Button(
                                onClick = onStopCapture,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("stop_capture_button"),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = AstraError)
                            ) {
                                Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Stop")
                            }
                            OutlinedButton(
                                onClick = onTogglePause,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("pause_resume_capture_button"),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(
                                    imageVector = if (state.isCapturePaused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (state.isCapturePaused) "Resume" else "Pause")
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onScanNow,
                            enabled = state.isCaptureActive && !state.isCapturePaused,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("scan_screen_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Filled.CenterFocusStrong, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Scan Screen")
                        }
                        OutlinedButton(
                            onClick = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("import_screenshot_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Filled.ImageSearch, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Import Image")
                        }
                    }

                    // Floating Assistant Overlay Control
                    OutlinedButton(
                        onClick = {
                            if (state.isOverlayActive) {
                                onStopOverlay()
                            } else {
                                showOverlayDisclosureDialog = true
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("toggle_overlay_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Filled.Layers, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (state.isOverlayActive) "Close Glass Floating Bubble" else "Launch Glass Floating Bubble")
                    }
                }
            }
        }

        // Custom Scan Zone & Bounded OCR Zoom Card
        item {
            val zone = preferences.scanZone
            val pctW = ((zone.right - zone.left) * 100f).toInt()
            val pctH = ((zone.bottom - zone.top) * 100f).toInt()
            val zoomSteps = listOf(1.0f, 1.5f, 2.0f, 2.5f)

            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.CropFree,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = "Custom Scan Zone & Zoom",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (zone.enabled) "Active zone: ${pctW}% × ${pctH}% • Touches pass through when locked" else "Full screen capture (enable to crop to question area)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = zone.enabled,
                            onCheckedChange = onToggleScanZone,
                            modifier = Modifier.testTag("scan_zone_toggle")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ZoomIn,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "OCR Zoom",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        zoomSteps.forEach { step ->
                            FilterChip(
                                selected = kotlin.math.abs(preferences.scanZoomFactor - step) < 0.05f,
                                onClick = { onSelectScanZoom(step) },
                                label = { Text("${"%.1f".format(step)}x") },
                                modifier = Modifier.testTag("zoom_chip_${(step * 10).toInt()}")
                            )
                        }
                    }

                    Text(
                        text = "Crops inside your custom frame first, then applies bounded clarity zoom (capped at 2400px to keep text sharp without blur or memory spikes).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                if (!PermissionHelper.hasOverlayPermission(context)) {
                                    context.startActivity(PermissionHelper.createOverlaySettingsIntent(context))
                                } else {
                                    onOpenScanZoneEditor()
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .testTag("edit_scan_zone_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Filled.CropFree, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Adjust Zone on Screen")
                        }
                        if (zone.enabled) {
                            OutlinedButton(
                                onClick = onResetScanZone,
                                modifier = Modifier.height(46.dp),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text("Reset")
                            }
                        }
                    }
                }
            }
        }

        // Operating Mode Selector (Manual vs Optional Auto Mode)
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Answer Selection Mode",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FilterChip(
                            selected = preferences.selectionMode == SelectionMode.MANUAL,
                            onClick = { onSelectMode(SelectionMode.MANUAL) },
                            label = { Text("Manual Mode (Default)") },
                            modifier = Modifier.testTag("mode_manual_chip")
                        )
                        FilterChip(
                            selected = preferences.selectionMode == SelectionMode.AUTO,
                            onClick = { onSelectMode(SelectionMode.AUTO) },
                            label = { Text("Assisted Copy Mode") },
                            modifier = Modifier.testTag("mode_auto_chip")
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    val modeHint = if (preferences.selectionMode == SelectionMode.AUTO) {
                        "Assisted Copy Mode: when confidence is >= 90% and all verification checks pass, Astra automatically copies the verified answer to your clipboard so you can paste or select it quickly (no AccessibilityService required)."
                    } else {
                        "Manual Mode: Astra highlights the verified choice and explanation; you tap the answer yourself."
                    }
                    Text(
                        text = modeHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Live OCR & AI Pipeline Status
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Pipeline Telemetry",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (state.stage == AssistantStage.SCANNING || state.stage == AssistantStage.PROCESSING) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                TextButton(onClick = onCancelRequest) {
                                    Icon(Icons.Filled.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Cancel")
                                }
                            }
                        }
                    }
                    Text(
                        text = "OCR: ${state.ocrStatus}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "AI: ${state.aiStatus}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!state.errorMessage.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = AstraError.copy(alpha = 0.14f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = state.errorMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = AstraError,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }
        }

        // Detected Question Preview (Always shown even when AI is locked so user can inspect OCR!)
        state.detectedQuestion?.let { question ->
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Detected Question ${question.questionNumber?.let { "#$it" } ?: ""}",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "${question.questionType.displayName} • ${(question.ocrConfidence * 100).toInt()}% OCR",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = question.questionText.ifBlank { "No question text detected." },
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (question.choices.isNotEmpty() && state.verifiedAnswer == null) {
                            question.choices.forEach { choice ->
                                Text(
                                    text = "${choice.label}. ${choice.text}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        // Verified Answer Result Card
        val currentQuestion = state.detectedQuestion
        val currentAnswer = state.verifiedAnswer
        if (currentQuestion != null && currentAnswer != null) {
            item {
                AnswerResultCard(
                    question = currentQuestion,
                    answer = currentAnswer,
                    selectionMode = preferences.selectionMode,
                    selectionOutcome = state.selectionOutcome,
                    onConfirmManual = onConfirmManual,
                    onTriggerAutoSelect = onTriggerAutoSelect,
                    onRetry = onRetry
                )
            }
        }
    }
}
