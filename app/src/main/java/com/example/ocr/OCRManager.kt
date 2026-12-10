package com.example.ocr

import android.graphics.Bitmap
import com.example.domain.model.DetectedQuestion
import com.example.domain.model.ScanZone
import com.example.domain.model.ScreenBounds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed interface OcrPipelineResult {
    data class Detected(val question: DetectedQuestion, val isDuplicateFrame: Boolean) : OcrPipelineResult
    data class UnchangedScreen(val previousQuestion: DetectedQuestion) : OcrPipelineResult
    data class Failed(val message: String) : OcrPipelineResult
}

/**
 * Coordinates ROI scan-zone cropping, bounded OCR zoom, duplicate-frame checks,
 * ML Kit recognition, and structured question/choice parsing while releasing temporary Bitmaps promptly.
 */
class OCRManager(
    private val ocrEngine: OcrEngine = MLKitTextRecognizer(),
    private val questionParser: QuestionParser = QuestionParser()
) {
    private var lastFrameHash: Long? = null
    private var lastQuestion: DetectedQuestion? = null

    suspend fun analyzeBitmap(
        bitmap: Bitmap,
        forceRescan: Boolean = false,
        scanZone: ScanZone? = null,
        zoomFactor: Float = 1.0f
    ): OcrPipelineResult = withContext(Dispatchers.Default) {
        val prepared = ImagePreprocessor.prepareForOcr(
            source = bitmap,
            enhanceContrast = true,
            scanZone = scanZone,
            zoomFactor = zoomFactor
        )
        try {
            val prevHash = lastFrameHash
            val prevQuestion = lastQuestion
            if (!forceRescan && prevHash != null && prevQuestion != null &&
                ImagePreprocessor.hammingDistance(prevHash, prepared.frameHash) <= 2
            ) {
                return@withContext OcrPipelineResult.UnchangedScreen(prevQuestion)
            }

            val rawBlocks = ocrEngine.recognize(
                bitmap = prepared.bitmap,
                scaleX = prepared.scaleX,
                scaleY = prepared.scaleY
            )
            // Restore full-screen coordinates if cropped to a custom ScanZone
            val mappedBlocks = if (prepared.offsetX != 0 || prepared.offsetY != 0) {
                rawBlocks.map { block ->
                    block.copy(
                        bounds = ScreenBounds(
                            left = block.bounds.left + prepared.offsetX,
                            top = block.bounds.top + prepared.offsetY,
                            right = block.bounds.right + prepared.offsetX,
                            bottom = block.bounds.bottom + prepared.offsetY
                        )
                    )
                }
            } else {
                rawBlocks
            }

            val parsed = questionParser.parse(
                rawBlocks = mappedBlocks,
                screenWidth = bitmap.width,
                screenHeight = bitmap.height
            )
            val sameFingerprint = !forceRescan &&
                prevQuestion != null &&
                parsed.fingerprint.isNotBlank() &&
                parsed.fingerprint == prevQuestion.fingerprint

            lastFrameHash = prepared.frameHash
            lastQuestion = parsed
            OcrPipelineResult.Detected(parsed, isDuplicateFrame = sameFingerprint)
        } catch (e: Exception) {
            OcrPipelineResult.Failed("OCR failed: ${e.localizedMessage ?: "unable to read image"}")
        } finally {
            if (prepared.ownedCopy && !prepared.bitmap.isRecycled) {
                prepared.bitmap.recycle()
            }
        }
    }

    fun resetCache() {
        lastFrameHash = null
        lastQuestion = null
    }

    fun close() {
        ocrEngine.close()
    }
}
