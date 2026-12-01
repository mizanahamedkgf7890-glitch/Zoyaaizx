import { describe, it } from "node:test";
import assert from "node:assert/strict";
import {
  calculateCooldownSeconds,
  computeRetryDelayWithJitterMs,
  emergencyUnlockVoiceSettings,
  formatHindiCooldownMessage,
  releaseVoiceLockOnError,
  resetVoiceEngineSettings,
  resolveVoiceTtsPlan,
  type VoiceStudioSettings,
} from "./voiceStudioPolicy.ts";

const baseSettings: VoiceStudioSettings = {
  selectedVoiceId: "gemini:Kore",
  selectedEngine: "gemini",
  fallbackEngine: "browser",
  fallbackVoiceId: "auto",
  voiceLocked: false,
  autoVoiceFallback: true,
  speed: 0.92,
  pitch: 1.06,
};

describe("ZOYA Voice Studio Policy", () => {
  it("starts 429 cooldown at 30 seconds and applies bounded exponential backoff", () => {
    assert.equal(calculateCooldownSeconds(1), 30);
    assert.equal(calculateCooldownSeconds(2), 60);
    assert.equal(calculateCooldownSeconds(3), 120);
    assert.equal(calculateCooldownSeconds(4), 120);
    assert.equal(calculateCooldownSeconds(1, 45), 45);
    assert.equal(calculateCooldownSeconds(1, 300), 120);
  });

  it("produces clear Hindi status messages for 429 cooldown with and without fallback", () => {
    const withFallback = formatHindiCooldownMessage(30, true);
    assert.match(withFallback, /429/);
    assert.match(withFallback, /30 सेकंड/);
    assert.match(withFallback, /फ़ॉलबैक/);

    const withoutFallback = formatHindiCooldownMessage(30, false);
    assert.match(withoutFallback, /429/);
    assert.match(withoutFallback, /30 सेकंड/);
    assert.match(withoutFallback, /प्रतीक्षा/);
  });

  it("falls back automatically from Zephyr to Kore and enables browser fallback when autoVoiceFallback is ON", () => {
    const zephyrSettings: VoiceStudioSettings = {
      ...baseSettings,
      selectedVoiceId: "gemini:Zephyr",
      autoVoiceFallback: true,
      fallbackEngine: "browser",
    };
    const plan = resolveVoiceTtsPlan(zephyrSettings, false);
    assert.equal(plan.useGeminiPrimary, true);
    assert.deepEqual(plan.geminiVoicesToTry, ["Zephyr", "Kore"]);
    assert.equal(plan.allowBrowserFallback, true);
  });

  it("routes straight to browser fallback during 429 cooldown when autoVoiceFallback is ON", () => {
    const plan = resolveVoiceTtsPlan(baseSettings, true);
    assert.equal(plan.useGeminiPrimary, false);
    assert.deepEqual(plan.geminiVoicesToTry, []);
    assert.equal(plan.allowBrowserFallback, true);
    assert.equal(plan.reason, "Gemini 429 cooldown active");
  });

  it("disables browser fallback when autoVoiceFallback is OFF or fallbackEngine is none", () => {
    const noFallbackPlan = resolveVoiceTtsPlan(
      { ...baseSettings, autoVoiceFallback: false },
      true
    );
    assert.equal(noFallbackPlan.useGeminiPrimary, false);
    assert.equal(noFallbackPlan.allowBrowserFallback, false);

    const noneEnginePlan = resolveVoiceTtsPlan(
      { ...baseSettings, fallbackEngine: "none" },
      true
    );
    assert.equal(noneEnginePlan.allowBrowserFallback, false);
  });

  it("auto-releases Voice Lock on errors/timeouts while preserving preferred voice", () => {
    const lockedZephyr: VoiceStudioSettings = {
      ...baseSettings,
      selectedVoiceId: "gemini:Zephyr",
      voiceLocked: true,
      autoVoiceFallback: false,
    };
    const unlocked = releaseVoiceLockOnError(lockedZephyr);
    assert.equal(unlocked.voiceLocked, false);
    assert.equal(unlocked.selectedVoiceId, "gemini:Zephyr");
    assert.equal(unlocked.selectedEngine, "gemini");
  });

  it("emergency unlock releases lock, turns on autoVoiceFallback, and restores browser fallback if none", () => {
    const stuck: VoiceStudioSettings = {
      ...baseSettings,
      selectedVoiceId: "gemini:Zephyr",
      voiceLocked: true,
      autoVoiceFallback: false,
      fallbackEngine: "none",
    };
    const recovered = emergencyUnlockVoiceSettings(stuck);
    assert.equal(recovered.voiceLocked, false);
    assert.equal(recovered.autoVoiceFallback, true);
    assert.equal(recovered.fallbackEngine, "browser");
    assert.equal(recovered.selectedVoiceId, "gemini:Zephyr");
  });

  it("resetVoiceEngineSettings resets to safe unlocked defaults with fallback enabled", () => {
    const reset = resetVoiceEngineSettings(baseSettings);
    assert.equal(reset.voiceLocked, false);
    assert.equal(reset.autoVoiceFallback, true);
    assert.equal(reset.fallbackEngine, "browser");
    assert.equal(reset.selectedVoiceId, "gemini:Kore");
  });

  it("computes bounded jittered delays for transient 503 retries", () => {
    assert.equal(computeRetryDelayWithJitterMs(0, 800, 8000, 0), 800);
    assert.equal(computeRetryDelayWithJitterMs(1, 800, 8000, 1), 2000);
    assert.equal(computeRetryDelayWithJitterMs(10, 800, 8000, 1), 8000);
  });
});
