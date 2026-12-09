package com.example.ocr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min

/**
 * Optimizes screenshots for OCR accuracy and memory efficiency:
 * - Scales oversized captures to a bounded dimension while preserving aspect ratio.
 * - Enhances contrast and luminance for blurry or low-contrast screens.
 * - Computes a lightweight perceptual hash for duplicate frame rejection.
 */
object ImagePreprocessor {

    private const val MAX_OCR_DIMENSION = 1600
    private const val MAX_AI_IMAGE_DIMENSION = 1024

    data class PreprocessedBitmap(
        val bitmap: Bitmap,
        val scaleX: Float,
        val scaleY: Float,
        val frameHash: Long,
        val ownedCopy: Boolean
    )

    fun prepareForOcr(source: Bitmap, enhanceContrast: Boolean = true): PreprocessedBitmap {
        val srcWidth = source.width.coerceAtLeast(1)
        val srcHeight = source.height.coerceAtLeast(1)
        val maxSide = max(srcWidth, srcHeight)
        val scale = if (maxSide > MAX_OCR_DIMENSION) {
            MAX_OCR_DIMENSION.toFloat() / maxSide.toFloat()
        } else {
            1f
        }

        val targetWidth = (srcWidth * scale).toInt().coerceAtLeast(1)
        val targetHeight = (srcHeight * scale).toInt().coerceAtLeast(1)

        val resized = if (scale < 1f) {
            Bitmap.createScaledBitmap(source, targetWidth, targetHeight, true)
        } else {
            source
        }

        val finalBitmap = if (enhanceContrast) {
            applyContrastEnhancement(resized)
        } else {
            resized
        }

        if (resized !== source && resized !== finalBitmap) {
            resized.recycle()
        }

        val hash = computePerceptualHash(finalBitmap)
        return PreprocessedBitmap(
            bitmap = finalBitmap,
            scaleX = srcWidth.toFloat() / finalBitmap.width.toFloat(),
            scaleY = srcHeight.toFloat() / finalBitmap.height.toFloat(),
            frameHash = hash,
            ownedCopy = finalBitmap !== source
        )
    }

    fun compressForAi(source: Bitmap, quality: Int = 80): ByteArray {
        val maxSide = max(source.width, source.height).coerceAtLeast(1)
        val scale = min(1f, MAX_AI_IMAGE_DIMENSION.toFloat() / maxSide.toFloat())
        val scaled = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                source,
                (source.width * scale).toInt().coerceAtLeast(1),
                (source.height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else {
            source
        }
        return ByteArrayOutputStream().use { out ->
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
            if (scaled !== source) scaled.recycle()
            out.toByteArray()
        }
    }

    private fun applyContrastEnhancement(input: Bitmap): Bitmap {
        val output = Bitmap.createBitmap(input.width, input.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val contrast = 1.22f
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
