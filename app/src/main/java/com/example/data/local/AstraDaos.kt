package com.example.data.local

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

data class QuestionWithDetails(
    @Embedded val question: QuestionEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "questionId"
    )
    val choices: List<AnswerChoiceEntity>,
    @Relation(
        parentColumn = "id",
        entityColumn = "questionId"
    )
    val answers: List<AnswerEntity>
)

@Dao
interface QuestionHistoryDao {
    @Transaction
    @Query("SELECT * FROM questions ORDER BY createdAt DESC")
    fun observeAllQuestionsWithDetails(): Flow<List<QuestionWithDetails>>

    @Transaction
    @Query("SELECT * FROM questions ORDER BY createdAt DESC LIMIT :limit")
    fun observeRecentQuestions(limit: Int): Flow<List<QuestionWithDetails>>

    @Query("SELECT COUNT(*) FROM questions")
    fun observeTotalQuestionCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertQuestion(question: QuestionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChoices(choices: List<AnswerChoiceEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAnswer(answer: AnswerEntity)

    @Query("DELETE FROM questions WHERE id = :questionId")
    suspend fun deleteQuestionById(questionId: String)

    @Query("DELETE FROM questions")
    suspend fun deleteAllQuestions()
}

@Dao
interface AIProviderDao {
    @Query("SELECT * FROM ai_providers ORDER BY isDefault DESC, providerName ASC")
    fun observeProviders(): Flow<List<AIProviderEntity>>

    @Query("SELECT * FROM ai_providers WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): AIProviderEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProvider(provider: AIProviderEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(providers: List<AIProviderEntity>)

    @Query("UPDATE ai_providers SET requestCount = requestCount + 1, totalTokens = totalTokens + :tokens, updatedAt = :now WHERE id = :id")
    suspend fun incrementUsage(id: String, tokens: Long, now: Long = System.currentTimeMillis())

    @Query("UPDATE ai_providers SET requestCount = 0, totalTokens = 0")
    suspend fun resetUsage()
}

@Dao
interface SessionDao {
    @Query("SELECT * FROM sessions ORDER BY startedAt DESC LIMIT 20")
    fun observeRecentSessions(): Flow<List<SessionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSession(session: SessionEntity)

    @Query("UPDATE sessions SET endedAt = :endedAt, captureStatus = :status WHERE id = :sessionId")
    suspend fun endSession(sessionId: String, endedAt: Long, status: String)

    @Query("DELETE FROM sessions")
    suspend fun clearSessions()
}

@Dao
interface SettingsDao {
    @Query("SELECT * FROM settings WHERE id = 1 LIMIT 1")
    fun observeSettings(): Flow<SettingsEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSettings(settings: SettingsEntity)
}
