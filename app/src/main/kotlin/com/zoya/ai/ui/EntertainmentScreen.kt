package com.zoya.ai.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.EmojiObjects
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Quiz
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SentimentVerySatisfied
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zoya.ai.model.EntertainmentMode
import com.zoya.ai.model.VoiceGameType
import com.zoya.ai.model.ZoyaState
import com.zoya.ai.model.ZoyaUiState
import com.zoya.ai.ui.theme.CobaltBlue
import com.zoya.ai.ui.theme.CyanRim
import com.zoya.ai.ui.theme.ElectricPurple
import com.zoya.ai.ui.theme.ObsidianBg
import com.zoya.ai.ui.theme.SurfaceElevated
import com.zoya.ai.ui.theme.TextPrimary
import com.zoya.ai.ui.theme.TextSecondary

@Composable
fun EntertainmentScreen(
    uiState: ZoyaUiState,
    onBackClick: () -> Unit,
    onSelectMode: (EntertainmentMode) -> Unit,
    onSelectVoiceGameType: (VoiceGameType) -> Unit,
    onNextRound: () -> Unit,
    onSpeakPrompt: () -> Unit,
    onStopAudio: () -> Unit,
    onMicClick: () -> Unit,
    onSubmitAnswer: (String) -> Unit,
    onRevealHint: () -> Unit,
    onRevealAnswer: () -> Unit
) {
    val ent = uiState.entertainment
    var answerDraft by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(ObsidianBg, Color(0xFF101225), ObsidianBg)
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Top Header + Live Score/Streak
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = onBackClick,
                    modifier = Modifier
                        .size(38.dp)
                        .background(SurfaceElevated, CircleShape)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Column {
                    Text(
                        text = "ZOYA Entertainment",
                        color = Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${ent.selectedMode.label} · ${ent.sourceLabel}",
                        color = CyanRim,
                        fontSize = 11.sp
                    )
                }
            }

            Surface(
                color = ElectricPurple.copy(alpha = 0.25f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, CyanRim.copy(alpha = 0.55f))
            ) {
                Text(
                    text = "Score ${ent.score} · Streak ${ent.streak}",
                    color = Color.White,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }

        // Scrollable Activities + Interactive Stage
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 6 Entertainment Mode Cards (2x3 lightweight grid)
            val modes = EntertainmentMode.entries
            for (rowIdx in modes.indices step 2) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (colOffset in 0..1) {
                        val mode = modes.getOrNull(rowIdx + colOffset)
                        if (mode != null) {
                            EntertainmentModeCard(
                                mode = mode,
                                selected = ent.selectedMode == mode,
                                onClick = { onSelectMode(mode) },
                                modifier = Modifier.weight(1f)
                            )
                        } else {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }

            // Sub-options for Voice Games
            if (ent.selectedMode == EntertainmentMode.VOICE_GAMES) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    VoiceGameType.entries.forEach { gameType ->
                        val active = ent.voiceGameType == gameType
                        TextButton(
                            onClick = { onSelectVoiceGameType(gameType) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                            colors = ButtonDefaults.textButtonColors(
                                containerColor = if (active) CobaltBlue.copy(alpha = 0.55f) else SurfaceElevated,
                                contentColor = Color.White
                            )
                        ) {
                            Text(gameType.label, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }

            // Interactive Content Stage
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = SurfaceElevated,
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, ElectricPurple.copy(alpha = 0.5f))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = ent.promptTitle,
                            color = CyanRim,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        if (ent.isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = CyanRim,
                                strokeWidth = 2.dp
                            )
                        }
                    }

                    Text(
                        text = ent.promptText,
                        color = TextPrimary,
                        fontSize = 14.5.sp,
                        lineHeight = 21.sp
                    )

                    if (ent.selectedMode == EntertainmentMode.VOICE_GAMES && ent.voiceGameType == VoiceGameType.WORD_CHAIN) {
                        val nextChar = ent.wordChainLastWord.lastOrNull()?.uppercaseChar() ?: 'A'
                        Surface(
                            color = CobaltBlue.copy(alpha = 0.22f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, CyanRim.copy(alpha = 0.4f))
                        ) {
                            Text(
                                text = "Current Word: ${ent.wordChainLastWord}  ·  Your Next Letter: $nextChar",
                                color = CyanRim,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                            )
                        }
                    }

                    // Multiple Choice Options (GK Trivia / Rapid-Fire Quiz)
                    if (ent.options.isNotEmpty()) {
                        val letters = listOf("A", "B", "C", "D")
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            ent.options.forEachIndexed { idx, opt ->
                                val prefix = letters.getOrElse(idx) { "${idx + 1}" }
                                val isCorrectOpt = ent.isAnswerRevealed && opt.equals(ent.expectedAnswer, ignoreCase = true)
                                OutlinedButton(
                                    onClick = { onSubmitAnswer(opt) },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(
                                        1.dp,
                                        if (isCorrectOpt) Color(0xFF34D399) else Color.White.copy(alpha = 0.2f)
                                    ),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = if (isCorrectOpt) Color(0x2210B981) else Color.White.copy(alpha = 0.04f),
                                        contentColor = Color.White
                                    ),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.Start,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("$prefix. ", color = CyanRim, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                        Text(opt, color = Color.White, fontSize = 13.sp)
                                    }
                                }
                            }
                        }
                    }

                    if (ent.isHintRevealed && ent.hintText.isNotBlank()) {
                        Text(
                            text = "Hint: ${ent.hintText}",
                            color = Color(0xFFFDE68A),
                            fontSize = 12.5.sp
                        )
                    }

                    if (ent.isAnswerRevealed && ent.expectedAnswer.isNotBlank()) {
                        Text(
                            text = "Answer: ${ent.expectedAnswer}" +
                                if (ent.explanationText.isNotBlank()) " · ${ent.explanationText}" else "",
                            color = Color(0xFF6EE7B7),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    if (ent.feedbackText.isNotBlank()) {
                        Surface(
                            color = Color(0x331E293B),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, CyanRim.copy(alpha = 0.35f))
                        ) {
                            Text(
                                text = ent.feedbackText,
                                color = Color.White,
                                fontSize = 12.5.sp,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    // Audio & Round Controls
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onNextRound,
                            enabled = !ent.isLoading,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Next", fontSize = 12.sp)
                        }

                        if (uiState.state == ZoyaState.SPEAKING) {
                            OutlinedButton(
                                onClick = onStopAudio,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Stop, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Stop Voice", color = Color.White, fontSize = 12.sp)
                            }
                        } else {
                            OutlinedButton(
                                onClick = onSpeakPrompt,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = CyanRim, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Speak Aloud", color = Color.White, fontSize = 12.sp)
                            }
                        }
                    }

                    if (ent.expectedAnswer.isNotBlank() && ent.voiceGameType != VoiceGameType.WORD_CHAIN) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (ent.hintText.isNotBlank() && !ent.isHintRevealed) {
                                TextButton(onClick = onRevealHint, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Rounded.EmojiObjects, contentDescription = null, tint = Color(0xFFFDE68A), modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Hint", color = Color(0xFFFDE68A), fontSize = 12.sp)
                                }
                            }
                            if (!ent.isAnswerRevealed) {
                                TextButton(onClick = onRevealAnswer, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Rounded.Visibility, contentDescription = null, tint = CyanRim, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Show Answer", color = CyanRim, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Bottom Voice + Text Interactive Answer Bar
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = SurfaceElevated,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    onClick = { if (uiState.state != ZoyaState.THINKING) onMicClick() },
                    shape = CircleShape,
                    color = when (uiState.state) {
                        ZoyaState.LISTENING -> Color(0xFF0284C7)
                        ZoyaState.SPEAKING -> Color(0xFF7C3AED)
                        else -> ElectricPurple
                    },
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = when (uiState.state) {
                                ZoyaState.LISTENING -> Icons.Rounded.GraphicEq
                                ZoyaState.SPEAKING -> Icons.Rounded.Stop
                                else -> Icons.Rounded.Mic
                            },
                            contentDescription = "Answer by voice",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                OutlinedTextField(
                    value = answerDraft,
                    onValueChange = { answerDraft = it },
                    placeholder = {
                        Text(
                            text = if (ent.selectedMode == EntertainmentMode.RIDDLES || ent.selectedMode == EntertainmentMode.VOICE_GAMES || ent.selectedMode == EntertainmentMode.GK_QUIZ) {
                                "Speak or type your answer..."
                            } else {
                                "Say 'Next' or ask Zoya..."
                            },
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = CyanRim,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.2f),
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White
                    )
                )

                FilledIconButton(
                    onClick = {
                        val trimmed = answerDraft.trim()
                        if (trimmed.isNotEmpty()) {
                            onSubmitAnswer(trimmed)
                            answerDraft = ""
                        }
                    },
                    enabled = answerDraft.isNotBlank(),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = CobaltBlue,
                        contentColor = Color.White
                    )
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Submit answer", modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun EntertainmentModeCard(
    mode: EntertainmentMode,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val icon: ImageVector = when (mode) {
        EntertainmentMode.JOKES -> Icons.Rounded.SentimentVerySatisfied
        EntertainmentMode.STORIES -> Icons.Rounded.MenuBook
        EntertainmentMode.RIDDLES -> Icons.Rounded.EmojiObjects
        EntertainmentMode.GK_QUIZ -> Icons.Rounded.Quiz
        EntertainmentMode.VOICE_GAMES -> Icons.Rounded.SportsEsports
        EntertainmentMode.MOTIVATION -> Icons.Rounded.Favorite
    }
    Surface(
        onClick = onClick,
        modifier = modifier.height(68.dp),
        shape = RoundedCornerShape(14.dp),
        color = if (selected) ElectricPurple.copy(alpha = 0.34f) else SurfaceElevated,
        border = BorderStroke(
            1.dp,
            if (selected) CyanRim else Color.White.copy(alpha = 0.14f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) CyanRim else Color(0xFFC4B5FD),
                modifier = Modifier.size(20.dp)
            )
            Column {
                Text(
                    text = mode.label,
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = mode.subtitle,
                    color = TextSecondary,
                    fontSize = 9.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
