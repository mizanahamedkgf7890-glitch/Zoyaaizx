package com.zoya.ai.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zoya.ai.model.ApiConnectionStatus
import com.zoya.ai.model.ContactCandidate
import com.zoya.ai.model.HandsFreeListeningPhase
import com.zoya.ai.model.StandbyMode
import com.zoya.ai.model.VoiceSettings
import com.zoya.ai.model.ZoyaLanguage
import com.zoya.ai.model.ZoyaState
import com.zoya.ai.model.ZoyaUiState
import com.zoya.ai.ui.components.ZoyaOrbCanvas
import com.zoya.ai.ui.theme.CobaltBlue
import com.zoya.ai.ui.theme.CyanRim
import com.zoya.ai.ui.theme.ElectricPurple
import com.zoya.ai.ui.theme.ObsidianBg
import com.zoya.ai.ui.theme.SurfaceElevated
import com.zoya.ai.ui.theme.TextPrimary
import com.zoya.ai.ui.theme.TextSecondary
import java.util.Locale

private val OverlayGlassBg = Color(0x66080A12)
private val OverlayGlassSoft = Color(0x4D0B0E18)
private val OverlayGlassBorder = Color(0x3DFFFFFF)

@Composable
fun ZoyaScreen(
    uiState: ZoyaUiState,
    onInterruptSpeechClick: () -> Unit,
    onChatClick: () -> Unit,
    onMusicClick: () -> Unit,
    onYouTubeClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onToggleFloatingMode: () -> Unit,
    onOpenEntertainmentClick: () -> Unit,
    onOpenDailyCareClick: () -> Unit,
    onOpenCodingClick: () -> Unit,
    onOpenAppsClick: () -> Unit,
    onConfirmPendingReminderClick: () -> Unit,
    onCancelPendingReminderClick: () -> Unit,
    onToggleWakeServiceClick: () -> Unit,
    onStartActiveListeningClick: () -> Unit,
    onStopActiveListeningClick: () -> Unit,
    onDisableWakeWordClick: () -> Unit,
    onOpenWakePrivacyClick: () -> Unit,
    onCloseWakePrivacyClick: () -> Unit,
    onRequestBatteryOptimization: () -> Unit,
    onStandbyModeSelected: (StandbyMode) -> Unit,
    onStopContinuousConversationClick: () -> Unit,
    onDismissWakeRestrictionClick: () -> Unit,
    onTestWakeEngineClick: () -> Unit,
    onTestSttClick: () -> Unit,
    onTestGeminiClick: () -> Unit,
    onTestTtsClick: () -> Unit,
    onSelectCallCandidate: (ContactCandidate) -> Unit,
    onConfirmCallClick: () -> Unit,
    onCancelCallClick: () -> Unit,
    onSendChatPrompt: (String) -> Unit,
    onReplayClick: () -> Unit,
    onStopAudioClick: () -> Unit,
    onToggleVoiceSettings: () -> Unit,
    onSelectFemaleVoice: (String?) -> Unit,
    onSelectVoiceEngine: (String?) -> Unit,
    onSelectGeminiVoice: (String) -> Unit = {},
    onConfirmPendingVoiceChange: () -> Unit,
    onCancelPendingVoiceChange: () -> Unit,
    onSelectFallbackVoiceEngine: (String?) -> Unit,
    onSetVoiceLockEnabled: (Boolean) -> Unit,
    onSetAutoVoiceFallback: (Boolean) -> Unit,
    onEmergencyUnlockVoiceClick: () -> Unit,
    onRestoreLockedVoiceClick: () -> Unit,
    onVoiceSpeedChanged: (Float) -> Unit,
    onVoicePitchChanged: (Float) -> Unit,
    onTestVoiceClick: () -> Unit,
    onResetVoiceSettingsClick: () -> Unit,
    onToggleDebug: () -> Unit,
    onToggleCompanionPanel: () -> Unit,
    onSetMemoryEnabled: (Boolean) -> Unit,
    onSetWakeGreetingEnabled: (Boolean) -> Unit,
    onUpdateCompanionProfile: (String, String, String) -> Unit,
    onApproveMemoryNote: (String) -> Unit,
    onDismissPendingMemory: () -> Unit,
    onRemoveMemoryNote: (Int) -> Unit,
    onClearCompanionMemories: () -> Unit,
    onOpenApiSettingsClick: () -> Unit,
    onLanguageSelected: (ZoyaLanguage) -> Unit,
    onResetClick: () -> Unit
) {
    var chatDraft by remember { mutableStateOf("") }
    var memoryDraft by remember { mutableStateOf("") }

    if (uiState.system.wakePrivacyDialogOpen) {
        AlertDialog(
            onDismissRequest = onCloseWakePrivacyClick,
            containerColor = SurfaceElevated,
            title = {
                Text(
                    text = "Hey Zoya Wake Listener · Privacy & Battery",
                    color = TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "• Local Wake Detection: ZOYA runs Android's local SpeechRecognizer (offline mode preferred) inside a visible microphone foreground notification. Continuous audio is never streamed to Gemini.",
                        color = TextPrimary,
                        fontSize = 12.sp
                    )
                    Text(
                        text = "• You Have Full Control: Start or stop listening anytime from the notification or ZOYA Settings.",
                        color = TextPrimary,
                        fontSize = 12.sp
                    )
                    Text(
                        text = "• Android OS, Lock-Screen & Force-Stop Limits: Hands-free wake listening cannot survive if you force-stop ZOYA from Android Settings, and Android OEMs may pause background microphone capture while the screen is locked or under strict battery saver.",
                        color = TextSecondary,
                        fontSize = 11.5.sp
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onCloseWakePrivacyClick()
                        onToggleWakeServiceClick()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple)
                ) {
                    Text(if (uiState.system.isWakeServiceRunning) "Stop Listening" else "Start Listening")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = onDisableWakeWordClick) {
                        Text("Disable Wake Word", color = Color(0xFFFDA4AF))
                    }
                    TextButton(onClick = onCloseWakePrivacyClick) {
                        Text("Close", color = TextSecondary)
                    }
                }
            }
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
    ) {
        // 1. Edge-to-edge full-screen anime avatar (zero borders, zero circular frames; tap while speaking to interrupt)
        ZoyaOrbCanvas(
            state = uiState.state,
            audioLevel = uiState.audioLevel,
            isWakeGreeting = uiState.isWakeGreeting,
            expression = uiState.expression,
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    enabled = uiState.state == ZoyaState.SPEAKING
                ) {
                    onInterruptSpeechClick()
                }
        )

        // Subtle top & bottom gradient scrims for crisp floating overlay readability without hiding Zoya
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(120.dp)
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0x7505070D),
                            Color(0x2805070D),
                            Color.Transparent
                        )
                    )
                )
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(250.dp)
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color(0x4005070D),
                            Color(0x9E05070D)
                        )
                    )
                )
        )

        // 2. Transparent Floating Top Status Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "ZOYA AI",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
                val stateTitle = when (uiState.state) {
                    ZoyaState.IDLE -> "Ready"
                    ZoyaState.LISTENING -> "Listening"
                    ZoyaState.THINKING -> "Thinking"
                    ZoyaState.SPEAKING -> "Speaking"
                    ZoyaState.ERROR -> "Error"
                }
                Text(
                    text = "$stateTitle · ${uiState.expression.label} · ${uiState.language.displayName}",
                    color = when (uiState.state) {
                        ZoyaState.LISTENING -> CyanRim
                        ZoyaState.THINKING -> Color(0xFF93C5FD)
                        ZoyaState.SPEAKING -> Color(0xFFD8B4FE)
                        ZoyaState.ERROR -> Color(0xFFFDA4AF)
                        ZoyaState.IDLE -> Color.White.copy(alpha = 0.82f)
                    },
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Hands-free Wake Word Indicator / Toggle
                Surface(
                    onClick = onOpenWakePrivacyClick,
                    color = if (uiState.system.isWakeServiceRunning) ElectricPurple.copy(alpha = 0.45f) else OverlayGlassSoft,
                    shape = CircleShape,
                    border = BorderStroke(
                        1.dp,
                        if (uiState.system.isWakeServiceRunning) CyanRim else OverlayGlassBorder
                    ),
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.RecordVoiceOver,
                            contentDescription = "Hey Zoya wake word status",
                            tint = if (uiState.system.isWakeServiceRunning) Color(0xFF34D399) else Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                // Floating Window Mode Toggle
                Surface(
                    onClick = onToggleFloatingMode,
                    color = if (uiState.system.isFloatingOverlayActive) CobaltBlue.copy(alpha = 0.45f) else OverlayGlassSoft,
                    shape = CircleShape,
                    border = BorderStroke(
                        1.dp,
                        if (uiState.system.isFloatingOverlayActive) CyanRim else OverlayGlassBorder
                    ),
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.PictureInPictureAlt,
                            contentDescription = "Toggle floating assistant mode",
                            tint = if (uiState.system.isFloatingOverlayActive) CyanRim else Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                // API Key Settings Shortcut
                val keyTint = when (uiState.apiSettings.config.connectionStatus) {
                    ApiConnectionStatus.CONNECTED -> Color(0xFF34D399)
                    ApiConnectionStatus.NOT_CONFIGURED -> Color(0xFFFBBF24)
                    ApiConnectionStatus.FAILED -> Color(0xFFF43F5E)
                    else -> Color.White.copy(alpha = 0.85f)
                }
                Surface(
                    onClick = onOpenApiSettingsClick,
                    color = OverlayGlassSoft,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, OverlayGlassBorder),
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Key,
                            contentDescription = "API key management settings",
                            tint = keyTint,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // 3. Bottom Transparent Floating Overlays
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (uiState.system.isContinuousConversation) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = Color(0x9E0A1628),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, CyanRim.copy(alpha = 0.75f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Hands-Free Continuous Mode",
                                color = CyanRim,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Speak commands naturally · Say \"Stop Zoya\" or \"Listening बंद करो\"",
                                color = Color.White.copy(alpha = 0.85f),
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        TextButton(
                            onClick = onStopContinuousConversationClick,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            colors = ButtonDefaults.textButtonColors(
                                containerColor = Color(0x44EF4444),
                                contentColor = Color.White
                            )
                        ) {
                            Text("Stop", fontSize = 11.sp)
                        }
                    }
                }
            }

            if (uiState.rateLimitCooldownSec > 0 && !uiState.rateLimitMessage.isNullOrBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = Color(0xCC2A1405),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.8f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Gemini API Cooldown (429)",
                                color = Color(0xFFFCD34D),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = uiState.rateLimitMessage,
                                color = Color(0xFFFEF3C7),
                                fontSize = 11.sp
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            color = Color(0xFFF59E0B).copy(alpha = 0.25f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.7f))
                        ) {
                            Text(
                                text = "${uiState.rateLimitCooldownSec}s",
                                color = Color(0xFFFDE68A),
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            val restriction = uiState.system.wakeRestrictionNotice
            if (!restriction.isNullOrBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = Color(0xB81E0B14),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, Color(0xFFF43F5E).copy(alpha = 0.7f))
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Background Mic Restricted",
                            color = Color(0xFFFDA4AF),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = restriction,
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 11.sp
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(
                                onClick = onToggleWakeServiceClick,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                colors = ButtonDefaults.textButtonColors(containerColor = ElectricPurple, contentColor = Color.White)
                            ) {
                                Text("Recover", fontSize = 11.sp)
                            }
                            TextButton(
                                onClick = onRequestBatteryOptimization,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                colors = ButtonDefaults.textButtonColors(containerColor = Color.White.copy(alpha = 0.14f), contentColor = Color.White)
                            ) {
                                Text("Battery", fontSize = 11.sp)
                            }
                            TextButton(
                                onClick = onDismissWakeRestrictionClick,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text("Dismiss", color = TextSecondary, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }

            val pendingReminder = uiState.dailyCare.pendingConfirmation
            if (pendingReminder != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = Color(0xBB190E2D),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, CyanRim.copy(alpha = 0.7f))
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.NotificationsActive, contentDescription = null, tint = CyanRim, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Confirm Daily Care Reminder: ${pendingReminder.title}",
                                color = Color.White,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = if (pendingReminder.repeatMinutes > 0) {
                                "Notify every ${pendingReminder.repeatMinutes} minutes"
                            } else if (pendingReminder.dateLabel.isNotBlank()) {
                                "Notify on ${pendingReminder.dateLabel} at ${pendingReminder.timeLabel}"
                            } else {
                                "Notify daily at ${pendingReminder.timeLabel}"
                            },
                            color = TextSecondary,
                            fontSize = 11.sp
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = onConfirmPendingReminderClick,
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(vertical = 4.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple)
                            ) {
                                Text("Yes, Set", fontSize = 11.sp)
                            }
                            OutlinedButton(
                                onClick = onCancelPendingReminderClick,
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(vertical = 4.dp)
                            ) {
                                Text("No", fontSize = 11.sp, color = Color.White)
                            }
                        }
                    }
                }
            }

            // Pending Voice Call Confirmation / Duplicate Disambiguation Card
            val pendingCall = uiState.pendingCall
            if (pendingCall != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = Color(0xAA0A101E),
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, CyanRim.copy(alpha = 0.65f))
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Rounded.Call, contentDescription = null, tint = Color(0xFF34D399), modifier = Modifier.size(16.dp))
                                Text(
                                    text = if (pendingCall.selectedContact != null) {
                                        "Confirm Call"
                                    } else {
                                        "Multiple Contacts Matched \"${pendingCall.spokenQuery}\""
                                    },
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            IconButton(onClick = onCancelCallClick, modifier = Modifier.size(26.dp)) {
                                Icon(Icons.Rounded.Close, contentDescription = "Cancel call", tint = TextSecondary, modifier = Modifier.size(16.dp))
                            }
                        }

                        if (pendingCall.selectedContact == null) {
                            pendingCall.candidates.take(4).forEach { candidate ->
                                Surface(
                                    onClick = { onSelectCallCandidate(candidate) },
                                    color = Color.White.copy(alpha = 0.08f),
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, OverlayGlassBorder)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(candidate.displayName, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                            Text("${candidate.phoneTypeLabel} · ${candidate.phoneNumber}", color = TextSecondary, fontSize = 10.sp)
                                        }
                                        Text("Select", color = CyanRim, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        } else {
                            val selected = pendingCall.selectedContact
                            Text(
                                text = "${selected.displayName} (${selected.phoneTypeLabel}: ${selected.phoneNumber})",
                                color = CyanRim,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = onConfirmCallClick,
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981))
                                ) {
                                    Icon(Icons.Rounded.Call, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("Call Now", fontSize = 12.sp)
                                }
                                OutlinedButton(
                                    onClick = onCancelCallClick,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Cancel", fontSize = 12.sp, color = Color.White)
                                }
                            }
                        }
                    }
                }
            }

            // Optional Transparent Floating Settings Sheet
            if (uiState.settingsOverlayOpen) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 430.dp),
                    color = OverlayGlassBg,
                    shape = RoundedCornerShape(22.dp),
                    border = BorderStroke(1.dp, OverlayGlassBorder)
                ) {
                    Column(
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "ZOYA Settings",
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                IconButton(onClick = onResetClick, modifier = Modifier.size(34.dp)) {
                                    Icon(
                                        imageVector = Icons.Rounded.Refresh,
                                        contentDescription = "Reset conversation",
                                        tint = Color.White.copy(alpha = 0.8f),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                IconButton(onClick = onSettingsClick, modifier = Modifier.size(34.dp)) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Close settings",
                                        tint = Color.White.copy(alpha = 0.8f),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }

                        // Hey Zoya Wake Word & Battery Controls
                        Surface(
                            color = Color.White.copy(alpha = 0.06f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, OverlayGlassBorder)
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("\"Hey Zoya\" Offline Wake Listener", color = CyanRim, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        Text("${uiState.system.wakeServiceStatus} · ${uiState.system.wakeEngineModeLabel}", color = TextSecondary, fontSize = 10.sp)
                                    }
                                    IconButton(onClick = onOpenWakePrivacyClick, modifier = Modifier.size(28.dp)) {
                                        Icon(Icons.Rounded.Info, contentDescription = "Wake listener privacy info", tint = CyanRim, modifier = Modifier.size(16.dp))
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Button(
                                        onClick = onStartActiveListeningClick,
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(vertical = 6.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple)
                                    ) {
                                        Text("Start Listening", fontSize = 10.5.sp, maxLines = 1)
                                    }
                                    Button(
                                        onClick = onStopActiveListeningClick,
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(vertical = 6.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = CobaltBlue)
                                    ) {
                                        Text("Stop Listening", fontSize = 10.5.sp, maxLines = 1)
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Button(
                                        onClick = onToggleWakeServiceClick,
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(vertical = 6.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = if (uiState.system.isWakeServiceRunning) Color(0xFF059669) else Color(0xFF334155)
                                        )
                                    ) {
                                        Text(
                                            if (uiState.system.isWakeServiceRunning) "Wake: ON" else "Enable Wake",
                                            fontSize = 10.5.sp,
                                            maxLines = 1
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = onDisableWakeWordClick,
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(vertical = 6.dp)
                                    ) {
                                        Text("Disable Wake Word", fontSize = 10.sp, color = Color(0xFFFDA4AF), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                OutlinedButton(
                                    onClick = onRequestBatteryOptimization,
                                    modifier = Modifier.fillMaxWidth(),
                                    contentPadding = PaddingValues(vertical = 6.dp)
                                ) {
                                    Icon(Icons.Rounded.BatteryChargingFull, contentDescription = null, tint = CyanRim, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        if (uiState.system.isBatteryOptimizationIgnored) "Battery Optimization Exempt" else "Allow Background Battery",
                                        fontSize = 11.sp,
                                        color = Color.White
                                    )
                                }
                                Text("After \"Stop Zoya\" / \"सो जाओ Zoya\":", color = TextSecondary, fontSize = 10.sp)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    StandbyMode.entries.forEach { mode ->
                                        val selected = uiState.system.standbyMode == mode
                                        TextButton(
                                            onClick = { onStandbyModeSelected(mode) },
                                            modifier = Modifier.weight(1f),
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                            colors = ButtonDefaults.textButtonColors(
                                                containerColor = if (selected) CobaltBlue.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.08f),
                                                contentColor = Color.White
                                            )
                                        ) {
                                            Text(mode.label, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }

                        // Language Mode selector
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ZoyaLanguage.entries.forEach { lang ->
                                val selected = uiState.language == lang
                                TextButton(
                                    onClick = { onLanguageSelected(lang) },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.textButtonColors(
                                        containerColor = if (selected) ElectricPurple.copy(alpha = 0.42f) else Color.White.copy(alpha = 0.08f),
                                        contentColor = Color.White
                                    )
                                ) {
                                    Text(text = lang.displayName, fontSize = 12.sp, maxLines = 1)
                                }
                            }
                        }

                        // Quick settings action row (API Keys, Companion Memory, Voice Tuning, Debug)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OverlayToolChip(
                                label = "API Key",
                                icon = Icons.Rounded.Key,
                                active = false,
                                onClick = onOpenApiSettingsClick,
                                modifier = Modifier.weight(1f)
                            )
                            OverlayToolChip(
                                label = "Memory",
                                icon = Icons.Rounded.Favorite,
                                active = uiState.companionPanelOpen,
                                onClick = onToggleCompanionPanel,
                                modifier = Modifier.weight(1f)
                            )
                            OverlayToolChip(
                                label = "Voice",
                                icon = Icons.Rounded.Tune,
                                active = uiState.voiceSettingsOpen,
                                onClick = onToggleVoiceSettings,
                                modifier = Modifier.weight(1f)
                            )
                            OverlayToolChip(
                                label = "Debug",
                                icon = Icons.Rounded.BugReport,
                                active = uiState.debugEnabled,
                                onClick = onToggleDebug,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        // Companion Memory & Wake Controls
                        if (uiState.companionPanelOpen) {
                            val mem = uiState.companionMemory
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Companion Memory", color = CyanRim, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    TextButton(
                                        onClick = onClearCompanionMemories,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        Text("Clear", color = TextSecondary, fontSize = 11.sp)
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Allow Preference Memory", color = TextPrimary, fontSize = 12.sp)
                                    Switch(
                                        checked = mem.memoryEnabled,
                                        onCheckedChange = onSetMemoryEnabled,
                                        colors = SwitchDefaults.colors(checkedTrackColor = ElectricPurple)
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Wake-up Greeting (Hey Zoya)", color = TextPrimary, fontSize = 12.sp)
                                    Switch(
                                        checked = mem.wakeGreetingEnabled,
                                        onCheckedChange = onSetWakeGreetingEnabled,
                                        colors = SwitchDefaults.colors(checkedTrackColor = CobaltBlue)
                                    )
                                }

                                OutlinedTextField(
                                    value = mem.userName,
                                    onValueChange = { onUpdateCompanionProfile(it, mem.favoriteMusic, mem.codingFocus) },
                                    label = { Text("Preferred Name", fontSize = 11.sp) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = CyanRim,
                                        unfocusedBorderColor = OverlayGlassBorder,
                                        focusedTextColor = TextPrimary,
                                        unfocusedTextColor = TextPrimary
                                    )
                                )

                                OutlinedTextField(
                                    value = mem.favoriteMusic,
                                    onValueChange = { onUpdateCompanionProfile(mem.userName, it, mem.codingFocus) },
                                    label = { Text("Music Vibe", fontSize = 11.sp) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = ElectricPurple,
                                        unfocusedBorderColor = OverlayGlassBorder,
                                        focusedTextColor = TextPrimary,
                                        unfocusedTextColor = TextPrimary
                                    )
                                )

                                OutlinedTextField(
                                    value = mem.codingFocus,
                                    onValueChange = { onUpdateCompanionProfile(mem.userName, mem.favoriteMusic, it) },
                                    label = { Text("Coding Stack", fontSize = 11.sp) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = CobaltBlue,
                                        unfocusedBorderColor = OverlayGlassBorder,
                                        focusedTextColor = TextPrimary,
                                        unfocusedTextColor = TextPrimary
                                    )
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedTextField(
                                        value = memoryDraft,
                                        onValueChange = { memoryDraft = it.take(140) },
                                        label = { Text("Add preference", fontSize = 11.sp) },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedBorderColor = ElectricPurple,
                                            unfocusedBorderColor = OverlayGlassBorder,
                                            focusedTextColor = TextPrimary,
                                            unfocusedTextColor = TextPrimary
                                        )
                                    )
                                    Button(
                                        onClick = {
                                            if (memoryDraft.isNotBlank()) {
                                                onApproveMemoryNote(memoryDraft)
                                                memoryDraft = ""
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple)
                                    ) {
                                        Text("Save", fontSize = 11.sp)
                                    }
                                }

                                mem.notes.forEachIndexed { idx, note ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "• $note",
                                            color = TextPrimary,
                                            fontSize = 11.sp,
                                            modifier = Modifier.weight(1f)
                                        )
                                        IconButton(onClick = { onRemoveMemoryNote(idx) }, modifier = Modifier.size(28.dp)) {
                                            Icon(
                                                imageVector = Icons.Rounded.DeleteOutline,
                                                contentDescription = "Forget preference",
                                                tint = TextSecondary,
                                                modifier = Modifier.size(15.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Voice Lock & Studio Controls
                        if (uiState.voiceSettingsOpen) {
                            val currentVoiceDisplay = uiState.voiceSettings.selectedVoiceName
                                ?: uiState.activeVoiceLabel
                            val currentVoiceIdDisplay = uiState.voiceSettings.selectedVoiceId
                                ?: "Auto-locking first female voice on TTS ready"
                            val currentEngineDisplay = uiState.voiceSettings.selectedEngineLabel
                                ?: uiState.activeVoiceEngineLabel

                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Voice Engine & Recovery Settings", color = CyanRim, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            text = "Voice Lock: ${if (uiState.voiceSettings.voiceLocked) "ON (Auto-Releases on Error)" else "OFF"} · Fallback: ${if (uiState.voiceSettings.autoVoiceFallback) "ON" else "OFF"}",
                                            color = TextSecondary,
                                            fontSize = 10.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    TextButton(onClick = onResetVoiceSettingsClick) {
                                        Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(14.dp), tint = CyanRim)
                                        Spacer(modifier = Modifier.size(4.dp))
                                        Text("Reset", color = CyanRim, fontSize = 11.sp)
                                    }
                                }

                                // Persistent Locked Voice Profile Summary
                                Surface(
                                    color = Color.White.copy(alpha = 0.06f),
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(
                                        1.dp,
                                        if (uiState.voiceSettings.voiceLocked) CyanRim.copy(alpha = 0.5f) else OverlayGlassBorder
                                    )
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = "Current Voice: $currentVoiceDisplay",
                                            color = TextPrimary,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "Voice ID: $currentVoiceIdDisplay",
                                            color = CyanRim,
                                            fontSize = 10.sp,
                                            fontFamily = FontFamily.Monospace,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "Voice Engine: $currentEngineDisplay",
                                            color = TextSecondary,
                                            fontSize = 10.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "Language: ${uiState.language.displayName} (${uiState.language.ttsLocaleTag})",
                                            color = TextSecondary,
                                            fontSize = 10.5.sp
                                        )
                                    }
                                }

                                // Explicit Confirmation Card before changing a locked voice or TTS engine
                                val pendingVoice = uiState.pendingVoiceChange
                                if (pendingVoice != null) {
                                    Surface(
                                        color = Color(0xCC1E1038),
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, CyanRim.copy(alpha = 0.85f))
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = if (pendingVoice.isEngineChange) "Confirm TTS Engine Change" else "Confirm Locked Voice Change",
                                                color = CyanRim,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = "New selection: ${pendingVoice.engineLabel ?: pendingVoice.voiceName}",
                                                color = Color.White,
                                                fontSize = 11.sp
                                            )
                                            if (!pendingVoice.voiceId.isNullOrBlank()) {
                                                Text(
                                                    text = "Voice ID: ${pendingVoice.voiceId}",
                                                    color = TextSecondary,
                                                    fontSize = 10.sp,
                                                    fontFamily = FontFamily.Monospace
                                                )
                                            }
                                            Text(
                                                text = "Current voice stays locked until you confirm this change.",
                                                color = TextSecondary,
                                                fontSize = 10.sp
                                            )
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Button(
                                                    onClick = onConfirmPendingVoiceChange,
                                                    modifier = Modifier.weight(1f),
                                                    contentPadding = PaddingValues(vertical = 4.dp),
                                                    colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple)
                                                ) {
                                                    Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(14.dp))
                                                    Spacer(Modifier.width(4.dp))
                                                    Text("Confirm & Lock", fontSize = 11.sp)
                                                }
                                                OutlinedButton(
                                                    onClick = onCancelPendingVoiceChange,
                                                    modifier = Modifier.weight(1f),
                                                    contentPadding = PaddingValues(vertical = 4.dp)
                                                ) {
                                                    Text("Cancel", fontSize = 11.sp, color = Color.White)
                                                }
                                            }
                                        }
                                    }
                                }

                                if (uiState.rateLimitCooldownSec > 0 && !uiState.rateLimitMessage.isNullOrBlank()) {
                                    Surface(
                                        color = Color(0x66451A03),
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.75f))
                                    ) {
                                        Text(
                                            text = uiState.rateLimitMessage,
                                            color = Color(0xFFFDE68A),
                                            fontSize = 10.5.sp,
                                            modifier = Modifier.padding(8.dp)
                                        )
                                    }
                                }

                                Surface(
                                    color = Color.White.copy(alpha = 0.06f),
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, OverlayGlassBorder)
                                ) {
                                    Column {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 10.dp, vertical = 6.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text("Voice Lock", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                                Text(
                                                    text = "Keeps preferred female voice active · Auto-releases on TTS errors or timeouts.",
                                                    color = TextSecondary,
                                                    fontSize = 10.sp
                                                )
                                            }
                                            Switch(
                                                checked = uiState.voiceSettings.voiceLocked,
                                                onCheckedChange = onSetVoiceLockEnabled,
                                                colors = SwitchDefaults.colors(checkedTrackColor = ElectricPurple)
                                            )
                                        }
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 10.dp, vertical = 6.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text("Auto Voice Fallback", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                                Text(
                                                    text = "Zephyr → Kore → Fallback TTS engine on failure, preserving preferred voice.",
                                                    color = TextSecondary,
                                                    fontSize = 10.sp
                                                )
                                            }
                                            Switch(
                                                checked = uiState.voiceSettings.autoVoiceFallback,
                                                onCheckedChange = onSetAutoVoiceFallback,
                                                colors = SwitchDefaults.colors(checkedTrackColor = CyanRim)
                                            )
                                        }
                                    }
                                }

                                Text("Voice Language", color = CyanRim, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    ZoyaLanguage.entries.forEach { lang ->
                                        val selected = uiState.language == lang
                                        TextButton(
                                            onClick = { onLanguageSelected(lang) },
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(10.dp),
                                            colors = ButtonDefaults.textButtonColors(
                                                containerColor = if (selected) ElectricPurple.copy(alpha = 0.42f) else Color.White.copy(alpha = 0.08f),
                                                contentColor = Color.White
                                            )
                                        ) {
                                            Text(text = lang.displayName, fontSize = 11.5.sp, maxLines = 1)
                                        }
                                    }
                                }

                                val fallbackNotice = uiState.voiceFallbackNotice
                                if (!fallbackNotice.isNullOrBlank()) {
                                    Surface(
                                        color = Color(0x66451A03),
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.7f))
                                    ) {
                                        Text(
                                            text = fallbackNotice,
                                            color = Color(0xFFFDE68A),
                                            fontSize = 10.5.sp,
                                            modifier = Modifier.padding(8.dp)
                                        )
                                    }
                                }

                                val qualityNotice = uiState.voiceQualityNotice
                                if (!qualityNotice.isNullOrBlank()) {
                                    Surface(
                                        color = Color.White.copy(alpha = 0.06f),
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, OverlayGlassBorder)
                                    ) {
                                        Text(
                                            text = qualityNotice,
                                            color = TextSecondary,
                                            fontSize = 10.sp,
                                            modifier = Modifier.padding(8.dp)
                                        )
                                    }
                                }

                                Text("Gemini TTS Preferred Voice", color = CyanRim, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    listOf("Kore", "Zephyr").forEach { geminiVoice ->
                                        val selected = uiState.voiceSettings.preferredGeminiVoice.equals(geminiVoice, ignoreCase = true)
                                        TextButton(
                                            onClick = { onSelectGeminiVoice(geminiVoice) },
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(10.dp),
                                            colors = ButtonDefaults.textButtonColors(
                                                containerColor = if (selected) ElectricPurple.copy(alpha = 0.42f) else Color.White.copy(alpha = 0.08f),
                                                contentColor = Color.White
                                            )
                                        ) {
                                            Text(text = "$geminiVoice (Gemini)", fontSize = 11.sp, maxLines = 1)
                                        }
                                    }
                                }

                                Text("Primary TTS Engine", color = CyanRim, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                VoiceOptionRow(
                                    title = "System Default TTS Engine",
                                    subtitle = if (uiState.voiceSettings.selectedEnginePackage == null) uiState.activeVoiceEngineLabel else "Use Android device default TTS",
                                    selected = uiState.voiceSettings.selectedEnginePackage == null,
                                    onClick = { onSelectVoiceEngine(null) }
                                )
                                uiState.availableVoiceEngines.forEach { engine ->
                                    VoiceOptionRow(
                                        title = engine.label,
                                        subtitle = if (engine.isSystemDefault) "${engine.packageName} · System Default" else engine.packageName,
                                        selected = uiState.voiceSettings.selectedEnginePackage == engine.packageName,
                                        onClick = { onSelectVoiceEngine(engine.packageName) }
                                    )
                                }

                                Text("Fallback TTS Engine", color = CyanRim, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                VoiceOptionRow(
                                    title = "System Default (Fallback)",
                                    subtitle = "Automatic device TTS backup",
                                    selected = uiState.voiceSettings.fallbackEnginePackage == null,
                                    onClick = { onSelectFallbackVoiceEngine(null) }
                                )
                                uiState.availableVoiceEngines.forEach { engine ->
                                    VoiceOptionRow(
                                        title = "${engine.label} (Fallback)",
                                        subtitle = engine.packageName,
                                        selected = uiState.voiceSettings.fallbackEnginePackage == engine.packageName,
                                        onClick = { onSelectFallbackVoiceEngine(engine.packageName) }
                                    )
                                }

                                Text("Female Voice Selection", color = CyanRim, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                VoiceOptionRow(
                                    title = "Auto (Best Female Voice)",
                                    subtitle = uiState.activeVoiceLabel,
                                    selected = uiState.voiceSettings.selectedVoiceId == null,
                                    onClick = { onSelectFemaleVoice(null) }
                                )
                                uiState.availableVoices.take(8).forEach { voice ->
                                    VoiceOptionRow(
                                        title = voice.displayName,
                                        subtitle = "${voice.qualityLabel} · ${if (voice.isOffline) "Offline" else "Online"} · ${voice.id}",
                                        selected = uiState.voiceSettings.selectedVoiceId == voice.id,
                                        onClick = { onSelectFemaleVoice(voice.id) }
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Speech Speed", color = TextSecondary, fontSize = 11.sp)
                                    Text("${String.format(Locale.US, "%.2f", uiState.voiceSettings.speed)}x", color = TextPrimary, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                                }
                                Slider(
                                    value = uiState.voiceSettings.speed,
                                    onValueChange = onVoiceSpeedChanged,
                                    valueRange = VoiceSettings.MIN_SPEED..VoiceSettings.MAX_SPEED,
                                    colors = SliderDefaults.colors(thumbColor = ElectricPurple, activeTrackColor = ElectricPurple)
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Pitch", color = TextSecondary, fontSize = 11.sp)
                                    Text(String.format(Locale.US, "%.2f", uiState.voiceSettings.pitch), color = TextPrimary, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                                }
                                Slider(
                                    value = uiState.voiceSettings.pitch,
                                    onValueChange = onVoicePitchChanged,
                                    valueRange = VoiceSettings.MIN_PITCH..VoiceSettings.MAX_PITCH,
                                    colors = SliderDefaults.colors(thumbColor = CobaltBlue, activeTrackColor = CobaltBlue)
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    TextButton(
                                        onClick = onTestVoiceClick,
                                        modifier = Modifier.weight(1f),
                                        colors = ButtonDefaults.textButtonColors(containerColor = ElectricPurple.copy(alpha = 0.28f), contentColor = Color.White)
                                    ) {
                                        Icon(
                                            imageVector = if (uiState.isTestingVoice && uiState.state == ZoyaState.SPEAKING) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.size(4.dp))
                                        Text(
                                            if (uiState.isTestingVoice && uiState.state == ZoyaState.SPEAKING) "Stop Test" else "Test Voice",
                                            fontSize = 11.5.sp,
                                            maxLines = 1
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = onResetVoiceSettingsClick,
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                                    ) {
                                        Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(14.dp), tint = CyanRim)
                                        Spacer(modifier = Modifier.size(4.dp))
                                        Text("Reset Voice Engine", fontSize = 10.5.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }

                                OutlinedButton(
                                    onClick = onEmergencyUnlockVoiceClick,
                                    modifier = Modifier.fillMaxWidth(),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text("Emergency Unlock Voice", fontSize = 11.sp, color = Color(0xFFFCD34D), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }

                        // Debug Pipeline Telemetry & Independent Self-Tests
                        if (uiState.debugEnabled) {
                            val diag = uiState.system.diagnostics
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Voice Pipeline Debug", color = CyanRim, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                DebugRow("Microphone", uiState.debug.micStatus)
                                DebugRow("Recording", uiState.debug.recordingStatus)
                                DebugRow("Transcript", uiState.debug.transcriptionResult)
                                DebugRow("Gemini", uiState.debug.geminiResponse)
                                DebugRow("TTS", uiState.debug.ttsStatus)
                                DebugRow("Playback", uiState.debug.playbackStatus)
                                uiState.debug.wakeLatencyMs?.let { DebugRow("Wake Detect", "${it}ms") }
                                uiState.debug.sttLatencyMs?.let { DebugRow("STT Latency", "${it}ms") }
                                uiState.debug.commandExecLatencyMs?.let { DebugRow("Command Exec", "${it}ms") }
                                uiState.debug.geminiFirstChunkMs?.let { DebugRow("Gemini 1st Chunk", "${it}ms") }
                                uiState.debug.firstAudioLatencyMs?.let { DebugRow("First Audio", "${it}ms") }

                                Text("Independent Self-Tests", color = CyanRim, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                    OutlinedButton(
                                        onClick = onTestWakeEngineClick,
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
                                    ) { Text("Test Wake", fontSize = 10.sp, color = Color.White) }
                                    OutlinedButton(
                                        onClick = onTestSttClick,
                                        enabled = !diag.isRunningSttTest,
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
                                    ) { Text("Test STT", fontSize = 10.sp, color = Color.White) }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                    OutlinedButton(
                                        onClick = onTestGeminiClick,
                                        enabled = !diag.isRunningGeminiTest,
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
                                    ) { Text("Test Gemini", fontSize = 10.sp, color = Color.White) }
                                    OutlinedButton(
                                        onClick = onTestTtsClick,
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
                                    ) { Text("Test TTS", fontSize = 10.sp, color = Color.White) }
                                }
                                DebugRow("Wake Check", diag.wakeTestStatus)
                                DebugRow("STT Check", diag.sttTestStatus)
                                DebugRow("Gemini Check", diag.geminiTestStatus)
                                DebugRow("TTS Check", diag.ttsTestStatus)
                            }
                        }
                    }
                }
            }

            // Optional Transparent Floating Chat Drawer
            if (uiState.chatOverlayOpen) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = OverlayGlassBg,
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, OverlayGlassBorder)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Chat with Zoya", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            IconButton(onClick = onChatClick, modifier = Modifier.size(30.dp)) {
                                Icon(Icons.Rounded.Close, contentDescription = "Close chat", tint = TextSecondary, modifier = Modifier.size(16.dp))
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = chatDraft,
                                onValueChange = { chatDraft = it },
                                placeholder = { Text("Ask Zoya anything...", fontSize = 12.sp, color = TextSecondary) },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = CyanRim,
                                    unfocusedBorderColor = OverlayGlassBorder,
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White
                                )
                            )
                            FilledIconButton(
                                onClick = {
                                    if (chatDraft.isNotBlank()) {
                                        onSendChatPrompt(chatDraft)
                                        chatDraft = ""
                                    }
                                },
                                enabled = chatDraft.isNotBlank() && uiState.state != ZoyaState.THINKING,
                                colors = IconButtonDefaults.filledIconButtonColors(containerColor = ElectricPurple, contentColor = Color.White)
                            ) {
                                Icon(Icons.Rounded.Send, contentDescription = "Send message", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }

            // Transparent Floating Speech / Companion Caption Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = OverlayGlassBg,
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, OverlayGlassBorder)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (uiState.userTranscript.isNotBlank()) {
                        Text(
                            text = "You: \"${uiState.userTranscript}\"",
                            color = Color.White.copy(alpha = 0.72f),
                            fontSize = 12.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = uiState.assistantReply,
                        color = Color.White,
                        fontSize = 13.5.sp,
                        lineHeight = 19.sp,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (!uiState.voiceFallbackNotice.isNullOrBlank()) {
                        Text(
                            text = uiState.voiceFallbackNotice,
                            color = Color(0xFFFDE68A),
                            fontSize = 10.5.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (!uiState.codeSnippet.isNullOrBlank()) {
                        Surface(
                            color = Color(0xCC090D16),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, OverlayGlassBorder)
                        ) {
                            Text(
                                text = uiState.codeSnippet,
                                color = CyanRim,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 6,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    if (!uiState.pendingMemoryFact.isNullOrBlank()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Save \"${uiState.pendingMemoryFact}\"?",
                                color = Color(0xFFF9A8D4),
                                fontSize = 11.sp,
                                modifier = Modifier.weight(1f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = { onApproveMemoryNote(uiState.pendingMemoryFact) }) {
                                    Text("Save", color = CyanRim, fontSize = 11.sp)
                                }
                                TextButton(onClick = onDismissPendingMemory) {
                                    Text("Skip", color = TextSecondary, fontSize = 11.sp)
                                }
                            }
                        }
                    }

                    if (uiState.hasPlayableReply || uiState.companionAction != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (uiState.hasPlayableReply) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    TextButton(
                                        onClick = onReplayClick,
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                        colors = ButtonDefaults.textButtonColors(
                                            containerColor = Color.White.copy(alpha = 0.12f),
                                            contentColor = Color.White
                                        )
                                    ) {
                                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.size(4.dp))
                                        Text(if (uiState.state == ZoyaState.SPEAKING) "Replay" else "Play", fontSize = 11.sp)
                                    }
                                    if (uiState.state == ZoyaState.SPEAKING) {
                                        TextButton(
                                            onClick = onStopAudioClick,
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                            colors = ButtonDefaults.textButtonColors(
                                                containerColor = Color.White.copy(alpha = 0.12f),
                                                contentColor = Color.White
                                            )
                                        ) {
                                            Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Spacer(modifier = Modifier.size(4.dp))
                                            Text("Stop", fontSize = 11.sp)
                                        }
                                    }
                                }
                            } else {
                                Spacer(modifier = Modifier.size(1.dp))
                            }

                            if (uiState.companionAction != null) {
                                Text(
                                    text = "${uiState.companionAction.title}: ${uiState.companionAction.subtitle}",
                                    color = CyanRim,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            // Compact Transparent Quick Chips: Float, Fun, Care, Coding, Apps
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                OverlayToolChip(
                    label = if (uiState.system.isFloatingOverlayActive) "Float*" else "Float",
                    icon = Icons.Rounded.PictureInPictureAlt,
                    active = uiState.system.isFloatingOverlayActive,
                    onClick = onToggleFloatingMode,
                    modifier = Modifier.weight(1f)
                )
                OverlayToolChip(
                    label = "Fun",
                    icon = Icons.Rounded.SportsEsports,
                    active = false,
                    onClick = onOpenEntertainmentClick,
                    modifier = Modifier.weight(1f)
                )
                OverlayToolChip(
                    label = "Care",
                    icon = Icons.Rounded.Favorite,
                    active = false,
                    onClick = onOpenDailyCareClick,
                    modifier = Modifier.weight(1f)
                )
                OverlayToolChip(
                    label = "Code",
                    icon = Icons.Rounded.Code,
                    active = false,
                    onClick = onOpenCodingClick,
                    modifier = Modifier.weight(1f)
                )
                OverlayToolChip(
                    label = "Apps",
                    icon = Icons.Rounded.Apps,
                    active = false,
                    onClick = onOpenAppsClick,
                    modifier = Modifier.weight(1f)
                )
            }

            // 4. Primary Transparent Floating Controls + Compact Hands-Free Listening Status Indicator (no large manual mic button)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FloatingOverlayButton(
                    icon = Icons.Rounded.ChatBubbleOutline,
                    label = "Chat",
                    active = uiState.chatOverlayOpen,
                    onClick = onChatClick
                )
                FloatingOverlayButton(
                    icon = Icons.Rounded.MusicNote,
                    label = "Music",
                    active = false,
                    onClick = onMusicClick
                )

                val phase = uiState.system.handsFreePhase
                val indicatorColor = when (phase) {
                    HandsFreeListeningPhase.LISTENING_FOR_WAKE -> Color(0xFF34D399)
                    HandsFreeListeningPhase.WAKE_DETECTED -> Color(0xFFFBBF24)
                    HandsFreeListeningPhase.LISTENING_TO_COMMAND -> CyanRim
                    HandsFreeListeningPhase.THINKING -> CobaltBlue
                    HandsFreeListeningPhase.SPEAKING -> ElectricPurple
                    HandsFreeListeningPhase.STANDBY -> Color(0xFF94A3B8)
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        onClick = {
                            when (phase) {
                                HandsFreeListeningPhase.SPEAKING -> onInterruptSpeechClick()
                                HandsFreeListeningPhase.STANDBY -> onToggleWakeServiceClick()
                                else -> onOpenWakePrivacyClick()
                            }
                        },
                        shape = RoundedCornerShape(18.dp),
                        color = OverlayGlassBg,
                        border = BorderStroke(1.dp, indicatorColor.copy(alpha = 0.72f)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .background(indicatorColor, CircleShape)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = when (phase) {
                                    HandsFreeListeningPhase.SPEAKING -> "Speaking · Tap"
                                    HandsFreeListeningPhase.LISTENING_TO_COMMAND -> "Listening"
                                    else -> phase.label
                                },
                                color = Color.White,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    val isActivelyListening = uiState.state == ZoyaState.LISTENING
                    Surface(
                        onClick = {
                            if (isActivelyListening) {
                                onStopActiveListeningClick()
                            } else {
                                onStartActiveListeningClick()
                            }
                        },
                        shape = CircleShape,
                        color = if (isActivelyListening) CyanRim.copy(alpha = 0.35f) else OverlayGlassSoft,
                        border = BorderStroke(
                            1.dp,
                            if (isActivelyListening) CyanRim else OverlayGlassBorder
                        ),
                        modifier = Modifier.size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isActivelyListening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                                contentDescription = if (isActivelyListening) "Stop manual listening" else "Manual microphone backup",
                                tint = if (isActivelyListening) CyanRim else Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                FloatingOverlayButton(
                    icon = Icons.Rounded.OndemandVideo,
                    label = "YouTube",
                    active = false,
                    onClick = onYouTubeClick
                )
                FloatingOverlayButton(
                    icon = Icons.Rounded.Settings,
                    label = "Settings",
                    active = uiState.settingsOverlayOpen,
                    onClick = onSettingsClick
                )
            }
        }
    }
}

@Composable
private fun FloatingOverlayButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = if (active) ElectricPurple.copy(alpha = 0.55f) else OverlayGlassSoft,
            border = BorderStroke(1.dp, if (active) CyanRim else OverlayGlassBorder),
            modifier = Modifier.size(44.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Text(
            text = label,
            color = Color.White.copy(alpha = 0.88f),
            fontSize = 10.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun OverlayToolChip(
    label: String,
    icon: ImageVector,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(36.dp),
        color = if (active) ElectricPurple.copy(alpha = 0.42f) else OverlayGlassSoft,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, if (active) CyanRim.copy(alpha = 0.7f) else OverlayGlassBorder)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
            Spacer(modifier = Modifier.size(4.dp))
            Text(label, color = Color.White, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun VoiceOptionRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        color = if (selected) ElectricPurple.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.06f),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, if (selected) ElectricPurple.copy(alpha = 0.6f) else OverlayGlassBorder)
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
                    text = title,
                    color = TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    color = TextSecondary,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Selected voice",
                    tint = CyanRim,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun DebugRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "$label:",
            color = TextSecondary,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.weight(0.32f)
        )
        Text(
            text = value,
            color = TextPrimary,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(0.68f)
        )
    }
}
