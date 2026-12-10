package com.example.core.design

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.AssistantStage
import com.example.domain.model.AssistantUiState
import com.example.domain.model.UpdateCheckState
import com.example.ui.theme.AstraAccent
import com.example.ui.theme.AstraIslandBorder
import com.example.ui.theme.AstraIslandSurface
import com.example.ui.theme.AstraSuccess
import com.example.ui.theme.AstraWarning
import com.example.ui.theme.LocalAstraGlass
import kotlinx.coroutines.delay

/**
 * Status Island: black 82% pill at top center. The ONLY place for app status.
 * - Idle: green dot + "Ready · <model>" (or amber dot + "Add API key" when locked).
 * - Busy: morphs smoothly into a wide card with progress bar, step text, and pulsing blue dot.
 * - Tap when idle: briefly reveals usage (calls, tokens) then collapses.
 */
@Composable
fun StatusIsland(
    assistantState: AssistantUiState,
    updateState: UpdateCheckState,
    totalCalls: Int,
    totalTokens: Long,
    modifier: Modifier = Modifier
) {
    val reducedMotion = rememberReducedMotion()
    var showUsage by remember { mutableStateOf(false) }

    val busyInfo = remember(assistantState.stage, updateState) {
        when {
            updateState is UpdateCheckState.Checking ->
                IslandBusyState(stepText = "Checking GitHub Releases...", progress = null)
            updateState is UpdateCheckState.Downloading ->
                IslandBusyState(
                    stepText = "Downloading update · ${updateState.progressPercent}%",
                    progress = updateState.progressPercent / 100f
                )
            assistantState.stage == AssistantStage.SCANNING ->
                IslandBusyState(stepText = "Reading screen text...", progress = null)
            assistantState.stage == AssistantStage.PROCESSING ->
                IslandBusyState(stepText = "Analyzing with ${assistantState.activeModelId}...", progress = null)
            assistantState.stage == AssistantStage.SELECTING ->
                IslandBusyState(stepText = "Copying verified answer...", progress = null)
            else -> null
        }
    }

    LaunchedEffect(showUsage, busyInfo) {
        if (busyInfo != null) {
            showUsage = false
        } else if (showUsage) {
            delay(3_600L)
            showUsage = false
        }
    }

    val pulseAlpha by if (busyInfo != null && !reducedMotion) {
        val infinite = rememberInfiniteTransition(label = "island_pulse")
        infinite.animateFloat(
            initialValue = 0.35f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 750, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "island_dot_alpha"
        )
    } else {
        remember { mutableStateOf(1f) }
    }

    val cornerRadius by animateDpAsState(
        targetValue = if (busyInfo != null) 24.dp else 999.dp,
        animationSpec = if (reducedMotion) {
            tween(1)
        } else {
            spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow)
        },
        label = "island_corner"
    )
    val shape = RoundedCornerShape(cornerRadius)

    Box(
        modifier = modifier
            .testTag("status_island")
            .shadow(
                elevation = 18.dp,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = 0.55f),
                spotColor = Color.Black.copy(alpha = 0.65f)
            )
            .clip(shape)
            .background(AstraIslandSurface)
            .border(BorderStroke(1.dp, AstraIslandBorder), shape)
            .clickable(
                enabled = busyInfo == null,
                role = Role.Button,
                onClick = { showUsage = !showUsage }
            )
            .animateContentSize(
                animationSpec = if (reducedMotion) {
                    tween(1)
                } else {
                    spring(dampingRatio = 0.74f, stiffness = Spring.StiffnessMediumLow)
                }
            )
            .widthIn(min = 148.dp, max = if (busyInfo != null) 340.dp else 300.dp)
            .padding(
                horizontal = if (busyInfo != null) 18.dp else 16.dp,
                vertical = if (busyInfo != null) 13.dp else 10.dp
            )
    ) {
        if (busyInfo != null) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .graphicsLayer { alpha = pulseAlpha }
                            .clip(CircleShape)
                            .background(AstraAccent)
                    )
                    Text(
                        text = busyInfo.stepText,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                        color = Color(0xFFEEF1F8),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (busyInfo.progress != null) {
                    val smoothProgress by animateFloatAsState(
                        targetValue = busyInfo.progress.coerceIn(0f, 1f),
                        animationSpec = tween(durationMillis = 220),
                        label = "island_progress"
                    )
                    LinearProgressIndicator(
                        progress = { smoothProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(CircleShape),
                        color = AstraAccent,
                        trackColor = Color.White.copy(alpha = 0.14f),
                        strokeCap = StrokeCap.Round
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(CircleShape),
                        color = AstraAccent,
                        trackColor = Color.White.copy(alpha = 0.14f),
                        strokeCap = StrokeCap.Round
                    )
                }
            }
        } else {
            val dotColor = if (assistantState.isAiUnlocked) AstraSuccess else AstraWarning
            val idleText = if (assistantState.isAiUnlocked) {
                "Ready · ${assistantState.activeModelId}"
            } else {
                "Add API key · ${assistantState.activeProvider.displayName}"
            }
            val usageText = "$totalCalls calls · ${formatCompactTokens(totalTokens)} tokens"

            AnimatedContent(
                targetState = showUsage,
                transitionSpec = {
                    fadeIn(tween(220)) togetherWith fadeOut(tween(180))
                },
                label = "island_idle_usage"
            ) { showingUsage ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (showingUsage) AstraAccent else dotColor)
                    )
                    Text(
                        text = if (showingUsage) usageText else idleText,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                        color = Color(0xFFEEF1F8),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

private data class IslandBusyState(
    val stepText: String,
    val progress: Float?
)

data class GlassNavItem(
    val id: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

/**
 * Dynamic Nav: floating glass pill with 3 tabs (Home, Solve, Settings).
 * Blue indicator springs to active tab; only active tab shows label.
 * Shrinks to icons-only on scroll down, restores on scroll up.
 */
@Composable
fun DynamicGlassNav(
    items: List<GlassNavItem>,
    selectedId: String,
    compact: Boolean,
    onSelect: (GlassNavItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val glass = LocalAstraGlass.current
    val reducedMotion = rememberReducedMotion()
    val horizontalPad by animateDpAsState(
        targetValue = if (compact) 6.dp else 8.dp,
        animationSpec = if (reducedMotion) tween(1) else spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMedium),
        label = "nav_pad"
    )

    Box(
        modifier = modifier
            .testTag("dynamic_glass_nav")
            .shadow(
                elevation = 20.dp,
                shape = CircleShape,
                ambientColor = Color.Black.copy(alpha = if (glass.isDark) 0.55f else 0.16f),
                spotColor = Color.Black.copy(alpha = if (glass.isDark) 0.65f else 0.18f)
            )
            .clip(CircleShape)
            .background(glass.navFill)
            .border(BorderStroke(1.dp, glass.navBorder), CircleShape)
            .animateContentSize(
                animationSpec = if (reducedMotion) {
                    tween(1)
                } else {
                    spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium)
                }
            )
            .padding(horizontal = horizontalPad, vertical = 6.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEach { item ->
                val isSelected = item.id == selectedId
                val pillColor = if (isSelected) AstraAccent else Color.Transparent
                val contentTint = when {
                    isSelected -> Color.White
                    else -> glass.textMuted
                }

                Row(
                    modifier = Modifier
                        .testTag(item.testTag)
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(CircleShape)
                        .background(pillColor)
                        .semantics {
                            selected = isSelected
                            contentDescription = item.label
                        }
                        .clickable(role = Role.Tab) { onSelect(item) }
                        .padding(
                            horizontal = if (isSelected && !compact) 18.dp else 14.dp,
                            vertical = 10.dp
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = if (isSelected) item.selectedIcon else item.unselectedIcon,
                        contentDescription = null,
                        tint = contentTint,
                        modifier = Modifier.size(20.dp)
                    )
                    AnimatedVisibility(
                        visible = isSelected && !compact,
                        enter = if (reducedMotion) fadeIn(tween(1)) else fadeIn(tween(200)) + expandHorizontally(
                            animationSpec = spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMedium)
                        ),
                        exit = if (reducedMotion) fadeOut(tween(1)) else fadeOut(tween(140)) + shrinkHorizontally(
                            animationSpec = tween(180)
                        )
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = item.label,
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}
