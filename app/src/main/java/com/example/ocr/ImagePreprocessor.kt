package com.example.ocr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import com.example.domain.model.ScanZone
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Optimizes screenshots for OCR accuracy and memory efficiency:
 * - Optionally crops to the user's custom ScanZone (ROI) BEFORE scaling so small quiz text
 *   retains maximum resolution and surrounding app chrome is excluded.
 * - Applies bounded OCR zoom (1.0x–2.5x, capped at MAX_OCR_DIMENSION to prevent OOM and
 *   overscaling blur artifacts) with clarity-boosting contrast enhancement.
 * - Preserves full-screen offset + scale factors so OCR bounding boxes map accurately back to screen space.
 * - Computes a lightweight perceptual hash for duplicate frame rejection.
 */
object ImagePreprocessor {

    private const val MAX_OCR_DIMENSION = 2400
    private const val MAX_AI_IMAGE_DIMENSION = 1280

    data class PreprocessedBitmap(
        val bitmap: Bitmap,
        val scaleX: Float,
        val scaleY: Float,
        val offsetX: Int = 0,
        val offsetY: Int = 0,
        val frameHash: Long,
        val ownedCopy: Boolean
    )

    fun cropToScanZone(source: Bitmap, scanZone: ScanZone?): Triple<Bitmap, Int, Int> {
        if (scanZone == null || scanZone.isFullScreen()) {
            return Triple(source, 0, 0)
        }
        val safe = scanZone.sanitized()
        val srcW = source.width.coerceAtLeast(1)
        val srcH = source.height.coerceAtLeast(1)

        val cropLeft = (safe.left * srcW).roundToInt().coerceIn(0, (srcW - 32).coerceAtLeast(0))
        val cropTop = (safe.top * srcH).roundToInt().coerceIn(0, (srcH - 32).coerceAtLeast(0))
        val cropRight = (safe.right * srcW).roundToInt().coerceIn(cropLeft + 1, srcW)
        val cropBottom = (safe.bottom * srcH).roundToInt().coerceIn(cropTop + 1, srcH)

        val cropW = (cropRight - cropLeft).coerceAtLeast(1)
        val cropH = (cropBottom - cropTop).coerceAtLeast(1)
        if (cropW >= srcW && cropH >= srcH) {
            return Triple(source, 0, 0)
        }
        val cropped = Bitmap.createBitmap(source, cropLeft, cropTop, cropW, cropH)
        return Triple(cropped, cropLeft, cropTop)
    }

    fun prepareForOcr(
        source: Bitmap,
        enhanceContrast: Boolean = true,
        scanZone: ScanZone? = null,
        zoomFactor: Float = 1.0f
    ): PreprocessedBitmap {
        val (workingSource, offsetX, offsetY) = cropToScanZone(source, scanZone)
        val cropW = workingSource.width.coerceAtLeast(1)
        val cropH = workingSource.height.coerceAtLeast(1)

        // Safe bounded zoom: upscale small cropped text up to 2.5x while capping max dimension at 2400px
        val requestedZoom = zoomFactor.coerceIn(1.0f, 2.5f)
        val maxSide = max(cropW, cropH)
        val maxAllowedScale = MAX_OCR_DIMENSION.toFloat() / maxSide.toFloat()
        val effectiveScale = min(requestedZoom, maxAllowedScale).coerceAtLeast(0.25f)

        val targetWidth = (cropW * effectiveScale).roundToInt().coerceAtLeast(1)
        val targetHeight = (cropH * effectiveScale).roundToInt().coerceAtLeast(1)

        val resized = if (targetWidth != cropW || targetHeight != cropH) {
            Bitmap.createScaledBitmap(workingSource, targetWidth, targetHeight, true)
        } else {
            workingSource
        }

        val finalBitmap = if (enhanceContrast) {
            applyContrastEnhancement(resized, boostClarity = requestedZoom > 1.25f)
        } else {
            resized
        }

        if (workingSource !== source && workingSource !== resized && workingSource !== finalBitmap) {
            workingSource.recycle()
        }
        if (resized !== source && resized !== workingSource && resized !== finalBitmap) {
            resized.recycle()
        }

        val hash = computePerceptualHash(finalBitmap)
        return PreprocessedBitmap(
            bitmap = finalBitmap,
            scaleX = cropW.toFloat() / finalBitmap.width.toFloat(),
            scaleY = cropH.toFloat() / finalBitmap.height.toFloat(),
            offsetX = offsetX,
            offsetY = offsetY,
            frameHash = hash,
            ownedCopy = finalBitmap !== source
        )
    }

    fun compressForAi(
        source: Bitmap,
        quality: Int = 82,
        scanZone: ScanZone? = null
    ): ByteArray {
        val (cropped, _, _) = cropToScanZone(source, scanZone)
        val maxSide = max(cropped.width, cropped.height).coerceAtLeast(1)
        val scale = min(1f, MAX_AI_IMAGE_DIMENSION.toFloat() / maxSide.toFloat())
        val scaled = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                cropped,
                (cropped.width * scale).roundToInt().coerceAtLeast(1),
                (cropped.height * scale).roundToInt().coerceAtLeast(1),
                true
            )
        } else {
            cropped
        }
        return ByteArrayOutputStream().use { out ->
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
            if (scaled !== cropped && scaled !== source) scaled.recycle()
            if (cropped !== source) cropped.recycle()
            out.toByteArray()
        }
    }

    private fun applyContrastEnhancement(input: Bitmap, boostClarity: Boolean): Bitmap {
        val output = Bitmap.createBitmap(input.width, input.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val contrast = if (boostClarity) 1.32f else 1.22f
        val translate = (-0.5f * contrast + 0.5f) * 255f
        val matrix = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, translate,
                0f, contrast, 0f, 0f, translate,
                0f, 0f, contrast, 0f, translate,
                0f, 0f, 0f, 1f, 0f
            )
        )
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(matrix)
        }
        canvas.drawBitmap(input, 0f, 0f, paint)
        return output
    }

    fun computePerceptualHash(bitmap: Bitmap): Long {
        val thumb = Bitmap.createScaledBitmap(bitmap, 8, 8, true)
        val pixels = IntArray(64)
        thumb.getPixels(pixels, 0, 8, 0, 0, 8, 8)
        if (thumb !== bitmap) thumb.recycle()

        val luma = IntArray(64) { i ->
            val p = pixels[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            (r * 299 + g * 587 + b * 114) / 1000
        }
        val avg = luma.sum() / 64
        var hash = 0L
        for (i in 0 until 64) {
            if (luma[i] >= avg) {
                hash = hash or (1L shl i)
            }
        }
        return hash
    }

    fun hammingDistance(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)
}
