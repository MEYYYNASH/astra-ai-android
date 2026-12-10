package com.example.feature.history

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.design.GlassCard
import com.example.core.design.GlassPrimaryButton
import com.example.core.design.checksAgreementLabel
import com.example.domain.model.HistoryRecord
import com.example.domain.model.QuestionType
import com.example.domain.model.VerificationStatus
import com.example.ui.theme.AstraAccent
import com.example.ui.theme.AstraDanger
import com.example.ui.theme.LocalAstraGlass
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HistoryScreen(
    records: List<HistoryRecord>,
    searchQuery: String,
    selectedFilter: QuestionType?,
    onBack: () -> Unit,
    onOpenRecord: (HistoryRecord) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onFilterChange: (QuestionType?) -> Unit,
    onDeleteRecord: (HistoryRecord) -> Unit,
    onClearAll: () -> Unit,
    contentPadding: PaddingValues = PaddingValues(18.dp),
    modifier: Modifier = Modifier
) {
    val glass = LocalAstraGlass.current
    var showClearDialog by remember { mutableStateOf(false) }
    val dateFormatter = remember { SimpleDateFormat("MMM d · HH:mm", Locale.getDefault()) }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("Clear history") },
            text = { Text("This permanently deletes all saved questions and explanations on this device.") },
            confirmButton = {
                GlassPrimaryButton(
                    text = "Clear all",
                    containerColor = AstraDanger,
                    onClick = {
                        showClearDialog = false
                        onClearAll()
                    }
                )
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("history_screen"),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = glass.textPrimary
                        )
                    }
                    Column {
                        Text(
                            text = "History",
                            style = MaterialTheme.typography.headlineMedium,
                            color = glass.textPrimary
                        )
                        Text(
                            text = "${records.size} saved on device",
                            style = MaterialTheme.typography.bodySmall,
                            color = glass.textMuted
                        )
                    }
                }
                if (records.isNotEmpty()) {
                    IconButton(
                        onClick = { showClearDialog = true },
                        modifier = Modifier.testTag("clear_all_history_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteSweep,
                            contentDescription = "Clear all history",
                            tint = glass.danger
                        )
                    }
                }
            }
        }

        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("history_search_input"),
                placeholder = { Text("Search questions or answers") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(18.dp)
            )
        }

        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    HistoryFilterPill(
                        label = "All",
                        selected = selectedFilter == null,
                        onClick = { onFilterChange(null) }
                    )
                }
                items(QuestionType.entries.filter { it != QuestionType.UNKNOWN }) { type ->
                    HistoryFilterPill(
                        label = type.displayName,
                        selected = selectedFilter == type,
                        onClick = { onFilterChange(if (selectedFilter == type) null else type) }
                    )
                }
            }
        }

        if (records.isEmpty()) {
            item {
                GlassCard {
                    Text(
                        text = if (searchQuery.isNotBlank() || selectedFilter != null) {
                            "No matching scans"
                        } else {
                            "No saved scans yet"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = glass.textPrimary
                    )
                    Text(
                        text = "Questions you solve stay stored privately on your device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = glass.textMuted
                    )
                }
            }
        } else {
            items(records, key = { it.questionId }) { record ->
                val agreed = record.verificationStatus == VerificationStatus.ELIGIBLE_FOR_AUTO
                GlassCard(
                    contentPadding = PaddingValues(16.dp),
                    onClick = { onOpenRecord(record) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${record.questionType.displayName} · ${dateFormatter.format(Date(record.createdAt))}",
                            style = MaterialTheme.typography.bodySmall,
                            color = glass.textMuted
                        )
                        IconButton(
                            onClick = { onDeleteRecord(record) },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = "Delete record",
                                tint = glass.textMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Text(
                        text = record.questionText,
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                        color = glass.textPrimary,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${record.answerText} — ${record.checksAgreementLabel()}",
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                        color = if (agreed) glass.successText else glass.warningText,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun HistoryFilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val glass = LocalAstraGlass.current
    Surface(
        shape = CircleShape,
        color = if (selected) AstraAccent else glass.glassFill,
        border = BorderStroke(1.dp, if (selected) AstraAccent else glass.glassBorder),
        modifier = Modifier
            .defaultMinSize(minHeight = 38.dp)
            .clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
            ),
            color = if (selected) Color.White else glass.textPrimary,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
        )
    }
}
