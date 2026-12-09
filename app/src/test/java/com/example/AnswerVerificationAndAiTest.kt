package com.example

import com.example.ai.AIProvider
import com.example.ai.AIProviderManager
import com.example.ai.AIResponseParser
import com.example.ai.GeminiProvider
import com.example.core.security.CredentialVault
import com.example.core.security.SensitiveDataRedactor
import com.example.core.update.GitHubReleaseRepository
import com.example.data.local.AIProviderDao
import com.example.data.local.AIProviderEntity
import com.example.data.preferences.AstraPreferences
import com.example.data.repository.AIProviderRepository
import com.example.domain.model.AIAnswer
import com.example.domain.model.AIError
import com.example.domain.model.AIModelInfo
import com.example.domain.model.AIProviderType
import com.example.domain.model.AnswerChoice
import com.example.domain.model.DetectedQuestion
import com.example.domain.model.QuestionRequest
import com.example.domain.model.QuestionType
import com.example.domain.model.ScreenBounds
import com.example.domain.model.VerificationStatus
import com.example.domain.verification.AnswerVerificationEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AnswerVerificationAndAiTest {

    private val engine = AnswerVerificationEngine()

    private fun sampleQuestion(
        choices: List<AnswerChoice> = listOf(
            AnswerChoice("A", "A", "Mercury", ScreenBounds(0, 100, 500, 160), 0),
            AnswerChoice("B", "B", "Saturn", ScreenBounds(0, 200, 500, 260), 1),
            AnswerChoice("C", "C", "Mars", ScreenBounds(0, 300, 500, 360), 2)
        ),
        ocrConfidence: Float = 0.94f
    ) = DetectedQuestion(
        id = "q_001",
        questionText = "Which planet has prominent rings?",
        choices = choices,
        questionType = QuestionType.SINGLE_CHOICE,
        ocrConfidence = ocrConfidence,
        fingerprint = "fp_123456"
    )

    @Test
    fun `allows auto selection at 90 percent or above only when all checks pass`() {
        val q = sampleQuestion()
        val ai = AIAnswer("q_001", listOf("B"), "Saturn", "Saturn has prominent icy rings.", 0.95f, false)

        val verified = engine.verify(q, ai, AIProviderType.GEMINI, "gemini-3.1-flash-lite", "fp_123456")

        assertEquals(VerificationStatus.ELIGIBLE_FOR_AUTO, verified.verificationStatus)
        assertTrue(verified.autoSelectionAllowed)
        assertEquals(listOf("B"), verified.selectedChoiceIds)
    }

    @Test
    fun `blocks auto selection in 70 to 89 percent range`() {
        val q = sampleQuestion()
        val ai = AIAnswer("q_001", listOf("B"), "Saturn", "Likely Saturn.", 0.82f, false)

        val verified = engine.verify(q, ai, AIProviderType.GEMINI, "gemini-3.1-flash-lite", "fp_123456")

        assertEquals(VerificationStatus.MANUAL_CONFIRMATION_REQUIRED, verified.verificationStatus)
        assertFalse(verified.autoSelectionAllowed)
    }

    @Test
    fun `requests rescan below 70 percent confidence`() {
        val q = sampleQuestion()
        val ai = AIAnswer("q_001", listOf("B"), "Saturn", "Uncertain.", 0.58f, true)

        val verified = engine.verify(q, ai, AIProviderType.GEMINI, "gemini-3.1-flash-lite", "fp_123456")

        assertEquals(VerificationStatus.RESCAN_REQUIRED, verified.verificationStatus)
        assertFalse(verified.autoSelectionAllowed)
    }

    @Test
    fun `rejects hallucinated choice ID not present in OCR choices`() {
        val q = sampleQuestion()
        val ai = AIAnswer("q_001", listOf("Z"), "Jupiter", "Wrong ID", 0.99f, false)

        val verified = engine.verify(q, ai, AIProviderType.GEMINI, "gemini-3.1-flash-lite", "fp_123456")

        assertEquals(VerificationStatus.INVALID_AI_RESPONSE, verified.verificationStatus)
        assertFalse(verified.autoSelectionAllowed)
        assertTrue(verified.selectedChoiceIds.isEmpty())
    }

    @Test
    fun `rejects stale answer when visible question fingerprint changed`() {
        val q = sampleQuestion()
        val ai = AIAnswer("q_001", listOf("B"), "Saturn", "Ringed planet", 0.98f, false)

        val verified = engine.verify(q, ai, AIProviderType.GEMINI, "gemini-3.1-flash-lite", "fp_CHANGED")

        assertEquals(VerificationStatus.QUESTION_CHANGED, verified.verificationStatus)
        assertFalse(verified.autoSelectionAllowed)
    }

    @Test
    fun `parses valid structured AI JSON and rejects malformed payloads`() {
        val goodJson = """
            {"question_id":"q1","selected_choice_ids":["B"],"answer_text":"Saturn","explanation":"Has rings","confidence":0.94,"requires_review":false}
        """.trimIndent()
        val parsed = AIResponseParser.parseStructuredAnswer(goodJson, "q1")
        assertTrue(parsed.isSuccess)
        assertEquals(listOf("B"), parsed.getOrThrow().selectedChoiceIds)

        val badJson = "This is not JSON at all"
        assertTrue(AIResponseParser.parseStructuredAnswer(badJson, "q1").isFailure)
    }

    @Test
    fun `AIProviderManager locks AI solving when user API key is missing and unlocks when provided`() = runTest {
        val fakeVault = InMemoryVault()
        val fakeRepo = AIProviderRepository(NoOpProviderDao())
        val fakeGemini = FakeAIProvider(AIProviderType.GEMINI)
        val fakeOpenAi = FakeAIProvider(AIProviderType.OPENAI)

        val manager = AIProviderManager(
            credentialVault = fakeVault,
            providerRepository = fakeRepo,
            providers = listOf(fakeGemini, fakeOpenAi)
        )

        val prefs = AstraPreferences(activeProvider = AIProviderType.GEMINI)
        val lockedResult = manager.solveQuestion(sampleQuestion(), prefs)
        assertTrue(lockedResult.isFailure)
        assertTrue(lockedResult.exceptionOrNull() is AIError.ApiKeyMissing)

        // User enters their own Gemini API key
        fakeVault.saveApiKey(AIProviderType.GEMINI.id, "user_key_12345")
        val unlockedResult = manager.solveQuestion(sampleQuestion(), prefs)
        assertTrue(unlockedResult.isSuccess)
        assertEquals(listOf("B"), unlockedResult.getOrThrow().selectedChoiceIds)

        // Switching to OpenAI without OpenAI key re-locks solving for OpenAI
        val openAiLocked = manager.solveQuestion(sampleQuestion(), prefs.copy(activeProvider = AIProviderType.OPENAI))
        assertTrue(openAiLocked.exceptionOrNull() is AIError.ApiKeyMissing)
    }

    @Test
    fun `GeminiProvider parses live models supporting generateContent`() {
        val raw = """
            {
              "models": [
                {"name": "models/gemini-3.1-flash-lite", "displayName": "Gemini 3.1 Flash-Lite", "supportedGenerationMethods": ["generateContent"]},
                {"name": "models/gemini-4-carbon", "displayName": "Gemini 4 Carbon", "supportedGenerationMethods": ["generateContent"]},
                {"name": "models/text-embedding-004", "displayName": "Embedding", "supportedGenerationMethods": ["embedContent"]}
              ]
            }
        """.trimIndent()
        val models = GeminiProvider().parseModelsList(raw)
        assertEquals(2, models.size)
        assertEquals("gemini-3.1-flash-lite", models[0].id)
        assertEquals("gemini-4-carbon", models[1].id)
    }

    @Test
    fun `SensitiveDataRedactor masks emails and API keys`() {
        val input = "Contact alice@example.com with key AIzaSyD123456789012345678901234"
        val redacted = SensitiveDataRedactor.redactForAiSubmission(input)
        assertFalse(redacted.contains("alice@example.com"))
        assertFalse(redacted.contains("AIzaSyD"))
        assertTrue(redacted.contains("[REDACTED_EMAIL]"))
        assertTrue(redacted.contains("[REDACTED_SECRET]"))
    }

    @Test
    fun `GitHubReleaseRepository parses versionCode from release notes`() {
        val repo = GitHubReleaseRepository()
        val json = """
            {
              "tag_name": "v1.2.0",
              "body": "Bug fixes\nversionCode: 12",
              "html_url": "https://github.com/meyastra/astra-ai-answer/releases/tag/v1.2.0",
              "assets": [
                {"name": "astra-v1.2.0.apk", "browser_download_url": "https://github.com/meyastra/astra-ai-answer/releases/download/v1.2.0/astra.apk"}
              ]
            }
        """.trimIndent()
        val release = repo.parseReleaseJson(json)
        assertEquals(12, release.versionCode)
        assertEquals("1.2.0", release.versionName)
        assertEquals("astra-v1.2.0.apk", release.apkFileName)
    }

    private class InMemoryVault : CredentialVault {
        private val map = mutableMapOf<String, String>()
        private val _configured = MutableStateFlow<Set<String>>(emptySet())
        override val configuredProviders: StateFlow<Set<String>> = _configured
        override fun saveApiKey(providerId: String, rawApiKey: String) {
            map[providerId] = rawApiKey
            _configured.value = map.keys.toSet()
        }
        override fun getApiKey(providerId: String): String? = map[providerId]
        override fun hasApiKey(providerId: String): Boolean = !map[providerId].isNullOrBlank()
        override fun getMaskedKeyHint(providerId: String): String? = map[providerId]?.let { "****" }
        override fun deleteApiKey(providerId: String) {
            map.remove(providerId)
            _configured.value = map.keys.toSet()
        }
        override fun clearAll() {
            map.clear()
            _configured.value = emptySet()
        }
    }

    private class FakeAIProvider(override val providerType: AIProviderType) : AIProvider {
        override suspend fun listSupportedModels(apiKey: String, baseUrl: String): Result<List<AIModelInfo>> =
            Result.success(GeminiProvider.defaultCuratedGeminiModels())

        override suspend fun testConnection(apiKey: String, modelId: String, baseUrl: String): Result<String> =
            Result.success("OK")

        override suspend fun solveQuestion(
            request: QuestionRequest,
            apiKey: String,
            modelId: String,
            baseUrl: String
        ): Result<AIAnswer> = Result.success(
            AIAnswer(request.questionId, listOf("B"), "Saturn", "Saturn has rings.", 0.96f, false)
        )
    }

    private class NoOpProviderDao : AIProviderDao {
        override fun observeProviders(): Flow<List<AIProviderEntity>> = flowOf(emptyList())
        override suspend fun getById(id: String): AIProviderEntity? = null
        override suspend fun upsertProvider(provider: AIProviderEntity) {}
        override suspend fun upsertAll(providers: List<AIProviderEntity>) {}
        override suspend fun incrementUsage(id: String, tokens: Long, now: Long) {}
        override suspend fun resetUsage() {}
    }
}
