package com.example.core.design

import android.os.Build
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.domain.model.HistoryRecord
import com.example.domain.model.VerificationStatus
import com.example.domain.model.VerifiedAnswer
import com.example.ui.theme.AstraAccent
import com.example.ui.theme.AstraAccent2
import com.example.ui.theme.AstraGlowBlue
import com.example.ui.theme.AstraGlowViolet
import com.example.ui.theme.LocalAstraGlass
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.sin

/**
 * Honors Android system reduced-motion setting (Settings.Global.ANIMATOR_DURATION_SCALE == 0f).
 */
@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) == 0f
        }.getOrDefault(false)
    }
}

/**
 * Spec background: dark #070A16 (or light #EEF1F8) canvas with two soft ambient blurred glows
 * (blue #1E3A8A top-left, violet #4C1D95 mid-right) drifting slowly on an 18s loop.
 */
@Composable
fun AmbientGlowBackground(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val glass = LocalAstraGlass.current
    val reducedMotion = rememberReducedMotion()

    val phase by if (reducedMotion) {
        remember { mutableStateOf(0f) }
    } else {
        val infinite = rememberInfiniteTransition(label = "ambient_glow_drift")
        infinite.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * Math.PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 18_000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "ambient_phase"
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(glass.background)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val blueAlpha = if (glass.isDark) 0.34f else 0.14f
            val violetAlpha = if (glass.isDark) 0.28f else 0.12f

            val dx1 = cos(phase) * w * 0.06f
            val dy1 = sin(phase) * h * 0.04f
            val blueCenter = Offset(w * 0.14f + dx1, h * 0.12f + dy1)
            val blueRadius = (w * 0.85f).coerceAtLeast(320f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        AstraGlowBlue.copy(alpha = blueAlpha),
                        AstraGlowBlue.copy(alpha = blueAlpha * 0.35f),
                        Color.Transparent
                    ),
                    center = blueCenter,
                    radius = blueRadius
                ),
                radius = blueRadius,
                center = blueCenter
            )

            val dx2 = sin(phase) * w * 0.055f
            val dy2 = cos(phase) * h * 0.045f
            val violetCenter = Offset(w * 0.90f + dx2, h * 0.52f + dy2)
            val violetRadius = (w * 0.82f).coerceAtLeast(300f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        AstraGlowViolet.copy(alpha = violetAlpha),
                        AstraGlowViolet.copy(alpha = violetAlpha * 0.35f),
                        Color.Transparent
                    ),
                    center = violetCenter,
                    radius = violetRadius
                ),
                radius = violetRadius,
                center = violetCenter
            )
        }
        content()
    }
}

/**
 * Staggered entrance animation: fade + 14dp rise + slight blur (40ms apart).
 * Immediately settled when reduced motion is active.
 */
@Composable
fun StaggeredEntrance(
    index: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val reducedMotion = rememberReducedMotion()
    var visible by remember { mutableStateOf(reducedMotion) }

    LaunchedEffect(reducedMotion, index) {
        if (!reducedMotion) {
            delay((index.coerceIn(0, 10) * 40L))
            visible = true
        } else {
            visible = true
        }
    }

    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
        label = "stagger_alpha"
    )
    val riseDp by animateDpAsState(
        targetValue = if (visible) 0.dp else 14.dp,
        animationSpec = tween(durationMillis = 380, easing = FastOutSlowInEasing),
        label = "stagger_rise"
    )
    val blurDp by animateDpAsState(
        targetValue = if (visible || reducedMotion || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) 0.dp else 4.dp,
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "stagger_blur"
    )

    Box(
        modifier = modifier
            .graphicsLayer {
                this.alpha = alpha
                translationY = riseDp.toPx()
            }
            .then(if (blurDp > 0.dp) Modifier.blur(blurDp) else Modifier)
    ) {
        content()
    }
}

/**
 * Base Glass Card: 24dp radius, translucent fill, 1px border, 1px top inner specular highlight, soft shadow.
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 24.dp,
    contentPadding: PaddingValues = PaddingValues(18.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val glass = LocalAstraGlass.current
    val shape = RoundedCornerShape(cornerRadius)

    val clickMod = if (onClick != null) {
        Modifier.clickable(onClick = onClick)
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .shadow(
                elevation = if (glass.isDark) 10.dp else 8.dp,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = if (glass.isDark) 0.45f else 0.10f),
                spotColor = Color.Black.copy(alpha = if (glass.isDark) 0.50f else 0.12f)
            )
            .clip(shape)
            .background(glass.glassFill)
            .border(BorderStroke(1.dp, glass.glassBorder), shape)
            .drawWithContent {
                drawContent()
                val stroke = 1.dp.toPx()
                val inset = cornerRadius.toPx().coerceAtMost(size.width * 0.25f)
                drawLine(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            Color.Transparent,
                            glass.glassTopHighlight,
                            Color.Transparent
                        ),
                        startX = inset * 0.5f,
                        endX = size.width - inset * 0.5f
                    ),
                    start = Offset(inset * 0.5f, stroke * 0.5f),
                    end = Offset(size.width - inset * 0.5f, stroke * 0.5f),
                    strokeWidth = stroke
                )
            }
            .then(clickMod)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content
        )
    }
}

/**
 * Hero Scan Button: 128dp tall, 30dp radius, blue -> indigo gradient, scan icon above label,
 * blue glow shadow, springs to 97% scale on press.
 */
@Composable
fun HeroScanButton(
    label: String,
    sublabel: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector = Icons.Filled.CenterFocusStrong
) {
    val reducedMotion = rememberReducedMotion()
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && !reducedMotion) 0.97f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "hero_scale"
    )
    val shape = RoundedCornerShape(30.dp)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(128.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .shadow(
                elevation = 22.dp,
                shape = shape,
                ambientColor = AstraAccent.copy(alpha = 0.55f),
                spotColor = AstraAccent.copy(alpha = 0.65f)
            )
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(AstraAccent, AstraAccent2),
                    start = Offset(0f, 0f),
                    end = Offset(900f, 400f)
                )
            )
            .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)), shape)
            .clickable(
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(color = Color.White),
                role = Role.Button,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(30.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.titleLarge,
                color = Color.White
            )
            if (!sublabel.isNullOrBlank()) {
                Text(
                    text = sublabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.84f)
                )
            }
        }
    }
}

/**
 * Answer Option Row: 18dp radius glass row "A · text".
 * The correct row gets a solid 1.5dp #4ADE80 border, tinted readable scrim (never pure glass), and "Answer" label.
 */
@Composable
fun AnswerOptionRow(
    label: String,
    text: String,
    isCorrect: Boolean,
    modifier: Modifier = Modifier
) {
    val glass = LocalAstraGlass.current
    val shape = RoundedCornerShape(18.dp)

    val containerColor = if (isCorrect) glass.answerScrim else glass.glassFill
    val borderStroke = if (isCorrect) {
        BorderStroke(1.5.dp, glass.success)
    } else {
        BorderStroke(1.dp, glass.glassBorder)
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp),
        shape = shape,
        color = containerColor,
        border = borderStroke
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (isCorrect) Modifier.background(glass.successTint) else Modifier
                )
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "$label · $text",
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontWeight = if (isCorrect) FontWeight.SemiBold else FontWeight.Normal
                    ),
                    color = glass.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                if (isCorrect) {
                    Text(
                        text = "Answer",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = glass.successText
                    )
                }
            }
        }
    }
}

/**
 * Toggle Row: label left, spring-thumb switch right (>= 48dp touch target).
 */
@Composable
fun GlassToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true
) {
    val glass = LocalAstraGlass.current
    val reducedMotion = rememberReducedMotion()

    val trackColor by animateColorAsState(
        targetValue = when {
            !enabled -> glass.glassBorder
            checked -> glass.accent
            else -> if (glass.isDark) Color.White.copy(alpha = 0.14f) else Color(0xFFCBD5E1)
        },
        animationSpec = tween(durationMillis = 220),
        label = "toggle_track"
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 22.dp else 2.dp,
        animationSpec = if (reducedMotion) {
            tween(durationMillis = 1)
        } else {
            spring(
                dampingRatio = 0.62f,
                stiffness = Spring.StiffnessMedium
            )
        },
        label = "toggle_thumb"
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(
                enabled = enabled,
                role = Role.Switch,
                onClick = { onCheckedChange(!checked) }
            )
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = if (enabled) glass.textPrimary else glass.textMuted
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = glass.textMuted
                )
            }
        }

        Box(
            modifier = Modifier
                .size(width = 48.dp, height = 28.dp)
                .clip(CircleShape)
                .background(trackColor)
                .semantics { contentDescription = "$label ${if (checked) "on" else "off"}" },
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .offset(x = thumbOffset)
                    .size(24.dp)
                    .shadow(3.dp, CircleShape)
                    .clip(CircleShape)
                    .background(Color.White)
            )
        }
    }
}

@Composable
fun GlassPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color = AstraAccent
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = Color.White,
            disabledContainerColor = containerColor.copy(alpha = 0.35f),
            disabledContentColor = Color.White.copy(alpha = 0.7f)
        ),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        modifier = modifier.defaultMinSize(minHeight = 48.dp)
    ) {
        Text(text = text, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun GlassSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentColor: Color = LocalAstraGlass.current.textPrimary,
    borderColor: Color = LocalAstraGlass.current.glassBorder
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        border = BorderStroke(1.dp, borderColor),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = contentColor,
            disabledContentColor = contentColor.copy(alpha = 0.45f)
        ),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        modifier = modifier.defaultMinSize(minHeight = 48.dp)
    ) {
        Text(text = text, style = MaterialTheme.typography.labelLarge)
    }
}

/**
 * Quiet verification summary with ZERO percentage confidence.
 * Rule: Show "N of N checks agree" or "Checks disagree, review".
 */
fun checksAgreementLabel(status: VerificationStatus, autoAllowed: Boolean): String = when {
    autoAllowed || status == VerificationStatus.ELIGIBLE_FOR_AUTO -> "2 of 2 checks agree"
    status == VerificationStatus.MANUAL_CONFIRMATION_REQUIRED -> "1 of 2 checks agree"
    else -> "Checks disagree, review"
}

fun VerifiedAnswer.checksAgreementLabel(): String =
    checksAgreementLabel(verificationStatus, autoSelectionAllowed)

fun HistoryRecord.checksAgreementLabel(): String =
    checksAgreementLabel(verificationStatus, verificationStatus == VerificationStatus.ELIGIBLE_FOR_AUTO)

fun formatCompactTokens(tokens: Long): String = when {
    tokens >= 1_000_000L -> "${"%.1f".format(tokens / 1_000_000.0)}M"
    tokens >= 1_000L -> "${"%.1f".format(tokens / 1_000.0)}K"
    else -> tokens.toString()
}

fun formatApkSizeMb(bytes: Long): String {
    if (bytes <= 0L) return ""
    val mb = bytes / (1024.0 * 1024.0)
    return "${"%.1f".format(mb)} MB"
}

fun formatRelativeCheckedTime(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String {
    if (timestampMs <= 0L) return "never"
    val diffSec = ((nowMs - timestampMs) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 60L -> "just now"
        diffSec < 3600L -> "${diffSec / 60L}m ago"
        diffSec < 86_400L -> "${diffSec / 3600L}h ago"
        else -> "${diffSec / 86_400L}d ago"
    }
}
