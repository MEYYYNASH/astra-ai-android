package com.example.overlay

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.util.TypedValue
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.cos
import kotlin.math.sin

/**
 * High-craft glassmorphism drawables and custom Canvas floating bubble view
 * featuring specular refraction highlights, layered frosted tints, and lightweight
 * physics-driven pulse animations (paused automatically when idle to save battery).
 */
object GlassOverlayDrawables {

    fun createGlassPanelBackground(
        context: Context,
        hardwareBlurActive: Boolean,
        cornerRadiusDp: Float = 24f
    ): Drawable {
        val radius = dp(context, cornerRadiusDp)
        val stroke = dp(context, 1.15f).toInt().coerceAtLeast(1)

        // Base frosted surface (more translucent when Android 12+ real backdrop blur is active)
        val baseFill = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            if (hardwareBlurActive) {
                intArrayOf(
                    Color.parseColor("#B80F172A"),
                    Color.parseColor("#CC111C33"),
                    Color.parseColor("#B8161B36")
                )
            } else {
                intArrayOf(
                    Color.parseColor("#E80D1528"),
                    Color.parseColor("#F0131E36"),
                    Color.parseColor("#E8191D3A")
                )
            }
        ).apply {
            cornerRadius = radius
            setStroke(stroke, Color.parseColor("#5593C5FD"))
        }

        // Top specular glass sheen layer
        val topSheen = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                Color.parseColor("#2AFFFFFF"),
                Color.parseColor("#08FFFFFF"),
                Color.TRANSPARENT
            )
        ).apply {
            cornerRadius = radius
        }

        return LayerDrawable(arrayOf(baseFill, topSheen))
    }

    fun createGlassChipBackground(
        context: Context,
        accentHex: String? = null,
        selected: Boolean = false
    ): Drawable {
        val radius = dp(context, 14f)
        val stroke = dp(context, 1f).toInt().coerceAtLeast(1)
        val colors = when {
            accentHex != null -> intArrayOf(
                Color.parseColor(accentHex),
                adjustAlpha(Color.parseColor(accentHex), 0.82f)
            )
            selected -> intArrayOf(
                Color.parseColor("#552563EB"),
                Color.parseColor("#557C3AED")
            )
            else -> intArrayOf(
                Color.parseColor("#26FFFFFF"),
                Color.parseColor("#14FFFFFF")
            )
        }
        val strokeColor = when {
            accentHex != null -> Color.parseColor("#66FFFFFF")
            selected -> Color.parseColor("#9993C5FD")
            else -> Color.parseColor("#33FFFFFF")
        }
        return GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply {
            cornerRadius = radius
            setStroke(stroke, strokeColor)
        }
    }

    private fun adjustAlpha(color: Int, factor: Float): Int {
        val alpha = (Color.alpha(color) * factor).toInt().coerceIn(0, 255)
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))
    }

    private fun dp(context: Context, value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, context.resources.displayMetrics)
}

/**
 * Custom Canvas-rendered frosted glass floating bubble with:
 * - Layered sapphire glass body + top specular refraction highlight
 * - Animated orbital shimmer & breathing glow while scanning/analyzing
 * - Precision 4-point Astra star emblem and status indicator dot
 */
class AstraGlassBubbleView(context: Context) : View(context) {

    private var statusColor: Int = Color.parseColor("#38BDF8")
    private var labelText: String = "ASTRA"
    private var subBadgeText: String? = null
    private var isAnimating: Boolean = false
    private var hardwareBlurActive: Boolean = false
    private var phase: Float = 0f

    private val bodyRect = RectF()
    private val sheenRect = RectF()
    private val starPath = Path()

    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val pulsePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F8FAFC")
        textSize = sp(13f)
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        letterSpacing = 0.08f
    }
    private val subTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#BFDBFE")
        textSize = sp(10f)
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }

    private val pulseAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1600L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            phase = it.animatedValue as Float
            invalidate()
        }
    }

    init {
        isClickable = true
        elevation = dp(8f)
    }

    fun setHardwareBlurActive(active: Boolean) {
        if (hardwareBlurActive != active) {
            hardwareBlurActive = active
            invalidate()
        }
    }

    fun updateVisualState(
        label: String,
        accentColor: Int,
        activePulse: Boolean,
        subBadge: String? = null
    ) {
        val sizeChanged = (label != labelText) || (subBadge != subBadgeText)
        labelText = label
        statusColor = accentColor
        subBadgeText = subBadge
        if (activePulse && !isAnimating) {
            isAnimating = true
            pulseAnimator.start()
        } else if (!activePulse && isAnimating) {
            isAnimating = false
            pulseAnimator.cancel()
            phase = 0f
        }
        if (sizeChanged) requestLayout()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val textW = textPaint.measureText(labelText)
        val badgeW = subBadgeText?.let { subTextPaint.measureText(it) + dp(14f) } ?: 0f
        val desiredW = (dp(54f) + textW + badgeW + dp(18f)).toInt()
        val desiredH = dp(48f).toInt()
        setMeasuredDimension(
            resolveSize(desiredW, widthMeasureSpec),
            resolveSize(desiredH, heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val inset = dp(4f)
        bodyRect.set(inset, inset, w - inset, h - inset)
        val radius = bodyRect.height() / 2f

        // 1. Ambient colored glow under glass pill
        shadowPaint.shader = RadialGradient(
            w * 0.35f,
            h * 0.5f,
            w * 0.65f,
            intArrayOf(
                Color.argb(if (isAnimating) 115 else 68, Color.red(statusColor), Color.green(statusColor), Color.blue(statusColor)),
                Color.TRANSPARENT
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(0f, 0f, w, h, h / 2f, h / 2f, shadowPaint)

        // 2. Frosted glass body gradient
        bodyPaint.shader = LinearGradient(
            bodyRect.left,
            bodyRect.top,
            bodyRect.right,
            bodyRect.bottom,
            if (hardwareBlurActive) {
                intArrayOf(
                    Color.parseColor("#CC172554"),
                    Color.parseColor("#C21E1B4B"),
                    Color.parseColor("#CC0F172A")
                )
            } else {
                intArrayOf(
                    Color.parseColor("#EB1D4ED8"),
                    Color.parseColor("#EB4338CA"),
                    Color.parseColor("#EB1E1B4B")
                )
            },
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(bodyRect, radius, radius, bodyPaint)

        // 3. Top specular glass reflection arc
        sheenRect.set(
            bodyRect.left + dp(2f),
            bodyRect.top + dp(1.5f),
            bodyRect.right - dp(2f),
            bodyRect.top + bodyRect.height() * 0.52f
        )
        sheenPaint.shader = LinearGradient(
            0f,
            sheenRect.top,
            0f,
            sheenRect.bottom,
            intArrayOf(Color.parseColor("#4DFFFFFF"), Color.TRANSPARENT),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(sheenRect, radius, radius, sheenPaint)

        // 4. Crisp glass specular rim border
        rimPaint.strokeWidth = dp(1.25f)
        rimPaint.shader = LinearGradient(
            bodyRect.left,
            bodyRect.top,
            bodyRect.right,
            bodyRect.bottom,
            intArrayOf(
                Color.parseColor("#99FFFFFF"),
                Color.parseColor("#5593C5FD"),
                Color.parseColor("#88A78BFA")
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(bodyRect, radius, radius, rimPaint)

        // 5. Animated scanning pulse ring around the glass edge when active
        if (isAnimating) {
            val pulseAlpha = ((1f - phase) * 210f).toInt().coerceIn(0, 210)
            pulsePaint.color = Color.argb(pulseAlpha, Color.red(statusColor), Color.green(statusColor), Color.blue(statusColor))
            pulsePaint.strokeWidth = dp(2.2f)
            val expand = dp(3.5f) * phase
            canvas.drawRoundRect(
                bodyRect.left - expand,
                bodyRect.top - expand,
                bodyRect.right + expand,
                bodyRect.bottom + expand,
                radius + expand,
                radius + expand,
                pulsePaint
            )
        }

        // 6. Precision 4-point Astra star icon (gently breathes when active)
        val starCx = bodyRect.left + dp(20f)
        val starCy = bodyRect.centerY()
        val starScale = if (isAnimating) 1f + 0.12f * sin(phase * Math.PI * 2.0).toFloat() else 1f
        drawFourPointStar(canvas, starCx, starCy, dp(9.5f) * starScale, dp(3.2f) * starScale)

        // 7. Brand / status label
        val textX = bodyRect.left + dp(35f)
        val textY = bodyRect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(labelText, textX, textY, textPaint)

        // 8. Optional micro glass pill badge (e.g. "1.5x")
        val badge = subBadgeText
        if (!badge.isNullOrBlank()) {
            val bx = textX + textPaint.measureText(labelText) + dp(8f)
            val bw = subTextPaint.measureText(badge) + dp(10f)
            val bh = dp(18f)
            val badgeRect = RectF(bx, bodyRect.centerY() - bh / 2f, bx + bw, bodyRect.centerY() + bh / 2f)
            dotPaint.color = Color.parseColor("#33FFFFFF")
            canvas.drawRoundRect(badgeRect, bh / 2f, bh / 2f, dotPaint)
            val by = badgeRect.centerY() - (subTextPaint.descent() + subTextPaint.ascent()) / 2f
            canvas.drawText(badge, bx + dp(5f), by, subTextPaint)
        }

        // 9. Live glowing status dot on right end
        val dotCx = bodyRect.right - dp(12f)
        val dotCy = bodyRect.centerY()
        val glowAlpha = if (isAnimating) (140 + (90 * cos(phase * Math.PI * 2.0)).toInt()).coerceIn(60, 230) else 110
        dotPaint.color = Color.argb(glowAlpha, Color.red(statusColor), Color.green(statusColor), Color.blue(statusColor))
        canvas.drawCircle(dotCx, dotCy, dp(6.2f), dotPaint)
        dotPaint.color = statusColor
        canvas.drawCircle(dotCx, dotCy, dp(3.6f), dotPaint)
    }

    private fun drawFourPointStar(canvas: Canvas, cx: Float, cy: Float, outerR: Float, innerR: Float) {
        starPath.reset()
        starPath.moveTo(cx, cy - outerR)
        starPath.lineTo(cx + innerR, cy - innerR)
        starPath.lineTo(cx + outerR, cy)
        starPath.lineTo(cx + innerR, cy + innerR)
        starPath.lineTo(cx, cy + outerR)
        starPath.lineTo(cx - innerR, cy + innerR)
        starPath.lineTo(cx - outerR, cy)
        starPath.lineTo(cx - innerR, cy - innerR)
        starPath.close()
        canvas.drawPath(starPath, starPaint)
    }

    override fun onDetachedFromWindow() {
        pulseAnimator.cancel()
        isAnimating = false
        super.onDetachedFromWindow()
    }

    private fun dp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics)

    private fun sp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)
}
