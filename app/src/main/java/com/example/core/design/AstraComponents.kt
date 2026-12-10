package com.example.core.design

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Key
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.domain.model.AIProviderType
import com.example.ui.theme.LocalAstraGlass

/**
 * Calm glass prompt shown only when the active provider has no API key configured yet.
 */
@Composable
fun AiLockedBanner(
    provider: AIProviderType,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val glass = LocalAstraGlass.current
    GlassCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("ai_locked_banner")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Key,
                contentDescription = "API key required",
                tint = glass.warning,
                modifier = Modifier.size(22.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Add your ${provider.displayName} key",
                    style = MaterialTheme.typography.titleMedium,
                    color = glass.textPrimary
                )
                Text(
                    text = "Stored encrypted on-device in Android Keystore.",
                    style = MaterialTheme.typography.bodySmall,
                    color = glass.textMuted
                )
            }
        }
        Spacer(modifier = Modifier.height(2.dp))
        GlassPrimaryButton(
            text = "Open Settings",
            onClick = onOpenSettings,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("unlock_ai_settings_button")
        )
    }
}
