package com.example.ocr

import android.graphics.Bitmap
import com.example.domain.model.DetectedQuestion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed interface OcrPipelineResult {
    data class Detected(val question: DetectedQuestion, val isDuplicateFrame: Boolean) : OcrPipelineResult
    data class UnchangedScreen(val previousQuestion: DetectedQuestion) : OcrPipelineResult
    data class Failed(val message: String) : OcrPipelineResult
}

/**
 * Coordinates image preprocessing, duplicate-frame checks, ML Kit recognition,
 * and structured question/choice parsing while releasing temporary Bitmaps promptly.
 */
class OCRManager(
    private val ocrEngine: OcrEngine = MLKitTextRecognizer(),
    private val questionParser: QuestionParser = QuestionParser()
) {
    private var lastFrameHash: Long? = null
    private var lastQuestion: DetectedQuestion? = null

    suspend fun analyzeBitmap(
        bitmap: Bitmap,
        forceRescan: Boolean = false
    ): OcrPipelineResult = withContext(Dispatchers.Default) {
        val prepared = ImagePreprocessor.prepareForOcr(bitmap, enhanceContrast = true)
        try {
            val prevHash = lastFrameHash
            val prevQuestion = lastQuestion
            if (!forceRescan && prevHash != null && prevQuestion != null &&
                ImagePreprocessor.hammingDistance(prevHash, prepared.frameHash) <= 2
            ) {
                return@withContext OcrPipelineResult.UnchangedScreen(prevQuestion)
            }

            val blocks = ocrEngine.recognize(
                bitmap = prepared.bitmap,
                scaleX = prepared.scaleX,
                scaleY = prepared.scaleY
            )
            val parsed = questionParser.parse(
                rawBlocks = blocks,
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
