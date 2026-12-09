package com.example.ocr

import com.example.domain.model.OcrTextBlock

/**
 * Filters system status bar / navigation chrome noise and orders recognized text lines
 * into reading order (top-to-bottom, left-to-right within rows).
 */
class QuestionRegionDetector {

    private val statusNoiseRegex = Regex("^(\\d{1,2}:\\d{2}|\\d{1,3}%|5G|4G|LTE|Wi-Fi|ASTRA)$", RegexOption.IGNORE_CASE)

    fun extractOrderedBlocks(
        rawBlocks: List<OcrTextBlock>,
        screenHeight: Int
    ): List<OcrTextBlock> {
        val topCutoff = if (screenHeight > 0) (screenHeight * 0.045f).toInt() else -1
        val bottomCutoff = if (screenHeight > 0) (screenHeight * 0.94f).toInt() else Int.MAX_VALUE

        return rawBlocks
            .filter { block ->
                val text = block.text.trim()
                if (text.isEmpty()) return@filter false
                if (screenHeight > 0 && (block.bounds.bottom < topCutoff || block.bounds.top > bottomCutoff)) {
                    return@filter false
                }
                if (statusNoiseRegex.matches(text) && block.bounds.top < (screenHeight * 0.1f)) {
                    return@filter false
                }
                true
            }
            .sortedWith(
                compareBy<OcrTextBlock> { it.bounds.top / 24 }
                    .thenBy { it.bounds.left }
            )
    }
}
