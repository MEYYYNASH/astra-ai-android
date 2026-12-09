package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AstraDatabase
import com.example.data.repository.HistoryRepository
import com.example.domain.model.AIProviderType
import com.example.domain.model.AnswerChoice
import com.example.domain.model.DetectedQuestion
import com.example.domain.model.QuestionType
import com.example.domain.model.ScreenBounds
import com.example.domain.model.SelectionMode
import com.example.domain.model.VerificationStatus
import com.example.domain.model.VerifiedAnswer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AstraDatabaseRobolectricTest {

    private lateinit var db: AstraDatabase
    private lateinit var repository: HistoryRepository

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AstraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = HistoryRepository(db.questionHistoryDao(), db.sessionDao())
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun `persists question choices and verified answer and deletes cleanly`() = runTest {
        val sessionId = repository.startSession(SelectionMode.MANUAL, AIProviderType.GEMINI, "gemini-3.1-flash-lite")
        val question = DetectedQuestion(
            id = "q-room-1",
            questionText = "Solve 3x + 7 = 22",
            choices = listOf(
                AnswerChoice("A", "A", "x = 4", ScreenBounds(0, 100, 400, 150), 0),
                AnswerChoice("B", "B", "x = 5", ScreenBounds(0, 170, 400, 220), 1)
            ),
            questionType = QuestionType.MATHEMATICS,
            ocrConfidence = 0.95f,
            fingerprint = "fp-math-1"
        )
        val answer = VerifiedAnswer(
            questionId = "q-room-1",
            providerId = "gemini",
            modelId = "gemini-3.1-flash-lite",
            selectedChoiceIds = listOf("B"),
            answerText = "B. x = 5",
            explanation = "3x = 15, so x = 5.",
            confidence = 0.97f,
            requiresReview = false,
            verificationStatus = VerificationStatus.ELIGIBLE_FOR_AUTO,
            autoSelectionAllowed = true
        )

        repository.saveAnalysis(question, answer, SelectionMode.MANUAL, sessionId, null)

        val records = repository.allRecords.first()
        assertEquals(1, records.size)
        assertEquals("Solve 3x + 7 = 22", records[0].questionText)
        assertEquals(2, records[0].choices.size)
        assertEquals("B. x = 5", records[0].answerText)

        repository.deleteRecord("q-room-1")
        assertTrue(repository.allRecords.first().isEmpty())
    }
}
