export type VoiceEngineKind = "gemini" | "browser";
export type FallbackEngineKind = "browser" | "none";

export interface VoiceStudioSettings {
  selectedVoiceId: string;
  selectedEngine: VoiceEngineKind;
  fallbackEngine: FallbackEngineKind;
  fallbackVoiceId: string;
  voiceLocked: boolean;
  autoVoiceFallback: boolean;
  speed: number;
  pitch: number;
}

export interface RateLimitCooldownState {
  consecutive429Count: number;
  cooldownUntilMs: number;
  lastCooldownSec: number;
}

export interface VoiceTtsPlan {
  useGeminiPrimary: boolean;
  geminiVoicesToTry: string[];
  allowBrowserFallback: boolean;
  reason?: string;
}

export const INITIAL_COOLDOWN_SECONDS = 30;
export const MAX_COOLDOWN_SECONDS = 120;

export function calculateCooldownSeconds(
  consecutive429Count: number,
  retryAfterHeaderSec?: number
): number {
  const streak = Math.max(1, Math.floor(consecutive429Count));
  const exponentialSec = Math.min(
    MAX_COOLDOWN_SECONDS,
    INITIAL_COOLDOWN_SECONDS * Math.pow(2, streak - 1)
  );
  const headerSec =
    typeof retryAfterHeaderSec === "number" && Number.isFinite(retryAfterHeaderSec) && retryAfterHeaderSec > 0
      ? Math.ceil(retryAfterHeaderSec)
      : 0;
  return Math.max(INITIAL_COOLDOWN_SECONDS, exponentialSec, Math.min(MAX_COOLDOWN_SECONDS, headerSec));
}

export function formatHindiCooldownMessage(remainingSec: number, hasFallbackAudio: boolean): string {
  const safeSec = Math.max(1, Math.ceil(remainingSec));
  if (hasFallbackAudio) {
    return `Gemini API अभी व्यस्त है (429)। ${safeSec} सेकंड का कूलडाउन चल रहा है — तब तक फ़ॉलबैक आवाज़ से बोल रही हूँ।`;
  }
  return `Gemini API पर ज़्यादा अनुरोध आ गए हैं (429)। कृपया ${safeSec} सेकंड प्रतीक्षा करें, कूलडाउन के बाद अपने आप दोबारा प्रयास होगा।`;
}

export function resolveVoiceTtsPlan(
  settings: VoiceStudioSettings,
  isGeminiInCooldown: boolean
): VoiceTtsPlan {
  const preferredVoice = settings.selectedVoiceId.startsWith("gemini:")
    ? settings.selectedVoiceId.slice("gemini:".length)
    : "Kore";

  if (settings.selectedEngine === "browser" || settings.selectedVoiceId.startsWith("browser:")) {
    return {
      useGeminiPrimary: false,
      geminiVoicesToTry: [],
      allowBrowserFallback: true,
    };
  }

  const canUseFallbackEngine = settings.autoVoiceFallback && settings.fallbackEngine !== "none";

  if (isGeminiInCooldown) {
    return {
      useGeminiPrimary: false,
      geminiVoicesToTry: [],
      allowBrowserFallback: canUseFallbackEngine,
      reason: "Gemini 429 cooldown active",
    };
  }

  // Never switch randomly between Gemini voices (e.g. Zephyr <-> Kore) while Voice Lock is active.
  const voicesToTry = [preferredVoice];
  if (!settings.voiceLocked && settings.autoVoiceFallback) {
    if (preferredVoice === "Zephyr") {
      voicesToTry.push("Kore");
    } else if (preferredVoice !== "Zephyr") {
      voicesToTry.push("Zephyr");
    }
  }

  return {
    useGeminiPrimary: true,
    geminiVoicesToTry: voicesToTry,
    allowBrowserFallback: canUseFallbackEngine,
  };
}

export function releaseVoiceLockOnError(settings: VoiceStudioSettings): VoiceStudioSettings {
  // Permanent Voice Lock: errors, 429 rate limits, or Gemini timeouts must NEVER auto-disable Voice Lock
  // or clear the user's saved voice preference. Only explicit manual user actions may unlock it.
  return settings;
}

export function formatHindiVoiceLockPreservedNotice(
  selectedVoiceId: string,
  reason: string
): string {
  return `आपकी पसंदीदा आवाज़ (${selectedVoiceId}) और Voice Lock सुरक्षित हैं (${reason}) — सेवा सामान्य होते ही यही आवाज़ फिर सक्रिय रहेगी।`;
}

export function formatHindiTimeoutErrorMessage(
  selectedVoiceId?: string,
  voiceLocked?: boolean
): string {
  if (voiceLocked && selectedVoiceId) {
    return `Gemini सर्वर से जवाब आने में देरी हो रही है (Timeout)। कृपया कुछ क्षण बाद फिर प्रयास करें — Voice Lock और आपकी पसंदीदा आवाज़ (${selectedVoiceId}) सुरक्षित हैं।`;
  }
  return "Gemini सर्वर से जवाब आने में देरी हो रही है (Timeout)। कृपया कुछ क्षण बाद फिर प्रयास करें।";
}

export function formatHindiNetworkErrorMessage(
  selectedVoiceId?: string,
  voiceLocked?: boolean
): string {
  if (voiceLocked && selectedVoiceId) {
    return `इंटरनेट या Gemini सर्वर से कनेक्शन नहीं हो पा रहा है। नेटवर्क ठीक होते ही आपकी लॉक की गई आवाज़ (${selectedVoiceId}) अपने आप उपयोग होगी।`;
  }
  return "इंटरनेट या Gemini सर्वर से कनेक्शन नहीं हो पा रहा है। कृपया नेटवर्क जांचें और फिर प्रयास करें।";
}

export function emergencyUnlockVoiceSettings(settings: VoiceStudioSettings): VoiceStudioSettings {
  return {
    ...settings,
    voiceLocked: false,
    autoVoiceFallback: true,
    fallbackEngine: settings.fallbackEngine === "none" ? "browser" : settings.fallbackEngine,
  };
}

export function resetVoiceEngineSettings(defaults: VoiceStudioSettings): VoiceStudioSettings {
  return {
    ...defaults,
    voiceLocked: false,
    autoVoiceFallback: true,
    fallbackEngine: "browser",
  };
}

export function computeRetryDelayWithJitterMs(
  attemptIndex: number,
  baseDelayMs = 800,
  maxDelayMs = 8000,
  randomFactor = Math.random()
): number {
  const safeAttempt = Math.max(0, Math.floor(attemptIndex));
  const exp = Math.min(maxDelayMs, baseDelayMs * Math.pow(2, safeAttempt));
  const clampedRandom = Math.max(0, Math.min(1, randomFactor));
  const jitter = Math.round(exp * 0.25 * clampedRandom);
  return Math.min(maxDelayMs, exp + jitter);
}
