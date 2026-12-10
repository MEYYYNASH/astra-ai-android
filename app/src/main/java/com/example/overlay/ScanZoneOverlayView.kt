package com.example.overlay

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.animation.LinearInterpolator
import com.example.domain.model.ScanZone
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Interactive resizable Scan Zone overlay with:
 * - Custom draggable corners, 4 edge handles, and full-box repositioning in Edit Mode
 * - Rule-of-thirds precision alignment grid while dragging
 * - Zero-interference locked pass-through bracket guide when not editing
 * - Smooth animated cyan/violet laser scan line sweep during OCR capture
 */
class ScanZoneOverlayView(
    context: Context,
    private val onZoneChanged: (ScanZone) -> Unit
) : View(context) {

    private var zone: ScanZone = ScanZone(enabled = true)
    private var zoomFactor: Float = 1.5f
    private var isEditing: Boolean = false
    private var isScanning: Boolean = false
    private var activeHandle: DragHandle = DragHandle.NONE
    private var lastTouchX: Float = 0f
    private var lastTouchY: Float = 0f
    private var scanProgress: Float = 0f

    private val rect = RectF()
    private val scrimPath = Path()
    private val badgeRect = RectF()

    private val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#6E060B18")
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.6f)
        color = Color.parseColor("#B360A5FA")
    }
    private val lockedDashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.25f)
        color = Color.parseColor("#7760A5FA")
        pathEffect = DashPathEffect(floatArrayOf(dp(7f), dp(6f)), 0f)
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(0.9f)
        color = Color.parseColor("#4493C5FD")
    }
    private val bracketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(3.4f)
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#38BDF8")
    }
    private val handleFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#F8FAFC")
    }
    private val handleStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
        color = Color.parseColor("#2563EB")
    }
    private val laserLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2.4f)
        color = Color.parseColor("#38BDF8")
    }
    private val laserTrailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D90F172A")
        style = Paint.Style.FILL
    }
    private val badgeBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#8860A5FA")
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
    }
    private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F8FAFC")
        textSize = sp(11.5f)
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }

    private val laserAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1250L
        repeatCount = ValueAnimator.INFINITE
        repeatMode = ValueAnimator.REVERSE
        interpolator = LinearInterpolator()
        addUpdateListener {
            scanProgress = it.animatedValue as Float
            invalidate()
        }
    }

    fun updateState(newZone: ScanZone, zoom: Float, editing: Boolean, scanning: Boolean) {
        zone = newZone.sanitized()
        zoomFactor = zoom.coerceIn(1.0f, 2.5f)
        isEditing = editing
        if (scanning && !isScanning) {
            isScanning = true
            laserAnimator.start()
        } else if (!scanning && isScanning) {
            isScanning = false
            laserAnimator.cancel()
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        rect.set(zone.left * w, zone.top * h, zone.right * w, zone.bottom * h)
        val cornerR = dp(16f)

        // 1. Cut-out frosted dark scrim ONLY while editing so quiz stays bright when locked
        if (isEditing) {
            scrimPath.reset()
            scrimPath.fillType = Path.FillType.EVEN_ODD
            scrimPath.addRect(0f, 0f, w, h, Path.Direction.CW)
            scrimPath.addRoundRect(rect, cornerR, cornerR, Path.Direction.CW)
            canvas.drawPath(scrimPath, scrimPaint)
        }

        // 2. Subtle rule-of-thirds grid while actively dragging
        if (isEditing && activeHandle != DragHandle.NONE) {
            val thirdW = rect.width() / 3f
            val thirdH = rect.height() / 3f
            canvas.drawLine(rect.left + thirdW, rect.top, rect.left + thirdW, rect.bottom, gridPaint)
            canvas.drawLine(rect.left + thirdW * 2f, rect.top, rect.left + thirdW * 2f, rect.bottom, gridPaint)
            canvas.drawLine(rect.left, rect.top + thirdH, rect.right, rect.top + thirdH, gridPaint)
            canvas.drawLine(rect.left, rect.top + thirdH * 2f, rect.right, rect.top + thirdH * 2f, gridPaint)
        }

        // 3. Perimeter line (solid neon border while editing, subtle dashed guide when locked)
        if (isEditing) {
            borderPaint.shader = LinearGradient(
                rect.left, rect.top, rect.right, rect.bottom,
                intArrayOf(Color.parseColor("#38BDF8"), Color.parseColor("#818CF8"), Color.parseColor("#A855F7")),
                null,
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(rect, cornerR, cornerR, borderPaint)
        } else {
            canvas.drawRoundRect(rect, cornerR, cornerR, lockedDashPaint)
        }

        // 4. Precision glowing L-shaped corner brackets
        val bLen = dp(if (isEditing) 24f else 18f)
        bracketPaint.color = if (isScanning) Color.parseColor("#38BDF8") else Color.parseColor("#60A5FA")
        drawCornerBrackets(canvas, rect, bLen)

        // 5. Draggable glass handles on corners + edge midpoints in Edit Mode
        if (isEditing) {
            val r = dp(7.5f)
            val points = listOf(
                rect.left to rect.top,
                rect.right to rect.top,
                rect.left to rect.bottom,
                rect.right to rect.bottom
            )
            for ((px, py) in points) {
                canvas.drawCircle(px, py, r, handleFillPaint)
                canvas.drawCircle(px, py, r, handleStrokePaint)
            }
            // Top & bottom edge drag pills
            val pillHalf = dp(18f)
            val pillH = dp(4.5f)
            drawEdgePill(canvas, rect.centerX(), rect.top, pillHalf, pillH)
            drawEdgePill(canvas, rect.centerX(), rect.bottom, pillHalf, pillH)
            // Left & right edge drag pills
            drawEdgePill(canvas, rect.left, rect.centerY(), pillH, pillHalf)
            drawEdgePill(canvas, rect.right, rect.centerY(), pillH, pillHalf)

            // Live coverage & zoom readout pill above the scan zone
            val pctW = ((zone.right - zone.left) * 100f).roundToInt()
            val pctH = ((zone.bottom - zone.top) * 100f).roundToInt()
            val info = "SCAN ZONE  ${pctW}% × ${pctH}%  •  ${"%.1f".format(zoomFactor)}x ZOOM"
            val textW = badgeTextPaint.measureText(info)
            val padX = dp(12f)
            val badgeH = dp(26f)
            val badgeTop = (rect.top - badgeH - dp(10f)).coerceAtLeast(dp(44f))
            val cx = rect.centerX().coerceIn(textW / 2f + padX + dp(8f), w - textW / 2f - padX - dp(8f))
            badgeRect.set(cx - textW / 2f - padX, badgeTop, cx + textW / 2f + padX, badgeTop + badgeH)
            canvas.drawRoundRect(badgeRect, badgeH / 2f, badgeH / 2f, badgeBgPaint)
            canvas.drawRoundRect(badgeRect, badgeH / 2f, badgeH / 2f, badgeBorderPaint)
            val ty = badgeRect.centerY() - (badgeTextPaint.descent() + badgeTextPaint.ascent()) / 2f
            canvas.drawText(info, badgeRect.left + padX, ty, badgeTextPaint)
        }

        // 6. Animated glowing laser scan line sweep when scanning
        if (isScanning) {
            val scanY = rect.top + rect.height() * scanProgress
            val trailH = dp(32f)
            laserTrailPaint.shader = LinearGradient(
                0f, (scanY - trailH).coerceAtLeast(rect.top),
                0f, (scanY + trailH).coerceAtMost(rect.bottom),
                intArrayOf(
                    Color.TRANSPARENT,
                    Color.parseColor("#5538BDF8"),
                    Color.parseColor("#777C3AED"),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.45f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(
                rect.left + dp(2f),
                (scanY - trailH).coerceAtLeast(rect.top),
                rect.right - dp(2f),
                (scanY + trailH).coerceAtMost(rect.bottom),
                laserTrailPaint
            )
            laserLinePaint.shader = LinearGradient(
                rect.left, scanY, rect.right, scanY,
                intArrayOf(
                    Color.TRANSPARENT,
                    Color.parseColor("#38BDF8"),
                    Color.parseColor("#F8FAFC"),
                    Color.parseColor("#A855F7"),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.18f, 0.5f, 0.82f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawLine(rect.left + dp(4f), scanY, rect.right - dp(4f), scanY, laserLinePaint)
        }
    }

    private fun drawCornerBrackets(canvas: Canvas, r: RectF, len: Float) {
        // Top-left
        canvas.drawLine(r.left, r.top + len, r.left, r.top, bracketPaint)
        canvas.drawLine(r.left, r.top, r.left + len, r.top, bracketPaint)
        // Top-right
        canvas.drawLine(r.right - len, r.top, r.right, r.top, bracketPaint)
        canvas.drawLine(r.right, r.top, r.right, r.top + len, bracketPaint)
        // Bottom-left
        canvas.drawLine(r.left, r.bottom - len, r.left, r.bottom, bracketPaint)
        canvas.drawLine(r.left, r.bottom, r.left + len, r.bottom, bracketPaint)
        // Bottom-right
        canvas.drawLine(r.right - len, r.bottom, r.right, r.bottom, bracketPaint)
        canvas.drawLine(r.right, r.bottom, r.right, r.bottom - len, bracketPaint)
    }

    private fun drawEdgePill(canvas: Canvas, cx: Float, cy: Float, halfW: Float, halfH: Float) {
        val pill = RectF(cx - halfW, cy - halfH, cx + halfW, cy + halfH)
        val r = minOf(halfW, halfH)
        canvas.drawRoundRect(pill, r, r, handleFillPaint)
        canvas.drawRoundRect(pill, r, r, handleStrokePaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEditing) return false
        val w = width.toFloat().coerceAtLeast(1f)
        val h = height.toFloat().coerceAtLeast(1f)
        rect.set(zone.left * w, zone.top * h, zone.right * w, zone.bottom * h)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activeHandle = detectHandle(event.x, event.y)
                lastTouchX = event.x
                lastTouchY = event.y
                invalidate()
                return activeHandle != DragHandle.NONE
            }

            MotionEvent.ACTION_MOVE -> {
                if (activeHandle == DragHandle.NONE) return false
                val dx = (event.x - lastTouchX) / w
                val dy = (event.y - lastTouchY) / h
                lastTouchX = event.x
                lastTouchY = event.y

                val minW = 0.16f
                val minH = 0.12f
                var l = zone.left
                var t = zone.top
                var r = zone.right
                var b = zone.bottom

                when (activeHandle) {
                    DragHandle.TOP_LEFT -> {
                        l = (l + dx).coerceIn(0.01f, r - minW)
                        t = (t + dy).coerceIn(0.03f, b - minH)
                    }
                    DragHandle.TOP_RIGHT -> {
                        r = (r + dx).coerceIn(l + minW, 0.99f)
                        t = (t + dy).coerceIn(0.03f, b - minH)
                    }
                    DragHandle.BOTTOM_LEFT -> {
                        l = (l + dx).coerceIn(0.01f, r - minW)
                        b = (b + dy).coerceIn(t + minH, 0.97f)
                    }
                    DragHandle.BOTTOM_RIGHT -> {
                        r = (r + dx).coerceIn(l + minW, 0.99f)
                        b = (b + dy).coerceIn(t + minH, 0.97f)
                    }
                    DragHandle.TOP -> t = (t + dy).coerceIn(0.03f, b - minH)
                    DragHandle.BOTTOM -> b = (b + dy).coerceIn(t + minH, 0.97f)
                    DragHandle.LEFT -> l = (l + dx).coerceIn(0.01f, r - minW)
                    DragHandle.RIGHT -> r = (r + dx).coerceIn(l + minW, 0.99f)
                    DragHandle.MOVE -> {
                        val widthF = r - l
                        val heightF = b - t
                        l = (l + dx).coerceIn(0.01f, 0.99f - widthF)
                        t = (t + dy).coerceIn(0.03f, 0.97f - heightF)
                        r = l + widthF
                        b = t + heightF
                    }
                    DragHandle.NONE -> Unit
                }

                zone = zone.copy(enabled = true, left = l, top = t, right = r, bottom = b).sanitized()
                invalidate()
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (activeHandle != DragHandle.NONE) {
                    activeHandle = DragHandle.NONE
                    onZoneChanged(zone)
                    invalidate()
                }
                return true
            }
        }
        return false
    }

    private fun detectHandle(x: Float, y: Float): DragHandle {
        val touchSlop = dp(32f)
        if (hypot(x - rect.left, y - rect.top) <= touchSlop) return DragHandle.TOP_LEFT
        if (hypot(x - rect.right, y - rect.top) <= touchSlop) return DragHandle.TOP_RIGHT
        if (hypot(x - rect.left, y - rect.bottom) <= touchSlop) return DragHandle.BOTTOM_LEFT
        if (hypot(x - rect.right, y - rect.bottom) <= touchSlop) return DragHandle.BOTTOM_RIGHT

        if (abs(y - rect.top) <= touchSlop && x in rect.left..rect.right) return DragHandle.TOP
        if (abs(y - rect.bottom) <= touchSlop && x in rect.left..rect.right) return DragHandle.BOTTOM
        if (abs(x - rect.left) <= touchSlop && y in rect.top..rect.bottom) return DragHandle.LEFT
        if (abs(x - rect.right) <= touchSlop && y in rect.top..rect.bottom) return DragHandle.RIGHT

        if (rect.contains(x, y)) return DragHandle.MOVE
        return DragHandle.NONE
    }

    override fun onDetachedFromWindow() {
        laserAnimator.cancel()
        isScanning = false
        super.onDetachedFromWindow()
    }

    private fun dp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics)

    private fun sp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

    private enum class DragHandle {
        NONE, TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT, TOP, BOTTOM, LEFT, RIGHT, MOVE
    }
}
