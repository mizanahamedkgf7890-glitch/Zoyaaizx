package com.zoya.ai

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zoya.ai.data.AndroidActionManager
import com.zoya.ai.model.ActiveHomeDestination
import com.zoya.ai.ui.ApiKeySettingsScreen
import com.zoya.ai.ui.AppsControlsScreen
import com.zoya.ai.ui.CodingWorkspaceScreen
import com.zoya.ai.ui.DailyCareScreen
import com.zoya.ai.ui.EntertainmentScreen
import com.zoya.ai.ui.ZoyaScreen
import com.zoya.ai.ui.ZoyaViewModel
import com.zoya.ai.ui.theme.ZoyaTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )

        setContent {
            ZoyaTheme {
                val viewModel: ZoyaViewModel = viewModel()
                val uiState by viewModel.uiState.collectAsState()
                val lifecycleOwner = LocalLifecycleOwner.current

                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) {
                            viewModel.onAppForegroundResumed()
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose {
                        lifecycleOwner.lifecycle.removeObserver(observer)
                    }
                }

                BackHandler(enabled = uiState.destination != ActiveHomeDestination.HOME) {
                    if (uiState.apiSettings.isOpen) {
                        viewModel.closeApiSettings()
                    } else {
                        viewModel.navigateTo(ActiveHomeDestination.HOME)
                    }
                }

                LaunchedEffect(Unit) {
                    viewModel.refreshSystemStatuses()
                    viewModel.ensureHandsFreeWakeStartedIfPermitted()
                }

                val micPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { granted ->
                    viewModel.syncPermissionStatus(granted)
                    if (granted) {
                        viewModel.onMicClicked(hasAudioPermission = true, requestPermission = {})
                    } else {
                        viewModel.onPermissionDenied()
                    }
                }

                val wakePermissionsLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions()
                ) { results ->
                    viewModel.refreshSystemStatuses()
                    val hasMic = results[Manifest.permission.RECORD_AUDIO]
                        ?: (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
                    if (hasMic) {
                        val hasNotif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            results[Manifest.permission.POST_NOTIFICATIONS]
                                ?: (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
                        } else {
                            true
                        }
                        viewModel.syncPermissionStatus(true)
                        if (!viewModel.uiState.value.system.isWakeServiceRunning) {
                            viewModel.toggleWakeWordService(
                                hasAudioPermission = true,
                                hasNotificationPermission = hasNotif,
                                requestPermissions = {}
                            )
                        }
                    } else {
                        viewModel.onWakePermissionDenied()
                    }
                }

                var hasRequestedStartupWakePermission by rememberSaveable { mutableStateOf(false) }

                LaunchedEffect(uiState.system.hasMicPermission, uiState.system.wakeWordUserDisabled) {
                    val hasMic = ContextCompat.checkSelfPermission(
                        this@MainActivity,
                        Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                    if (hasMic) {
                        viewModel.ensureHandsFreeWakeStartedIfPermitted()
                    } else if (!hasRequestedStartupWakePermission && !uiState.system.wakeWordUserDisabled) {
                        hasRequestedStartupWakePermission = true
                        val hasNotif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            ContextCompat.checkSelfPermission(
                                this@MainActivity,
                                Manifest.permission.POST_NOTIFICATIONS
                            ) == PackageManager.PERMISSION_GRANTED
                        } else {
                            true
                        }
                        val needed = buildList {
                            add(Manifest.permission.RECORD_AUDIO)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotif) {
                                add(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }.toTypedArray()
                        wakePermissionsLauncher.launch(needed)
                    }
                }

                val contactsPermissionsLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions()
                ) {
                    viewModel.refreshSystemStatuses()
                }

                val overlayPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.StartActivityForResult()
                ) {
                    viewModel.refreshSystemStatuses()
                    if (Settings.canDrawOverlays(this)) {
                        viewModel.toggleFloatingMode(onNeedsOverlayPermission = {})
                    }
                }

                val batteryOptimizationLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.StartActivityForResult()
                ) {
                    viewModel.refreshSystemStatuses()
                }

                val notificationPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) {
                    viewModel.refreshSystemStatuses()
                }

                val hasNotifPermission: () -> Boolean = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        ContextCompat.checkSelfPermission(
                            this,
                            Manifest.permission.POST_NOTIFICATIONS
                        ) == PackageManager.PERMISSION_GRANTED
                    } else {
                        true
                    }
                }

                val requestNotifPermission: () -> Unit = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }

                val launchOverlaySettings = {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                    overlayPermissionLauncher.launch(intent)
                }

                when {
                    uiState.apiSettings.isOpen || uiState.destination == ActiveHomeDestination.API_SETTINGS -> {
                        ApiKeySettingsScreen(
                            uiState = uiState.apiSettings,
                            onBackClick = viewModel::closeApiSettings,
                            onProviderSelected = viewModel::selectAiProvider,
                            onCustomEndpointChanged = viewModel::onCustomEndpointInputChanged,
                            onSaveCustomEndpoint = viewModel::saveCustomEndpoint,
                            onApiKeyInputChanged = viewModel::onApiKeyInputChanged,
                            onToggleRevealKey = viewModel::toggleApiKeyVisibility,
                            onPasteApiKey = viewModel::pasteApiKeyFromClipboard,
                            onSaveOrUpdateApiKey = viewModel::saveOrUpdateApiKey,
                            onDeleteApiKey = viewModel::deleteApiKey,
                            onModelSelected = viewModel::selectGeminiModel,
                            onTestConnection = viewModel::testApiConnection,
                            onResetConfiguration = viewModel::resetApiConfiguration
                        )
                    }

                    uiState.destination == ActiveHomeDestination.DAILY_CARE -> {
                        DailyCareScreen(
                            uiState = uiState,
                            onBackClick = { viewModel.navigateTo(ActiveHomeDestination.HOME) },
                            onTriggerCheckIn = viewModel::runDailyCareCheckIn,
                            onSpeakMotivation = viewModel::speakDailyCareMotivation,
                            onProposeReminder = viewModel::proposeCareReminder,
                            onConfirmPendingReminder = {
                                viewModel.confirmPendingReminder(
                                    hasNotificationPermission = hasNotifPermission(),
                                    requestNotificationPermission = requestNotifPermission
                                )
                            },
                            onCancelPendingReminder = viewModel::cancelPendingReminder,
                            onToggleReminder = viewModel::toggleCareReminder,
                            onDeleteReminder = viewModel::deleteCareReminder
                        )
                    }

                    uiState.destination == ActiveHomeDestination.ENTERTAINMENT -> {
                        EntertainmentScreen(
                            uiState = uiState,
                            onBackClick = { viewModel.navigateTo(ActiveHomeDestination.HOME) },
                            onSelectMode = viewModel::selectEntertainmentMode,
                            onSelectVoiceGameType = viewModel::selectVoiceGameType,
                            onNextRound = viewModel::nextEntertainmentRound,
                            onSpeakPrompt = viewModel::speakCurrentEntertainmentPrompt,
                            onStopAudio = viewModel::stopPlayback,
                            onMicClick = {
                                val granted = ContextCompat.checkSelfPermission(
                                    this,
                                    Manifest.permission.RECORD_AUDIO
                                ) == PackageManager.PERMISSION_GRANTED
                                viewModel.onMicClicked(
                                    hasAudioPermission = granted,
                                    requestPermission = {
                                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                )
                            },
                            onSubmitAnswer = viewModel::submitEntertainmentAnswer,
                            onRevealHint = viewModel::revealEntertainmentHint,
                            onRevealAnswer = viewModel::revealEntertainmentAnswer
                        )
                    }

                    uiState.destination == ActiveHomeDestination.CODING_WORKSPACE -> {
                        CodingWorkspaceScreen(
                            state = uiState.coding,
                            onBackClick = { viewModel.navigateTo(ActiveHomeDestination.HOME) },
                            onSelectLanguage = viewModel::selectCodingLanguage,
                            onPromptChanged = viewModel::onCodingPromptChanged,
                            onErrorChanged = viewModel::onCodingErrorChanged,
                            onEditorChanged = viewModel::onCodingEditorChanged,
                            onOpenFile = viewModel::openWorkspaceFile,
                            onCreateFile = viewModel::createNewWorkspaceFile,
                            onSaveEditor = viewModel::saveEditorToWorkspace,
                            onDeleteFile = viewModel::deleteWorkspaceFile,
                            onGenerateClick = { viewModel.generateCodingSolution(isDebugMode = false) },
                            onDebugClick = { viewModel.generateCodingSolution(isDebugMode = true) },
                            onOfflineScaffoldClick = viewModel::generateOfflineScaffold,
                            onConfirmOverwrite = viewModel::confirmPendingOverwrites,
                            onCancelOverwrite = viewModel::cancelPendingOverwrites
                        )
                    }

                    uiState.destination == ActiveHomeDestination.APPS_CONTROLS -> {
                        AppsControlsScreen(
                            uiState = uiState,
                            onBackClick = { viewModel.navigateTo(ActiveHomeDestination.HOME) },
                            onRefreshApps = viewModel::refreshInstalledApps,
                            onRequestContactsAndCallPermissions = {
                                contactsPermissionsLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.READ_CONTACTS,
                                        Manifest.permission.CALL_PHONE
                                    )
                                )
                            },
                            onRequestOverlayPermission = launchOverlaySettings,
                            onOpenAccessibilitySettings = {
                                AndroidActionManager.openAccessibilitySettings(this)
                            },
                            onOpenCamera = viewModel::openCameraControl,
                            onOpenSystemSettings = viewModel::openSystemSettingsControl,
                            onOpenWifi = viewModel::openWifiControl,
                            onOpenBluetooth = viewModel::openBluetoothControl,
                            onToggleFlashlight = viewModel::toggleFlashlightControl,
                            onVolumeChanged = viewModel::setMediaVolumeControl,
                            onCaptureScreenshot = viewModel::captureScreenshotControl,
                            onGlobalNav = viewModel::triggerGlobalNavigation,
                            onLaunchApp = viewModel::launchAppControl
                        )
                    }

                    else -> {
                        ZoyaScreen(
                            uiState = uiState,
                            onInterruptSpeechClick = viewModel::interruptSpeechAndListen,
                            onChatClick = viewModel::toggleChatOverlay,
                            onMusicClick = viewModel::onMusicShortcutClicked,
                            onYouTubeClick = viewModel::onYouTubeShortcutClicked,
                            onSettingsClick = viewModel::toggleSettingsOverlay,
                            onToggleFloatingMode = {
                                viewModel.toggleFloatingMode(onNeedsOverlayPermission = launchOverlaySettings)
                            },
                            onOpenEntertainmentClick = { viewModel.navigateTo(ActiveHomeDestination.ENTERTAINMENT) },
                            onOpenDailyCareClick = { viewModel.navigateTo(ActiveHomeDestination.DAILY_CARE) },
                            onOpenCodingClick = { viewModel.navigateTo(ActiveHomeDestination.CODING_WORKSPACE) },
                            onOpenAppsClick = { viewModel.navigateTo(ActiveHomeDestination.APPS_CONTROLS) },
                            onConfirmPendingReminderClick = {
                                viewModel.confirmPendingReminder(
                                    hasNotificationPermission = hasNotifPermission(),
                                    requestNotificationPermission = requestNotifPermission
                                )
                            },
                            onCancelPendingReminderClick = viewModel::cancelPendingReminder,
                            onToggleWakeServiceClick = {
                                val hasMic = ContextCompat.checkSelfPermission(
                                    this,
                                    Manifest.permission.RECORD_AUDIO
                                ) == PackageManager.PERMISSION_GRANTED
                                val hasNotif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    ContextCompat.checkSelfPermission(
                                        this,
                                        Manifest.permission.POST_NOTIFICATIONS
                                    ) == PackageManager.PERMISSION_GRANTED
                                } else {
                                    true
                                }
                                viewModel.toggleWakeWordService(
                                    hasAudioPermission = hasMic,
                                    hasNotificationPermission = hasNotif,
                                    requestPermissions = {
                                        val needed = buildList {
                                            if (!hasMic) add(Manifest.permission.RECORD_AUDIO)
                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotif) {
                                                add(Manifest.permission.POST_NOTIFICATIONS)
                                            }
                                        }.toTypedArray()
                                        wakePermissionsLauncher.launch(needed)
                                    }
                                )
                            },
                            onStartActiveListeningClick = {
                                val granted = ContextCompat.checkSelfPermission(
                                    this,
                                    Manifest.permission.RECORD_AUDIO
                                ) == PackageManager.PERMISSION_GRANTED
                                viewModel.startActiveListening(
                                    hasAudioPermission = granted,
                                    requestPermission = {
                                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                )
                            },
                            onStopActiveListeningClick = viewModel::stopActiveListeningOnly,
                            onDisableWakeWordClick = viewModel::disableWakeWordCompletely,
                            onOpenWakePrivacyClick = viewModel::openWakePrivacyDialog,
                            onCloseWakePrivacyClick = viewModel::closeWakePrivacyDialog,
                            onRequestBatteryOptimization = {
                                try {
                                    val intent = Intent(
                                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                        Uri.parse("package:$packageName")
                                    )
                                    batteryOptimizationLauncher.launch(intent)
                                } catch (_: Exception) {
                                    val fallback = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                    batteryOptimizationLauncher.launch(fallback)
                                }
                            },
                            onStandbyModeSelected = viewModel::setStandbyMode,
                            onStopContinuousConversationClick = viewModel::stopContinuousConversationNow,
                            onDismissWakeRestrictionClick = viewModel::dismissWakeRestrictionNotice,
                            onTestWakeEngineClick = viewModel::testWakeEngineIndependently,
                            onTestSttClick = {
                                val hasMic = ContextCompat.checkSelfPermission(
                                    this,
                                    Manifest.permission.RECORD_AUDIO
                                ) == PackageManager.PERMISSION_GRANTED
                                viewModel.testSttIndependently(
                                    hasAudioPermission = hasMic,
                                    requestPermission = {
                                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                )
                            },
                            onTestGeminiClick = viewModel::testGeminiIndependently,
                            onTestTtsClick = viewModel::testTtsIndependently,
                            onSelectCallCandidate = viewModel::selectCallCandidate,
                            onConfirmCallClick = viewModel::confirmPendingCall,
                            onCancelCallClick = viewModel::cancelPendingCall,
                            onSendChatPrompt = viewModel::sendChatPrompt,
                            onReplayClick = viewModel::replayLastReply,
                            onStopAudioClick = viewModel::stopPlayback,
                            onToggleVoiceSettings = viewModel::toggleVoiceSettings,
                            onSelectFemaleVoice = viewModel::selectFemaleVoice,
                            onSelectVoiceEngine = viewModel::selectVoiceEngine,
                            onSelectGeminiVoice = viewModel::selectGeminiVoice,
                            onConfirmPendingVoiceChange = viewModel::confirmPendingVoiceChange,
                            onCancelPendingVoiceChange = viewModel::cancelPendingVoiceChange,
                            onSelectFallbackVoiceEngine = viewModel::selectFallbackVoiceEngine,
                            onSetVoiceLockEnabled = viewModel::setVoiceLockEnabled,
                            onSetAutoVoiceFallback = viewModel::setAutoVoiceFallback,
                            onEmergencyUnlockVoiceClick = viewModel::emergencyUnlockVoice,
                            onRestoreLockedVoiceClick = viewModel::restoreLockedVoice,
                            onVoiceSpeedChanged = viewModel::updateVoiceSpeed,
                            onVoicePitchChanged = viewModel::updateVoicePitch,
                            onTestVoiceClick = viewModel::testVoicePreview,
                            onResetVoiceSettingsClick = viewModel::resetVoiceSettings,
                            onToggleDebug = viewModel::toggleDebugMode,
                            onToggleCompanionPanel = viewModel::toggleCompanionPanel,
                            onSetMemoryEnabled = viewModel::setMemoryPermissionEnabled,
                            onSetWakeGreetingEnabled = viewModel::setWakeGreetingEnabled,
                            onUpdateCompanionProfile = viewModel::updateCompanionProfile,
                            onApproveMemoryNote = viewModel::approveMemoryNote,
                            onDismissPendingMemory = viewModel::dismissPendingMemory,
                            onRemoveMemoryNote = viewModel::removeMemoryNote,
                            onClearCompanionMemories = viewModel::clearAllCompanionMemories,
                            onOpenApiSettingsClick = viewModel::openApiSettings,
                            onLanguageSelected = viewModel::selectLanguage,
                            onResetClick = viewModel::resetConversation
                        )
                    }
                }
            }
        }
    }
}
