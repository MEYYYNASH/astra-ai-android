package com.example.feature.settings

import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.core.design.GlassCard
import com.example.core.design.GlassPrimaryButton
import com.example.core.design.GlassSecondaryButton
import com.example.core.design.formatApkSizeMb
import com.example.core.design.formatRelativeCheckedTime
import com.example.core.design.rememberReducedMotion
import com.example.domain.model.ReleaseInfo
import com.example.domain.model.UpdateCheckState
import com.example.ui.theme.AstraAccent
import com.example.ui.theme.LocalAstraGlass

/**
 * Spec Update Card (Settings, last card).
 * All states animate smoothly in place (no page change):
 * - Idle / UpToDate: "App update" · "v1.0.5 · Up to date" · grey "Stable" tag · "Check for updates" · footer "<repo> · Checked <time>"
 * - Checking: button disabled "Checking..." (Status Island expands "Checking GitHub Releases...")
 * - Available: title "vX.Y.Z available", blue "New" tag, release notes slide open (version, size, 3 bullets), "Download X.X MB"
 * - Downloading: progress bar slides in & fills, button "Downloading N%" (Status Island mirrors same %)
 * - Ready: button "Install update" -> launches Android system installer
 * - Error: amber line "Couldn't reach GitHub. Try again." + "Retry"
 * Before first download, explains and requests "Install unknown apps" permission.
 */
@Composable
fun UpdateCard(
    githubRepo: String,
    lastCheckedAt: Long,
    updateState: UpdateCheckState,
    canInstallPackages: () -> Boolean,
    createInstallUnknownAppsIntent: () -> Intent,
    onGithubRepoChange: (String) -> Unit,
    onCheckUpdates: (String) -> Unit,
    onDownloadUpdate: (ReleaseInfo) -> Unit,
    onInstallApk: (String) -> Boolean,
    onOpenReleasePage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val glass = LocalAstraGlass.current
    val reducedMotion = rememberReducedMotion()

    var editingRepo by remember { mutableStateOf(githubRepo.isBlank()) }
    var repoDraft by remember(githubRepo) { mutableStateOf(githubRepo) }
    var pendingDownloadRelease by remember { mutableStateOf<ReleaseInfo?>(null) }
    var installErrorHint by remember { mutableStateOf<String?>(null) }

    pendingDownloadRelease?.let { release ->
        AlertDialog(
            onDismissRequest = { pendingDownloadRelease = null },
            title = { Text("Allow app installs") },
            text = {
                Text(
                    "To install updates downloaded from GitHub Releases, Android requires the \"Install unknown apps\" permission for Astra. " +
                        "After enabling it in Settings, return here to download and install ${release.tagName}."
                )
            },
            confirmButton = {
                GlassPrimaryButton(
                    text = "Open Settings",
                    onClick = {
                        pendingDownloadRelease = null
                        runCatching { context.startActivity(createInstallUnknownAppsIntent()) }
                    }
                )
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pendingDownloadRelease = null
                        onDownloadUpdate(release)
                    }
                ) {
                    Text("Download anyway")
                }
            }
        )
    }

    val currentVersionLabel = "v${BuildConfig.VERSION_NAME}"
    val checkedLabel = remember(lastCheckedAt, updateState) {
        formatRelativeCheckedTime(lastCheckedAt)
    }
    val displayRepo = githubRepo.ifBlank { "Set repository" }

    GlassCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("update_card")
            .animateContentSize(
                animationSpec = if (reducedMotion) {
                    tween(1)
                } else {
                    spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow)
                }
            )
    ) {
        // Header row: "App update" label + subtle tag
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "App update",
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                color = glass.textMuted
            )
            val isNew = updateState is UpdateCheckState.UpdateAvailable
            Surface(
                shape = CircleShape,
                color = if (isNew) AstraAccent.copy(alpha = 0.16f) else glass.glassFill,
                border = BorderStroke(
                    1.dp,
                    if (isNew) AstraAccent.copy(alpha = 0.45f) else glass.glassBorder
                )
            ) {
                Text(
                    text = if (isNew) "New" else "Stable",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = if (isNew) AstraAccent else glass.textMuted,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }

        // Animated in-place state body
        AnimatedContent(
            targetState = updateState,
            transitionSpec = {
                if (reducedMotion) {
                    fadeIn(tween(1)) togetherWith fadeOut(tween(1))
                } else {
                    fadeIn(tween(300)) togetherWith fadeOut(tween(200))
                }
            },
            label = "update_card_state"
        ) { state ->
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when (state) {
                    UpdateCheckState.Idle,
                    is UpdateCheckState.UpToDate -> {
                        Text(
                            text = "$currentVersionLabel · Up to date",
                            style = MaterialTheme.typography.titleLarge,
                            color = glass.textPrimary
                        )
                        GlassPrimaryButton(
                            text = "Check for updates",
                            onClick = {
                                installErrorHint = null
                                onCheckUpdates(repoDraft)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("check_updates_button")
                        )
                    }

                    UpdateCheckState.Checking -> {
                        Text(
                            text = "$currentVersionLabel · Checking releases",
                            style = MaterialTheme.typography.titleLarge,
                            color = glass.textPrimary
                        )
                        GlassPrimaryButton(
                            text = "Checking...",
                            onClick = {},
                            enabled = false,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("check_updates_button")
                        )
                    }

                    is UpdateCheckState.UpdateAvailable -> {
                        val rel = state.release
                        val sizeText = formatApkSizeMb(rel.apkSizeBytes)
                        val bullets = remember(rel.releaseNotes) { extractShortBullets(rel.releaseNotes) }

                        Text(
                            text = "${rel.tagName} available",
                            style = MaterialTheme.typography.titleLarge,
                            color = glass.textPrimary
                        )

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(glass.glassFill)
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val metaLine = buildString {
                                append("Version ${rel.versionName}")
                                if (sizeText.isNotEmpty()) {
                                    append(" · ")
                                    append(sizeText)
                                }
                            }
                            Text(
                                text = metaLine,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = glass.textPrimary
                            )
                            bullets.forEach { bullet ->
                                Text(
                                    text = "- $bullet",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = glass.textMuted,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        if (rel.apkDownloadUrl != null) {
                            val downloadLabel = if (sizeText.isNotEmpty()) {
                                "Download $sizeText"
                            } else {
                                "Download update"
                            }
                            GlassPrimaryButton(
                                text = downloadLabel,
                                onClick = {
                                    installErrorHint = null
                                    if (!canInstallPackages()) {
                                        pendingDownloadRelease = rel
                                    } else {
                                        onDownloadUpdate(rel)
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("download_update_button")
                            )
                        } else {
                            GlassSecondaryButton(
                                text = "Open GitHub release",
                                onClick = { onOpenReleasePage(rel.htmlUrl) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    is UpdateCheckState.Downloading -> {
                        val animatedProgress by animateFloatAsState(
                            targetValue = (state.progressPercent / 100f).coerceIn(0f, 1f),
                            animationSpec = tween(durationMillis = 220),
                            label = "update_download_progress"
                        )
                        Text(
                            text = "Downloading update",
                            style = MaterialTheme.typography.titleLarge,
                            color = glass.textPrimary
                        )
                        LinearProgressIndicator(
                            progress = { animatedProgress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape),
                            color = AstraAccent,
                            trackColor = glass.glassBorder,
                            strokeCap = StrokeCap.Round
                        )
                        GlassPrimaryButton(
                            text = "Downloading ${state.progressPercent}%",
                            onClick = {},
                            enabled = false,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("downloading_update_button")
                        )
                    }

                    is UpdateCheckState.ReadyToInstall -> {
                        Text(
                            text = if (state.signatureVerified) {
                                "Update ready to install"
                            } else {
                                "Signature check failed"
                            },
                            style = MaterialTheme.typography.titleLarge,
                            color = if (state.signatureVerified) glass.textPrimary else glass.warningText
                        )
                        Text(
                            text = state.detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (state.signatureVerified) glass.textMuted else glass.warningText
                        )
                        if (state.signatureVerified) {
                            GlassPrimaryButton(
                                text = "Install update",
                                onClick = {
                                    if (!canInstallPackages()) {
                                        runCatching { context.startActivity(createInstallUnknownAppsIntent()) }
                                        installErrorHint = "Enable Install unknown apps, then tap Install update again."
                                    } else {
                                        val launched = onInstallApk(state.filePath)
                                        if (!launched) {
                                            installErrorHint = "Could not open the system installer."
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("install_update_button")
                            )
                        } else {
                            GlassSecondaryButton(
                                text = "Check again",
                                onClick = { onCheckUpdates(repoDraft) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (!installErrorHint.isNullOrBlank()) {
                            Text(
                                text = installErrorHint.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = glass.warningText
                            )
                        }
                    }

                    is UpdateCheckState.Error -> {
                        Text(
                            text = "$currentVersionLabel · Check failed",
                            style = MaterialTheme.typography.titleLarge,
                            color = glass.textPrimary
                        )
                        Text(
                            text = if (githubRepo.isBlank()) {
                                "Set a public GitHub repository below, then retry."
                            } else {
                                "Couldn't reach GitHub. Try again."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = glass.warningText
                        )
                        GlassSecondaryButton(
                            text = "Retry",
                            onClick = { onCheckUpdates(repoDraft) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("retry_update_button")
                        )
                    }
                }
            }
        }

        // Collapsible repository field (shown when empty or when user taps footer)
        AnimatedVisibility(
            visible = editingRepo,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = repoDraft,
                    onValueChange = {
                        repoDraft = it
                        onGithubRepoChange(it)
                    },
                    label = { Text("GitHub repository (owner/repo)") },
                    placeholder = { Text("owner/astra-ai-answer") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("github_repo_input")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = { editingRepo = false }) {
                        Text("Done")
                    }
                }
            }
        }

        // Quiet footer: "<repo> · Checked <time>"
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable { editingRepo = !editingRepo }
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "$displayRepo · Checked $checkedLabel",
                style = MaterialTheme.typography.bodySmall,
                color = glass.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = if (editingRepo) "Hide" else "Edit",
                style = MaterialTheme.typography.labelSmall,
                color = AstraAccent
            )
        }
    }
}

private fun extractShortBullets(notes: String): List<String> {
    val lines = notes
        .lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith(">") }
        .map { line ->
            line.removePrefix("- ")
                .removePrefix("* ")
                .removePrefix("• ")
                .replace("**", "")
                .replace("`", "")
                .trim()
        }
        .filter { it.isNotBlank() && !it.startsWith("APK SHA-256", ignoreCase = true) }
        .take(3)
        .toList()

    return if (lines.isNotEmpty()) {
        lines
    } else {
        listOf("Performance and stability improvements.")
    }
}
