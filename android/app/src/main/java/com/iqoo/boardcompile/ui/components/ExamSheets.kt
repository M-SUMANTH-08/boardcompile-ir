package com.iqoo.boardcompile.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iqoo.boardcompile.core.exam.ExamDossier
import com.iqoo.boardcompile.core.exam.FlaggedExamRecord
import com.iqoo.boardcompile.ui.theme.OriginAmberTint
import com.iqoo.boardcompile.ui.theme.OriginAmberWarn
import com.iqoo.boardcompile.ui.theme.OriginCanvas
import com.iqoo.boardcompile.ui.theme.OriginCard
import com.iqoo.boardcompile.ui.theme.OriginHairline
import com.iqoo.boardcompile.ui.theme.OriginNavyPrimary
import com.iqoo.boardcompile.ui.theme.OriginRedBug
import com.iqoo.boardcompile.ui.theme.OriginRedTint
import com.iqoo.boardcompile.ui.theme.OriginTealTint
import com.iqoo.boardcompile.ui.theme.OriginTealVerified
import com.iqoo.boardcompile.ui.theme.OriginTextPrimary
import com.iqoo.boardcompile.ui.theme.OriginTextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FlagExamBottomSheet(
    dossier: ExamDossier,
    professorNote: String,
    examDateMillis: Long,
    leadDays: Int,
    isListeningForNote: Boolean,
    hasAudioPermission: Boolean,
    hasNotificationPermission: Boolean,
    statusBanner: String?,
    onProfessorNoteChange: (String) -> Unit,
    onToggleNoteMic: () -> Unit,
    onExamDateSelected: (Long) -> Unit,
    onLeadDaysSelected: (Int) -> Unit,
    onPreviewAlert5s: () -> Unit,
    onSaveAndSchedule: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showDatePicker by remember { mutableStateOf(false) }

    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = examDateMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { onExamDateSelected(it) }
                        showDatePicker = false
                    },
                ) {
                    Text("Set Date", color = OriginNavyPrimary, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text("Cancel", color = OriginTextSecondary)
                }
            },
        ) {
            DatePicker(state = datePickerState)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = OriginCard,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(OriginTealTint)
                            .border(1.dp, OriginTealVerified.copy(alpha = 0.3f), RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Flag,
                            contentDescription = null,
                            tint = OriginTealVerified,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                    Column {
                        Text(
                            text = "Flag for Exam Recall",
                            color = OriginTextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                        )
                        Text(
                            text = "${dossier.domain.displayLabel} · ${dossier.title}",
                            color = OriginTextSecondary,
                            fontSize = 11.sp,
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close",
                        tint = OriginTextSecondary,
                    )
                }
            }

            if (!statusBanner.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(OriginTealTint)
                        .border(1.dp, OriginTealVerified.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.NotificationsActive,
                        contentDescription = null,
                        tint = OriginTealVerified,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = statusBanner,
                        color = OriginTealVerified,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }

            if (!hasNotificationPermission) {
                Text(
                    text = "Tip: Allow Notifications when prompted so scheduled & 5s preview alerts appear in the shade.",
                    color = OriginAmberWarn,
                    fontSize = 11.sp,
                )
            }

            // Professor Note + Live Mic Button
            OutlinedTextField(
                value = professorNote,
                onValueChange = onProfessorNoteChange,
                label = { Text("Professor Note (spoken or typed)", fontSize = 12.sp) },
                placeholder = { Text("Sir marked important for exam", fontSize = 12.sp) },
                trailingIcon = {
                    IconButton(onClick = onToggleNoteMic) {
                        Icon(
                            imageVector = if (isListeningForNote) Icons.Rounded.Stop else Icons.Rounded.Mic,
                            contentDescription = if (hasAudioPermission) "Dictate Professor Note" else "Request Mic Permission",
                            tint = if (isListeningForNote) OriginRedBug else OriginTealVerified,
                        )
                    }
                },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = OriginNavyPrimary,
                    unfocusedBorderColor = OriginHairline,
                ),
                modifier = Modifier.fillMaxWidth(),
            )

            // Exam Date Picker + 3d / 4d Lead Toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(OriginCanvas)
                        .border(1.dp, OriginHairline, RoundedCornerShape(12.dp))
                        .clickable { showDatePicker = true }
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Event,
                        contentDescription = "Pick Exam Date",
                        tint = OriginNavyPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                    Column {
                        Text(
                            text = "Exam Date",
                            color = OriginTextSecondary,
                            fontSize = 10.sp,
                        )
                        Text(
                            text = formatExamDate(examDateMillis),
                            color = OriginTextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(OriginCanvas)
                        .border(1.dp, OriginHairline, RoundedCornerShape(12.dp))
                        .padding(3.dp),
                ) {
                    listOf(3 to "3d Prior", 4 to "4d Prior").forEach { (days, label) ->
                        val selected = leadDays == days
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (selected) OriginNavyPrimary else Color.Transparent)
                                .clickable { onLeadDaysSelected(days) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                        ) {
                            Text(
                                text = label,
                                color = if (selected) Color.White else OriginTextSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = OriginHairline)

            // Auto-Generated Viva Questions
            Text(
                text = "Auto-Generated Viva Questions",
                color = OriginTextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            )
            dossier.vivaQuestions.forEachIndexed { idx, q ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(OriginCanvas)
                        .border(1.dp, OriginHairline, RoundedCornerShape(10.dp))
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Q${idx + 1}",
                        color = OriginNavyPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = q,
                        color = OriginTextPrimary,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                    )
                }
            }

            // Exam Trap Alerts
            if (dossier.examTraps.isNotEmpty()) {
                Text(
                    text = "Exam Trap Alerts",
                    color = OriginTextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
                dossier.examTraps.forEach { trap ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(OriginAmberTint)
                            .border(1.dp, OriginAmberWarn.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = OriginAmberWarn,
                            modifier = Modifier.size(15.dp).padding(top = 1.dp),
                        )
                        Text(
                            text = trap,
                            color = Color(0xFF92400E),
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                        )
                    }
                }
            }

            // Quick Recall Bullets
            if (dossier.recallPoints.isNotEmpty()) {
                Text(
                    text = "Rapid Recall Points",
                    color = OriginTextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
                dossier.recallPoints.forEach { pt ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(OriginTealTint)
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lightbulb,
                            contentDescription = null,
                            tint = OriginTealVerified,
                            modifier = Modifier.size(14.dp).padding(top = 2.dp),
                        )
                        Text(
                            text = pt,
                            color = OriginTextPrimary,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onPreviewAlert5s,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.NotificationsActive,
                        contentDescription = null,
                        tint = OriginTealVerified,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "Preview Recall Alert (5s)",
                        color = OriginTealVerified,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                Button(
                    onClick = onSaveAndSchedule,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = OriginNavyPrimary,
                        contentColor = Color.White,
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "Save & Schedule Alert",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExamVaultBottomSheet(
    flaggedExams: List<FlaggedExamRecord>,
    selectedExamId: String?,
    onSelectExam: (String?) -> Unit,
    onDeleteExam: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = OriginCard,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Bookmarks,
                        contentDescription = null,
                        tint = OriginNavyPrimary,
                        modifier = Modifier.size(20.dp),
                    )
                    Column {
                        Text(
                            text = "SQLite Exam Vault (${flaggedExams.size})",
                            color = OriginTextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                        )
                        Text(
                            text = "Persisted on-device in boardcompile_exams.db",
                            color = OriginTextSecondary,
                            fontSize = 11.sp,
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close Vault",
                        tint = OriginTextSecondary,
                    )
                }
            }

            if (flaggedExams.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(OriginCanvas)
                        .border(1.dp, OriginHairline, RoundedCornerShape(12.dp))
                        .padding(16.dp),
                ) {
                    Text(
                        text = "No flagged whiteboards saved yet. Compile a board and tap the Flag icon to build your viva dossier and OS recall reminder.",
                        color = OriginTextSecondary,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                    )
                }
            } else {
                flaggedExams.forEach { record ->
                    val isSelected = selectedExamId == record.id
                    val countdownLabel = formatDaysCountdown(record.examTimestamp)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (isSelected) OriginTealTint.copy(alpha = 0.5f) else OriginCanvas)
                            .border(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) OriginTealVerified else OriginHairline,
                                shape = RoundedCornerShape(14.dp),
                            )
                            .clickable { onSelectExam(if (isSelected) null else record.id) }
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(OriginNavyPrimary)
                                        .padding(horizontal = 7.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        text = record.domain.displayLabel,
                                        color = Color.White,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(OriginTealTint)
                                        .padding(horizontal = 7.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        text = "$countdownLabel · ${record.leadDays}d alert",
                                        color = OriginTealVerified,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                            IconButton(
                                onClick = { onDeleteExam(record.id) },
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Delete,
                                    contentDescription = "Delete Flagged Exam",
                                    tint = OriginRedBug,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }

                        Text(
                            text = record.title,
                            color = OriginTextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                        )

                        Text(
                            text = "Exam: ${formatExamDate(record.examTimestamp)}" +
                                if (record.professorNote.isNotBlank()) " · \"${record.professorNote}\"" else "",
                            color = OriginTextSecondary,
                            fontSize = 11.sp,
                        )

                        if (record.vivaQuestions.isNotEmpty()) {
                            Text(
                                text = "Viva Q1: ${record.vivaQuestions.first()}",
                                color = OriginTextPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                        if (isSelected || flaggedExams.size <= 3) {
                            record.vivaQuestions.drop(1).forEachIndexed { idx, q ->
                                Text(
                                    text = "Viva Q${idx + 2}: $q",
                                    color = OriginTextSecondary,
                                    fontSize = 11.sp,
                                )
                            }
                            record.examTraps.take(2).forEach { trap ->
                                Text(
                                    text = "Trap: $trap",
                                    color = Color(0xFF92400E),
                                    fontSize = 11.sp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatExamDate(timestampMillis: Long): String {
    return SimpleDateFormat("EEE, dd MMM yyyy", Locale.getDefault()).format(Date(timestampMillis))
}

private fun formatDaysCountdown(examTimestampMillis: Long): String {
    val diffMs = examTimestampMillis - System.currentTimeMillis()
    val days = ceil(diffMs / 86_400_000.0).toInt()
    return when {
        days < 0 -> "Past"
        days == 0 -> "Today"
        days == 1 -> "Tomorrow"
        else -> "In ${days}d"
    }
}
