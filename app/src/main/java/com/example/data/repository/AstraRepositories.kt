package com.example.data.repository

import com.example.data.local.AIProviderDao
import com.example.data.local.AIProviderEntity
import com.example.data.local.AnswerChoiceEntity
import com.example.data.local.AnswerEntity
import com.example.data.local.QuestionEntity
import com.example.data.local.QuestionHistoryDao
import com.example.data.local.QuestionWithDetails
import com.example.data.local.SessionDao
import com.example.data.local.SessionEntity
import com.example.domain.model.AIProviderType
import com.example.domain.model.AnswerChoice
import com.example.domain.model.DetectedQuestion
import com.example.domain.model.HistoryRecord
import com.example.domain.model.QuestionType
import com.example.domain.model.ScreenBounds
import com.example.domain.model.SelectionMode
import com.example.domain.model.VerificationStatus
import com.example.domain.model.VerifiedAnswer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.io.File
import java.util.UUID

class HistoryRepository(
    private val historyDao: QuestionHistoryDao,
    private val sessionDao: SessionDao
) {

    val allRecords: Flow<List<HistoryRecord>> =
        historyDao.observeAllQuestionsWithDetails().map { list -> list.map { it.toDomain() } }

    val totalQuestionsCount: Flow<Int> = historyDao.observeTotalQuestionCount()

    fun recentRecords(limit: Int = 5): Flow<List<HistoryRecord>> =
        historyDao.observeRecentQuestions(limit).map { list -> list.map { it.toDomain() } }

    suspend fun saveAnalysis(
        question: DetectedQuestion,
        answer: VerifiedAnswer,
        selectionMode: SelectionMode,
        sessionId: String?,
        screenshotPath: String?
    ) {
        historyDao.insertQuestion(
            QuestionEntity(
                id = question.id,
                sessionId = sessionId,
                questionText = question.questionText,
                questionType = question.questionType.name,
                language = question.detectedLanguage ?: "en",
                questionNumber = question.questionNumber,
                createdAt = question.captureTimestamp,
                ocrConfidence = question.ocrConfidence,
                fingerprint = question.fingerprint,
                rawOcrText = question.rawOcrText,
                screenshotPath = screenshotPath
            )
        )
        historyDao.insertChoices(
            question.choices.mapIndexed { idx, choice ->
                AnswerChoiceEntity(
                    id = "${question.id}_${choice.id}",
                    questionId = question.id,
                    choiceId = choice.id,
                    label = choice.label,
                    text = choice.text,
                    boundsLeft = choice.bounds.left,
                    boundsTop = choice.bounds.top,
                    boundsRight = choice.bounds.right,
                    boundsBottom = choice.bounds.bottom,
                    displayOrder = idx
                )
            }
        )
        historyDao.insertAnswer(
            AnswerEntity(
                id = UUID.randomUUID().toString(),
                questionId = question.id,
                providerName = answer.providerId,
                modelName = answer.modelId,
                selectedChoiceIdsCsv = answer.selectedChoiceIds.joinToString(","),
                answerText = answer.answerText,
                explanation = answer.explanation,
                confidence = answer.confidence,
                verificationStatus = answer.verificationStatus.name,
                selectionMode = selectionMode.name,
                createdAt = answer.createdAt
            )
        )
    }

    suspend fun startSession(
        selectionMode: SelectionMode,
        providerType: AIProviderType,
        modelId: String
    ): String {
        val id = UUID.randomUUID().toString()
        sessionDao.upsertSession(
            SessionEntity(
                id = id,
                startedAt = System.currentTimeMillis(),
                captureStatus = "ACTIVE",
                selectionMode = selectionMode.name,
                providerId = providerType.id,
                modelId = modelId
            )
        )
        return id
    }

    suspend fun endSession(sessionId: String, status: String = "STOPPED") {
        sessionDao.endSession(sessionId, System.currentTimeMillis(), status)
    }

    suspend fun deleteRecord(questionId: String, screenshotPath: String? = null) {
        if (!screenshotPath.isNullOrBlank()) {
            runCatching { File(screenshotPath).delete() }
        }
        historyDao.deleteQuestionById(questionId)
    }

    suspend fun clearAllHistory(screenshotsDir: File? = null) {
        historyDao.deleteAllQuestions()
        sessionDao.clearSessions()
        screenshotsDir?.listFiles()?.forEach { runCatching { it.delete() } }
    }

    private fun QuestionWithDetails.toDomain(): HistoryRecord {
        val latestAnswer = answers.maxByOrNull { it.createdAt }
        return HistoryRecord(
            questionId = question.id,
            questionText = question.questionText,
            questionType = runCatching { QuestionType.valueOf(question.questionType) }.getOrDefault(QuestionType.UNKNOWN),
            language = question.language,
            ocrConfidence = question.ocrConfidence,
            choices = choices.sortedBy { it.displayOrder }.map {
                AnswerChoice(
                    id = it.choiceId,
                    label = it.label,
                    text = it.text,
                    bounds = ScreenBounds(it.boundsLeft, it.boundsTop, it.boundsRight, it.boundsBottom),
                    displayOrder = it.displayOrder
                )
            },
            selectedChoiceIds = latestAnswer?.selectedChoiceIdsCsv
                ?.split(",")
                ?.filter { it.isNotBlank() }
                ?: emptyList(),
            answerText = latestAnswer?.answerText ?: "No AI answer recorded",
            explanation = latestAnswer?.explanation ?: "",
            confidence = latestAnswer?.confidence ?: 0f,
            verificationStatus = latestAnswer?.verificationStatus?.let {
                runCatching { VerificationStatus.valueOf(it) }.getOrNull()
            } ?: VerificationStatus.MANUAL_CONFIRMATION_REQUIRED,
            selectionMode = latestAnswer?.selectionMode?.let {
                runCatching { SelectionMode.valueOf(it) }.getOrNull()
            } ?: SelectionMode.MANUAL,
            providerName = latestAnswer?.providerName ?: "",
            modelName = latestAnswer?.modelName ?: "",
            createdAt = question.createdAt,
            screenshotPath = question.screenshotPath
        )
    }
}

class AIProviderRepository(
    private val aiProviderDao: AIProviderDao
) {
    val providersFlow: Flow<List<AIProviderEntity>> = aiProviderDao.observeProviders()

    suspend fun ensureDefaultProviders() {
        val defaults = AIProviderType.entries.map { type ->
            val existing = aiProviderDao.getById(type.id)
            existing ?: AIProviderEntity(
                id = type.id,
                providerName = type.displayName,
                modelName = type.defaultModel,
                baseUrl = type.defaultBaseUrl,
                enabled = true,
                isDefault = type == AIProviderType.GEMINI
            )
        }
        aiProviderDao.upsertAll(defaults)
    }

    suspend fun updateProviderSelection(type: AIProviderType, modelName: String, baseUrl: String) {
        val existing = aiProviderDao.getById(type.id)
        aiProviderDao.upsertProvider(
            AIProviderEntity(
                id = type.id,
                providerName = type.displayName,
                modelName = modelName,
                baseUrl = baseUrl,
                enabled = true,
                isDefault = true,
                requestCount = existing?.requestCount ?: 0,
                totalTokens = existing?.totalTokens ?: 0L,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun recordUsage(type: AIProviderType, totalTokens: Int) {
        aiProviderDao.incrementUsage(type.id, totalTokens.toLong())
    }

    suspend fun resetUsage() {
        aiProviderDao.resetUsage()
    }
}
