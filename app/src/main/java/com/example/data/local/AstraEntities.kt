package com.example.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "sessions")
data class SessionEntity(
    @PrimaryKey val id: String,
    val startedAt: Long,
    val endedAt: Long? = null,
    val captureStatus: String,
    val selectionMode: String,
    val providerId: String,
    val modelId: String
)

@Entity(
    tableName = "questions",
    indices = [Index("sessionId"), Index("createdAt"), Index("fingerprint")]
)
data class QuestionEntity(
    @PrimaryKey val id: String,
    val sessionId: String? = null,
    val questionText: String,
    val questionType: String,
    val language: String,
    val questionNumber: String? = null,
    val createdAt: Long,
    val ocrConfidence: Float,
    val fingerprint: String,
    val rawOcrText: String,
    val screenshotPath: String? = null
)

@Entity(
    tableName = "answer_choices",
    foreignKeys = [
        ForeignKey(
            entity = QuestionEntity::class,
            parentColumns = ["id"],
            childColumns = ["questionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("questionId")]
)
data class AnswerChoiceEntity(
    @PrimaryKey val id: String,
    val questionId: String,
    val choiceId: String,
    val label: String,
    val text: String,
    val boundsLeft: Int,
    val boundsTop: Int,
    val boundsRight: Int,
    val boundsBottom: Int,
    val displayOrder: Int
)

@Entity(
    tableName = "answers",
    foreignKeys = [
        ForeignKey(
            entity = QuestionEntity::class,
            parentColumns = ["id"],
            childColumns = ["questionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("questionId"), Index("createdAt")]
)
data class AnswerEntity(
    @PrimaryKey val id: String,
    val questionId: String,
    val providerName: String,
    val modelName: String,
    val selectedChoiceIdsCsv: String,
    val answerText: String,
    val explanation: String,
    val confidence: Float,
    val verificationStatus: String,
    val selectionMode: String,
    val createdAt: Long
)

/**
 * Provider configuration metadata. Plaintext API secrets are NEVER stored in this table;
 * credentials live exclusively in Android Keystore via EncryptedKeystoreVault.
 */
@Entity(tableName = "ai_providers")
data class AIProviderEntity(
    @PrimaryKey val id: String,
    val providerName: String,
    val modelName: String,
    val baseUrl: String,
    val enabled: Boolean,
    val isDefault: Boolean,
    val requestCount: Int = 0,
    val totalTokens: Long = 0L,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "settings")
data class SettingsEntity(
    @PrimaryKey val id: Int = 1,
    val theme: String = "DARK",
    val defaultLanguage: String = "English",
    val defaultSelectionMode: String = "MANUAL",
    val overlayX: Int = 24,
    val overlayY: Int = 220,
    val redactSensitiveData: Boolean = true,
    val saveImageHistory: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)
