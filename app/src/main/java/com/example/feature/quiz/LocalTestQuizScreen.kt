package com.example.feature.quiz

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.unit.dp
import com.example.domain.model.AnswerChoice
import com.example.domain.model.DetectedQuestion
import com.example.domain.model.QuestionType
import com.example.domain.model.ScreenBounds
import com.example.ocr.QuestionFingerprinter
import com.example.ui.theme.AstraError
import com.example.ui.theme.AstraSuccess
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

/**
 * Dedicated local synthetic test quiz application for safe OCR, Floating Overlay,
 * Manual Mode, and Accessibility Auto-Selection verification without touching protected exams.
 */
@Composable
fun LocalTestQuizScreen(
    onBack: () -> Unit,
    onAnalyzeInAssistant: (DetectedQuestion) -> Unit,
    modifier: Modifier = Modifier
) {
    var index by remember { mutableIntStateOf(0) }
    var selectedChoiceId by remember(index) { mutableStateOf<String?>(null) }
    var submitted by remember(index) { mutableStateOf(false) }

    val current = syntheticQuizBank[index]

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
            .testTag("local_test_quiz_screen"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Spacer(modifier = Modifier.width(6.dp))
            Column {
                Text(
                    text = "Local Test Quiz Sandbox",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "Synthetic Question ${index + 1} of ${syntheticQuizBank.size}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Q${current.number}. ${current.question}",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )

                current.choices.forEach { (id, text) ->
                    val isSelected = selectedChoiceId == id
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                        },
                        border = if (isSelected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { selected = isSelected }
                            .clickable {
                                selectedChoiceId = id
                                submitted = false
                            }
                            .testTag("quiz_choice_$id")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = {
                                    selectedChoiceId = id
                                    submitted = false
                                }
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "$id. $text",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                if (submitted && selectedChoiceId != null) {
                    val correct = selectedChoiceId == current.expectedChoiceId
                    Text(
                        text = if (correct) "Correct! Choice $selectedChoiceId verified." else "Selected $selectedChoiceId (expected ${current.expectedChoiceId}).",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (correct) AstraSuccess else AstraError
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { submitted = true },
                        enabled = selectedChoiceId != null,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("Check Answer")
                    }
                    OutlinedButton(
                        onClick = { index = (index + 1) % syntheticQuizBank.size },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("Next Question")
                    }
                }
            }
        }

        Button(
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
                .height(50.dp)
                .testTag("send_quiz_to_assistant_button"),
            shape = RoundedCornerShape(16.dp)
        ) {
            Icon(Icons.Filled.AutoAwesome, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text("Analyze This Question in Assistant")
        }
    }
}
