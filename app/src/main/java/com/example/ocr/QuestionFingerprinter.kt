package com.example.ocr

import com.example.domain.model.AnswerChoice
import java.security.MessageDigest

/**
 * Produces deterministic normalized fingerprints for questions and answer choices
 * to prevent duplicate AI submissions and immediately detect on-screen question changes.
 */
object QuestionFingerprinter {

    fun fingerprint(questionText: String, choices: List<AnswerChoice>): String {
        val normalizedQuestion = normalize(questionText)
        val normalizedChoices = choices
            .map { "${normalize(it.label)}:${normalize(it.text)}" }
            .sorted()
            .joinToString("|")
        val canonical = "$normalizedQuestion##$normalizedChoices"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(24)
    }

    fun normalize(input: String): String =
        input.lowercase()
            .replace(Regex("[^\\p{L}\\p{N}\\s+\\-*/=^%]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
}
