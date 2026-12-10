package com.example.feature.settings

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.design.GlassCard
import com.example.core.design.GlassPrimaryButton
import com.example.core.design.GlassSecondaryButton
import com.example.core.design.GlassToggleRow
import com.example.core.design.StaggeredEntrance
import com.example.data.preferences.AstraPreferences
import com.example.domain.model.AIModelInfo
import com.example.domain.model.AIProviderType
import com.example.domain.model.ReleaseInfo
import com.example.domain.model.SelectionMode
import com.example.domain.model.UpdateCheckState
import com.example.feature.SettingsActionFeedback
import com.example.ui.theme.AstraAccent
import com.example.ui.theme.AstraDanger
import com.example.ui.theme.LocalAstraGlass
import com.example.ui.theme.ThemePreference

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    preferences: AstraPreferences,
    configuredProviderIds: Set<String>,
    discoveredModels: Map<AIProviderType, List<AIModelInfo>>,
    feedback: SettingsActionFeedback,
    updateState: UpdateCheckState,
    maskedKeyHintProvider: (AIProviderType) -> String?,
    canInstallPackages: () -> Boolean,
    createInstallUnknownAppsIntent: () -> Intent,
    onSelectProvider: (AIProviderType) -> Unit,
    onSaveApiKey: (AIProviderType, String) -> Unit,
    onDeleteApiKey: (AIProviderType) -> Unit,
    onFetchModels: () -> Unit,
    onTestConnection: () -> Unit,
    onSelectModel: (AIProviderType, String) -> Unit,
    onCustomBaseUrlChange: (String) -> Unit,
    onHighThinkingChange: (Boolean) -> Unit,
    onIncludeImageChange: (Boolean) -> Unit,
    onLanguageChange: (String) -> Unit,
    onThemeChange: (ThemePreference) -> Unit,
    onSelectionModeChange: (SelectionMode) -> Unit,
    onHapticFeedbackChange: (Boolean) -> Unit,
    onSoundEffectsChange: (Boolean) -> Unit,
    onRedactSensitiveChange: (Boolean) -> Unit,
    onGithubRepoChange: (String) -> Unit,
    onCheckUpdates: (String) -> Unit,
    onDownloadUpdate: (ReleaseInfo) -> Unit,
    onInstallApk: (String) -> Boolean,
    onOpenReleasePage: (String) -> Unit,
    onClearAllData: () -> Unit,
    contentPadding: PaddingValues = PaddingValues(18.dp),
    modifier: Modifier = Modifier
) {
    val glass = LocalAstraGlass.current
    val activeProvider = preferences.activeProvider
    val hasKeyForActive = configuredProviderIds.contains(activeProvider.id)
    val maskedHint = remember(activeProvider, configuredProviderIds) {
        maskedKeyHintProvider(activeProvider)
    }

    var apiKeyDraft by remember(activeProvider) { mutableStateOf("") }
    var showApiKey by remember { mutableStateOf(false) }
    var customBaseUrlDraft by remember(preferences.customBaseUrl) {
        mutableStateOf(preferences.customBaseUrl)
    }
    var showModelSheet by remember { mutableStateOf(false) }
    var showClearDataDialog by remember { mutableStateOf(false) }

    val availableModels = discoveredModels[activeProvider].orEmpty()
    val languages = listOf("English", "Khmer", "Chinese", "Spanish", "French", "Japanese")

    if (showModelSheet) {
        ModelBrowserSheet(
            provider = activeProvider,
            activeModelId = preferences.activeModelId,
            models = availableModels,
            isLoading = feedback.isLoading,
            onSelectModel = { modelId -> onSelectModel(activeProvider, modelId) },
            onRefreshModels = onFetchModels,
            onDismiss = { showModelSheet = false }
        )
    }

    if (showClearDataDialog) {
        AlertDialog(
            onDismissRequest = { showClearDataDialog = false },
            title = { Text("Clear local data") },
            text = {
                Text("This permanently erases your local history, preferences, and encrypted API keys.")
            },
            confirmButton = {
                GlassPrimaryButton(
                    text = "Clear all",
                    containerColor = AstraDanger,
                    onClick = {
                        showClearDataDialog = false
                        onClearAllData()
                    }
                )
            },
            dismissButton = {
                TextButton(onClick = { showClearDataDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("settings_screen"),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            StaggeredEntrance(index = 0) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Settings",
                        style = MaterialTheme.typography.displaySmall,
                        color = glass.textPrimary
                    )
                    Text(
                        text = "Your API key stays encrypted on this device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = glass.textMuted
                    )
                }
            }
        }

        // 1. Provider Card
        item {
            StaggeredEntrance(index = 1) {
                GlassCard {
                    Text(
                        text = "Provider",
                        style = MaterialTheme.typography.titleLarge,
                        color = glass.textPrimary
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AIProviderType.entries.forEach { provider ->
                            val selected = activeProvider == provider
                            val unlocked = configuredProviderIds.contains(provider.id)
                            GlassChoicePill(
                                label = when (provider) {
                                    AIProviderType.GEMINI -> "Gemini"
                                    AIProviderType.OPENAI -> "OpenAI"
                                    AIProviderType.CLAUDE -> "Claude"
                                    AIProviderType.CUSTOM -> "Custom"
                                },
                                selected = selected,
                                dotActive = unlocked,
                                onClick = { onSelectProvider(provider) },
                                modifier = Modifier.testTag("provider_chip_${provider.id}")
                            )
                        }
                    }

                    if (activeProvider == AIProviderType.CUSTOM) {
                        OutlinedTextField(
                            value = customBaseUrlDraft,
                            onValueChange = {
                                customBaseUrlDraft = it
                                onCustomBaseUrlChange(it)
                            },
                            label = { Text("HTTPS base URL") },
                            placeholder = { Text("https://api.example.com/v1") },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    if (maskedHint != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Key saved · $maskedHint",
                                style = MaterialTheme.typography.bodySmall,
                                color = glass.successText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { onDeleteApiKey(activeProvider) },
                                modifier = Modifier.testTag("delete_api_key_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Delete,
                                    contentDescription = "Remove API key",
                                    tint = glass.danger,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = apiKeyDraft,
                        onValueChange = { apiKeyDraft = it },
                        label = { Text("${activeProvider.displayName} API key") },
                        placeholder = { Text(activeProvider.keyHint) },
                        singleLine = true,
                        visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showApiKey = !showApiKey }) {
                                Icon(
                                    imageVector = if (showApiKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = if (showApiKey) "Hide API key" else "Show API key"
                                )
                            }
                        },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("api_key_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        GlassPrimaryButton(
                            text = if (feedback.isLoading) "Saving..." else "Save key",
                            enabled = apiKeyDraft.isNotBlank() && !feedback.isLoading,
                            onClick = {
                                onSaveApiKey(activeProvider, apiKeyDraft)
                                apiKeyDraft = ""
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("save_api_key_button")
                        )
                        GlassSecondaryButton(
                            text = "Test",
                            enabled = hasKeyForActive && !feedback.isLoading,
                            onClick = onTestConnection,
                            modifier = Modifier.testTag("test_connection_button")
                        )
                    }

                    if (!feedback.message.isNullOrBlank()) {
                        Text(
                            text = feedback.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (feedback.isError) glass.warningText else glass.successText
                        )
                    }
                }
            }
        }

        // 2. Model Card
        item {
            StaggeredEntrance(index = 2) {
                GlassCard {
                    Text(
                        text = "Model",
                        style = MaterialTheme.typography.titleLarge,
                        color = glass.textPrimary
                    )
                    Text(
                        text = preferences.activeModelId,
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                        color = glass.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val browseLabel = if (availableModels.isNotEmpty()) {
                        "Browse ${availableModels.size} models"
                    } else {
                        "Browse models"
                    }
                    GlassSecondaryButton(
                        text = browseLabel,
                        enabled = hasKeyForActive,
                        onClick = {
                            if (availableModels.isEmpty()) onFetchModels()
                            showModelSheet = true
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("browse_models_button")
                    )
                    GlassToggleRow(
                        label = "High thinking",
                        subtitle = "Deeper reasoning for multi-step math and science",
                        checked = preferences.highThinkingEnabled,
                        enabled = hasKeyForActive,
                        onCheckedChange = onHighThinkingChange
                    )
                }
            }
        }

        // 3. Toggles & Preferences Card
        item {
            StaggeredEntrance(index = 3) {
                GlassCard {
                    Text(
                        text = "Preferences",
                        style = MaterialTheme.typography.titleLarge,
                        color = glass.textPrimary
                    )

                    GlassToggleRow(
                        label = "Hide personal info",
                        subtitle = "Mask emails, cards, and phone numbers before AI",
                        checked = preferences.redactSensitiveData,
                        onCheckedChange = onRedactSensitiveChange
                    )
                    GlassToggleRow(
                        label = "Send image too",
                        subtitle = "Attach cropped screenshot for diagrams and equations",
                        checked = preferences.includeImageInput,
                        enabled = hasKeyForActive,
                        onCheckedChange = onIncludeImageChange
                    )
                    GlassToggleRow(
                        label = "Haptic feedback",
                        subtitle = "Subtle vibration on scan capture and answers",
                        checked = preferences.hapticFeedbackEnabled,
                        onCheckedChange = onHapticFeedbackChange
                    )
                    GlassToggleRow(
                        label = "Sound effects",
                        subtitle = "Soft chimes when ringer is on",
                        checked = preferences.soundEffectsEnabled,
                        onCheckedChange = onSoundEffectsChange
                    )

                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Language",
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        color = glass.textMuted
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        languages.forEach { lang ->
                            GlassChoicePill(
                                label = lang,
                                selected = preferences.defaultLanguage == lang,
                                onClick = { onLanguageChange(lang) }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Theme",
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        color = glass.textMuted
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemePreference.entries.forEach { theme ->
                            GlassChoicePill(
                                label = theme.name.lowercase().replaceFirstChar { it.uppercase() },
                                selected = preferences.themePreference == theme,
                                onClick = { onThemeChange(theme) }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Answer mode",
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        color = glass.textMuted
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SelectionMode.entries.forEach { mode ->
                            GlassChoicePill(
                                label = mode.displayName,
                                selected = preferences.selectionMode == mode,
                                onClick = { onSelectionModeChange(mode) }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                    GlassSecondaryButton(
                        text = "Clear local data",
                        contentColor = glass.danger,
                        borderColor = glass.danger.copy(alpha = 0.45f),
                        onClick = { showClearDataDialog = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("clear_all_data_button")
                    )
                }
            }
        }

        // 4. Update Card (LAST card per spec)
        item {
            StaggeredEntrance(index = 4) {
                UpdateCard(
                    githubRepo = preferences.githubOwnerRepo,
                    lastCheckedAt = preferences.lastUpdateCheckedAt,
                    updateState = updateState,
                    canInstallPackages = canInstallPackages,
                    createInstallUnknownAppsIntent = createInstallUnknownAppsIntent,
                    onGithubRepoChange = onGithubRepoChange,
                    onCheckUpdates = onCheckUpdates,
                    onDownloadUpdate = onDownloadUpdate,
                    onInstallApk = onInstallApk,
                    onOpenReleasePage = onOpenReleasePage
                )
            }
        }
    }
}

@Composable
private fun GlassChoicePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    dotActive: Boolean = false
) {
    val glass = LocalAstraGlass.current
    Surface(
        shape = CircleShape,
        color = if (selected) AstraAccent else glass.glassFill,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) AstraAccent else glass.glassBorder
        ),
        modifier = modifier
            .defaultMinSize(minHeight = 40.dp)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                ),
                color = if (selected) Color.White else glass.textPrimary
            )
            if (dotActive) {
                Surface(
                    shape = CircleShape,
                    color = if (selected) Color.White else glass.success,
                    modifier = Modifier.size(6.dp)
                ) {}
            }
        }
    }
}
