package com.example.ocr

import com.example.domain.model.AnswerChoice
import com.example.domain.model.DetectedQuestion
import com.example.domain.model.OcrTextBlock
import com.example.domain.model.QuestionType
import com.example.domain.model.ScreenBounds
import java.util.UUID

/**
 * Parses structured questions and answer choices from OCR text blocks without assuming
 * a fixed count of four options. Preserves exact screen bounds for every choice.
 */
class QuestionParser(
    private val regionDetector: QuestionRegionDetector = QuestionRegionDetector()
) {

    private val letterChoiceRegex = Regex("^\\(?\\[?([A-H])\\)?\\]?[\\.)\\-:]\\s+(.+)$")
    private val numberChoiceRegex = Regex("^\\(?\\[?([1-8])\\)?\\]?[\\.)\\-:]\\s+(.+)$")
    private val symbolChoiceRegex = Regex("^[○●◯◉☐☑□■✓•▪▸]\\s*(.+)$")
    private val questionNumberRegex = Regex("^(?:Question\\s*|Q\\.?\\s*|#)?(\\d{1,3})[\\.)\\-:]\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val multiSelectHintRegex = Regex("(?i)(select all|choose all|multiple|select \\d+|check all|more than one)")
    private val fillBlankHintRegex = Regex("_{3,}|\\[\\s*blank\\s*\\]|\\(\\s*\\.{3,}\\s*\\)", RegexOption.IGNORE_CASE)
    private val mathHintRegex = Regex("(?i)(\\bsolve\\b|\\bcalculate\\b|\\bevaluate\\b|\\bsimplify\\b|[0-9]+\\s*[+\\-×÷*/=^]\\s*[0-9x-z])")
    private val grammarHintRegex = Regex("(?i)(\\bgrammar\\b|\\bverb\\b|\\bnoun\\b|\\bsentence\\b|\\bcorrect form\\b|\\bchoose the correct word\\b|\\bpronoun\\b|\\btense\\b)")

    fun parse(
        rawBlocks: List<OcrTextBlock>,
        screenWidth: Int = 0,
        screenHeight: Int = 0,
        captureTimestamp: Long = System.currentTimeMillis()
    ): DetectedQuestion {
        val ordered = regionDetector.extractOrderedBlocks(rawBlocks, screenHeight)
        val rawText = ordered.joinToString("\n") { it.text }

        if (ordered.isEmpty()) {
            return DetectedQuestion(
                id = UUID.randomUUID().toString(),
                questionText = "",
                choices = emptyList(),
                questionType = QuestionType.UNKNOWN,
                screenWidth = screenWidth,
                screenHeight = screenHeight,
                captureTimestamp = captureTimestamp,
                ocrConfidence = 0f,
                fingerprint = "",
                rawOcrText = "",
                isIncomplete = true,
                incompletenessReason = "No readable text detected on screen. Reposition and rescan."
            )
        }

        val questionLines = mutableListOf<String>()
        val extractedChoices = mutableListOf<AnswerChoice>()
        var questionNumber: String? = null
        var inChoicesSection = false
        var symbolOptionIndex = 0

        for (block in ordered) {
            val line = block.text.trim()
            if (line.isEmpty()) continue

            val letterMatch = letterChoiceRegex.matchEntire(line)
            val symbolMatch = symbolChoiceRegex.matchEntire(line)
            val numberMatch = if (questionLines.isNotEmpty()) numberChoiceRegex.matchEntire(line) else null

            when {
                letterMatch != null -> {
                    inChoicesSection = true
                    val label = letterMatch.groupValues[1].uppercase()
                    val body = letterMatch.groupValues[2].trim()
                    extractedChoices.add(
                        AnswerChoice(
                            id = label,
                            label = label,
                            text = body,
                            bounds = block.bounds,
                            displayOrder = extractedChoices.size
                        )
                    )
                }

                symbolMatch != null -> {
                    inChoicesSection = true
                    val label = ('A' + symbolOptionIndex).toString()
                    symbolOptionIndex++
                    extractedChoices.add(
                        AnswerChoice(
                            id = label,
                            label = label,
                            text = symbolMatch.groupValues[1].trim(),
                            bounds = block.bounds,
                            displayOrder = extractedChoices.size
                        )
                    )
                }

                numberMatch != null -> {
                    inChoicesSection = true
                    val label = numberMatch.groupValues[1]
                    val body = numberMatch.groupValues[2].trim()
                    extractedChoices.add(
                        AnswerChoice(
                            id = label,
                            label = label,
                            text = body,
                            bounds = block.bounds,
                            displayOrder = extractedChoices.size
                        )
                    )
                }

                isStandaloneTrueFalse(line) && questionLines.isNotEmpty() -> {
                    inChoicesSection = true
                    val label = if (line.equals("true", ignoreCase = true)) "T" else "F"
                    extractedChoices.add(
                        AnswerChoice(
                            id = label,
                            label = label,
                            text = line.replaceFirstChar { it.uppercase() },
                            bounds = block.bounds,
                            displayOrder = extractedChoices.size
                        )
                    )
                }

                inChoicesSection && extractedChoices.isNotEmpty() && !line.endsWith("?") -> {
                    // Multi-line continuation of previous choice
                    val last = extractedChoices.removeAt(extractedChoices.lastIndex)
                    extractedChoices.add(
                        last.copy(
                            text = "${last.text} $line".trim(),
                            bounds = mergeBounds(last.bounds, block.bounds)
                        )
                    )
                }

                else -> {
                    if (questionLines.isEmpty()) {
                        val qNumMatch = questionNumberRegex.matchEntire(line)
                        if (qNumMatch != null) {
                            questionNumber = qNumMatch.groupValues[1]
                            questionLines.add(qNumMatch.groupValues[2].trim())
                        } else {
                            questionLines.add(line)
                        }
                    } else {
                        questionLines.add(line)
                    }
                }
            }
        }

        val deduplicatedChoices = deduplicateChoiceIds(extractedChoices)
        val questionText = questionLines.joinToString(" ").replace(Regex("\\s+"), " ").trim()
        val avgConfidence = ordered.map { it.confidence }.average().toFloat().coerceIn(0f, 1f)
        val detectedLang = ordered.firstNotNullOfOrNull { it.languageCode } ?: detectScriptLanguage(rawText)
        val questionType = classifyQuestionType(questionText, deduplicatedChoices)

        val (isIncomplete, reason) = evaluateCompleteness(questionText, deduplicatedChoices, questionType)
        val fingerprint = QuestionFingerprinter.fingerprint(questionText, deduplicatedChoices)

        return DetectedQuestion(
            id = UUID.randomUUID().toString(),
            questionText = questionText,
            choices = deduplicatedChoices,
            questionType = questionType,
            questionNumber = questionNumber,
            detectedLanguage = detectedLang,
            screenWidth = screenWidth,
            screenHeight = screenHeight,
            captureTimestamp = captureTimestamp,
            ocrConfidence = avgConfidence,
            fingerprint = fingerprint,
            rawOcrText = rawText,
            isIncomplete = isIncomplete,
            incompletenessReason = reason
        )
    }

    private fun isStandaloneTrueFalse(line: String): Boolean =
        line.equals("true", ignoreCase = true) || line.equals("false", ignoreCase = true)

    private fun deduplicateChoiceIds(choices: List<AnswerChoice>): List<AnswerChoice> {
        val seen = mutableMapOf<String, Int>()
        return choices.mapIndexed { idx, choice ->
            val count = seen.getOrDefault(choice.id, 0)
            seen[choice.id] = count + 1
            val finalId = if (count == 0) choice.id else "${choice.id}_${count + 1}"
            choice.copy(id = finalId, displayOrder = idx)
        }
    }

    private fun classifyQuestionType(questionText: String, choices: List<AnswerChoice>): QuestionType {
        if (choices.size == 2 && choices.all {
                it.text.equals("true", ignoreCase = true) || it.text.equals("false", ignoreCase = true)
            }
        ) {
            return QuestionType.TRUE_FALSE
        }
        if (choices.isNotEmpty() && multiSelectHintRegex.containsMatchIn(questionText)) {
            return QuestionType.MULTIPLE_CHOICE
        }
        if (fillBlankHintRegex.containsMatchIn(questionText)) {
            return QuestionType.FILL_IN_THE_BLANK
        }
        if (mathHintRegex.containsMatchIn(questionText)) {
            return QuestionType.MATHEMATICS
        }
        if (grammarHintRegex.containsMatchIn(questionText)) {
            return QuestionType.GRAMMAR
        }
        if (questionText.length > 260) {
            return QuestionType.READING_COMPREHENSION
        }
        if (choices.size >= 2) {
            return QuestionType.SINGLE_CHOICE
        }
        return if (questionText.isNotBlank()) QuestionType.GENERAL_KNOWLEDGE else QuestionType.UNKNOWN
    }

    private fun evaluateCompleteness(
        questionText: String,
        choices: List<AnswerChoice>,
        type: QuestionType
    ): Pair<Boolean, String?> {
        if (questionText.length < 6) {
            return true to "Question text is too short or unreadable. Please rescan."
        }
        val expectsChoices = type == QuestionType.SINGLE_CHOICE ||
            type == QuestionType.MULTIPLE_CHOICE ||
            type == QuestionType.TRUE_FALSE
        if (expectsChoices && choices.size < 2) {
            return true to "Only ${choices.size} answer choice detected. Scroll to show all options and rescan."
        }
        if (choices.any { it.text.isBlank() }) {
            return true to "One or more answer choices appear empty or clipped. Please rescan."
        }
        return false to null
    }

    private fun mergeBounds(a: ScreenBounds, b: ScreenBounds): ScreenBounds =
        ScreenBounds(
            left = minOf(a.left, b.left),
            top = minOf(a.top, b.top),
            right = maxOf(a.right, b.right),
            bottom = maxOf(a.bottom, b.bottom)
        )

    private fun detectScriptLanguage(text: String): String {
        if (text.any { it in '\u1780'..'\u17FF' }) return "km"
        if (text.any { it in '\u4E00'..'\u9FFF' }) return "zh"
        return "en"
    }
}
