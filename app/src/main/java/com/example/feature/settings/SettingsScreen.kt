package com.example.feature.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.core.design.StatusPill
import com.example.core.permissions.PermissionHelper
import com.example.core.permissions.PermissionSnapshot
import com.example.data.preferences.AstraPreferences
import com.example.domain.model.AIModelInfo
import com.example.domain.model.AIProviderType
import com.example.domain.model.ReleaseInfo
import com.example.domain.model.SelectionMode
import com.example.domain.model.UpdateCheckState
import com.example.feature.SettingsActionFeedback
import com.example.ui.theme.AstraError
import com.example.ui.theme.AstraInfo
import com.example.ui.theme.AstraSuccess
import com.example.ui.theme.AstraWarning
import com.example.ui.theme.ThemePreference

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    preferences: AstraPreferences,
    configuredProviderIds: Set<String>,
    discoveredModels: Map<AIProviderType, List<AIModelInfo>>,
    permissions: PermissionSnapshot,
    feedback: SettingsActionFeedback,
    updateState: UpdateCheckState,
    maskedKeyHintProvider: (AIProviderType) -> String?,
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
    onRedactSensitiveChange: (Boolean) -> Unit,
    onSaveImageHistoryChange: (Boolean) -> Unit,
    onGithubRepoChange: (String) -> Unit,
    onCheckUpdates: (String) -> Unit,
    onDownloadUpdate: (ReleaseInfo) -> Unit,
    onOpenReleasePage: (String) -> Unit,
    onClearAllData: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activeProvider = preferences.activeProvider
    val hasKeyForActive = configuredProviderIds.contains(activeProvider.id)
    val maskedHint = remember(activeProvider, configuredProviderIds) {
        maskedKeyHintProvider(activeProvider)
    }

    var apiKeyDraft by remember(activeProvider) { mutableStateOf("") }
    var showApiKey by remember { mutableStateOf(false) }
    var customModelDraft by remember(activeProvider, preferences.activeModelId) {
        mutableStateOf(preferences.activeModelId)
    }
    var customBaseUrlDraft by remember(preferences.customBaseUrl) {
        mutableStateOf(preferences.customBaseUrl)
    }
    var githubRepoDraft by remember(preferences.githubOwnerRepo) {
        mutableStateOf(preferences.githubOwnerRepo)
    }
    var showClearDataDialog by remember { mutableStateOf(false) }

    val availableModels = discoveredModels[activeProvider].orEmpty()
    val languages = listOf("English", "Khmer", "Chinese", "Spanish", "French", "Japanese")

    if (showClearDataDialog) {
        AlertDialog(
            onDismissRequest = { showClearDataDialog = false },
            title = { Text("Clear All Application Data?") },
            text = {
                Text("This permanently erases all Room history, saved screenshots, DataStore preferences, and Android Keystore encrypted API keys.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClearDataDialog = false
                        onClearAllData()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AstraError)
                ) {
                    Text("Erase Everything")
                }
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
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = "Configure your own API key, live supported models, permissions, and privacy.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // 1. AI Provider & BYOK Keystore Credential Section
        item {
            SettingsCard(title = "AI Provider & Personal API Key (BYOK)") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusPill(
                        label = if (hasKeyForActive) "AI Unlocked" else "AI Locked — Key Required",
                        color = if (hasKeyForActive) AstraSuccess else AstraWarning
                    )
                    Icon(
                        imageVector = if (hasKeyForActive) Icons.Filled.LockOpen else Icons.Filled.Lock,
                        contentDescription = null,
                        tint = if (hasKeyForActive) AstraSuccess else AstraWarning
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AIProviderType.entries.forEach { provider ->
                        val unlocked = configuredProviderIds.contains(provider.id)
                        FilterChip(
                            selected = activeProvider == provider,
                            onClick = { onSelectProvider(provider) },
                            label = {
                                Text(if (unlocked) "${provider.displayName} ✓" else provider.displayName)
                            },
                            modifier = Modifier.testTag("provider_chip_${provider.id}")
                        )
                    }
                }

                if (activeProvider == AIProviderType.CUSTOM) {
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = customBaseUrlDraft,
                        onValueChange = {
                            customBaseUrlDraft = it
                            onCustomBaseUrlChange(it)
                        },
                        label = { Text("HTTPS Base URL (OpenAI-compatible)") },
                        placeholder = { Text("https://api.your-proxy.com/v1") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                if (maskedHint != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = AstraSuccess.copy(alpha = 0.12f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Key, contentDescription = null, tint = AstraSuccess, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Stored in Keystore: $maskedHint",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AstraSuccess
                                )
                            }
                            IconButton(
                                onClick = { onDeleteApiKey(activeProvider) },
                                modifier = Modifier
                                    .size(32.dp)
                                    .testTag("delete_api_key_button")
                            ) {
                                Icon(Icons.Filled.Delete, contentDescription = "Delete API key", tint = AstraError, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }

                OutlinedTextField(
                    value = apiKeyDraft,
                    onValueChange = { apiKeyDraft = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("api_key_input"),
                    label = { Text("${activeProvider.displayName} API Key") },
                    placeholder = { Text(activeProvider.keyHint) },
                    singleLine = true,
                    visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showApiKey = !showApiKey }) {
                            Icon(
                                imageVector = if (showApiKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = if (showApiKey) "Hide key" else "Show key"
                            )
                        }
                    },
                    shape = RoundedCornerShape(14.dp)
                )

                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            onSaveApiKey(activeProvider, apiKeyDraft)
                            apiKeyDraft = ""
                        },
                        enabled = apiKeyDraft.isNotBlank() && !feedback.isLoading,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("save_api_key_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("Save & Fetch Models")
                    }
                    OutlinedButton(
                        onClick = onTestConnection,
                        enabled = hasKeyForActive && !feedback.isLoading,
                        modifier = Modifier.testTag("test_connection_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("Test")
                    }
                }

                if (feedback.isLoading) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = feedback.message ?: "Working...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else if (!feedback.message.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = feedback.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (feedback.isError) AstraError else AstraSuccess
                    )
                }
            }
        }

        // 2. Dynamic Model Selector (Supported Models on User's Own Key)
        item {
            SettingsCard(title = "Supported Models for Your Key") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (hasKeyForActive) {
                            "Active: ${preferences.activeModelId}"
                        } else {
                            "Enter your API key above to load all models supported by your key."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onFetchModels,
                        enabled = hasKeyForActive && !feedback.isLoading,
                        modifier = Modifier.testTag("refresh_models_button")
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh supported models")
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                if (availableModels.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        availableModels.take(18).forEach { model ->
                            val selected = preferences.activeModelId.equals(model.id, ignoreCase = true)
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                },
                                border = if (selected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = hasKeyForActive) {
                                        onSelectModel(activeProvider, model.id)
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    RadioButton(
                                        selected = selected,
                                        onClick = if (hasKeyForActive) {
                                            { onSelectModel(activeProvider, model.id) }
                                        } else null
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = model.displayName,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "${model.id} • ${model.tier.label}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = customModelDraft,
                        onValueChange = { customModelDraft = it },
                        enabled = hasKeyForActive,
                        label = { Text("Custom / Exact Model ID") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp)
                    )
                    Button(
                        onClick = { onSelectModel(activeProvider, customModelDraft) },
                        enabled = hasKeyForActive && customModelDraft.isNotBlank(),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("Apply")
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                SettingsToggleRow(
                    title = "High Thinking Mode",
                    subtitle = "Deep reasoning (HIGH thinking level, ideal for gemini-4-carbon math/STEM).",
                    checked = preferences.highThinkingEnabled,
                    enabled = hasKeyForActive,
                    onCheckedChange = onHighThinkingChange
                )
                SettingsToggleRow(
                    title = "Send Image with OCR Text",
                    subtitle = "Opt-in multimodal vision upload for diagram/math questions (off by default).",
                    checked = preferences.includeImageInput,
                    enabled = hasKeyForActive,
                    onCheckedChange = onIncludeImageChange
                )
            }
        }

        // 3. Appearance, Language & Selection Mode
        item {
            SettingsCard(title = "Language, Theme & Selection") {
                Text("Default Explanation Language", style = MaterialTheme.typography.labelMedium)
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    languages.forEach { lang ->
                        FilterChip(
                            selected = preferences.defaultLanguage == lang,
                            onClick = { onLanguageChange(lang) },
                            label = { Text(lang) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Text("Theme", style = MaterialTheme.typography.labelMedium)
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemePreference.entries.forEach { theme ->
                        FilterChip(
                            selected = preferences.themePreference == theme,
                            onClick = { onThemeChange(theme) },
                            label = { Text(theme.name.lowercase().replaceFirstChar { it.uppercase() }) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Text("Default Answer Mode", style = MaterialTheme.typography.labelMedium)
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SelectionMode.entries.forEach { mode ->
                        FilterChip(
                            selected = preferences.selectionMode == mode,
                            onClick = { onSelectionModeChange(mode) },
                            label = { Text(mode.displayName) }
                        )
                    }
                }
            }
        }

        // 4. Permissions & System Capabilities
        item {
            SettingsCard(title = "Overlay & System Permissions") {
                PermissionRow(
                    title = "Floating Assistant Overlay",
                    granted = permissions.overlayGranted,
                    actionLabel = "Configure",
                    onAction = { context.startActivity(PermissionHelper.createOverlaySettingsIntent(context)) }
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Astra does not request Accessibility Service or SMS permissions so APKs remain compatible with Google Play Protect.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // 5. Privacy & Security Controls
        item {
            SettingsCard(title = "Privacy & Local Data") {
                SettingsToggleRow(
                    title = "Redact Sensitive PII Before AI",
                    subtitle = "Automatically masks emails, card numbers, phone numbers, and tokens from OCR text.",
                    checked = preferences.redactSensitiveData,
                    enabled = true,
                    onCheckedChange = onRedactSensitiveChange
                )
                SettingsToggleRow(
                    title = "Save Screenshot Image History",
                    subtitle = "Opt-in local screenshot storage (off by default for privacy).",
                    checked = preferences.saveImageHistory,
                    enabled = true,
                    onCheckedChange = onSaveImageHistoryChange
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { showClearDataDialog = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("clear_all_data_button"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = AstraError),
                    border = BorderStroke(1.dp, AstraError.copy(alpha = 0.6f))
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Clear All Application Data & Keys")
                }
            }
        }

        // 6. GitHub Release Update System
        item {
            SettingsCard(title = "Updates (GitHub Releases)") {
                OutlinedTextField(
                    value = githubRepoDraft,
                    onValueChange = {
                        githubRepoDraft = it
                        onGithubRepoChange(it)
                    },
                    label = { Text("GitHub Repository (owner/repo or URL)") },
                    placeholder = { Text("your-username/astra-ai-answer") },
                    supportingText = { Text("Auto-filled by GitHub Actions builds; repository must be public to check releases.") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Current: v${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = { onCheckUpdates(githubRepoDraft) },
                        modifier = Modifier.testTag("check_updates_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Filled.SystemUpdate, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Check Updates")
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                when (updateState) {
                    UpdateCheckState.Idle -> Unit
                    UpdateCheckState.Checking -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Checking GitHub Releases...", style = MaterialTheme.typography.bodySmall)
                    }
                    is UpdateCheckState.UpToDate -> Text(
                        text = "You are on the latest version (v${updateState.currentVersionName}).",
                        style = MaterialTheme.typography.bodySmall,
                        color = AstraSuccess
                    )
                    is UpdateCheckState.UpdateAvailable -> {
                        val rel = updateState.release
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Update available: ${rel.tagName} (code ${rel.versionCode})",
                                style = MaterialTheme.typography.titleSmall,
                                color = AstraInfo
                            )
                            Text(
                                text = rel.releaseNotes.take(240),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (rel.apkDownloadUrl != null) {
                                    Button(onClick = { onDownloadUpdate(rel) }) {
                                        Icon(Icons.Filled.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Download & Verify APK")
                                    }
                                }
                                OutlinedButton(onClick = { onOpenReleasePage(rel.htmlUrl) }) {
                                    Text("Release Page")
                                }
                            }
                        }
                    }
                    is UpdateCheckState.Downloading -> {
                        Text("Downloading APK (${updateState.progressPercent}%)...", style = MaterialTheme.typography.bodySmall)
                        LinearProgressIndicator(
                            progress = { updateState.progressPercent / 100f },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    is UpdateCheckState.ReadyToInstall -> {
                        Text(
                            text = updateState.detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (updateState.signatureVerified) AstraSuccess else AstraError
                        )
                    }
                    is UpdateCheckState.Error -> {
                        Text(
                            text = updateState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = AstraError
                        )
                    }
                }
            }
        }

        // 7. About Astra
        item {
            SettingsCard(title = "About Astra AI Answer") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text("Astra AI Answer v${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Zero embedded API keys • Android Keystore AES-256-GCM • On-device ML Kit OCR • Independent Answer Verification. AI confidence scores are estimates, not guarantees of accuracy.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(modifier = Modifier.width(10.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

@Composable
private fun PermissionRow(
    title: String,
    granted: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            Icon(
                imageVector = Icons.Filled.CheckCircle,
                contentDescription = null,
                tint = if (granted) AstraSuccess else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column {
                Text(text = title, style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = if (granted) "Enabled" else "Not enabled",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (granted) AstraSuccess else AstraWarning
                )
            }
        }
        OutlinedButton(onClick = onAction, shape = RoundedCornerShape(12.dp)) {
            Text(actionLabel)
        }
    }
}
