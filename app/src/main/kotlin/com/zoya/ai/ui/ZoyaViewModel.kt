package com.zoya.ai.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.zoya.ai.controller.ZoyaAssistantController
import com.zoya.ai.model.ActiveHomeDestination
import com.zoya.ai.model.AiProvider
import com.zoya.ai.model.CodingLanguageOption
import com.zoya.ai.model.ContactCandidate
import com.zoya.ai.model.EntertainmentMode
import com.zoya.ai.model.PendingReminderConfirmation
import com.zoya.ai.model.StandbyMode
import com.zoya.ai.model.VoiceGameType
import com.zoya.ai.model.ZoyaLanguage
import com.zoya.ai.model.ZoyaUiState
import kotlinx.coroutines.flow.StateFlow

/**
 * Activity-scoped ViewModel delegating directly to the shared ZoyaAssistantController
 * so MainActivity, FloatingZoyaService, and WakeWordForegroundService stay synchronized.
 */
class ZoyaViewModel(application: Application) : AndroidViewModel(application) {

    private val controller = ZoyaAssistantController.getInstance(application)
    val uiState: StateFlow<ZoyaUiState> = controller.uiState

    fun refreshSystemStatuses() = controller.refreshSystemStatuses()
    fun refreshInstalledApps() = controller.refreshInstalledApps()
    fun syncPermissionStatus(hasAudioPermission: Boolean) = controller.syncPermissionStatus(hasAudioPermission)
    fun navigateTo(destination: ActiveHomeDestination) = controller.navigateTo(destination)

    fun toggleFloatingMode(onNeedsOverlayPermission: () -> Unit) =
        controller.toggleFloatingMode(onNeedsOverlayPermission)

    fun openWakePrivacyDialog() = controller.openWakePrivacyDialog()
    fun closeWakePrivacyDialog() = controller.closeWakePrivacyDialog()
    fun setStandbyMode(mode: StandbyMode) = controller.setStandbyMode(mode)
    fun stopContinuousConversationNow() = controller.stopContinuousConversationNow()
    fun dismissWakeRestrictionNotice() = controller.reportWakeRestriction(null)
    fun ensureHandsFreeWakeStartedIfPermitted() = controller.ensureHandsFreeWakeStartedIfPermitted()
    fun onAppForegroundResumed() = controller.onAppForegroundResumed()
    fun interruptSpeechAndListen() = controller.interruptSpeechAndListen()

    fun startActiveListening(hasAudioPermission: Boolean, requestPermission: () -> Unit) =
        controller.startActiveListeningFromControl(hasAudioPermission, requestPermission)
    fun stopActiveListeningOnly() = controller.stopActiveListeningOnly()
    fun disableWakeWordCompletely() = controller.disableWakeWordCompletely()

    fun testWakeEngineIndependently() = controller.testWakeEngineIndependently()
    fun testSttIndependently(hasAudioPermission: Boolean, requestPermission: () -> Unit) =
        controller.testSttIndependently(hasAudioPermission, requestPermission)
    fun testGeminiIndependently() = controller.testGeminiIndependently()
    fun testTtsIndependently() = controller.testTtsIndependently()

    fun toggleWakeWordService(
        hasAudioPermission: Boolean,
        hasNotificationPermission: Boolean,
        requestPermissions: () -> Unit
    ) = controller.toggleWakeWordService(hasAudioPermission, hasNotificationPermission, requestPermissions)

    fun onMicClicked(hasAudioPermission: Boolean, requestPermission: () -> Unit) =
        controller.onMicClicked(hasAudioPermission, requestPermission)

    fun replayLastReply() = controller.replayLastReply()
    fun stopPlayback() = controller.stopPlayback()
    fun toggleDebugMode() = controller.toggleDebugMode()
    fun toggleVoiceSettings() = controller.toggleVoiceSettings()
    fun selectFemaleVoice(voiceId: String?) = controller.selectFemaleVoice(voiceId)
    fun selectVoiceEngine(enginePackage: String?) = controller.selectVoiceEngine(enginePackage)
    fun selectGeminiVoice(voiceName: String) = controller.selectGeminiVoice(voiceName)
    fun confirmPendingVoiceChange() = controller.confirmPendingVoiceChange()
    fun cancelPendingVoiceChange() = controller.cancelPendingVoiceChange()
    fun selectFallbackVoiceEngine(enginePackage: String?) = controller.selectFallbackVoiceEngine(enginePackage)
    fun setVoiceLockEnabled(locked: Boolean) = controller.setVoiceLockEnabled(locked)
    fun setAutoVoiceFallback(enabled: Boolean) = controller.setAutoVoiceFallback(enabled)
    fun emergencyUnlockVoice() = controller.emergencyUnlockVoice()
    fun restoreLockedVoice() = controller.restoreLockedVoice()
    fun updateVoiceSpeed(speed: Float) = controller.updateVoiceSpeed(speed)
    fun updateVoicePitch(pitch: Float) = controller.updateVoicePitch(pitch)
    fun testVoicePreview() = controller.testVoicePreview()
    fun resetVoiceSettings() = controller.resetVoiceSettings()
    fun selectLanguage(language: ZoyaLanguage) = controller.selectLanguage(language)

    fun openApiSettings() = controller.openApiSettings()
    fun closeApiSettings() = controller.closeApiSettings()
    fun onApiKeyInputChanged(value: String) = controller.onApiKeyInputChanged(value)
    fun toggleApiKeyVisibility() = controller.toggleApiKeyVisibility()
    fun pasteApiKeyFromClipboard(clipboardText: String) = controller.pasteApiKeyFromClipboard(clipboardText)
    fun saveOrUpdateApiKey() = controller.saveOrUpdateApiKey()
    fun deleteApiKey() = controller.deleteApiKey()
    fun selectAiProvider(provider: AiProvider) = controller.selectAiProvider(provider)
    fun onCustomEndpointInputChanged(url: String) = controller.onCustomEndpointInputChanged(url)
    fun saveCustomEndpoint() = controller.saveCustomEndpoint()
    fun selectGeminiModel(modelId: String) = controller.selectGeminiModel(modelId)
    fun testApiConnection() = controller.testApiConnection()
    fun resetApiConfiguration() = controller.resetApiConfiguration()

    fun toggleCompanionPanel() = controller.toggleCompanionPanel()
    fun toggleChatOverlay() = controller.toggleChatOverlay()
    fun toggleSettingsOverlay() = controller.toggleSettingsOverlay()
    fun onMusicShortcutClicked() = controller.onMusicShortcutClicked()
    fun onYouTubeShortcutClicked() = controller.onYouTubeShortcutClicked()
    fun sendChatPrompt(rawPrompt: String) = controller.sendChatPrompt(rawPrompt)

    // Entertainment Mode
    fun selectEntertainmentMode(mode: EntertainmentMode) = controller.selectEntertainmentMode(mode)
    fun selectVoiceGameType(gameType: VoiceGameType) = controller.selectVoiceGameType(gameType)
    fun nextEntertainmentRound() = controller.nextEntertainmentRound(speakAloud = true)
    fun submitEntertainmentAnswer(answer: String) = controller.submitEntertainmentAnswer(answer)
    fun revealEntertainmentHint() = controller.revealEntertainmentHint()
    fun revealEntertainmentAnswer() = controller.revealEntertainmentAnswer()
    fun speakCurrentEntertainmentPrompt() = controller.speakCurrentEntertainmentPrompt()

    // Daily Care Mode
    fun openDailyCareMode() = controller.openDailyCareMode()
    fun runDailyCareCheckIn(isMorning: Boolean) = controller.runDailyCareCheckIn(isMorning)
    fun speakDailyCareMotivation() = controller.speakDailyCareMotivation()
    fun proposeCareReminder(draft: PendingReminderConfirmation) = controller.proposeCareReminder(draft, speakPrompt = true)
    fun confirmPendingReminder(hasNotificationPermission: Boolean, requestNotificationPermission: () -> Unit) =
        controller.confirmPendingReminder(hasNotificationPermission, requestNotificationPermission)
    fun cancelPendingReminder() = controller.cancelPendingReminder()
    fun toggleCareReminder(id: String, enabled: Boolean) = controller.toggleCareReminder(id, enabled)
    fun deleteCareReminder(id: String) = controller.deleteCareReminder(id)

    // Phone controls & Voice Calling
    fun toggleFlashlightControl() = controller.toggleFlashlightControl()
    fun setMediaVolumeControl(percent: Int) = controller.setMediaVolumeControl(percent)
    fun openCameraControl() = controller.openCameraControl()
    fun openSystemSettingsControl() = controller.openSystemSettingsControl()
    fun openWifiControl() = controller.openWifiControl()
    fun openBluetoothControl() = controller.openBluetoothControl()
    fun launchAppControl(query: String) = controller.launchAppControl(query)
    fun captureScreenshotControl() = controller.captureScreenshotControl()
    fun triggerGlobalNavigation(globalAction: Int, label: String) =
        controller.triggerGlobalNavigation(globalAction, label)

    fun selectCallCandidate(candidate: ContactCandidate) = controller.selectCallCandidate(candidate)
    fun confirmPendingCall() = controller.confirmPendingCall()
    fun cancelPendingCall() = controller.cancelPendingCall()

    // Coding Workspace
    fun selectCodingLanguage(option: CodingLanguageOption) = controller.selectCodingLanguage(option)
    fun onCodingPromptChanged(value: String) = controller.onCodingPromptChanged(value)
    fun onCodingErrorChanged(value: String) = controller.onCodingErrorChanged(value)
    fun onCodingEditorChanged(value: String) = controller.onCodingEditorChanged(value)
    fun openWorkspaceFile(relativePath: String) = controller.openWorkspaceFile(relativePath)
    fun createNewWorkspaceFile(relativePath: String) = controller.createNewWorkspaceFile(relativePath)
    fun saveEditorToWorkspace() = controller.saveEditorToWorkspace()
    fun deleteWorkspaceFile(relativePath: String) = controller.deleteWorkspaceFile(relativePath)
    fun generateOfflineScaffold() = controller.generateOfflineScaffold()
    fun generateCodingSolution(isDebugMode: Boolean = false) = controller.generateCodingSolution(isDebugMode)
    fun confirmPendingOverwrites() = controller.confirmPendingOverwrites()
    fun cancelPendingOverwrites() = controller.cancelPendingOverwrites()

    // Companion Memory
    fun setMemoryPermissionEnabled(enabled: Boolean) = controller.setMemoryPermissionEnabled(enabled)
    fun setWakeGreetingEnabled(enabled: Boolean) = controller.setWakeGreetingEnabled(enabled)
    fun updateCompanionProfile(userName: String, favoriteMusic: String, codingFocus: String) =
        controller.updateCompanionProfile(userName, favoriteMusic, codingFocus)
    fun approveMemoryNote(fact: String) = controller.approveMemoryNote(fact)
    fun dismissPendingMemory() = controller.dismissPendingMemory()
    fun removeMemoryNote(index: Int) = controller.removeMemoryNote(index)
    fun clearAllCompanionMemories() = controller.clearAllCompanionMemories()

    fun resetConversation() = controller.resetConversation()
    fun onPermissionDenied() = controller.onPermissionDenied()
    fun onWakePermissionDenied() = controller.onWakePermissionDenied()
}
