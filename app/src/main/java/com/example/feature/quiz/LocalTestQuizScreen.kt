package com.example.feature.quiz

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.design.GlassCard
import com.example.core.design.GlassPrimaryButton
import com.example.core.design.GlassSecondaryButton
import com.example.domain.model.AnswerChoice
import com.example.domain.model.DetectedQuestion
import com.example.domain.model.QuestionType
import com.example.domain.model.ScreenBounds
import com.example.ocr.QuestionFingerprinter
import com.example.ui.theme.AstraAccent
import com.example.ui.theme.LocalAstraGlass
import java.util.UUID

data class SyntheticQuizItem(
    val number: String,
    val question: String,
    val type: QuestionType,
    val choices: List<Pair<String, String>>,
    val expectedChoiceId: String
)

private val syntheticQuizBank = listOf(
    SyntheticQuizItem(
        number = "1",
        question = "Which planet in our solar system is known for its prominent ring system?",
        type = QuestionType.GENERAL_KNOWLEDGE,
        choices = listOf("A" to "Mercury", "B" to "Saturn", "C" to "Mars", "D" to "Venus"),
        expectedChoiceId = "B"
    ),
    SyntheticQuizItem(
        number = "2",
        question = "Solve for x: 3x + 7 = 22",
        type = QuestionType.MATHEMATICS,
        choices = listOf("A" to "x = 3", "B" to "x = 4", "C" to "x = 5", "D" to "x = 6"),
        expectedChoiceId = "C"
    ),
    SyntheticQuizItem(
        number = "3",
        question = "Kotlin coroutines run only on the Android Main thread and cannot dispatch to background pools.",
        type = QuestionType.TRUE_FALSE,
        choices = listOf("T" to "True", "F" to "False"),
        expectedChoiceId = "F"
    ),
    SyntheticQuizItem(
        number = "4",
        question = "Choose the grammatically correct sentence:",
        type = QuestionType.GRAMMAR,
        choices = listOf(
            "A" to "Neither of the students have finished their project.",
            "B" to "Neither of the students has finished the project.",
            "C" to "Neither of the students are finishing their project."
        ),
        expectedChoiceId = "B"
    )
)

@Composable
fun LocalTestQuizScreen(
    onBack: () -> Unit,
    onAnalyzeInAssistant: (DetectedQuestion) -> Unit,
    contentPadding: PaddingValues = PaddingValues(18.dp),
    modifier: Modifier = Modifier
) {
    val glass = LocalAstraGlass.current
    var index by remember { mutableIntStateOf(0) }
    var selectedChoiceId by remember(index) { mutableStateOf<String?>(null) }
    var submitted by remember(index) { mutableStateOf(false) }

    val current = syntheticQuizBank[index]

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(contentPadding)
            .testTag("local_test_quiz_screen"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = glass.textPrimary
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Column {
                Text(
                    text = "Practice quiz",
                    style = MaterialTheme.typography.headlineMedium,
                    color = glass.textPrimary
                )
                Text(
                    text = "Question ${index + 1} of ${syntheticQuizBank.size} · ${current.type.displayName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = glass.textMuted
                )
            }
        }

        GlassCard {
            Text(
                text = current.question,
                style = MaterialTheme.typography.titleLarge,
                color = glass.textPrimary
            )

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                current.choices.forEach { (id, text) ->
                    val isSelected = selectedChoiceId == id
                    val showCorrect = submitted && id == current.expectedChoiceId
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = when {
                            showCorrect -> glass.answerScrim
                            isSelected -> AstraAccent.copy(alpha = 0.16f)
                            else -> glass.glassFill
                        },
                        border = BorderStroke(
                            width = if (isSelected || showCorrect) 1.5.dp else 1.dp,
                            color = when {
                                showCorrect -> glass.success
                                isSelected -> AstraAccent
                                else -> glass.glassBorder
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 52.dp)
                            .semantics { selected = isSelected }
                            .clickable {
                                selectedChoiceId = id
                                submitted = false
                            }
                            .testTag("quiz_choice_$id")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "$id · $text",
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontWeight = if (isSelected || showCorrect) FontWeight.SemiBold else FontWeight.Normal
                                ),
                                color = glass.textPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            if (showCorrect) {
                                Text(
                                    text = "Answer",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = glass.successText
                                )
                            }
                        }
                    }
                }
            }

            if (submitted && selectedChoiceId != null) {
                val correct = selectedChoiceId == current.expectedChoiceId
                Text(
                    text = if (correct) {
                        "Choice $selectedChoiceId is correct."
                    } else {
                        "Selected $selectedChoiceId. Correct option is ${current.expectedChoiceId}."
                    },
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                    color = if (correct) glass.successText else glass.warningText
                )
            }

            Spacer(modifier = Modifier.height(2.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                GlassPrimaryButton(
                    text = "Check",
                    enabled = selectedChoiceId != null,
                    onClick = { submitted = true },
                    modifier = Modifier.weight(1f)
                )
                GlassSecondaryButton(
                    text = "Next",
                    onClick = { index = (index + 1) % syntheticQuizBank.size },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        GlassPrimaryButton(
            text = "Solve with Astra",
            onClick = {
                val choices = current.choices.mapIndexed { idx, (id, text) ->
                    AnswerChoice(
                        id = id,
                        label = id,
                        text = text,
                        bounds = ScreenBounds(40, 300 + idx * 140, 960, 410 + idx * 140),
                        displayOrder = idx
                    )
                }
                val detected = DetectedQuestion(
                    id = UUID.randomUUID().toString(),
                    questionText = current.question,
                    choices = choices,
                    questionType = current.type,
                    questionNumber = current.number,
                    detectedLanguage = "en",
                    ocrConfidence = 0.96f,
                    fingerprint = QuestionFingerprinter.fingerprint(current.question, choices),
                    rawOcrText = "Q${current.number}. ${current.question}\n" +
                        choices.joinToString("\n") { "${it.label}. ${it.text}" }
                )
                onAnalyzeInAssistant(detected)
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("send_quiz_to_assistant_button")
        )
    }
}
