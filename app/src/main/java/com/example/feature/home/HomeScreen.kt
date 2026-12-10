package com.example.feature.home

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.ImageSearch
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.capture.ScreenCaptureForegroundService
import com.example.core.design.AiLockedBanner
import com.example.core.design.GlassCard
import com.example.core.design.GlassPrimaryButton
import com.example.core.design.HeroScanButton
import com.example.core.design.StaggeredEntrance
import com.example.core.design.checksAgreementLabel
import com.example.core.permissions.PermissionHelper
import com.example.core.permissions.PermissionSnapshot
import com.example.data.preferences.AstraPreferences
import com.example.domain.model.AssistantUiState
import com.example.domain.model.HistoryRecord
import com.example.domain.model.VerificationStatus
import com.example.ui.theme.AstraAccent
import com.example.ui.theme.LocalAstraGlass

@Composable
fun HomeScreen(
    assistantState: AssistantUiState,
    preferences: AstraPreferences,
    permissions: PermissionSnapshot,
    recentQuestions: List<HistoryRecord>,
    onCreateCaptureIntent: () -> Intent,
    onCaptureApproved: () -> Unit,
    onScanNowAndOpenSolve: () -> Unit,
    onImportScreenshotAndOpenSolve: (Uri) -> Unit,
    onStartOverlay: () -> Boolean,
    onStopOverlay: () -> Unit,
    onOpenRecordInSolve: (HistoryRecord) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenTestQuiz: () -> Unit,
    onRefreshPermissions: () -> Unit,
    contentPadding: PaddingValues = PaddingValues(18.dp),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val glass = LocalAstraGlass.current
    var showCaptureConsentDialog by remember { mutableStateOf(false) }
    var showOverlayDialog by remember { mutableStateOf(false) }

    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            val started = ScreenCaptureForegroundService.start(context, result.resultCode, data)
            if (started) {
                onCaptureApproved()
                onScanNowAndOpenSolve()
            }
        }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        onRefreshPermissions()
        runCatching { mediaProjectionLauncher.launch(onCreateCaptureIntent()) }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onImportScreenshotAndOpenSolve(uri)
    }

    if (showCaptureConsentDialog) {
        AlertDialog(
            onDismissRequest = { showCaptureConsentDialog = false },
            title = { Text("Screen capture") },
            text = {
                Text(
                    "Astra captures a single frame only when you tap Scan. " +
                        "Sensitive patterns are hidden before AI analysis, and you can stop anytime."
                )
            },
            confirmButton = {
                GlassPrimaryButton(
                    text = "Continue",
                    onClick = {
                        showCaptureConsentDialog = false
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !permissions.notificationsGranted) {
                            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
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

    if (showOverlayDialog) {
        AlertDialog(
            onDismissRequest = { showOverlayDialog = false },
            title = { Text("Floating bubble") },
            text = {
                Text(
                    "Show a movable glass bubble over other apps so you can scan questions and check answers without leaving the page."
                )
            },
            confirmButton = {
                GlassPrimaryButton(
                    text = if (permissions.overlayGranted) "Turn on" else "Allow overlay",
                    onClick = {
                        showOverlayDialog = false
                        if (!PermissionHelper.hasOverlayPermission(context)) {
                            context.startActivity(PermissionHelper.createOverlaySettingsIntent(context))
                        } else {
                            onStartOverlay()
                        }
                    }
                )
            },
            dismissButton = {
                TextButton(onClick = { showOverlayDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("home_screen"),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Editorial Headline + single subline
        item {
            StaggeredEntrance(index = 0) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Point. Scan. Understand.",
                        style = MaterialTheme.typography.displaySmall,
                        color = glass.textPrimary
                    )
                    Text(
                        text = "Read any on-screen question and verify the answer with your own AI key.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = glass.textMuted
                    )
                }
            }
        }

        // Hero Scan Button (128dp tall, 30dp radius, blue -> indigo gradient, 97% press spring)
        item {
            StaggeredEntrance(index = 1) {
                HeroScanButton(
                    label = if (assistantState.isCaptureActive && !assistantState.isCapturePaused) {
                        "Scan screen"
                    } else {
                        "Start screen scan"
                    },
                    sublabel = if (assistantState.isCaptureActive) {
                        if (preferences.scanZone.enabled) "Custom zone · ${"%.1f".format(preferences.scanZoomFactor)}x clarity"
                        else "Capture ready · Tap to scan"
                    } else {
                        "On-demand capture"
                    },
                    icon = Icons.Filled.CenterFocusStrong,
                    onClick = {
                        if (assistantState.isCaptureActive && !assistantState.isCapturePaused) {
                            onScanNowAndOpenSolve()
                        } else {
                            showCaptureConsentDialog = true
                        }
                    },
                    modifier = Modifier.testTag("home_start_assistant_button")
                )
            }
        }

        // 2 Glass Tiles: Import image & Floating bubble
        item {
            StaggeredEntrance(index = 2) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    GlassTileButton(
                        icon = Icons.Filled.ImageSearch,
                        title = "Import image",
                        subtitle = "Pick a screenshot",
                        active = false,
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("home_import_image_tile")
                    )
                    GlassTileButton(
                        icon = Icons.Filled.Layers,
                        title = "Floating bubble",
                        subtitle = if (assistantState.isOverlayActive) "Active · Tap to hide" else "Scan over apps",
                        active = assistantState.isOverlayActive,
                        onClick = {
                            if (assistantState.isOverlayActive) {
                                onStopOverlay()
                            } else {
                                showOverlayDialog = true
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("home_floating_bubble_tile")
                    )
                }
            }
        }

        // Quiet API key setup prompt only when locked
        if (!assistantState.isAiUnlocked) {
            item {
                StaggeredEntrance(index = 3) {
                    AiLockedBanner(
                        provider = preferences.activeProvider,
                        onOpenSettings = onOpenSettings
                    )
                }
            }
        }

        // Recent section header
        item {
            StaggeredEntrance(index = 4) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Recent",
                        style = MaterialTheme.typography.titleLarge,
                        color = glass.textPrimary
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Practice",
                            style = MaterialTheme.typography.labelMedium,
                            color = glass.textMuted,
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .clickable(onClick = onOpenTestQuiz)
                                .padding(horizontal = 4.dp, vertical = 14.dp)
                                .testTag("home_test_quiz_card")
                        )
                        if (recentQuestions.isNotEmpty()) {
                            Text(
                                text = "All",
                                style = MaterialTheme.typography.labelMedium,
                                color = AstraAccent,
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clickable(onClick = onOpenHistory)
                                    .padding(horizontal = 4.dp, vertical = 14.dp)
                                    .testTag("home_view_all_history")
                            )
                        }
                    }
                }
            }
        }

        if (recentQuestions.isEmpty()) {
            item {
                StaggeredEntrance(index = 5) {
                    GlassCard {
                        Text(
                            text = "No scans yet",
                            style = MaterialTheme.typography.titleMedium,
                            color = glass.textPrimary
                        )
                        Text(
                            text = "Scan a question or import a screenshot to see verified answers here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = glass.textMuted
                        )
                    }
                }
            }
        } else {
            itemsIndexed(recentQuestions, key = { _, rec -> rec.questionId }) { idx, record ->
                StaggeredEntrance(index = 5 + idx) {
                    RecentScanCard(
                        record = record,
                        onClick = { onOpenRecordInSolve(record) }
                    )
                }
            }
        }
    }
}

@Composable
private fun GlassTileButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val glass = LocalAstraGlass.current
    GlassCard(
        modifier = modifier.defaultMinSize(minHeight = 104.dp),
        contentPadding = PaddingValues(16.dp),
        onClick = onClick
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            tint = if (active) glass.success else AstraAccent,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = glass.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = glass.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun RecentScanCard(
    record: HistoryRecord,
    onClick: () -> Unit
) {
    val glass = LocalAstraGlass.current
    val agreed = record.verificationStatus == VerificationStatus.ELIGIBLE_FOR_AUTO
    val answerHeadline = buildRecentAnswerLine(record)

    GlassCard(
        contentPadding = PaddingValues(16.dp),
        onClick = onClick
    ) {
        Text(
            text = record.questionType.displayName,
            style = MaterialTheme.typography.bodySmall,
            color = glass.textMuted
        )
        Text(
            text = record.questionText,
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
            color = glass.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "$answerHeadline — ${record.checksAgreementLabel()}",
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
            color = if (agreed) glass.successText else glass.warningText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun buildRecentAnswerLine(record: HistoryRecord): String {
    val selectedId = record.selectedChoiceIds.firstOrNull()
    val choice = selectedId?.let { id -> record.choices.firstOrNull { it.id == id } }
    return when {
        choice != null -> "${choice.label} · ${choice.text}"
        record.answerText.isNotBlank() -> record.answerText
        else -> "Review needed"
    }
}
