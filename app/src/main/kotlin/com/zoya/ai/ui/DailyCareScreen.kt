package com.zoya.ai.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zoya.ai.model.CareReminderType
import com.zoya.ai.model.PendingReminderConfirmation
import com.zoya.ai.model.ZoyaUiState
import com.zoya.ai.ui.theme.CobaltBlue
import com.zoya.ai.ui.theme.CyanRim
import com.zoya.ai.ui.theme.ElectricPurple
import com.zoya.ai.ui.theme.ObsidianBg
import com.zoya.ai.ui.theme.SurfaceElevated
import com.zoya.ai.ui.theme.TextPrimary
import com.zoya.ai.ui.theme.TextSecondary

@Composable
fun DailyCareScreen(
    uiState: ZoyaUiState,
    onBackClick: () -> Unit,
    onTriggerCheckIn: (isMorning: Boolean) -> Unit,
    onSpeakMotivation: () -> Unit,
    onProposeReminder: (PendingReminderConfirmation) -> Unit,
    onConfirmPendingReminder: () -> Unit,
    onCancelPendingReminder: () -> Unit,
    onToggleReminder: (String, Boolean) -> Unit,
    onDeleteReminder: (String) -> Unit
) {
    val care = uiState.dailyCare
    var studyTitle by remember { mutableStateOf("Coding & Study Focus") }
    var studyTime by remember { mutableStateOf("16:00") }
    var birthdayName by remember { mutableStateOf("") }
    var birthdayDate by remember { mutableStateOf("12-25") }
    var birthdayTime by remember { mutableStateOf("09:00") }
    var waterIntervalInput by remember { mutableStateOf("90") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF0A0D18), ObsidianBg, Color(0xFF100A22))
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBackClick) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Column {
                    Text(
                        text = "Zoya Daily Care",
                        color = TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Caring check-ins & permission-first reminders",
                        color = CyanRim,
                        fontSize = 11.5.sp
                    )
                }
            }
            Icon(
                imageVector = Icons.Rounded.Favorite,
                contentDescription = null,
                tint = Color(0xFFF472B6),
                modifier = Modifier.size(22.dp)
            )
        }

        // Permission Confirmation Banner (Always asks before creating notification/alarm)
        val pending = care.pendingConfirmation
        if (pending != null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = Color(0xCC1B1033),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, CyanRim.copy(alpha = 0.75f))
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.NotificationsActive, contentDescription = null, tint = CyanRim, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Confirm Reminder & Notification?",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Text(
                        text = "${pending.title} · ${if (pending.repeatMinutes > 0) "Every ${pending.repeatMinutes} min" else if (pending.dateLabel.isNotBlank()) "${pending.dateLabel} at ${pending.timeLabel}" else "Daily at ${pending.timeLabel}"}",
                        color = CyanRim,
                        fontSize = 12.sp
                    )
                    Text(
                        text = pending.message,
                        color = TextSecondary,
                        fontSize = 11.5.sp
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onConfirmPendingReminder,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple)
                        ) {
                            Text("Yes, Set Reminder", fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = onCancelPendingReminder,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("No, Cancel", fontSize = 12.sp, color = Color.White)
                        }
                    }
                }
            }
        }

        // Daily Check-in & Motivation Quick Cards
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = SurfaceElevated,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Personal Care Check-Ins",
                    color = TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { onTriggerCheckIn(true) },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple.copy(alpha = 0.85f))
                    ) {
                        Icon(Icons.Rounded.WbSunny, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Morning", fontSize = 12.sp)
                    }
                    Button(
                        onClick = { onTriggerCheckIn(false) },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CobaltBlue)
                    ) {
                        Icon(Icons.Rounded.NightsStay, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Evening", fontSize = 12.sp)
                    }
                }
                Text(
                    text = care.motivationQuote,
                    color = Color(0xFFE9D5FF),
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp
                )
                TextButton(
                    onClick = onSpeakMotivation,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    colors = ButtonDefaults.textButtonColors(
                        containerColor = Color.White.copy(alpha = 0.08f),
                        contentColor = CyanRim
                    )
                ) {
                    Text("Hear Caring Encouragement", fontSize = 11.5.sp)
                }
            }
        }

        // Quick Care Reminder Templates (each requires confirmation before notification scheduling)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = SurfaceElevated,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Add Care Reminders (Asks Permission First)",
                    color = TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )

                // Morning & Evening preset row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            onProposeReminder(
                                PendingReminderConfirmation(
                                    type = CareReminderType.MORNING_GREETING,
                                    title = CareReminderType.MORNING_GREETING.defaultTitle,
                                    message = CareReminderType.MORNING_GREETING.defaultMessage,
                                    timeLabel = "08:30"
                                )
                            )
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
                    ) {
                        Text("Morning (08:30)", fontSize = 11.sp, color = Color.White)
                    }
                    OutlinedButton(
                        onClick = {
                            onProposeReminder(
                                PendingReminderConfirmation(
                                    type = CareReminderType.EVENING_CHECKIN,
                                    title = CareReminderType.EVENING_CHECKIN.defaultTitle,
                                    message = CareReminderType.EVENING_CHECKIN.defaultMessage,
                                    timeLabel = "20:30"
                                )
                            )
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
                    ) {
                        Text("Evening (20:30)", fontSize = 11.sp, color = Color.White)
                    }
                }

                // Water & Break interval
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = waterIntervalInput,
                        onValueChange = { waterIntervalInput = it.filter { ch -> ch.isDigit() }.take(3) },
                        label = { Text("Break mins", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(0.45f),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = CyanRim,
                            unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        )
                    )
                    Button(
                        onClick = {
                            val mins = waterIntervalInput.toIntOrNull()?.coerceIn(15, 360) ?: 90
                            onProposeReminder(
                                PendingReminderConfirmation(
                                    type = CareReminderType.WATER_BREAK,
                                    title = CareReminderType.WATER_BREAK.defaultTitle,
                                    message = CareReminderType.WATER_BREAK.defaultMessage,
                                    timeLabel = "11:00",
                                    repeatMinutes = mins
                                )
                            )
                        },
                        modifier = Modifier.weight(0.55f),
                        colors = ButtonDefaults.buttonColors(containerColor = CobaltBlue)
                    ) {
                        Icon(Icons.Rounded.WaterDrop, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Water & Break", fontSize = 11.sp)
                    }
                }

                // Study / Work reminder
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = studyTitle,
                        onValueChange = { studyTitle = it.take(60) },
                        label = { Text("Study / Work task", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(0.58f),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ElectricPurple,
                            unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        )
                    )
                    OutlinedTextField(
                        value = studyTime,
                        onValueChange = { studyTime = it.take(5) },
                        label = { Text("HH:mm", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(0.42f),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ElectricPurple,
                            unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        )
                    )
                }
                Button(
                    onClick = {
                        onProposeReminder(
                            PendingReminderConfirmation(
                                type = CareReminderType.STUDY_WORK,
                                title = studyTitle.ifBlank { CareReminderType.STUDY_WORK.defaultTitle },
                                message = "Time for ${studyTitle.ifBlank { "study/work" }}! Chalo focus karte hain.",
                                timeLabel = studyTime
                            )
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple.copy(alpha = 0.85f))
                ) {
                    Icon(Icons.Rounded.MenuBook, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Request Study / Work Reminder", fontSize = 12.sp)
                }

                // Birthday / Important date reminder
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = birthdayName,
                        onValueChange = { birthdayName = it.take(50) },
                        label = { Text("Birthday / Important Event", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(0.55f),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFFF472B6),
                            unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        )
                    )
                    OutlinedTextField(
                        value = birthdayDate,
                        onValueChange = { birthdayDate = it.take(5) },
                        label = { Text("MM-dd", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(0.24f),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFFF472B6),
                            unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        )
                    )
                    OutlinedTextField(
                        value = birthdayTime,
                        onValueChange = { birthdayTime = it.take(5) },
                        label = { Text("Time", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(0.21f),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFFF472B6),
                            unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        )
                    )
                }
                OutlinedButton(
                    onClick = {
                        val label = birthdayName.trim().ifBlank { "Special Birthday / Date" }
                        onProposeReminder(
                            PendingReminderConfirmation(
                                type = CareReminderType.BIRTHDAY_EVENT,
                                title = label,
                                message = "Aaj $label hai! Wish karna aur khushi manana mat bhoolna.",
                                timeLabel = birthdayTime,
                                dateLabel = birthdayDate
                            )
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Cake, contentDescription = null, tint = Color(0xFFF472B6), modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Request Birthday / Date Reminder", fontSize = 12.sp, color = Color.White)
                }
            }
        }

        // Saved Reminders List
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = SurfaceElevated,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Your Approved Care Reminders (${care.reminders.size})",
                    color = TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = care.statusMessage,
                    color = TextSecondary,
                    fontSize = 11.sp
                )
                if (care.reminders.isEmpty()) {
                    Text(
                        text = "No care reminders saved yet. Choose any option above or ask Zoya by voice—she will always confirm before setting notifications.",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                } else {
                    care.reminders.forEach { reminder ->
                        Surface(
                            color = Color.White.copy(alpha = 0.05f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.1f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = reminder.title,
                                        color = TextPrimary,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val scheduleSummary = when {
                                        reminder.repeatMinutes > 0 -> "Every ${reminder.repeatMinutes} min"
                                        reminder.dateLabel.isNotBlank() -> "${reminder.dateLabel} at ${reminder.timeLabel}"
                                        else -> "Daily at ${reminder.timeLabel}"
                                    }
                                    Text(
                                        text = "${reminder.type.label} · $scheduleSummary",
                                        color = CyanRim,
                                        fontSize = 10.5.sp
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Switch(
                                        checked = reminder.enabled,
                                        onCheckedChange = { onToggleReminder(reminder.id, it) },
                                        colors = SwitchDefaults.colors(checkedTrackColor = ElectricPurple)
                                    )
                                    IconButton(
                                        onClick = { onDeleteReminder(reminder.id) },
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.DeleteOutline,
                                            contentDescription = "Delete reminder",
                                            tint = TextSecondary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))
    }
}
