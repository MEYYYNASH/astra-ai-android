package com.example.ocr

import android.graphics.Bitmap
import com.example.domain.model.OcrTextBlock
import com.example.domain.model.ScreenBounds
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.tasks.await
import kotlin.math.roundToInt

interface OcrEngine {
    suspend fun recognize(bitmap: Bitmap, scaleX: Float = 1f, scaleY: Float = 1f): List<OcrTextBlock>
    fun close()
}

class MLKitTextRecognizer : OcrEngine {

    private val recognizer: TextRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    override suspend fun recognize(
        bitmap: Bitmap,
        scaleX: Float,
        scaleY: Float
    ): List<OcrTextBlock> {
        val image = InputImage.fromBitmap(bitmap, 0)
        val visionText = recognizer.process(image).await()
        val blocks = mutableListOf<OcrTextBlock>()

        for (block in visionText.textBlocks) {
            for (line in block.lines) {
                val rect = line.boundingBox ?: block.boundingBox
                val text = line.text.trim()
                if (text.isEmpty() || rect == null) continue
                val confidence = line.confidence ?: 0.88f
                blocks.add(
                    OcrTextBlock(
                        text = text,
                        bounds = ScreenBounds(
                            left = (rect.left * scaleX).roundToInt(),
                            top = (rect.top * scaleY).roundToInt(),
                            right = (rect.right * scaleX).roundToInt(),
                            bottom = (rect.bottom * scaleY).roundToInt()
                        ),
                        confidence = confidence.coerceIn(0f, 1f),
                        languageCode = line.recognizedLanguage.takeIf { it != "und" }
                    )
                )
            }
        }
        return blocks
    }

    override fun close() {
        runCatching { recognizer.close() }
    }
}
