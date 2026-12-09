package com.example

import com.example.domain.model.OcrTextBlock
import com.example.domain.model.QuestionType
import com.example.domain.model.ScreenBounds
import com.example.ocr.QuestionFingerprinter
import com.example.ocr.QuestionParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuestionParserAndFingerprintTest {

    private val parser = QuestionParser()

    @Test
    fun `parses lettered single choice question and preserves bounds`() {
        val blocks = listOf(
            OcrTextBlock("9:41", ScreenBounds(20, 10, 120, 40), 0.99f),
            OcrTextBlock("Q1. What is the capital of France?", ScreenBounds(40, 220, 960, 280), 0.95f),
            OcrTextBlock("A. Berlin", ScreenBounds(40, 340, 500, 400), 0.94f),
            OcrTextBlock("B. Paris", ScreenBounds(40, 430, 500, 490), 0.96f),
            OcrTextBlock("C. Madrid", ScreenBounds(40, 520, 500, 580), 0.92f)
        )

        val result = parser.parse(blocks, screenWidth = 1080, screenHeight = 2400)

        assertFalse(result.isIncomplete)
        assertEquals("1", result.questionNumber)
        assertEquals("What is the capital of France?", result.questionText)
        assertEquals(3, result.choices.size) // Does not assume exactly 4 choices
        assertEquals(QuestionType.SINGLE_CHOICE, result.questionType)
        assertEquals("B", result.choices[1].id)
        assertEquals("Paris", result.choices[1].text)
        assertEquals(430, result.choices[1].bounds.top)
    }

    @Test
    fun `parses multiple select question with checkbox symbols`() {
        val blocks = listOf(
            OcrTextBlock("Select all prime numbers below:", ScreenBounds(40, 200, 900, 260), 0.95f),
            OcrTextBlock("☐ 2", ScreenBounds(40, 310, 300, 360), 0.95f),
            OcrTextBlock("☐ 4", ScreenBounds(40, 390, 300, 440), 0.95f),
            OcrTextBlock("☐ 7", ScreenBounds(40, 470, 300, 520), 0.95f)
        )

        val result = parser.parse(blocks, 1080, 2400)

        assertEquals(QuestionType.MULTIPLE_CHOICE, result.questionType)
        assertEquals(3, result.choices.size)
        assertFalse(result.isIncomplete)
    }

    @Test
    fun `parses true false question`() {
        val blocks = listOf(
            OcrTextBlock("Water boils at 100 degrees Celsius at sea level.", ScreenBounds(40, 220, 960, 280), 0.95f),
            OcrTextBlock("True", ScreenBounds(40, 350, 400, 410), 0.96f),
            OcrTextBlock("False", ScreenBounds(40, 440, 400, 500), 0.96f)
        )

        val result = parser.parse(blocks, 1080, 2400)
        assertEquals(QuestionType.TRUE_FALSE, result.questionType)
        assertEquals(2, result.choices.size)
    }

    @Test
    fun `flags empty OCR output as incomplete`() {
        val result = parser.parse(emptyList(), 1080, 2400)
        assertTrue(result.isIncomplete)
    }

    @Test
    fun `fingerprinter is deterministic and detects changed choices`() {
        val b1 = listOf(
            OcrTextBlock("Solve 2 + 2", ScreenBounds(40, 200, 500, 260)),
            OcrTextBlock("A. 3", ScreenBounds(40, 320, 300, 370)),
            OcrTextBlock("B. 4", ScreenBounds(40, 400, 300, 450))
        )
        val b2 = listOf(
            OcrTextBlock("Solve   2 + 2!", ScreenBounds(40, 200, 500, 260)),
            OcrTextBlock("A. 3", ScreenBounds(40, 320, 300, 370)),
            OcrTextBlock("B. 4", ScreenBounds(40, 400, 300, 450))
        )
        val b3 = listOf(
            OcrTextBlock("Solve 2 + 2", ScreenBounds(40, 200, 500, 260)),
            OcrTextBlock("A. 5", ScreenBounds(40, 320, 300, 370)),
            OcrTextBlock("B. 4", ScreenBounds(40, 400, 300, 450))
        )

        val q1 = parser.parse(b1, 1080, 2400)
        val q2 = parser.parse(b2, 1080, 2400)
        val q3 = parser.parse(b3, 1080, 2400)

        assertEquals(q1.fingerprint, q2.fingerprint)
        assertNotEquals(q1.fingerprint, q3.fingerprint)
        assertTrue(QuestionFingerprinter.normalize("Hello,  WORLD!").equals("hello world"))
    }
}
