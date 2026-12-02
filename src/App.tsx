import { useCallback, useEffect, useRef, useState } from "react";
import {
  Bug,
  ExternalLink,
  HeartHandshake,
  MessageCircle,
  Mic,
  Music,
  Pause,
  Play,
  PlaySquare,
  RotateCcw,
  Send,
  Settings,
  SlidersHorizontal,
  Square,
  Trash2,
  Volume2,
  VolumeX,
  X,
} from "lucide-react";
import { ZoyaOrb, type OrbState } from "./components/ZoyaOrb";
import { AndroidProjectViewer } from "./components/AndroidProjectViewer";
import { matchWakeGreeting, pickNonRepeatingWakeGreeting } from "./utils/wakeGreeting";
import {
  buildCompanionWelcomeLine,
  inferExpressionFromText,
  loadCompanionMemory,
  parseCompanionCommand,
  sanitizeExternalHttpsUrl,
  saveCompanionMemory,
  type AnimeExpression,
  type CompanionAction,
  type CompanionMemoryState,
  type PendingMemorySuggestion,
} from "./utils/companion";
import {
  calculateCooldownSeconds,
  emergencyUnlockVoiceSettings,
  formatHindiCooldownMessage,
  formatHindiNetworkErrorMessage,
  formatHindiTimeoutErrorMessage,
  formatHindiVoiceLockPreservedNotice,
  resetVoiceEngineSettings,
  resolveVoiceTtsPlan,
  type FallbackEngineKind,
  type VoiceEngineKind,
  type VoiceStudioSettings,
} from "./voiceStudioPolicy";

type ActiveTab = "voice" | "source" | "apk";
type ZoyaLanguage = "HINGLISH" | "HINDI" | "ENGLISH";
type PlaybackState = "idle" | "playing" | "paused" | "stopped" | "completed" | "error";

interface HistoryTurn {
  role: "user" | "model";
  text: string;
}

interface DebugTelemetry {
  micStatus: string;
  recordingStatus: string;
  audioMimeType: string;
  audioFileSize: string;
  audioValidationStatus: string;
  transcriptionResult: string;
  geminiResponse: string;
  ttsStatus: string;
  playbackStatus: string;
}

interface BrowserSpeechRecognition {
  lang: string;
  interimResults: boolean;
  maxAlternatives: number;
  continuous: boolean;
  onstart: (() => void) | null;
  onresult: ((ev: { results: ArrayLike<ArrayLike<{ transcript: string }>> }) => void) | null;
  onerror: ((ev: { error?: string }) => void) | null;
  onend: (() => void) | null;
  start: () => void;
  stop: () => void;
  abort: () => void;
}

interface VoiceOption {
  id: string;
  label: string;
  detail: string;
  lang?: string;
}

type VoiceSettings = VoiceStudioSettings;

const DEFAULT_VOICE_SETTINGS: VoiceSettings = {
  selectedVoiceId: "gemini:Kore",
  selectedEngine: "gemini",
  fallbackEngine: "browser",
  fallbackVoiceId: "auto",
  voiceLocked: false,
  autoVoiceFallback: true,
  speed: 0.92,
  pitch: 1.06,
};

const VOICE_STORAGE_KEY = "zoya_voice_settings_v2";

const GEMINI_FEMALE_VOICES: VoiceOption[] = [
  {
    id: "gemini:Kore",
    label: "Zoya · Kore (Soft & Warm Female)",
    detail: "Neural HD · Natural Hindi, English & Hinglish",
  },
  {
    id: "gemini:Zephyr",
    label: "Zoya · Zephyr (Sweet & Bright Female)",
    detail: "Neural HD · Calm Conversational Delivery",
  },
];

const LANGUAGE_OPTIONS: { id: ZoyaLanguage; label: string; preview: string }[] = [
  {
    id: "HINGLISH",
    label: "Hinglish",
    preview: "Namaste Rehan Boss! Main Zoya hoon. Bataiye, aaj kya baatein karni hain?",
  },
  {
    id: "HINDI",
    label: "हिन्दी",
    preview: "नमस्ते Rehan Boss! मैं ज़ोया हूँ। बताइए, आज आपका दिन कैसा रहा?",
  },
  {
    id: "ENGLISH",
    label: "English",
    preview: "Hi Rehan Boss! I am Zoya. Tell me how your day is going whenever you want to chat.",
  },
];

function isLikelyMaleBrowserVoice(name: string): boolean {
  return /\b(male|man|rishi|daniel|hemant|david|mark|alex|fred|jorge)\b/i.test(name);
}

function isLikelyFemaleBrowserVoice(name: string): boolean {
  return /female|woman|heera|lekha|veena|swara|kalpana|samantha|victoria|zira|google हिन्दी|aria|neerja|ananya/i.test(
    name
  );
}

function loadSavedVoiceState(): { language: ZoyaLanguage; settings: VoiceSettings } {
  try {
    const raw =
      window.localStorage.getItem(VOICE_STORAGE_KEY) ??
      window.localStorage.getItem("zoya_voice_settings_v1");
    if (!raw) {
      return { language: "HINGLISH", settings: DEFAULT_VOICE_SETTINGS };
    }
    const parsed = JSON.parse(raw) as Partial<{
      language: ZoyaLanguage;
      settings: Partial<VoiceSettings>;
    }>;
    const language: ZoyaLanguage =
      parsed.language === "HINDI" || parsed.language === "ENGLISH" || parsed.language === "HINGLISH"
        ? parsed.language
        : "HINGLISH";
    const speed =
      typeof parsed.settings?.speed === "number"
        ? Math.min(1.25, Math.max(0.7, parsed.settings.speed))
        : DEFAULT_VOICE_SETTINGS.speed;
    const pitch =
      typeof parsed.settings?.pitch === "number"
        ? Math.min(1.3, Math.max(0.85, parsed.settings.pitch))
        : DEFAULT_VOICE_SETTINGS.pitch;
    const selectedVoiceId =
      typeof parsed.settings?.selectedVoiceId === "string" && parsed.settings.selectedVoiceId
        ? parsed.settings.selectedVoiceId
        : DEFAULT_VOICE_SETTINGS.selectedVoiceId;
    const selectedEngine: VoiceEngineKind =
      parsed.settings?.selectedEngine === "browser" || selectedVoiceId.startsWith("browser:")
        ? "browser"
        : "gemini";
    const fallbackEngine: FallbackEngineKind =
      parsed.settings?.fallbackEngine === "none" ? "none" : "browser";
    const fallbackVoiceId =
      typeof parsed.settings?.fallbackVoiceId === "string" && parsed.settings.fallbackVoiceId
        ? parsed.settings.fallbackVoiceId
        : "auto";
    const voiceLocked =
      typeof parsed.settings?.voiceLocked === "boolean"
        ? parsed.settings.voiceLocked
        : DEFAULT_VOICE_SETTINGS.voiceLocked;
    const autoVoiceFallback =
      typeof parsed.settings?.autoVoiceFallback === "boolean"
        ? parsed.settings.autoVoiceFallback
        : DEFAULT_VOICE_SETTINGS.autoVoiceFallback;
    return {
      language,
      settings: {
        selectedVoiceId,
        selectedEngine,
        fallbackEngine,
        fallbackVoiceId,
        voiceLocked,
        autoVoiceFallback,
        speed,
        pitch,
      },
    };
  } catch {
    return { language: "HINGLISH", settings: DEFAULT_VOICE_SETTINGS };
  }
}

function getBrowserSpeechRecognitionCtor(): (new () => BrowserSpeechRecognition) | null {
  if (typeof window === "undefined") return null;
  const w = window as unknown as {
    SpeechRecognition?: new () => BrowserSpeechRecognition;
    webkitSpeechRecognition?: new () => BrowserSpeechRecognition;
  };
  return w.SpeechRecognition ?? w.webkitSpeechRecognition ?? null;
}

function encodeAudioBufferToWavBlob(audioBuffer: AudioBuffer): {
  blob: Blob;
  durationSec: number;
  peak: number;
} {
  const targetRate = 16000;
  const srcRate = audioBuffer.sampleRate;
  const numChannels = audioBuffer.numberOfChannels;
  const srcLength = audioBuffer.length;
  const durationSec = audioBuffer.duration;

  // Mix channels to mono float array
  const mono = new Float32Array(srcLength);
  let peak = 0;
  for (let ch = 0; ch < numChannels; ch++) {
    const channelData = audioBuffer.getChannelData(ch);
    for (let i = 0; i < srcLength; i++) {
      mono[i] += channelData[i] / numChannels;
    }
  }
  for (let i = 0; i < srcLength; i++) {
    const abs = Math.abs(mono[i]);
    if (abs > peak) peak = abs;
  }

  const outLength = Math.max(1, Math.round(srcLength * (targetRate / srcRate)));
  const wavBuffer = new ArrayBuffer(44 + outLength * 2);
  const view = new DataView(wavBuffer);

  const writeStr = (offset: number, str: string) => {
    for (let i = 0; i < str.length; i++) {
      view.setUint8(offset + i, str.charCodeAt(i));
    }
  };

  writeStr(0, "RIFF");
  view.setUint32(4, 36 + outLength * 2, true);
  writeStr(8, "WAVE");
  writeStr(12, "fmt ");
  view.setUint32(16, 16, true);
  view.setUint16(20, 1, true); // PCM
  view.setUint16(22, 1, true); // Mono
  view.setUint32(24, targetRate, true);
  view.setUint32(28, targetRate * 2, true);
  view.setUint16(32, 2, true);
  view.setUint16(34, 16, true);
  writeStr(36, "data");
  view.setUint32(40, outLength * 2, true);

  const ratio = srcRate / targetRate;
  let offset = 44;
  for (let i = 0; i < outLength; i++) {
    const srcPos = i * ratio;
    const idx0 = Math.floor(srcPos);
    const idx1 = Math.min(srcLength - 1, idx0 + 1);
    const frac = srcPos - idx0;
    const sample = mono[idx0] * (1 - frac) + mono[idx1] * frac;
    const clamped = Math.max(-1, Math.min(1, sample));
    view.setInt16(offset, clamped < 0 ? clamped * 0x8000 : clamped * 0x7fff, true);
    offset += 2;
  }

  return {
    blob: new Blob([wavBuffer], { type: "audio/wav" }),
    durationSec,
    peak,
  };
}

function isValidBase64String(b64: string): boolean {
  return b64.length >= 16 && /^[A-Za-z0-9+/=]+$/.test(b64);
}

function pickSupportedRecorderMimeType(): string | undefined {
  if (typeof MediaRecorder === "undefined" || typeof MediaRecorder.isTypeSupported !== "function") {
    return undefined;
  }
  const candidates = [
    "audio/webm;codecs=opus",
    "audio/webm",
    "audio/mp4",
    "audio/ogg;codecs=opus",
  ];
  return candidates.find((type) => MediaRecorder.isTypeSupported(type));
}

function blobToBase64(blob: Blob): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onloadend = () => {
      const result = typeof reader.result === "string" ? reader.result : "";
      const commaIdx = result.indexOf(",");
      if (commaIdx === -1) {
        reject(new Error("Failed to encode recorded audio."));
        return;
      }
      resolve(result.slice(commaIdx + 1));
    };
    reader.onerror = () => reject(new Error("Failed to read recorded audio."));
    reader.readAsDataURL(blob);
  });
}

function base64ToArrayBuffer(base64: string): ArrayBuffer {
  const binary = atob(base64);
  const len = binary.length;
  const bytes = new Uint8Array(len);
  for (let i = 0; i < len; i++) {
    bytes[i] = binary.charCodeAt(i);
  }
  return bytes.buffer;
}

async function parseApiJson<T>(res: Response): Promise<T> {
  const text = await res.text();
  if (!text) {
    return {} as T;
  }
  try {
    return JSON.parse(text) as T;
  } catch {
    throw new Error(`HTTP ${res.status}: ${text.slice(0, 140)}`);
  }
}

export default function App() {
  const initialVoiceStateRef = useRef<{ language: ZoyaLanguage; settings: VoiceSettings } | null>(null);
  if (!initialVoiceStateRef.current) {
    initialVoiceStateRef.current = loadSavedVoiceState();
  }

  const initialCompanionMemRef = useRef<CompanionMemoryState | null>(null);
  if (!initialCompanionMemRef.current) {
    initialCompanionMemRef.current = loadCompanionMemory();
  }

  const [activeTab, setActiveTab] = useState<ActiveTab>("voice");
  const [language, setLanguage] = useState<ZoyaLanguage>(initialVoiceStateRef.current.language);
  const [orbState, setOrbState] = useState<OrbState>("idle");
  const [expression, setExpression] = useState<AnimeExpression>("happy");
  const [audioLevel, setAudioLevel] = useState<number>(0);
  const [statusDetail, setStatusDetail] = useState<string>("Tap the microphone to speak");
  const [userTranscript, setUserTranscript] = useState<string>("");
  const [assistantReply, setAssistantReply] = useState<string>(() =>
    buildCompanionWelcomeLine(initialCompanionMemRef.current ?? loadCompanionMemory())
  );
  const [hasPlayableReply, setHasPlayableReply] = useState<boolean>(false);
  const [playbackState, setPlaybackState] = useState<PlaybackState>("idle");
  const [voiceSettingsOpen, setVoiceSettingsOpen] = useState<boolean>(false);
  const [companionOpen, setCompanionOpen] = useState<boolean>(false);
  const [chatOpen, setChatOpen] = useState<boolean>(false);
  const [settingsOpen, setSettingsOpen] = useState<boolean>(false);
  const [chatDraft, setChatDraft] = useState<string>("");
  const [companionMemory, setCompanionMemory] = useState<CompanionMemoryState>(
    initialCompanionMemRef.current
  );
  const [newMemoryDraft, setNewMemoryDraft] = useState<string>("");
  const [pendingMemory, setPendingMemory] = useState<PendingMemorySuggestion | null>(null);
  const [companionAction, setCompanionAction] = useState<CompanionAction | null>(null);
  const [codeSnippet, setCodeSnippet] = useState<string | null>(null);
  const [voiceSettings, setVoiceSettings] = useState<VoiceSettings>(
    initialVoiceStateRef.current.settings
  );
  const [browserVoices, setBrowserVoices] = useState<VoiceOption[]>([]);
  const [voiceFallbackNotice, setVoiceFallbackNotice] = useState<string | null>(null);
  const [cooldownRemainingSec, setCooldownRemainingSec] = useState<number>(0);
  const [cooldownStatusMessage, setCooldownStatusMessage] = useState<string | null>(null);
  const [isTestingVoice, setIsTestingVoice] = useState<boolean>(false);
  const [isWakeGreeting, setIsWakeGreeting] = useState<boolean>(false);
  const [debugMode, setDebugMode] = useState<boolean>(false);
  const [debug, setDebug] = useState<DebugTelemetry>({
    micStatus: "Checking...",
    recordingStatus: "Idle",
    audioMimeType: "None",
    audioFileSize: "0 B",
    audioValidationStatus: "Pending",
    transcriptionResult: "None",
    geminiResponse: "None",
    ttsStatus: "Idle",
    playbackStatus: "Idle",
  });

  const historyRef = useRef<HistoryTurn[]>([]);
  const mediaRecorderRef = useRef<MediaRecorder | null>(null);
  const mediaStreamRef = useRef<MediaStream | null>(null);
  const micSourceRef = useRef<MediaStreamAudioSourceNode | null>(null);
  const speechRecognitionRef = useRef<BrowserSpeechRecognition | null>(null);
  const audioCtxRef = useRef<AudioContext | null>(null);
  const meterFrameRef = useRef<number>(0);
  const chunksRef = useRef<Blob[]>([]);
  const speechWatchdogRef = useRef<number | null>(null);
  const voiceSettingsRef = useRef<VoiceSettings>(voiceSettings);
  voiceSettingsRef.current = voiceSettings;
  const companionMemoryRef = useRef<CompanionMemoryState>(companionMemory);
  companionMemoryRef.current = companionMemory;
  const autoListenAfterSpeechRef = useRef<boolean>(false);
  const startListeningRef = useRef<() => Promise<void>>(() => Promise.resolve());

  // Rate limit 429 cooldown + single-flight voice API guards
  const voiceApiInFlightRef = useRef<boolean>(false);
  const ttsInFlightRef = useRef<boolean>(false);
  const voiceApiAbortControllerRef = useRef<AbortController | null>(null);
  const ttsAbortControllerRef = useRef<AbortController | null>(null);
  const cooldownUntilRef = useRef<number>(0);
  const cooldownStreakRef = useRef<number>(0);
  const cooldownIntervalRef = useRef<number | null>(null);
  const pendingAutoRetryRef = useRef<(() => Promise<void>) | null>(null);

  // Web Audio playback state for reliable Android Chrome playback + pause/resume/replay
  const audioBufferRef = useRef<AudioBuffer | null>(null);
  const bufferSourceRef = useRef<AudioBufferSourceNode | null>(null);
  const playbackOffsetRef = useRef<number>(0);
  const playbackStartTimeRef = useRef<number>(0);
  const playbackRunIdRef = useRef<number>(0);
  const fallbackAudioElRef = useRef<HTMLAudioElement | null>(null);
  const lastAudioPayloadRef = useRef<{ base64: string; mimeType: string } | null>(null);

  const patchDebug = useCallback((partial: Partial<DebugTelemetry>) => {
    setDebug((prev) => ({ ...prev, ...partial }));
  }, []);

  const clearCooldownTimer = useCallback(() => {
    if (cooldownIntervalRef.current !== null) {
      window.clearInterval(cooldownIntervalRef.current);
      cooldownIntervalRef.current = null;
    }
  }, []);

  const resetRateLimitStreakOnSuccess = useCallback(() => {
    cooldownStreakRef.current = 0;
    cooldownUntilRef.current = 0;
    pendingAutoRetryRef.current = null;
    clearCooldownTimer();
    setCooldownRemainingSec(0);
    setCooldownStatusMessage(null);
  }, [clearCooldownTimer]);

  const startRateLimitCooldown = useCallback(
    (retryAfterHeaderSec?: number, retryAction?: () => Promise<void>) => {
      cooldownStreakRef.current += 1;
      const cooldownSec = calculateCooldownSeconds(cooldownStreakRef.current, retryAfterHeaderSec);
      const untilMs = Date.now() + cooldownSec * 1000;
      cooldownUntilRef.current = untilMs;
      if (retryAction) {
        pendingAutoRetryRef.current = retryAction;
      }

      const hasFallback =
        voiceSettingsRef.current.autoVoiceFallback &&
        voiceSettingsRef.current.fallbackEngine !== "none";
      const updateTick = () => {
        const remaining = Math.max(0, Math.ceil((cooldownUntilRef.current - Date.now()) / 1000));
        setCooldownRemainingSec(remaining);
        if (remaining > 0) {
          const hindiMsg = formatHindiCooldownMessage(remaining, hasFallback);
          setCooldownStatusMessage(hindiMsg);
          setStatusDetail(hindiMsg);
          return;
        }
        clearCooldownTimer();
        setCooldownStatusMessage(null);
        const queuedRetry = pendingAutoRetryRef.current;
        pendingAutoRetryRef.current = null;
        if (queuedRetry) {
          setStatusDetail("कूलडाउन पूरा हुआ — ज़ोया फिर से प्रयास कर रही है...");
          void queuedRetry();
        } else {
          setOrbState((prev) => (prev === "error" ? "idle" : prev));
          setStatusDetail("कूलडाउन पूरा हुआ — अब आप फिर से बोल सकते हैं।");
        }
      };

      clearCooldownTimer();
      updateTick();
      cooldownIntervalRef.current = window.setInterval(updateTick, 1000);
      return cooldownSec;
    },
    [clearCooldownTimer]
  );

  const notifyVoiceLockPreserved = useCallback((reason: string) => {
    if (!voiceSettingsRef.current.voiceLocked) {
      return;
    }
    setVoiceFallbackNotice(
      formatHindiVoiceLockPreservedNotice(voiceSettingsRef.current.selectedVoiceId, reason)
    );
  }, []);

  // Persist voice settings, language & companion memory
  useEffect(() => {
    try {
      window.localStorage.setItem(
        VOICE_STORAGE_KEY,
        JSON.stringify({ language, settings: voiceSettings })
      );
    } catch {
      // Ignore storage errors in private browsing
    }
  }, [language, voiceSettings]);

  useEffect(() => {
    saveCompanionMemory(companionMemory);
  }, [companionMemory]);

  // Check microphone availability & discover browser female voices on load
  useEffect(() => {
    if (typeof navigator !== "undefined" && Boolean(navigator.mediaDevices?.getUserMedia)) {
      if ("permissions" in navigator) {
        navigator.permissions
          .query({ name: "microphone" as PermissionName })
          .then((perm) => {
            const mapState = (s: PermissionState) =>
              s === "granted"
                ? "Permission Granted"
                : s === "denied"
                  ? "Permission Denied"
                  : "Permission Prompt Ready";
            patchDebug({ micStatus: mapState(perm.state) });
            perm.onchange = () => patchDebug({ micStatus: mapState(perm.state) });
          })
          .catch(() => {
            patchDebug({ micStatus: "Ready (Prompt on tap)" });
          });
      } else {
        patchDebug({ micStatus: "Ready (Prompt on tap)" });
      }
    } else {
      patchDebug({ micStatus: "Unsupported in this browser" });
    }

    const refreshVoices = () => {
      if (typeof window === "undefined" || !("speechSynthesis" in window)) return;
      const all = window.speechSynthesis.getVoices();
      const filtered = all
        .filter((v) => {
          const langLower = v.lang.toLowerCase();
          return (langLower.startsWith("hi") || langLower.startsWith("en")) && !isLikelyMaleBrowserVoice(v.name);
        })
        .sort((a, b) => {
          const aScore =
            (a.lang.toLowerCase().includes("-in") ? 40 : 0) +
            (isLikelyFemaleBrowserVoice(a.name) ? 30 : 0) +
            (a.localService ? 10 : 0);
          const bScore =
            (b.lang.toLowerCase().includes("-in") ? 40 : 0) +
            (isLikelyFemaleBrowserVoice(b.name) ? 30 : 0) +
            (b.localService ? 10 : 0);
          return bScore - aScore;
        })
        .slice(0, 6)
        .map((v) => ({
          id: `browser:${v.voiceURI}`,
          label: `${v.name} (Device)`,
          detail: `${v.lang} · ${v.localService ? "Offline" : "Online"}`,
          lang: v.lang,
        }));
      setBrowserVoices(filtered);
    };

    if (typeof window !== "undefined" && "speechSynthesis" in window) {
      refreshVoices();
      window.speechSynthesis.onvoiceschanged = refreshVoices;
    }
    return () => {
      if (typeof window !== "undefined" && "speechSynthesis" in window) {
        window.speechSynthesis.onvoiceschanged = null;
      }
    };
  }, [patchDebug]);

  const stopAudioMeter = useCallback(() => {
    if (meterFrameRef.current) {
      cancelAnimationFrame(meterFrameRef.current);
      meterFrameRef.current = 0;
    }
    setAudioLevel(0);
  }, []);

  const stopMicrophoneStream = useCallback(() => {
    stopAudioMeter();
    if (micSourceRef.current) {
      try {
        micSourceRef.current.disconnect();
      } catch {
        // Already disconnected
      }
      micSourceRef.current = null;
    }
    if (mediaStreamRef.current) {
      mediaStreamRef.current.getTracks().forEach((t) => {
        t.onended = null;
        t.stop();
      });
      mediaStreamRef.current = null;
    }
  }, [stopAudioMeter]);

  // Must be invoked synchronously inside a user tap to satisfy Android Chrome autoplay rules
  const ensureUnlockedAudioContext = useCallback(
    async (withSilentUnlock = true): Promise<AudioContext> => {
      const AudioCtx =
        window.AudioContext ||
        (window as unknown as { webkitAudioContext: typeof AudioContext }).webkitAudioContext;
      if (!audioCtxRef.current) {
        audioCtxRef.current = new AudioCtx();
      }
      const ctx = audioCtxRef.current;
      if (ctx.state === "suspended") {
        await ctx.resume();
      }
      if (withSilentUnlock) {
        // Silent 1-sample buffer unlock for mobile Chrome / WebKit
        try {
          const unlockBuf = ctx.createBuffer(1, 1, 22050);
          const src = ctx.createBufferSource();
          src.buffer = unlockBuf;
          src.connect(ctx.destination);
          src.start(0);
        } catch {
          // Non-fatal
        }
      }
      return ctx;
    },
    []
  );

  const clearSpeechWatchdog = useCallback(() => {
    if (speechWatchdogRef.current !== null) {
      window.clearTimeout(speechWatchdogRef.current);
      speechWatchdogRef.current = null;
    }
  }, []);

  const stopBufferPlayback = useCallback(
    (preserveOffset: boolean) => {
      playbackRunIdRef.current += 1;
      clearSpeechWatchdog();
      if (bufferSourceRef.current) {
        const src = bufferSourceRef.current;
        src.onended = null;
        try {
          src.stop();
        } catch {
          // Already stopped
        }
        try {
          src.disconnect();
        } catch {
          // Already disconnected
        }
        bufferSourceRef.current = null;
      }

      if (fallbackAudioElRef.current) {
        fallbackAudioElRef.current.onplay = null;
        fallbackAudioElRef.current.onended = null;
        fallbackAudioElRef.current.onerror = null;
        fallbackAudioElRef.current.pause();
        if (!preserveOffset) {
          fallbackAudioElRef.current.currentTime = 0;
          fallbackAudioElRef.current.removeAttribute("src");
          fallbackAudioElRef.current.load();
        }
      }

      if (typeof window !== "undefined" && "speechSynthesis" in window) {
        window.speechSynthesis.cancel();
      }

      if (!preserveOffset) {
        playbackOffsetRef.current = 0;
      }
      stopAudioMeter();
    },
    [clearSpeechWatchdog, stopAudioMeter]
  );

  useEffect(() => {
    fetch("/api/zoya/voice-status")
      .then((res) => (res.ok ? res.json() : null))
      .then((statusData: { inCooldown?: boolean; retryAfterSec?: number } | null) => {
        if (statusData?.inCooldown && typeof statusData.retryAfterSec === "number" && statusData.retryAfterSec > 0) {
          startRateLimitCooldown(statusData.retryAfterSec);
        }
      })
      .catch(() => {
        // Non-fatal startup sync
      });

    return () => {
      clearCooldownTimer();
      clearSpeechWatchdog();
      pendingAutoRetryRef.current = null;
      ttsAbortControllerRef.current?.abort("unmount");
      voiceApiAbortControllerRef.current?.abort("unmount");
      try {
        speechRecognitionRef.current?.abort();
      } catch {
        // Ignore unmount abort errors
      }
      speechRecognitionRef.current = null;
      stopMicrophoneStream();
      stopBufferPlayback(false);
      audioCtxRef.current?.close().catch(() => {});
    };
  }, [clearCooldownTimer, clearSpeechWatchdog, startRateLimitCooldown, stopMicrophoneStream, stopBufferPlayback]);

  const startDecodedBufferPlayback = useCallback(
    async (offsetSeconds: number) => {
      const buffer = audioBufferRef.current;
      if (!buffer) return false;

      const ctx = await ensureUnlockedAudioContext();
      if (ctx.state === "suspended") {
        setPlaybackState("paused");
        setOrbState("idle");
        setStatusDetail("Audio ready · Tap Play to listen");
        patchDebug({ playbackStatus: "Blocked by browser (Tap Play)" });
        return false;
      }

      stopBufferPlayback(true);
      const runId = ++playbackRunIdRef.current;

      const activeSettings = voiceSettingsRef.current;
      const source = ctx.createBufferSource();
      source.buffer = buffer;
      source.playbackRate.value = activeSettings.speed;
      if ("detune" in source) {
        source.detune.value = (activeSettings.pitch - 1.0) * 350;
      }

      const analyser = ctx.createAnalyser();
      analyser.fftSize = 256;
      analyser.smoothingTimeConstant = 0.55;
      source.connect(analyser);
      analyser.connect(ctx.destination);

      const freqData = new Uint8Array(analyser.frequencyBinCount);
      const binHz = ctx.sampleRate / analyser.fftSize;
      const minSpeechBin = Math.max(1, Math.floor(250 / binHz));
      const maxSpeechBin = Math.min(freqData.length - 1, Math.ceil(3400 / binHz));
      let envLevel = 0;

      const updateSpeakerMeter = () => {
        if (playbackRunIdRef.current !== runId) return;
        analyser.getByteFrequencyData(freqData);
        let speechSum = 0;
        const binCount = Math.max(1, maxSpeechBin - minSpeechBin + 1);
        for (let i = minSpeechBin; i <= maxSpeechBin; i++) {
          speechSum += freqData[i];
        }
        const instant = Math.min(1, (speechSum / binCount) / 88);
        // Fast vocal attack, smooth natural syllable release
        envLevel = instant > envLevel ? envLevel * 0.35 + instant * 0.65 : envLevel * 0.78 + instant * 0.22;
        setAudioLevel(envLevel < 0.03 ? 0 : Math.min(1, envLevel));
        meterFrameRef.current = requestAnimationFrame(updateSpeakerMeter);
      };

      const safeOffset = Math.max(0, Math.min(offsetSeconds, Math.max(0, buffer.duration - 0.05)));
      playbackOffsetRef.current = safeOffset;
      playbackStartTimeRef.current = ctx.currentTime - safeOffset / activeSettings.speed;

      source.onended = () => {
        if (playbackRunIdRef.current !== runId) return;
        bufferSourceRef.current = null;
        playbackOffsetRef.current = 0;
        stopAudioMeter();
        setIsTestingVoice(false);
        setPlaybackState("completed");
        if (autoListenAfterSpeechRef.current) {
          autoListenAfterSpeechRef.current = false;
          patchDebug({ playbackStatus: "Greeting finished · Listening next" });
          void startListeningRef.current();
          return;
        }
        setOrbState("idle");
        setStatusDetail("Tap the microphone to speak");
        patchDebug({ playbackStatus: "Completed" });
      };

      bufferSourceRef.current = source;
      setOrbState("speaking");
      setPlaybackState("playing");
      setStatusDetail("Speaking...");
      patchDebug({
        playbackStatus: `Playing (Web Audio @ ${activeSettings.speed.toFixed(2)}x)`,
      });
      meterFrameRef.current = requestAnimationFrame(updateSpeakerMeter);
      source.start(0, safeOffset);
      return true;
    },
    [ensureUnlockedAudioContext, patchDebug, stopAudioMeter, stopBufferPlayback]
  );

  const speakWithBrowserFallback = useCallback(
    (text: string, lang: ZoyaLanguage, serverTtsError?: string) => {
      clearSpeechWatchdog();
      if (typeof window === "undefined" || !("speechSynthesis" in window)) {
        const msg = serverTtsError
          ? `TTS unavailable: ${serverTtsError}`
          : "Speech synthesis is unavailable in this browser.";
        setIsTestingVoice(false);
        setOrbState("error");
        setPlaybackState("error");
        setStatusDetail(msg);
        patchDebug({
          ttsStatus: `Error: ${msg}`,
          playbackStatus: "Failed (No TTS engine)",
        });
        return;
      }

      const activeSettings = voiceSettingsRef.current;
      try {
        window.speechSynthesis.cancel();
      } catch {
        // Ignore cancel errors
      }
      const spokenText = text
        .replace(/[\u{1F300}-\u{1FAFF}\u{2600}-\u{27BF}\uFE0E\uFE0F\u200D]/gu, " ")
        .replace(/\s+/g, " ")
        .trim() || text;
      const utterance = new SpeechSynthesisUtterance(spokenText);
      const targetLangTag = lang === "HINDI" ? "hi-IN" : "en-IN";
      utterance.lang = targetLangTag;
      utterance.pitch = activeSettings.pitch;
      utterance.rate = activeSettings.speed;

      const voices = window.speechSynthesis.getVoices();
      const explicitBrowserVoice = activeSettings.selectedVoiceId.startsWith("browser:")
        ? voices.find((v) => v.voiceURI === activeSettings.selectedVoiceId.slice("browser:".length))
        : activeSettings.fallbackVoiceId && activeSettings.fallbackVoiceId !== "auto"
          ? voices.find(
              (v) =>
                v.voiceURI ===
                (activeSettings.fallbackVoiceId.startsWith("browser:")
                  ? activeSettings.fallbackVoiceId.slice("browser:".length)
                  : activeSettings.fallbackVoiceId)
            )
          : undefined;

      const femaleVoice =
        explicitBrowserVoice ??
        voices.find(
          (v) =>
            v.lang.toLowerCase().startsWith(targetLangTag.slice(0, 2).toLowerCase()) &&
            isLikelyFemaleBrowserVoice(v.name) &&
            !isLikelyMaleBrowserVoice(v.name)
        ) ??
        voices.find(
          (v) =>
            v.lang.toLowerCase().startsWith(targetLangTag.slice(0, 2).toLowerCase()) &&
            !isLikelyMaleBrowserVoice(v.name)
        );
      if (femaleVoice) {
        utterance.voice = femaleVoice;
        utterance.lang = femaleVoice.lang || targetLangTag;
        if (serverTtsError) {
          setVoiceFallbackNotice(
            `फ़ॉलबैक TTS (${femaleVoice.name}) सक्रिय है — आपकी पसंदीदा आवाज़ (${activeSettings.selectedVoiceId}) सुरक्षित रखी गई है।`
          );
        } else if (explicitBrowserVoice) {
          const matchesLang = femaleVoice.lang
            .toLowerCase()
            .startsWith(targetLangTag.slice(0, 2).toLowerCase());
          setVoiceFallbackNotice(
            matchesLang
              ? null
              : `चयनित आवाज़ (${femaleVoice.name}) ${femaleVoice.lang} में है — आपकी पसंद सुरक्षित है।`
          );
        }
      }

      let didStart = false;
      let isSynthesizing = false;
      let boundaryBoost = 0.75;
      let speechStartMs = 0;

      const runSpeechSynthesisEnvelope = (now: number) => {
        if (!isSynthesizing) return;
        const t = (now - speechStartMs) * 0.001;
        boundaryBoost = Math.max(0.28, boundaryBoost * 0.91);
        const cadence =
          0.55 +
          0.28 * Math.sin(t * 11.4) +
          0.17 * Math.cos(t * 17.8);
        const level = Math.min(1, Math.max(0.12, boundaryBoost * cadence));
        setAudioLevel(level);
        meterFrameRef.current = requestAnimationFrame(runSpeechSynthesisEnvelope);
      };

      speechWatchdogRef.current = window.setTimeout(() => {
        if (!didStart) {
          isSynthesizing = false;
          stopAudioMeter();
          try {
            window.speechSynthesis.cancel();
          } catch {
            // Ignore cleanup errors
          }
          notifyVoiceLockPreserved("Device TTS timeout");
          setIsTestingVoice(false);
          setOrbState("idle");
          setPlaybackState("paused");
          setStatusDetail("Tap Play Audio to hear Zoya (browser blocked auto-speech)");
          patchDebug({
            ttsStatus: serverTtsError
              ? `Device TTS stalled (${serverTtsError})`
              : "Device TTS stalled waiting for gesture",
            playbackStatus: "Blocked · Tap Play Audio",
          });
        }
      }, 2500);

      utterance.onboundary = () => {
        if (isSynthesizing) {
          boundaryBoost = 0.98;
        }
      };

      utterance.onstart = () => {
        didStart = true;
        isSynthesizing = true;
        speechStartMs = performance.now();
        boundaryBoost = 0.92;
        clearSpeechWatchdog();
        setOrbState("speaking");
        setPlaybackState("playing");
        setAudioLevel(0.65);
        setStatusDetail(
          cooldownUntilRef.current > Date.now()
            ? formatHindiCooldownMessage(Math.ceil((cooldownUntilRef.current - Date.now()) / 1000), true)
            : "Speaking (Device Voice)..."
        );
        patchDebug({
          ttsStatus: serverTtsError
            ? `Fallback Device TTS (${serverTtsError})`
            : `Device TTS (${femaleVoice?.name ?? utterance.lang} @ ${activeSettings.speed.toFixed(2)}x)`,
          playbackStatus: "Playing (Browser SpeechSynthesis)",
        });
        meterFrameRef.current = requestAnimationFrame(runSpeechSynthesisEnvelope);
      };

      utterance.onend = () => {
        didStart = true;
        isSynthesizing = false;
        clearSpeechWatchdog();
        stopAudioMeter();
        setIsTestingVoice(false);
        setPlaybackState("completed");
        if (autoListenAfterSpeechRef.current) {
          autoListenAfterSpeechRef.current = false;
          patchDebug({ playbackStatus: "Greeting finished · Listening next" });
          void startListeningRef.current();
          return;
        }
        setOrbState("idle");
        setStatusDetail(
          cooldownUntilRef.current > Date.now()
            ? formatHindiCooldownMessage(Math.ceil((cooldownUntilRef.current - Date.now()) / 1000), true)
            : "Tap the microphone to speak"
        );
        patchDebug({ playbackStatus: "Completed" });
      };

      utterance.onerror = (ev) => {
        didStart = true;
        isSynthesizing = false;
        clearSpeechWatchdog();
        stopAudioMeter();
        autoListenAfterSpeechRef.current = false;
        notifyVoiceLockPreserved(`Device TTS ${ev.error || "error"}`);
        const errMsg = `Device TTS error: ${ev.error || "blocked"}`;
        setIsTestingVoice(false);
        setPlaybackState("error");
        setOrbState("error");
        setStatusDetail(errMsg);
        patchDebug({
          ttsStatus: `Error: ${errMsg}`,
          playbackStatus: `Failed (${ev.error || "unknown"})`,
        });
      };

      try {
        window.speechSynthesis.speak(utterance);
        window.speechSynthesis.resume();
      } catch (speakErr) {
        clearSpeechWatchdog();
        notifyVoiceLockPreserved("Device TTS exception");
        setIsTestingVoice(false);
        setPlaybackState("error");
        setOrbState("error");
        setStatusDetail(speakErr instanceof Error ? speakErr.message : "Device TTS failed cleanly.");
      }
    },
    [clearSpeechWatchdog, notifyVoiceLockPreserved, patchDebug, stopAudioMeter]
  );

  const playHtmlAudioFallback = useCallback(
    async (base64: string, mimeType: string, replyText: string, lang: ZoyaLanguage) => {
      try {
        const audio = fallbackAudioElRef.current ?? new Audio();
        fallbackAudioElRef.current = audio;
        audio.src = `data:${mimeType};base64,${base64}`;
        audio.preload = "auto";
        audio.playbackRate = voiceSettingsRef.current.speed;

        const startHtmlMs = performance.now();
        const pulseLoop = (now: number) => {
          if (!fallbackAudioElRef.current || fallbackAudioElRef.current.paused) {
            setAudioLevel(0);
            return;
          }
          const t = (now - startHtmlMs) * 0.001;
          const syllable =
            0.42 +
            0.3 * Math.abs(Math.sin(t * 7.8)) +
            0.22 * Math.abs(Math.sin(t * 13.4 + 0.7));
          setAudioLevel(Math.min(1, syllable));
          meterFrameRef.current = requestAnimationFrame(pulseLoop);
        };

        audio.onplay = () => {
          setOrbState("speaking");
          setPlaybackState("playing");
          setStatusDetail("Speaking...");
          patchDebug({ playbackStatus: "Playing (HTML5 Audio)" });
          meterFrameRef.current = requestAnimationFrame(pulseLoop);
        };

        audio.onended = () => {
          stopAudioMeter();
          setIsTestingVoice(false);
          setPlaybackState("completed");
          if (autoListenAfterSpeechRef.current) {
            autoListenAfterSpeechRef.current = false;
            patchDebug({ playbackStatus: "Greeting finished · Listening next" });
            void startListeningRef.current();
            return;
          }
          setOrbState("idle");
          setStatusDetail("Tap the microphone to speak");
          patchDebug({ playbackStatus: "Completed" });
        };

        audio.onerror = () => {
          stopAudioMeter();
          speakWithBrowserFallback(replyText, lang, "HTML5 audio decode error");
        };

        await audio.play();
      } catch (playErr) {
        const errName = playErr instanceof Error ? playErr.name : "PlaybackError";
        if (errName === "NotAllowedError") {
          setIsTestingVoice(false);
          setOrbState("idle");
          setPlaybackState("paused");
          setStatusDetail("Audio ready · Tap Play Audio to listen");
          patchDebug({ playbackStatus: "Autoplay Blocked (Tap Play)" });
        } else {
          speakWithBrowserFallback(
            replyText,
            lang,
            playErr instanceof Error ? playErr.message : "Audio playback error"
          );
        }
      }
    },
    [patchDebug, speakWithBrowserFallback, stopAudioMeter]
  );

  const synthesizeAndPlayVoice = useCallback(
    async (replyText: string, lang: ZoyaLanguage) => {
      audioBufferRef.current = null;
      lastAudioPayloadRef.current = null;
      playbackOffsetRef.current = 0;

      const activeSettings = voiceSettingsRef.current;
      const inCooldown = cooldownUntilRef.current > Date.now();
      const ttsPlan = resolveVoiceTtsPlan(activeSettings, inCooldown);

      if (!ttsPlan.useGeminiPrimary) {
        if (ttsPlan.allowBrowserFallback) {
          const reason = inCooldown ? "Gemini 429 cooldown" : undefined;
          speakWithBrowserFallback(replyText, lang, reason);
        } else {
          const msg =
            inCooldown && cooldownRemainingSec > 0
              ? formatHindiCooldownMessage(cooldownRemainingSec, false)
              : "Auto Voice Fallback is OFF and no local TTS fallback engine is selected.";
          setIsTestingVoice(false);
          setOrbState("error");
          setPlaybackState("error");
          setStatusDetail(msg);
        }
        return;
      }

      if (ttsInFlightRef.current) {
        patchDebug({ ttsStatus: "Skipped duplicate concurrent TTS request" });
        return;
      }

      const preferredVoice = ttsPlan.geminiVoicesToTry[0] ?? "Kore";
      setVoiceFallbackNotice(null);
      setStatusDetail(`Generating Zoya voice (${preferredVoice})...`);
      patchDebug({
        ttsStatus: `Requesting Gemini TTS (${preferredVoice})`,
        playbackStatus: "Waiting for audio",
      });

      const handleGeminiTtsFailure = (errMsg: string, isRateLimited: boolean, retryAfterSec?: number) => {
        // Permanent Voice Lock: preserve locked voice & selectedVoiceId across 429/errors/timeouts
        notifyVoiceLockPreserved(isRateLimited ? "429 Rate Limit" : errMsg);

        if (isRateLimited) {
          startRateLimitCooldown(retryAfterSec);
        }

        if (ttsPlan.allowBrowserFallback) {
          speakWithBrowserFallback(replyText, lang, isRateLimited ? "Gemini 429 Cooldown" : errMsg);
          return;
        }

        setIsTestingVoice(false);
        setOrbState("error");
        setPlaybackState("error");
        setStatusDetail(errMsg);
        patchDebug({
          ttsStatus: `TTS Failed: ${errMsg}`,
          playbackStatus: "Stopped (Auto Fallback OFF)",
        });
      };

      const controller = new AbortController();
      ttsAbortControllerRef.current?.abort("superseded");
      ttsAbortControllerRef.current = controller;
      ttsInFlightRef.current = true;
      let timedOut = false;
      const timeoutHandle = window.setTimeout(() => {
        timedOut = true;
        controller.abort("timeout");
      }, 30000);

      try {
        let lastErrMsg = "Gemini TTS unavailable";
        let hitRateLimit = false;
        let retryAfterSec: number | undefined;
        let resolvedAudio: { audioBase64: string; mimeType: string; voice: string; usedFallbackVoice?: boolean } | null =
          null;

        for (let idx = 0; idx < ttsPlan.geminiVoicesToTry.length; idx++) {
          const voiceCandidate = ttsPlan.geminiVoicesToTry[idx];
          const ttsRes = await fetch("/api/zoya/tts", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            signal: controller.signal,
            body: JSON.stringify({
              text: replyText,
              voiceName: voiceCandidate,
              voiceLocked: activeSettings.voiceLocked,
              allowVoiceFallback: !activeSettings.voiceLocked && activeSettings.autoVoiceFallback,
            }),
          });

          const data = await parseApiJson<{
            audioBase64?: string;
            mimeType?: string;
            voice?: string;
            usedFallbackVoice?: boolean;
            triedFallbackVoice?: boolean;
            retryAfterSec?: number;
            hindiStatus?: string;
            code?: string;
            error?: string;
          }>(ttsRes);

          if (ttsRes.status === 429 || data.code === "RATE_LIMIT_429") {
            hitRateLimit = true;
            retryAfterSec = data.retryAfterSec;
            lastErrMsg = data.hindiStatus || data.error || "Gemini API 429 Rate Limit";
            break;
          }

          if (ttsRes.ok && data.audioBase64) {
            resolvedAudio = {
              audioBase64: data.audioBase64,
              mimeType: data.mimeType ?? "audio/wav",
              voice: data.voice ?? voiceCandidate,
              usedFallbackVoice: data.usedFallbackVoice || voiceCandidate !== preferredVoice,
            };
            break;
          }

          lastErrMsg = data.hindiStatus || data.error || `TTS HTTP ${ttsRes.status}`;
          if (data.triedFallbackVoice || activeSettings.voiceLocked) {
            break;
          }
        }

        if (!resolvedAudio) {
          patchDebug({ ttsStatus: `Server TTS Error: ${lastErrMsg}` });
          handleGeminiTtsFailure(lastErrMsg, hitRateLimit, retryAfterSec);
          return;
        }

        resetRateLimitStreakOnSuccess();
        if (resolvedAudio.usedFallbackVoice) {
          setVoiceFallbackNotice(
            `${preferredVoice} उपलब्ध न होने पर ऑटो-फ़ॉलबैक आवाज़ (${resolvedAudio.voice}) उपयोग की गई — आपकी पसंदीदा सेटिंग सुरक्षित है।`
          );
        }

        const kb = Math.round((resolvedAudio.audioBase64.length * 0.75) / 1024);
        lastAudioPayloadRef.current = {
          base64: resolvedAudio.audioBase64,
          mimeType: resolvedAudio.mimeType,
        };
        patchDebug({ ttsStatus: `Ready (${resolvedAudio.voice} · ${kb} KB WAV)` });

        try {
          const ctx = await ensureUnlockedAudioContext(false);
          const arrayBuf = base64ToArrayBuffer(resolvedAudio.audioBase64);
          const decoded = await ctx.decodeAudioData(arrayBuf);
          audioBufferRef.current = decoded;
          await startDecodedBufferPlayback(0);
        } catch {
          await playHtmlAudioFallback(
            resolvedAudio.audioBase64,
            resolvedAudio.mimeType,
            replyText,
            lang
          );
        }
      } catch (err) {
        if (controller.signal.aborted && !timedOut) {
          patchDebug({ ttsStatus: "Cancelled by user" });
          return;
        }
        const errMsg = timedOut
          ? formatHindiTimeoutErrorMessage(activeSettings.selectedVoiceId, activeSettings.voiceLocked)
          : err instanceof TypeError || (err instanceof Error && /fetch|network/i.test(err.message))
            ? formatHindiNetworkErrorMessage(activeSettings.selectedVoiceId, activeSettings.voiceLocked)
            : err instanceof Error
              ? err.message
              : "Network error during TTS";
        patchDebug({ ttsStatus: `Error: ${errMsg}` });
        handleGeminiTtsFailure(errMsg, false);
      } finally {
        window.clearTimeout(timeoutHandle);
        if (ttsAbortControllerRef.current === controller) {
          ttsAbortControllerRef.current = null;
          ttsInFlightRef.current = false;
        }
      }
    },
    [
      cooldownRemainingSec,
      ensureUnlockedAudioContext,
      notifyVoiceLockPreserved,
      patchDebug,
      playHtmlAudioFallback,
      resetRateLimitStreakOnSuccess,
      speakWithBrowserFallback,
      startDecodedBufferPlayback,
      startRateLimitCooldown,
    ]
  );

  const handleRecognizedTranscript = useCallback(
    async (rawTranscript: string, activeLang: ZoyaLanguage, sourceLabel = "Gemini STT") => {
      const transcript = rawTranscript.trim();
      if (!transcript) {
        setOrbState("error");
        setAudioLevel(0);
        const emptyMsg = "No clear speech detected in the recording. Please speak clearly and try again.";
        setStatusDetail(emptyMsg);
        patchDebug({
          transcriptionResult: "Empty (No speech detected)",
          geminiResponse: "Skipped",
        });
        return;
      }

      const activeMem = companionMemoryRef.current;

      // Custom Wake Greeting Trigger ("Hello Zoya", "Hey Zoya", "Hi Zoya", "Zoya Zoya") when enabled
      const wakeMatch = matchWakeGreeting(transcript, activeMem.wakeGreetingEnabled);
      if (wakeMatch) {
        const lastModelTurn = [...historyRef.current].reverse().find((t) => t.role === "model")?.text;
        const bossName = activeMem.memoryEnabled && activeMem.userName ? activeMem.userName : "Rehan Boss";
        const greetingLine = pickNonRepeatingWakeGreeting(
          wakeMatch.triggerPhrase,
          lastModelTurn,
          bossName
        );
        historyRef.current = [
          ...historyRef.current.slice(-8),
          { role: "user", text: transcript },
          { role: "model", text: greetingLine },
        ];
        setUserTranscript(transcript);
        setAssistantReply(greetingLine);
        setHasPlayableReply(true);
        setIsWakeGreeting(true);
        setExpression("happy");
        setCompanionAction(null);
        setCodeSnippet(null);
        setStatusDetail(`Replying to ${bossName}...`);
        patchDebug({
          transcriptionResult: `${transcript} (${sourceLabel})`,
          geminiResponse: `Wake trigger (${wakeMatch.triggerPhrase}) · Skipped Gemini`,
        });
        autoListenAfterSpeechRef.current = true;
        await synthesizeAndPlayVoice(greetingLine, activeLang);
        return;
      }

      // Show recognized speech text on screen immediately
      setIsWakeGreeting(false);
      setUserTranscript(transcript);
      setCompanionAction(null);
      setCodeSnippet(null);

      // Check local Music / YouTube / Android app / Memory commands
      const localIntent = parseCompanionCommand(transcript);
      if (localIntent.explicitMemoryCandidate) {
        setPendingMemory({ fact: localIntent.explicitMemoryCandidate });
      }
      if (localIntent.action && localIntent.spokenAck) {
        setCompanionAction(localIntent.action);
        setExpression(localIntent.expression ?? "happy");
        setAssistantReply(localIntent.spokenAck);
        setHasPlayableReply(true);
        patchDebug({
          transcriptionResult: `${transcript} (${sourceLabel})`,
          geminiResponse: `Companion action (${localIntent.action.kind})`,
        });
        await synthesizeAndPlayVoice(localIntent.spokenAck, activeLang);
        return;
      }

      if (cooldownUntilRef.current > Date.now()) {
        const remaining = Math.max(1, Math.ceil((cooldownUntilRef.current - Date.now()) / 1000));
        const hindiWait = formatHindiCooldownMessage(remaining, false);
        pendingAutoRetryRef.current = async () => {
          setOrbState("thinking");
          try {
            await handleRecognizedTranscript(transcript, activeLang, sourceLabel);
          } catch (retryErr) {
            const retryMsg = retryErr instanceof Error ? retryErr.message : "Retry failed.";
            setOrbState("error");
            setStatusDetail(retryMsg);
          }
        };
        setOrbState("error");
        setAudioLevel(0);
        setStatusDetail(hindiWait);
        patchDebug({ geminiResponse: `Cooldown active (${remaining}s)` });
        return;
      }

      if (voiceApiInFlightRef.current) {
        setStatusDetail("ज़ोया पहले से आपके पिछले अनुरोध पर काम कर रही है...");
        return;
      }

      voiceApiInFlightRef.current = true;
      setStatusDetail("Asking Zoya (Gemini)...");
      patchDebug({
        transcriptionResult: `${transcript} (${sourceLabel})`,
        geminiResponse: "Requesting Gemini...",
      });

      const apiController = new AbortController();
      voiceApiAbortControllerRef.current = apiController;
      let respondTimedOut = false;
      const respondTimeoutHandle = window.setTimeout(() => {
        respondTimedOut = true;
        apiController.abort("timeout");
      }, 32000);

      try {
        const respondRes = await fetch("/api/zoya/respond", {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          signal: apiController.signal,
          body: JSON.stringify({
            transcript,
            language: activeLang,
            history: historyRef.current,
            memory: activeMem,
          }),
        });

        const respondData = await parseApiJson<{
          reply?: string;
          expression?: AnimeExpression;
          suggestedMemory?: string | null;
          codeSnippet?: string | null;
          retryAfterSec?: number;
          hindiStatus?: string;
          code?: string;
          error?: string;
        }>(respondRes);

        if (respondRes.status === 429 || respondData.code === "RATE_LIMIT_429") {
          voiceApiInFlightRef.current = false;
          notifyVoiceLockPreserved("429 Rate Limit");
          startRateLimitCooldown(respondData.retryAfterSec, async () => {
            setOrbState("thinking");
            try {
              await handleRecognizedTranscript(transcript, activeLang, sourceLabel);
            } catch (retryErr) {
              const retryMsg = retryErr instanceof Error ? retryErr.message : "Retry failed.";
              setOrbState("error");
              setStatusDetail(retryMsg);
            }
          });
          setOrbState("error");
          setAudioLevel(0);
          patchDebug({ geminiResponse: respondData.hindiStatus || "429 Cooldown Active" });
          return;
        }

        if (!respondRes.ok || !respondData.reply) {
          if (respondRes.status === 504 || respondData.code === "GEMINI_TIMEOUT") {
            notifyVoiceLockPreserved("Gemini response timeout");
            throw new Error(
              respondData.hindiStatus ||
                formatHindiTimeoutErrorMessage(
                  voiceSettingsRef.current.selectedVoiceId,
                  voiceSettingsRef.current.voiceLocked
                )
            );
          }
          if (respondData.code === "NETWORK_ERROR" || respondRes.status === 503) {
            notifyVoiceLockPreserved(respondData.code ?? "Service unavailable");
            throw new Error(
              respondData.hindiStatus ||
                formatHindiNetworkErrorMessage(
                  voiceSettingsRef.current.selectedVoiceId,
                  voiceSettingsRef.current.voiceLocked
                )
            );
          }
          throw new Error(
            respondData.hindiStatus ||
              `Gemini failed (HTTP ${respondRes.status}): ${respondData.error || "Empty response"}`
          );
        }

        resetRateLimitStreakOnSuccess();

        historyRef.current = [
          ...historyRef.current.slice(-8),
          { role: "user", text: transcript },
          { role: "model", text: respondData.reply },
        ];

        const nextExpr = respondData.expression ?? inferExpressionFromText(respondData.reply);
        setExpression(nextExpr);
        setCodeSnippet(respondData.codeSnippet ?? null);
        if (respondData.suggestedMemory) {
          setPendingMemory({ fact: respondData.suggestedMemory });
        }

        // Show Gemini response text BEFORE speaking
        setAssistantReply(respondData.reply);
        setHasPlayableReply(true);
        patchDebug({ geminiResponse: respondData.reply });

        voiceApiInFlightRef.current = false;
        await synthesizeAndPlayVoice(respondData.reply, activeLang);
      } catch (respondErr) {
        if (apiController.signal.aborted && !respondTimedOut) {
          return;
        }
        if (respondTimedOut) {
          notifyVoiceLockPreserved("Gemini response timeout");
          throw new Error(
            formatHindiTimeoutErrorMessage(
              voiceSettingsRef.current.selectedVoiceId,
              voiceSettingsRef.current.voiceLocked
            )
          );
        }
        if (
          respondErr instanceof TypeError ||
          (respondErr instanceof Error && /failed to fetch|networkerror|network request failed/i.test(respondErr.message))
        ) {
          notifyVoiceLockPreserved("Network unavailable");
          throw new Error(
            formatHindiNetworkErrorMessage(
              voiceSettingsRef.current.selectedVoiceId,
              voiceSettingsRef.current.voiceLocked
            )
          );
        }
        throw respondErr;
      } finally {
        window.clearTimeout(respondTimeoutHandle);
        if (voiceApiAbortControllerRef.current === apiController) {
          voiceApiAbortControllerRef.current = null;
        }
        voiceApiInFlightRef.current = false;
      }
    },
    [
      notifyVoiceLockPreserved,
      patchDebug,
      resetRateLimitStreakOnSuccess,
      startRateLimitCooldown,
      synthesizeAndPlayVoice,
    ]
  );

  const startBrowserSpeechRecognitionFallback = useCallback(
    (activeLang: ZoyaLanguage, reason: string): boolean => {
      const Ctor = getBrowserSpeechRecognitionCtor();
      if (!Ctor) {
        return false;
      }
      try {
        speechRecognitionRef.current?.abort();
      } catch {
        // Ignore previous recognizer abort
      }

      const recognition = new Ctor();
      recognition.lang = activeLang === "HINDI" ? "hi-IN" : "en-IN";
      recognition.interimResults = false;
      recognition.maxAlternatives = 1;
      recognition.continuous = false;

      let settled = false;
      recognition.onstart = () => {
        setOrbState("listening");
        setAudioLevel(0.28);
        setStatusDetail("Browser SpeechRecognition active · Speak now...");
        patchDebug({
          recordingStatus: `SpeechRecognition Fallback (${reason})`,
          audioMimeType: "Browser Speech API (stream)",
          audioValidationStatus: "Live stream (no upload)",
          transcriptionResult: "Listening...",
        });
      };

      recognition.onresult = (ev) => {
        settled = true;
        speechRecognitionRef.current = null;
        const first = ev.results?.[0]?.[0]?.transcript ?? "";
        setOrbState("thinking");
        void handleRecognizedTranscript(first, activeLang, "Browser SpeechRecognition").catch((err) => {
          const errMsg = err instanceof Error ? err.message : "Voice pipeline failed.";
          setOrbState("error");
          setAudioLevel(0);
          setStatusDetail(errMsg);
          patchDebug({ geminiResponse: errMsg, playbackStatus: "Aborted due to error" });
        });
      };

      recognition.onerror = (ev) => {
        if (settled) return;
        settled = true;
        speechRecognitionRef.current = null;
        const errMsg = `Speech recognition fallback failed (${ev.error || "unavailable"}).`;
        setOrbState("error");
        setAudioLevel(0);
        setStatusDetail(errMsg);
        patchDebug({
          transcriptionResult: errMsg,
          playbackStatus: "Aborted",
        });
      };

      recognition.onend = () => {
        if (!settled) {
          speechRecognitionRef.current = null;
          setOrbState("error");
          setAudioLevel(0);
          setStatusDetail("No speech captured by SpeechRecognition. Tap mic and speak clearly.");
          patchDebug({ transcriptionResult: "Empty (SpeechRecognition ended)" });
        }
      };

      speechRecognitionRef.current = recognition;
      try {
        recognition.start();
        return true;
      } catch {
        speechRecognitionRef.current = null;
        return false;
      }
    },
    [handleRecognizedTranscript, patchDebug]
  );

  const processRecordedAudio = useCallback(
    async (rawBlob: Blob, detectedMimeType: string, activeLang: ZoyaLanguage) => {
      setOrbState("thinking");
      setAudioLevel(0.25);
      setStatusDetail("Validating recorded audio...");

      const rawMimeClean = (detectedMimeType || rawBlob.type || "audio/webm").trim();
      patchDebug({
        recordingStatus: `Captured ${rawBlob.size} bytes`,
        audioMimeType: rawMimeClean,
        audioFileSize: `${(rawBlob.size / 1024).toFixed(1)} KB (${rawBlob.size} B)`,
        audioValidationStatus: "Validating container...",
        transcriptionResult: "Pending",
        geminiResponse: "Waiting for transcription",
        ttsStatus: "Idle",
        playbackStatus: "Idle",
      });

      try {
        if (rawBlob.size === 0) {
          const fallbackStarted = startBrowserSpeechRecognitionFallback(
            activeLang,
            "Empty recording"
          );
          if (!fallbackStarted) {
            throw new Error(
              "Recorded audio was empty (0 bytes) and SpeechRecognition fallback is unavailable."
            );
          }
          return;
        }

        let uploadBlob = rawBlob;
        let uploadMime = rawMimeClean;
        let decodedWav: { blob: Blob; durationSec: number; peak: number } | null = null;
        let decodeErrorMsg = "";

        // Validate container integrity & decode audio in Web Audio API
        try {
          const ctx = await ensureUnlockedAudioContext(false);
          const arrayBuf = await rawBlob.arrayBuffer();
          const decoded = await ctx.decodeAudioData(arrayBuf.slice(0));
          decodedWav = encodeAudioBufferToWavBlob(decoded);
        } catch (decodeErr) {
          decodeErrorMsg = decodeErr instanceof Error ? decodeErr.message : "Corrupted audio";
        }

        if (decodedWav) {
          if (decodedWav.durationSec < 0.18 || decodedWav.peak < 0.002) {
            patchDebug({
              audioValidationStatus: `Rejected (${decodedWav.durationSec.toFixed(2)}s, peak=${decodedWav.peak.toFixed(4)} silent/short)`,
            });
            const fallbackStarted = startBrowserSpeechRecognitionFallback(
              activeLang,
              "Silent or too short"
            );
            if (!fallbackStarted) {
              throw new Error(
                `Recorded audio is too short or silent (${decodedWav.durationSec.toFixed(2)}s). Speak clearly and tap stop after finishing.`
              );
            }
            return;
          }

          uploadBlob = decodedWav.blob;
          uploadMime = "audio/wav";
          patchDebug({
            audioMimeType: `${rawMimeClean} → audio/wav`,
            audioFileSize: `${(uploadBlob.size / 1024).toFixed(1)} KB (raw ${(rawBlob.size / 1024).toFixed(1)} KB)`,
            audioValidationStatus: `Valid (${decodedWav.durationSec.toFixed(2)}s, peak=${decodedWav.peak.toFixed(2)}, 16kHz WAV)`,
          });
        } else {
          // AudioContext could not decode codec in browser; verify non-trivial byte length and preserve exact MIME
          if (rawBlob.size < 1024) {
            patchDebug({ audioValidationStatus: `Invalid (${rawBlob.size} B, ${decodeErrorMsg})` });
            const fallbackStarted = startBrowserSpeechRecognitionFallback(
              activeLang,
              "Corrupted small blob"
            );
            if (!fallbackStarted) {
              throw new Error(
                "Recorded audio was incomplete or corrupted. Please hold/speak longer and try again."
              );
            }
            return;
          }
          patchDebug({
            audioValidationStatus: `Raw container (${rawBlob.size} B, server normalize)`,
          });
        }

        const audioBase64 = await blobToBase64(uploadBlob);
        if (!isValidBase64String(audioBase64)) {
          throw new Error("Base64 encoding validation failed for recorded audio.");
        }

        if (cooldownUntilRef.current > Date.now()) {
          const remaining = Math.max(1, Math.ceil((cooldownUntilRef.current - Date.now()) / 1000));
          const hindiWait = formatHindiCooldownMessage(remaining, false);
          setOrbState("error");
          setAudioLevel(0);
          setStatusDetail(hindiWait);
          patchDebug({ transcriptionResult: `Cooldown active (${remaining}s)` });
          return;
        }

        if (voiceApiInFlightRef.current) {
          setStatusDetail("पिछला वॉइस अनुरोध अभी चल रहा है, कृपया प्रतीक्षा करें...");
          return;
        }

        setStatusDetail("Transcribing your voice...");
        patchDebug({
          transcriptionResult: "Uploading validated audio...",
        });

        voiceApiInFlightRef.current = true;
        let transcribeData: {
          transcript?: string;
          model?: string;
          retryAfterSec?: number;
          hindiStatus?: string;
          code?: string;
          error?: string;
        } = {};
        let transcribeStatus = 0;
        let transcribeOk = false;
        const sttController = new AbortController();
        voiceApiAbortControllerRef.current = sttController;
        let sttTimedOut = false;
        const sttTimeoutHandle = window.setTimeout(() => {
          sttTimedOut = true;
          sttController.abort("timeout");
        }, 32000);
        try {
          const transcribeRes = await fetch("/api/zoya/transcribe", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            signal: sttController.signal,
            body: JSON.stringify({
              audioBase64,
              mimeType: uploadMime,
              language: activeLang,
            }),
          });
          transcribeStatus = transcribeRes.status;
          transcribeOk = transcribeRes.ok;
          transcribeData = await parseApiJson<typeof transcribeData>(transcribeRes);
        } catch (sttErr) {
          if (sttController.signal.aborted && !sttTimedOut) {
            return;
          }
          if (sttTimedOut) {
            notifyVoiceLockPreserved("Transcription timeout");
            throw new Error("आवाज़ समझने में समय लग रहा है (Timeout)। कृपया फिर से बोलकर प्रयास करें।");
          }
          if (
            sttErr instanceof TypeError ||
            (sttErr instanceof Error && /failed to fetch|networkerror|network request failed/i.test(sttErr.message))
          ) {
            notifyVoiceLockPreserved("Network unavailable");
            throw new Error(
              formatHindiNetworkErrorMessage(
                voiceSettingsRef.current.selectedVoiceId,
                voiceSettingsRef.current.voiceLocked
              )
            );
          }
          throw sttErr;
        } finally {
          window.clearTimeout(sttTimeoutHandle);
          if (voiceApiAbortControllerRef.current === sttController) {
            voiceApiAbortControllerRef.current = null;
          }
          voiceApiInFlightRef.current = false;
        }

        if (transcribeStatus === 429 || transcribeData.code === "RATE_LIMIT_429") {
          notifyVoiceLockPreserved("429 Rate Limit");
          startRateLimitCooldown(transcribeData.retryAfterSec);
          setOrbState("error");
          setAudioLevel(0);
          patchDebug({
            transcriptionResult: transcribeData.hindiStatus || "429 Rate Limit Cooldown",
            playbackStatus: "Cooldown",
          });
          return;
        }

        if (!transcribeOk) {
          throw new Error(
            transcribeData.hindiStatus ||
              `Transcription failed (HTTP ${transcribeStatus}): ${transcribeData.error || "Unknown error"}`
          );
        }

        resetRateLimitStreakOnSuccess();

        await handleRecognizedTranscript(
          transcribeData.transcript ?? "",
          activeLang,
          transcribeData.model ?? "Gemini STT"
        );
      } catch (err) {
        stopAudioMeter();
        const errMsg = err instanceof Error ? err.message : "Voice pipeline failed.";
        setOrbState("error");
        setStatusDetail(errMsg);
        setDebug((prev) => ({
          ...prev,
          geminiResponse: errMsg.startsWith("Gemini") ? errMsg : prev.geminiResponse,
          transcriptionResult:
            errMsg.startsWith("Transcription") || errMsg.startsWith("Recorded audio")
              ? errMsg
              : prev.transcriptionResult,
          playbackStatus: "Aborted due to error",
        }));
      }
    },
    [
      ensureUnlockedAudioContext,
      handleRecognizedTranscript,
      notifyVoiceLockPreserved,
      patchDebug,
      resetRateLimitStreakOnSuccess,
      startBrowserSpeechRecognitionFallback,
      startRateLimitCooldown,
      stopAudioMeter,
    ]
  );

  const startListening = useCallback(async () => {
    stopBufferPlayback(false);
    setPlaybackState("idle");

    if (!navigator.mediaDevices?.getUserMedia || typeof MediaRecorder === "undefined") {
      const started = startBrowserSpeechRecognitionFallback(
        language,
        "MediaRecorder unavailable"
      );
      if (!started) {
        const msg = "Microphone recording and SpeechRecognition are unavailable in this browser.";
        setOrbState("error");
        setStatusDetail(msg);
        patchDebug({ micStatus: "Unsupported", recordingStatus: `Error: ${msg}` });
      }
      return;
    }

    try {
      patchDebug({
        micStatus: "Requesting microphone stream...",
        recordingStatus: "Initializing",
        audioMimeType: "Detecting...",
        audioFileSize: "0 B",
        audioValidationStatus: "Pending",
      });

      const stream = await navigator.mediaDevices.getUserMedia({
        audio: {
          echoCancellation: true,
          noiseSuppression: true,
          autoGainControl: true,
        },
      });
      mediaStreamRef.current = stream;
      patchDebug({ micStatus: "Active (Permission Granted)" });

      const ctx = await ensureUnlockedAudioContext(false);
      const source = ctx.createMediaStreamSource(stream);
      micSourceRef.current = source;
      const analyser = ctx.createAnalyser();
      analyser.fftSize = 256;
      source.connect(analyser);
      const freqData = new Uint8Array(analyser.frequencyBinCount);

      const updateMeter = () => {
        if (!mediaStreamRef.current) return;
        analyser.getByteFrequencyData(freqData);
        let sum = 0;
        for (let i = 0; i < freqData.length; i++) {
          sum += freqData[i];
        }
        const avg = sum / freqData.length / 110;
        setAudioLevel(Math.min(1, avg));
        meterFrameRef.current = requestAnimationFrame(updateMeter);
      };
      meterFrameRef.current = requestAnimationFrame(updateMeter);

      const mimeType = pickSupportedRecorderMimeType();
      const recorder = mimeType
        ? new MediaRecorder(stream, { mimeType })
        : new MediaRecorder(stream);
      chunksRef.current = [];

      recorder.ondataavailable = (ev) => {
        if (ev.data && ev.data.size > 0) {
          chunksRef.current.push(ev.data);
        }
      };

      recorder.onerror = () => {
        stopMicrophoneStream();
        const fallbackStarted = startBrowserSpeechRecognitionFallback(
          language,
          "MediaRecorder error"
        );
        if (!fallbackStarted) {
          const errMsg = "Microphone recorder encountered an error and SpeechRecognition is unavailable.";
          setOrbState("error");
          setStatusDetail(errMsg);
          patchDebug({ recordingStatus: `Error: ${errMsg}` });
        }
      };

      const capturedLang = language;
      recorder.onstop = () => {
        stopMicrophoneStream();
        const actualMime = (recorder.mimeType || mimeType || chunksRef.current[0]?.type || "audio/webm").trim();
        const blob = new Blob(chunksRef.current, { type: actualMime });
        chunksRef.current = [];
        void processRecordedAudio(blob, actualMime, capturedLang);
      };

      const audioTrack = stream.getAudioTracks()[0];
      if (audioTrack) {
        audioTrack.onended = () => {
          if (mediaRecorderRef.current && mediaRecorderRef.current.state === "recording") {
            mediaRecorderRef.current.stop();
          }
        };
      }

      mediaRecorderRef.current = recorder;
      // Record a single intact container without 250ms fragmentation so headers & frames are never malformed
      recorder.start();
      const activeMime = recorder.mimeType || mimeType || "browser default";
      setOrbState("listening");
      setStatusDetail("Listening... Tap button when finished speaking");
      patchDebug({
        recordingStatus: "Recording active",
        audioMimeType: activeMime,
        playbackStatus: "Idle",
      });
    } catch (err) {
      stopMicrophoneStream();
      const isDenied = err instanceof Error && err.name === "NotAllowedError";
      if (!isDenied && startBrowserSpeechRecognitionFallback(language, "Mic capture error")) {
        return;
      }
      const errMsg = isDenied
        ? "Microphone permission denied. Allow mic access in browser settings."
        : err instanceof Error
          ? `Microphone error: ${err.message}`
          : "Microphone unavailable.";
      setOrbState("error");
      setStatusDetail(errMsg);
      patchDebug({
        micStatus: err instanceof Error ? err.name : "Denied",
        recordingStatus: `Failed: ${errMsg}`,
      });
    }
  }, [
    ensureUnlockedAudioContext,
    language,
    patchDebug,
    processRecordedAudio,
    startBrowserSpeechRecognitionFallback,
    stopBufferPlayback,
    stopMicrophoneStream,
  ]);

  startListeningRef.current = startListening;

  const handleMicTap = () => {
    void ensureUnlockedAudioContext(true);
    autoListenAfterSpeechRef.current = false;

    if (orbState === "listening") {
      if (speechRecognitionRef.current) {
        try {
          speechRecognitionRef.current.stop();
        } catch {
          // Ignore stop errors
        }
        return;
      }
      const recorder = mediaRecorderRef.current;
      if (recorder && recorder.state === "recording") {
        patchDebug({ recordingStatus: "Finalizing audio..." });
        setStatusDetail("Processing recording...");
        recorder.stop();
      } else {
        stopMicrophoneStream();
        const fallbackType = (recorder?.mimeType || chunksRef.current[0]?.type || "audio/webm").trim();
        const blob = new Blob(chunksRef.current, { type: fallbackType });
        chunksRef.current = [];
        void processRecordedAudio(blob, fallbackType, language);
      }
      return;
    }
    if (orbState === "thinking") {
      return;
    }
    if (orbState === "speaking") {
      stopBufferPlayback(false);
      setPlaybackState("stopped");
      void startListening();
      return;
    }
    void startListening();
  };

  const handlePlayPause = async () => {
    await ensureUnlockedAudioContext();

    if (playbackState === "playing") {
      if (audioBufferRef.current && audioCtxRef.current && bufferSourceRef.current) {
        const elapsed =
          (audioCtxRef.current.currentTime - playbackStartTimeRef.current) *
          voiceSettingsRef.current.speed;
        playbackOffsetRef.current = Math.max(0, elapsed);
        stopBufferPlayback(true);
        setPlaybackState("paused");
        setOrbState("idle");
        setStatusDetail("Playback paused");
        patchDebug({ playbackStatus: `Paused at ${elapsed.toFixed(1)}s` });
        return;
      }
      if (fallbackAudioElRef.current && !fallbackAudioElRef.current.paused) {
        fallbackAudioElRef.current.pause();
        stopAudioMeter();
        setPlaybackState("paused");
        setOrbState("idle");
        setStatusDetail("Playback paused");
        patchDebug({ playbackStatus: "Paused" });
        return;
      }
      if (typeof window !== "undefined" && "speechSynthesis" in window) {
        window.speechSynthesis.cancel();
        setIsTestingVoice(false);
        setPlaybackState("stopped");
        setOrbState("idle");
        setStatusDetail("Playback stopped");
        patchDebug({ playbackStatus: "Stopped" });
      }
      return;
    }

    if (playbackState === "paused") {
      if (audioBufferRef.current) {
        await startDecodedBufferPlayback(playbackOffsetRef.current);
        return;
      }
      if (fallbackAudioElRef.current) {
        fallbackAudioElRef.current.playbackRate = voiceSettingsRef.current.speed;
        await fallbackAudioElRef.current.play();
        return;
      }
    }

    await handleReplay();
  };

  const handleReplay = async () => {
    await ensureUnlockedAudioContext();
    autoListenAfterSpeechRef.current = false;
    if (!hasPlayableReply) return;

    if (audioBufferRef.current) {
      await startDecodedBufferPlayback(0);
      return;
    }
    if (lastAudioPayloadRef.current) {
      await playHtmlAudioFallback(
        lastAudioPayloadRef.current.base64,
        lastAudioPayloadRef.current.mimeType,
        assistantReply,
        language
      );
      return;
    }
    await synthesizeAndPlayVoice(assistantReply, language);
  };

  const handleStopAudio = () => {
    autoListenAfterSpeechRef.current = false;
    ttsAbortControllerRef.current?.abort("cancelled_by_user");
    ttsAbortControllerRef.current = null;
    ttsInFlightRef.current = false;
    stopBufferPlayback(false);
    setIsTestingVoice(false);
    setPlaybackState("stopped");
    setOrbState("idle");
    setStatusDetail("Playback stopped · Tap mic to speak");
    patchDebug({ playbackStatus: "Stopped by user" });
  };

  const handleTestVoice = async () => {
    try {
      await ensureUnlockedAudioContext(true);
    } catch {
      // Safe guard if AudioContext unlock throws
    }
    autoListenAfterSpeechRef.current = false;
    if (isTestingVoice && orbState === "speaking") {
      handleStopAudio();
      return;
    }
    const previewText =
      LANGUAGE_OPTIONS.find((opt) => opt.id === language)?.preview ??
      LANGUAGE_OPTIONS[0].preview;
    setIsTestingVoice(true);
    await synthesizeAndPlayVoice(previewText, language);
  };

  const handleEmergencyUnlockVoice = () => {
    autoListenAfterSpeechRef.current = false;
    ttsAbortControllerRef.current?.abort("cancelled_by_user");
    ttsAbortControllerRef.current = null;
    ttsInFlightRef.current = false;
    stopBufferPlayback(false);
    setIsTestingVoice(false);
    setPlaybackState("idle");
    setOrbState("idle");
    setVoiceSettings((prev) => emergencyUnlockVoiceSettings(prev));
    setVoiceFallbackNotice(
      "इमरजेंसी वॉइस अनलॉक सक्रिय: Voice Lock हटाया गया और Auto Voice Fallback चालू किया गया।"
    );
    setStatusDetail("Voice Lock unlocked · You can switch or test any voice now.");
    patchDebug({ ttsStatus: "Emergency Unlocked", playbackStatus: "Idle" });
  };

  const handleSwitchVoice = (nextVoiceId: string, nextEngine?: VoiceEngineKind) => {
    // Allow switching voices cleanly even if previous voice failed or timed out
    ttsAbortControllerRef.current?.abort("cancelled_by_user");
    ttsAbortControllerRef.current = null;
    ttsInFlightRef.current = false;
    stopBufferPlayback(false);
    setIsTestingVoice(false);
    audioBufferRef.current = null;
    lastAudioPayloadRef.current = null;
    setVoiceFallbackNotice(null);
    setPlaybackState("idle");
    setOrbState((prev) => (prev === "error" || prev === "speaking" ? "idle" : prev));
    const resolvedEngine: VoiceEngineKind =
      nextEngine ?? (nextVoiceId.startsWith("browser:") ? "browser" : "gemini");
    setVoiceSettings((prev) => ({
      ...prev,
      selectedEngine: resolvedEngine,
      selectedVoiceId: nextVoiceId,
    }));
    setStatusDetail(`Selected voice: ${nextVoiceId.replace(/^(gemini|browser):/, "")}`);
  };

  const handleResetVoiceSettings = () => {
    autoListenAfterSpeechRef.current = false;
    ttsAbortControllerRef.current?.abort("cancelled_by_user");
    ttsAbortControllerRef.current = null;
    stopBufferPlayback(false);
    pendingAutoRetryRef.current = null;
    ttsInFlightRef.current = false;
    setIsTestingVoice(false);
    setVoiceSettings(resetVoiceEngineSettings(DEFAULT_VOICE_SETTINGS));
    setVoiceFallbackNotice(null);
    audioBufferRef.current = null;
    lastAudioPayloadRef.current = null;
    setPlaybackState("idle");
    setOrbState("idle");
    setStatusDetail(
      cooldownUntilRef.current > Date.now()
        ? formatHindiCooldownMessage(Math.ceil((cooldownUntilRef.current - Date.now()) / 1000), true)
        : "Voice Engine reset · Auto Fallback ON · Default Kore Ready"
    );
    patchDebug({ ttsStatus: "Engine Reset", playbackStatus: "Idle" });
  };

  const handleReset = () => {
    autoListenAfterSpeechRef.current = false;
    pendingAutoRetryRef.current = null;
    voiceApiAbortControllerRef.current?.abort("cancelled_by_user");
    voiceApiAbortControllerRef.current = null;
    ttsAbortControllerRef.current?.abort("cancelled_by_user");
    ttsAbortControllerRef.current = null;
    voiceApiInFlightRef.current = false;
    ttsInFlightRef.current = false;
    try {
      speechRecognitionRef.current?.abort();
    } catch {
      // Ignore abort errors
    }
    speechRecognitionRef.current = null;
    if (mediaRecorderRef.current && mediaRecorderRef.current.state === "recording") {
      mediaRecorderRef.current.onstop = null;
      mediaRecorderRef.current.stop();
    }
    stopMicrophoneStream();
    stopBufferPlayback(false);
    setIsTestingVoice(false);
    setIsWakeGreeting(false);
    setExpression("happy");
    setPendingMemory(null);
    setCompanionAction(null);
    setCodeSnippet(null);
    audioBufferRef.current = null;
    lastAudioPayloadRef.current = null;
    historyRef.current = [];
    setUserTranscript("");
    setAssistantReply(buildCompanionWelcomeLine(companionMemory));
    setHasPlayableReply(false);
    setPlaybackState("idle");
    setOrbState("idle");
    setStatusDetail(
      cooldownUntilRef.current > Date.now()
        ? formatHindiCooldownMessage(Math.ceil((cooldownUntilRef.current - Date.now()) / 1000), true)
        : "Tap the microphone to speak"
    );
    patchDebug({
      recordingStatus: "Idle",
      audioMimeType: "None",
      audioFileSize: "0 B",
      audioValidationStatus: "Pending",
      transcriptionResult: "Cleared",
      geminiResponse: "Cleared",
      ttsStatus: "Idle",
      playbackStatus: "Idle",
    });
  };

  const handleTriggerQuickCompanionPrompt = async (promptText: string) => {
    if (orbState === "thinking" || orbState === "listening") return;
    await ensureUnlockedAudioContext(true);
    setOrbState("thinking");
    setAudioLevel(0.25);
    try {
      await handleRecognizedTranscript(promptText, language, "Companion Quick Prompt");
    } catch (err) {
      const msg = err instanceof Error ? err.message : "Could not reach Zoya.";
      setOrbState("error");
      setStatusDetail(msg);
      patchDebug({ geminiResponse: msg, playbackStatus: "Failed" });
    }
  };

  const handleSaveMemoryNote = (factText: string) => {
    const clean = factText.trim().slice(0, 140);
    if (!clean) return;
    setCompanionMemory((prev) => ({
      ...prev,
      memoryEnabled: true,
      notes: [clean, ...prev.notes.filter((n) => n !== clean)].slice(0, 8),
    }));
    setPendingMemory(null);
    setStatusDetail("Saved to your companion memory.");
  };

  const handleRemoveMemoryNote = (idx: number) => {
    setCompanionMemory((prev) => ({
      ...prev,
      notes: prev.notes.filter((_, i) => i !== idx),
    }));
  };

  const handleClearCompanionMemory = () => {
    setCompanionMemory((prev) => ({
      ...prev,
      favoriteMusic: "",
      codingFocus: "",
      notes: [],
    }));
    setPendingMemory(null);
    setStatusDetail("Companion memories cleared.");
  };

  return (
    <div
      className={
        activeTab === "voice"
          ? "relative h-[100dvh] w-full overflow-hidden bg-[#07080D] text-slate-100"
          : "min-h-screen bg-[#07080D] text-slate-100 flex flex-col"
      }
    >
      {/* Full-Screen Edge-to-Edge Anime Avatar in Voice Studio */}
      {activeTab === "voice" && (
        <>
          <ZoyaOrb
            state={orbState}
            audioLevel={audioLevel}
            isWakeGreeting={isWakeGreeting}
            expression={expression}
          />
          <div
            className="pointer-events-none absolute inset-x-0 top-0 z-10 h-28 bg-gradient-to-b from-[#05070D]/50 via-[#05070D]/15 to-transparent"
            aria-hidden="true"
          />
          <div
            className="pointer-events-none absolute inset-x-0 bottom-0 z-10 h-56 bg-gradient-to-t from-[#05070D]/75 via-[#05070D]/30 to-transparent"
            aria-hidden="true"
          />
        </>
      )}

      {/* Top Bar Contract: 3 zones separated by gap-8 */}
      <header
        className={
          activeTab === "voice"
            ? "absolute inset-x-0 top-0 z-30 border-b border-white/10 bg-[#07080D]/30 backdrop-blur-md"
            : "sticky top-0 z-30 border-b border-slate-800/80 bg-[#07080D]/90 backdrop-blur-md"
        }
      >
        <div className="mx-auto flex max-w-6xl items-center justify-between gap-4 sm:gap-8 px-4 sm:px-6 py-3">
          <a
            href="#voice"
            onClick={(e) => {
              e.preventDefault();
              setActiveTab("voice");
            }}
            className="font-display text-lg font-bold tracking-tight text-slate-50 whitespace-nowrap shrink-0"
          >
            ZOYA AI
          </a>

          <nav className="flex items-center gap-4 sm:gap-6 text-xs sm:text-sm font-medium text-slate-200">
            <button
              onClick={() => setActiveTab("voice")}
              className={`min-h-[40px] whitespace-nowrap shrink-0 transition-colors ${
                activeTab === "voice"
                  ? "text-white underline decoration-violet-400 decoration-2 underline-offset-8"
                  : "text-slate-300 hover:text-white"
              }`}
            >
              Voice Studio
            </button>
            <button
              onClick={() => setActiveTab("source")}
              className={`min-h-[40px] whitespace-nowrap shrink-0 transition-colors ${
                activeTab === "source"
                  ? "text-white underline decoration-violet-400 decoration-2 underline-offset-8"
                  : "text-slate-300 hover:text-white"
              }`}
            >
              Android Source
            </button>
            <button
              onClick={() => setActiveTab("apk")}
              className={`min-h-[40px] whitespace-nowrap shrink-0 transition-colors ${
                activeTab === "apk"
                  ? "text-white underline decoration-violet-400 decoration-2 underline-offset-8"
                  : "text-slate-300 hover:text-white"
              }`}
            >
              APK &amp; CI/CD
            </button>
          </nav>

          <div className="shrink-0">
            <button
              onClick={handleReset}
              className="flex min-h-[40px] items-center gap-2 rounded-xl border border-white/15 bg-[#07080D]/55 px-3.5 py-2 text-xs font-medium text-slate-100 backdrop-blur-md transition-colors hover:bg-[#11131D]/80 whitespace-nowrap shrink-0"
            >
              <RotateCcw className="h-3.5 w-3.5 text-slate-300" />
              <span className="hidden sm:inline">Reset Session</span>
              <span className="sm:hidden">Reset</span>
            </button>
          </div>
        </div>
      </header>

      {activeTab === "voice" ? (
        <main className="pointer-events-none absolute inset-0 z-20 flex flex-col justify-between pt-20 pb-4 px-4 sm:px-6">
          {/* Top Transparent Live Status Metadata */}
          <div className="mx-auto flex w-full max-w-2xl items-center justify-between gap-4">
            <div className="space-y-0.5 drop-shadow">
              <p
                className={`font-display text-sm font-semibold tracking-wide ${
                  orbState === "listening"
                    ? "text-sky-300"
                    : orbState === "thinking"
                      ? "text-blue-300"
                      : orbState === "speaking"
                        ? "text-violet-300"
                        : orbState === "error"
                          ? "text-rose-300"
                          : "text-white"
                }`}
              >
                {orbState === "idle"
                  ? "Ready"
                  : orbState === "listening"
                    ? "Listening"
                    : orbState === "thinking"
                      ? "Thinking"
                      : orbState === "speaking"
                        ? "Speaking"
                        : "Error"}
                <span className="mx-2 text-white/50" aria-hidden="true">
                  ·
                </span>
                <span className="text-xs font-medium text-white/80 capitalize">
                  {expression} mood
                </span>
                <span className="mx-2 text-white/50" aria-hidden="true">
                  ·
                </span>
                <span className="text-xs font-medium text-white/80">
                  {LANGUAGE_OPTIONS.find((l) => l.id === language)?.label}
                </span>
              </p>
              <p
                className={`text-xs ${
                  orbState === "error" ? "text-rose-200" : "text-white/80"
                }`}
              >
                {statusDetail}
              </p>
            </div>
          </div>

          {/* Bottom Floating Overlays + 5 Transparent Action Buttons */}
          <div className="pointer-events-auto mx-auto flex w-full max-w-2xl flex-col gap-3">
            {/* Optional Transparent Floating Settings Sheet */}
            {settingsOpen && (
              <div className="max-h-[54dvh] overflow-y-auto rounded-2xl border border-white/20 bg-[#07080D]/80 p-4 backdrop-blur-xl space-y-4">
                <div className="flex items-center justify-between gap-2">
                  <span className="text-xs font-semibold text-white">ZOYA Settings</span>
                  <div className="flex flex-wrap items-center gap-1.5">
                    <button
                      onClick={() => setCompanionOpen((v) => !v)}
                      className={`flex min-h-[36px] items-center gap-1.5 rounded-lg px-2.5 py-1 text-xs font-medium transition-colors ${
                        companionOpen
                          ? "bg-violet-500/30 text-white"
                          : "bg-white/10 text-slate-200 hover:bg-white/15"
                      }`}
                    >
                      <HeartHandshake className="h-3.5 w-3.5" />
                      <span>Memory</span>
                    </button>
                    <button
                      onClick={() => setVoiceSettingsOpen((v) => !v)}
                      className={`flex min-h-[36px] items-center gap-1.5 rounded-lg px-2.5 py-1 text-xs font-medium transition-colors ${
                        voiceSettingsOpen
                          ? "bg-violet-500/30 text-white"
                          : "bg-white/10 text-slate-200 hover:bg-white/15"
                      }`}
                    >
                      <SlidersHorizontal className="h-3.5 w-3.5" />
                      <span>Voice</span>
                    </button>
                    <button
                      onClick={() => setDebugMode((v) => !v)}
                      className={`flex min-h-[36px] items-center gap-1.5 rounded-lg px-2.5 py-1 text-xs font-medium transition-colors ${
                        debugMode
                          ? "bg-sky-500/30 text-white"
                          : "bg-white/10 text-slate-200 hover:bg-white/15"
                      }`}
                    >
                      <Bug className="h-3.5 w-3.5" />
                      <span>Debug</span>
                    </button>
                    <button
                      onClick={() => setSettingsOpen(false)}
                      aria-label="Close settings"
                      className="flex min-h-[36px] min-w-[36px] items-center justify-center rounded-lg bg-white/10 text-slate-200 hover:bg-white/20"
                    >
                      <X className="h-4 w-4" />
                    </button>
                  </div>
                </div>

                {/* Language Mode Selector */}
                <div className="grid grid-cols-3 gap-1.5">
                  {LANGUAGE_OPTIONS.map((opt) => (
                    <button
                      key={opt.id}
                      onClick={() => setLanguage(opt.id)}
                      className={`min-h-[38px] rounded-xl border px-2 py-1.5 text-xs font-medium transition-colors ${
                        language === opt.id
                          ? "border-violet-400/70 bg-violet-600/35 text-white"
                          : "border-white/15 bg-white/5 text-slate-300 hover:text-white"
                      }`}
                    >
                      {opt.label}
                    </button>
                  ))}
                </div>

                {companionOpen && (
                  <div className="space-y-3 border-t border-white/10 pt-3">
                    <div className="flex items-center justify-between gap-2">
                      <span className="text-xs font-semibold text-violet-200">
                        Companion Memory &amp; Wake Settings
                      </span>
                      <button
                        onClick={handleClearCompanionMemory}
                        className="flex min-h-[34px] items-center gap-1.5 rounded-lg border border-white/15 bg-white/5 px-2.5 py-1 text-xs font-medium text-slate-200 hover:bg-white/10"
                      >
                        <Trash2 className="h-3.5 w-3.5" />
                        <span>Clear Memory</span>
                      </button>
                    </div>

                    <div className="space-y-2">
                      <label className="flex min-h-[42px] cursor-pointer items-center justify-between gap-3 rounded-xl border border-white/15 bg-white/5 px-3 py-2">
                        <div>
                          <p className="text-xs font-medium text-white">Allow Preference Memory</p>
                          <p className="text-[11px] text-slate-300">
                            Save preferences only with your permission
                          </p>
                        </div>
                        <input
                          type="checkbox"
                          checked={companionMemory.memoryEnabled}
                          onChange={(e) =>
                            setCompanionMemory((prev) => ({
                              ...prev,
                              memoryEnabled: e.target.checked,
                            }))
                          }
                          className="h-4 w-4 accent-violet-500"
                        />
                      </label>

                      <label className="flex min-h-[42px] cursor-pointer items-center justify-between gap-3 rounded-xl border border-white/15 bg-white/5 px-3 py-2">
                        <div>
                          <p className="text-xs font-medium text-white">Wake-up Greeting</p>
                          <p className="text-[11px] text-slate-300">
                            Respond to &ldquo;Hello Zoya&rdquo;, &ldquo;Hey Zoya&rdquo;, or &ldquo;Hi Zoya&rdquo;
                          </p>
                        </div>
                        <input
                          type="checkbox"
                          checked={companionMemory.wakeGreetingEnabled}
                          onChange={(e) =>
                            setCompanionMemory((prev) => ({
                              ...prev,
                              wakeGreetingEnabled: e.target.checked,
                            }))
                          }
                          className="h-4 w-4 accent-sky-400"
                        />
                      </label>
                    </div>

                    <div className="grid gap-2.5 sm:grid-cols-3">
                      <input
                        type="text"
                        value={companionMemory.userName}
                        onChange={(e) =>
                          setCompanionMemory((prev) => ({
                            ...prev,
                            userName: e.target.value.slice(0, 48),
                          }))
                        }
                        placeholder="Preferred name"
                        aria-label="Preferred Name"
                        className="w-full rounded-xl border border-white/15 bg-white/5 px-3 py-2 text-xs text-white focus:border-violet-400 focus:outline-none"
                      />
                      <input
                        type="text"
                        value={companionMemory.favoriteMusic}
                        onChange={(e) =>
                          setCompanionMemory((prev) => ({
                            ...prev,
                            favoriteMusic: e.target.value.slice(0, 80),
                          }))
                        }
                        placeholder="Music vibe"
                        aria-label="Music Vibe"
                        className="w-full rounded-xl border border-white/15 bg-white/5 px-3 py-2 text-xs text-white focus:border-violet-400 focus:outline-none"
                      />
                      <input
                        type="text"
                        value={companionMemory.codingFocus}
                        onChange={(e) =>
                          setCompanionMemory((prev) => ({
                            ...prev,
                            codingFocus: e.target.value.slice(0, 80),
                          }))
                        }
                        placeholder="Coding focus"
                        aria-label="Coding Focus"
                        className="w-full rounded-xl border border-white/15 bg-white/5 px-3 py-2 text-xs text-white focus:border-violet-400 focus:outline-none"
                      />
                    </div>

                    <div className="space-y-2">
                      <div className="flex gap-2">
                        <input
                          type="text"
                          value={newMemoryDraft}
                          onChange={(e) => setNewMemoryDraft(e.target.value.slice(0, 140))}
                          placeholder="Add preference note..."
                          className="flex-1 rounded-xl border border-white/15 bg-white/5 px-3 py-2 text-xs text-white focus:border-violet-400 focus:outline-none"
                        />
                        <button
                          onClick={() => {
                            handleSaveMemoryNote(newMemoryDraft);
                            setNewMemoryDraft("");
                          }}
                          disabled={!newMemoryDraft.trim()}
                          className="min-h-[38px] rounded-xl bg-violet-600/45 px-3.5 py-2 text-xs font-medium text-white hover:bg-violet-600/60 disabled:opacity-40"
                        >
                          Save
                        </button>
                      </div>
                      {companionMemory.notes.length > 0 && (
                        <ul className="space-y-1.5">
                          {companionMemory.notes.map((note, idx) => (
                            <li
                              key={`${note}-${idx}`}
                              className="flex items-center justify-between gap-2 rounded-xl border border-white/15 bg-white/5 px-3 py-1.5 text-xs text-slate-100"
                            >
                              <span className="break-words">{note}</span>
                              <button
                                onClick={() => handleRemoveMemoryNote(idx)}
                                aria-label="Forget preference"
                                className="min-h-[30px] min-w-[30px] flex items-center justify-center rounded-lg text-slate-300 hover:bg-white/10 hover:text-rose-300"
                              >
                                <Trash2 className="h-3.5 w-3.5" />
                              </button>
                            </li>
                          ))}
                        </ul>
                      )}
                    </div>
                  </div>
                )}

                {voiceSettingsOpen && (
                  <div className="space-y-3 border-t border-white/10 pt-3">
                    <div className="flex items-center justify-between gap-2">
                      <div>
                        <span className="text-xs font-semibold text-violet-200">
                          Voice Engine &amp; Recovery Settings
                        </span>
                        <p className="text-[10px] text-slate-300">
                          {voiceSettings.selectedEngine === "gemini"
                            ? "Gemini Neural TTS"
                            : "Device Fallback TTS"} ·{" "}
                          {voiceSettings.voiceLocked ? "Voice Lock ON (Permanent)" : "Unlocked"} ·{" "}
                          {voiceSettings.autoVoiceFallback ? "Auto Fallback ON" : "Auto Fallback OFF"}
                        </p>
                      </div>
                      <button
                        type="button"
                        onClick={handleResetVoiceSettings}
                        className="flex min-h-[32px] items-center gap-1.5 rounded-lg border border-cyan-400/35 bg-cyan-500/10 px-2.5 py-1 text-xs font-medium text-cyan-200 hover:bg-cyan-500/20"
                      >
                        <RotateCcw className="h-3 w-3" />
                        <span>Reset Voice Engine</span>
                      </button>
                    </div>

                    {cooldownRemainingSec > 0 && cooldownStatusMessage && (
                      <div className="rounded-xl border border-amber-400/50 bg-amber-500/15 px-3 py-2 text-[11px] text-amber-100">
                        <div className="font-semibold">
                          Gemini 429 Cooldown · {cooldownRemainingSec}s
                        </div>
                        <div>{cooldownStatusMessage}</div>
                      </div>
                    )}

                    <div className="grid gap-2 sm:grid-cols-2">
                      <label className="flex items-center justify-between gap-2 rounded-xl border border-white/10 bg-white/5 px-3 py-2">
                        <div>
                          <p className="text-xs font-medium text-white">Auto Voice Fallback</p>
                          <p className="text-[10px] text-slate-300">
                            Temporary fallback on error/429 (keeps locked preference)
                          </p>
                        </div>
                        <input
                          type="checkbox"
                          checked={voiceSettings.autoVoiceFallback}
                          onChange={(e) =>
                            setVoiceSettings((prev) => ({
                              ...prev,
                              autoVoiceFallback: e.target.checked,
                            }))
                          }
                          className="h-4 w-4 accent-cyan-400"
                        />
                      </label>

                      <label className="flex items-center justify-between gap-2 rounded-xl border border-white/10 bg-white/5 px-3 py-2">
                        <div>
                          <p className="text-xs font-medium text-white">Voice Lock</p>
                          <p className="text-[10px] text-slate-300">
                            Keeps selected female voice permanently locked until turned off
                          </p>
                        </div>
                        <input
                          type="checkbox"
                          checked={voiceSettings.voiceLocked}
                          onChange={(e) =>
                            setVoiceSettings((prev) => ({
                              ...prev,
                              voiceLocked: e.target.checked,
                            }))
                          }
                          className="h-4 w-4 accent-violet-500"
                        />
                      </label>
                    </div>

                    {voiceFallbackNotice && (
                      <div className="rounded-xl border border-amber-400/40 bg-amber-500/10 px-3 py-2 text-[11px] text-amber-200">
                        {voiceFallbackNotice}
                      </div>
                    )}

                    <div className="grid grid-cols-2 gap-2">
                      <button
                        type="button"
                        onClick={() => {
                          const nextId = voiceSettings.selectedVoiceId.startsWith("gemini:")
                            ? voiceSettings.selectedVoiceId
                            : "gemini:Kore";
                          handleSwitchVoice(nextId, "gemini");
                        }}
                        className={`rounded-xl border px-3 py-2 text-left text-xs transition ${
                          voiceSettings.selectedEngine === "gemini"
                            ? "border-cyan-400/60 bg-violet-600/35 text-white"
                            : "border-white/15 bg-white/5 text-slate-300 hover:bg-white/10"
                        }`}
                      >
                        <div className="font-semibold">Gemini Female TTS</div>
                        <div className="text-[10px] text-slate-300">Kore / Zephyr Neural HD</div>
                      </button>
                      <button
                        type="button"
                        onClick={() => {
                          const firstBrowser = browserVoices[0]?.id ?? "browser:auto";
                          const nextId = voiceSettings.selectedVoiceId.startsWith("browser:")
                            ? voiceSettings.selectedVoiceId
                            : firstBrowser;
                          handleSwitchVoice(nextId, "browser");
                        }}
                        className={`rounded-xl border px-3 py-2 text-left text-xs transition ${
                          voiceSettings.selectedEngine === "browser"
                            ? "border-cyan-400/60 bg-violet-600/35 text-white"
                            : "border-white/15 bg-white/5 text-slate-300 hover:bg-white/10"
                        }`}
                      >
                        <div className="font-semibold">Device Fallback TTS</div>
                        <div className="text-[10px] text-slate-300">Instant Offline Voice</div>
                      </button>
                    </div>

                    <div className="space-y-1">
                      <label htmlFor="zoya-voice-select" className="text-[11px] font-medium text-slate-300">
                        Preferred Voice (Always Preserved)
                      </label>
                      <select
                        id="zoya-voice-select"
                        value={voiceSettings.selectedVoiceId}
                        onChange={(e) => handleSwitchVoice(e.target.value)}
                        className="w-full rounded-xl border border-white/15 bg-[#0B0E17] px-3 py-2 text-xs text-white focus:border-violet-400 focus:outline-none"
                      >
                        {(voiceSettings.selectedEngine === "gemini"
                          ? GEMINI_FEMALE_VOICES
                          : browserVoices.length > 0
                            ? browserVoices
                            : [{ id: "browser:auto", label: "Default Device Female Voice", detail: "Browser TTS" }]
                        ).map((v) => (
                          <option key={v.id} value={v.id}>
                            {v.label} — {v.detail}
                          </option>
                        ))}
                      </select>
                    </div>

                    <div className="grid gap-2 sm:grid-cols-2">
                      <div className="space-y-1">
                        <label htmlFor="zoya-fallback-engine" className="text-[11px] font-medium text-slate-300">
                          Fallback TTS Engine
                        </label>
                        <select
                          id="zoya-fallback-engine"
                          value={voiceSettings.fallbackEngine}
                          onChange={(e) =>
                            setVoiceSettings((prev) => ({
                              ...prev,
                              fallbackEngine: e.target.value === "none" ? "none" : "browser",
                            }))
                          }
                          className="w-full rounded-xl border border-white/15 bg-[#0B0E17] px-3 py-2 text-xs text-white focus:border-violet-400 focus:outline-none"
                        >
                          <option value="browser">Browser / Device Female TTS</option>
                          <option value="none">Disabled (No Fallback Engine)</option>
                        </select>
                      </div>
                      <div className="space-y-1">
                        <label htmlFor="zoya-fallback-voice" className="text-[11px] font-medium text-slate-300">
                          Fallback Voice
                        </label>
                        <select
                          id="zoya-fallback-voice"
                          value={voiceSettings.fallbackVoiceId}
                          onChange={(e) =>
                            setVoiceSettings((prev) => ({
                              ...prev,
                              fallbackVoiceId: e.target.value,
                            }))
                          }
                          disabled={voiceSettings.fallbackEngine === "none"}
                          className="w-full rounded-xl border border-white/15 bg-[#0B0E17] px-3 py-2 text-xs text-white focus:border-violet-400 focus:outline-none disabled:opacity-50"
                        >
                          <option value="auto">Auto (Best Indian Female Device Voice)</option>
                          {browserVoices.map((v) => (
                            <option key={v.id} value={v.id}>
                              {v.label}
                            </option>
                          ))}
                        </select>
                      </div>
                    </div>

                    <div className="grid gap-3 sm:grid-cols-2">
                      <div>
                        <div className="flex justify-between text-xs text-slate-300">
                          <span>Speech Speed</span>
                          <span className="font-mono">{voiceSettings.speed.toFixed(2)}x</span>
                        </div>
                        <input
                          type="range"
                          min={0.7}
                          max={1.25}
                          step={0.02}
                          value={voiceSettings.speed}
                          onChange={(e) =>
                            setVoiceSettings((prev) => ({
                              ...prev,
                              speed: Number(e.target.value),
                            }))
                          }
                          className="w-full accent-violet-500"
                        />
                      </div>
                      <div>
                        <div className="flex justify-between text-xs text-slate-300">
                          <span>Voice Pitch</span>
                          <span className="font-mono">{voiceSettings.pitch.toFixed(2)}</span>
                        </div>
                        <input
                          type="range"
                          min={0.85}
                          max={1.3}
                          step={0.01}
                          value={voiceSettings.pitch}
                          onChange={(e) =>
                            setVoiceSettings((prev) => ({
                              ...prev,
                              pitch: Number(e.target.value),
                            }))
                          }
                          className="w-full accent-sky-400"
                        />
                      </div>
                    </div>

                    <div className="flex flex-wrap items-center gap-2">
                      <button
                        type="button"
                        onClick={() => void handleTestVoice()}
                        className="flex min-h-[38px] items-center gap-1.5 rounded-xl bg-violet-600/45 px-3.5 py-2 text-xs font-medium text-white hover:bg-violet-600/60"
                      >
                        {isTestingVoice && orbState === "speaking" ? (
                          <>
                            <Square className="h-3.5 w-3.5" />
                            <span>Stop Test</span>
                          </>
                        ) : (
                          <>
                            <Play className="h-3.5 w-3.5" />
                            <span>Test Voice</span>
                          </>
                        )}
                      </button>
                      <button
                        type="button"
                        onClick={handleEmergencyUnlockVoice}
                        className="flex min-h-[38px] items-center gap-1.5 rounded-xl border border-rose-400/45 bg-rose-500/15 px-3 py-2 text-xs font-medium text-rose-100 hover:bg-rose-500/25"
                      >
                        <span>Emergency Unlock</span>
                      </button>
                    </div>
                  </div>
                )}

                {debugMode && (
                  <div className="space-y-1.5 border-t border-white/10 pt-3 font-mono text-xs">
                    <p className="font-sans text-xs font-semibold text-sky-300">
                      Voice Pipeline Debug
                    </p>
                    <p className="text-slate-200">Mic: {debug.micStatus}</p>
                    <p className="text-slate-200">Rec: {debug.recordingStatus}</p>
                    <p className="text-slate-200">MIME: {debug.audioMimeType}</p>
                    <p className="text-slate-200">Size: {debug.audioFileSize}</p>
                    <p className="text-slate-200">Validation: {debug.audioValidationStatus}</p>
                    <p className="text-slate-200">Transcript: {debug.transcriptionResult}</p>
                    <p className="text-slate-200">Gemini: {debug.geminiResponse}</p>
                    <p className="text-slate-200">TTS: {debug.ttsStatus}</p>
                    <p className="text-slate-200">Playback: {debug.playbackStatus}</p>
                  </div>
                )}
              </div>
            )}

            {/* Optional Transparent Floating Chat Overlay */}
            {chatOpen && (
              <div className="rounded-2xl border border-white/20 bg-[#07080D]/80 p-3.5 backdrop-blur-xl space-y-2.5">
                <div className="flex items-center justify-between gap-2">
                  <span className="text-xs font-semibold text-white">Chat with Zoya</span>
                  <button
                    onClick={() => setChatOpen(false)}
                    aria-label="Close chat"
                    className="flex min-h-[32px] min-w-[32px] items-center justify-center rounded-lg bg-white/10 text-slate-200 hover:bg-white/20"
                  >
                    <X className="h-4 w-4" />
                  </button>
                </div>
                <form
                  onSubmit={(e) => {
                    e.preventDefault();
                    if (!chatDraft.trim()) return;
                    const text = chatDraft.trim();
                    setChatDraft("");
                    void handleTriggerQuickCompanionPrompt(text);
                  }}
                  className="flex items-center gap-2"
                >
                  <input
                    type="text"
                    value={chatDraft}
                    onChange={(e) => setChatDraft(e.target.value)}
                    placeholder="Type a message or command..."
                    className="flex-1 rounded-xl border border-white/15 bg-white/5 px-3 py-2 text-xs text-white placeholder:text-slate-400 focus:border-violet-400 focus:outline-none"
                  />
                  <button
                    type="submit"
                    disabled={!chatDraft.trim() || orbState === "thinking" || orbState === "listening"}
                    aria-label="Send message"
                    className="flex min-h-[40px] min-w-[40px] items-center justify-center rounded-xl bg-violet-600/75 text-white hover:bg-violet-500 disabled:opacity-40"
                  >
                    <Send className="h-4 w-4" />
                  </button>
                </form>
                <div className="grid grid-cols-2 gap-2">
                  <button
                    onClick={() =>
                      void handleTriggerQuickCompanionPrompt(
                        "Zoya, ask me about my day and check in warmly."
                      )
                    }
                    disabled={orbState === "thinking" || orbState === "listening"}
                    className="min-h-[38px] rounded-xl border border-white/15 bg-white/5 px-3 py-1.5 text-left text-xs font-medium text-slate-100 hover:bg-white/10 disabled:opacity-40"
                  >
                    Check in on my day
                  </button>
                  <button
                    onClick={() =>
                      void handleTriggerQuickCompanionPrompt("Hello Zoya")
                    }
                    disabled={orbState === "thinking" || orbState === "listening"}
                    className="min-h-[38px] rounded-xl border border-white/15 bg-white/5 px-3 py-1.5 text-left text-xs font-medium text-slate-100 hover:bg-white/10 disabled:opacity-40"
                  >
                    Hello Zoya greeting
                  </button>
                </div>
              </div>
            )}

            {/* Transparent Floating Live Speech / Companion Caption */}
            <div className="rounded-2xl border border-white/15 bg-[#07080D]/40 px-4 py-2.5 backdrop-blur-md space-y-2">
              {userTranscript && (
                <p className="text-xs text-slate-300">
                  You: &ldquo;{userTranscript}&rdquo;
                </p>
              )}
              <p className="text-sm leading-relaxed text-white">{assistantReply}</p>
              {voiceFallbackNotice && (
                <p className="text-[11px] text-amber-200">{voiceFallbackNotice}</p>
              )}

              {codeSnippet && (
                <pre className="max-h-40 overflow-auto rounded-xl border border-white/15 bg-[#07080D]/85 p-2.5 font-mono text-xs text-sky-300">
                  {codeSnippet}
                </pre>
              )}

              {companionAction && (
                <div className="flex flex-wrap items-center justify-between gap-2 border-t border-white/10 pt-2">
                  <div>
                    <p className="text-xs font-medium text-white">{companionAction.label}</p>
                    <p className="text-[11px] text-slate-300">{companionAction.detail}</p>
                  </div>
                  {companionAction.externalUrl &&
                    sanitizeExternalHttpsUrl(companionAction.externalUrl) && (
                      <a
                        href={sanitizeExternalHttpsUrl(companionAction.externalUrl) ?? "#"}
                        target="_blank"
                        rel="noopener noreferrer"
                        className="flex min-h-[38px] items-center gap-1.5 rounded-xl bg-violet-600/50 px-3 py-1.5 text-xs font-medium text-white hover:bg-violet-500/65 whitespace-nowrap shrink-0"
                      >
                        <ExternalLink className="h-3.5 w-3.5" />
                        <span>Open Link</span>
                      </a>
                    )}
                </div>
              )}

              {pendingMemory && (
                <div className="flex flex-wrap items-center justify-between gap-2 border-t border-white/10 pt-2">
                  <p className="text-xs text-violet-200">
                    Save &ldquo;{pendingMemory.fact}&rdquo;?
                  </p>
                  <div className="flex items-center gap-2">
                    <button
                      onClick={() => handleSaveMemoryNote(pendingMemory.fact)}
                      className="min-h-[34px] rounded-lg bg-violet-600/55 px-3 py-1 text-xs font-medium text-white hover:bg-violet-500"
                    >
                      Allow &amp; Save
                    </button>
                    <button
                      onClick={() => setPendingMemory(null)}
                      className="min-h-[34px] rounded-lg border border-white/15 bg-white/5 px-3 py-1 text-xs font-medium text-slate-200 hover:bg-white/10"
                    >
                      No Thanks
                    </button>
                  </div>
                </div>
              )}

              {hasPlayableReply && (
                <div className="flex flex-wrap items-center gap-2 border-t border-white/10 pt-2">
                  <button
                    onClick={() => void handlePlayPause()}
                    className="flex min-h-[36px] items-center gap-1.5 rounded-xl bg-white/10 px-3 py-1.5 text-xs font-medium text-white hover:bg-white/20"
                  >
                    {playbackState === "playing" ? (
                      <>
                        <Pause className="h-3.5 w-3.5" />
                        <span>Pause</span>
                      </>
                    ) : (
                      <>
                        <Play className="h-3.5 w-3.5" />
                        <span>{playbackState === "paused" ? "Resume" : "Play Audio"}</span>
                      </>
                    )}
                  </button>
                  <button
                    onClick={() => void handleReplay()}
                    className="flex min-h-[36px] items-center gap-1.5 rounded-xl border border-white/15 bg-white/5 px-3 py-1.5 text-xs font-medium text-slate-100 hover:bg-white/15"
                  >
                    <RotateCcw className="h-3.5 w-3.5" />
                    <span>Replay</span>
                  </button>
                  {(playbackState === "playing" || playbackState === "paused") && (
                    <button
                      onClick={handleStopAudio}
                      className="flex min-h-[36px] items-center gap-1.5 rounded-xl border border-white/15 bg-white/5 px-3 py-1.5 text-xs font-medium text-slate-100 hover:bg-white/15"
                    >
                      <VolumeX className="h-3.5 w-3.5" />
                      <span>Stop</span>
                    </button>
                  )}
                </div>
              )}
            </div>

            {/* Five Transparent Floating Overlay Controls: Chat, Music, Microphone, YouTube, Settings */}
            <div className="flex items-center justify-around gap-2 pt-1">
              <button
                onClick={() => {
                  setChatOpen((v) => !v);
                  setSettingsOpen(false);
                }}
                className="flex flex-col items-center gap-1 text-white/90"
                aria-label="Chat"
              >
                <span
                  className={`flex h-12 w-12 items-center justify-center rounded-full border backdrop-blur-md transition-colors ${
                    chatOpen
                      ? "border-sky-400 bg-violet-600/45 text-white"
                      : "border-white/25 bg-[#07080D]/35 text-white hover:bg-[#07080D]/55"
                  }`}
                >
                  <MessageCircle className="h-5 w-5" />
                </span>
                <span className="text-[11px] font-medium">Chat</span>
              </button>

              <button
                onClick={() =>
                  void handleTriggerQuickCompanionPrompt(
                    `Play ${companionMemory.favoriteMusic.trim() || "soft lofi Hindi music"}`
                  )
                }
                disabled={orbState === "thinking" || orbState === "listening"}
                className="flex flex-col items-center gap-1 text-white/90 disabled:opacity-50"
                aria-label="Music"
              >
                <span className="flex h-12 w-12 items-center justify-center rounded-full border border-white/25 bg-[#07080D]/35 text-white backdrop-blur-md transition-colors hover:bg-[#07080D]/55">
                  <Music className="h-5 w-5" />
                </span>
                <span className="text-[11px] font-medium">Music</span>
              </button>

              {/* Center Transparent Floating Microphone CTA */}
              <button
                onClick={handleMicTap}
                disabled={orbState === "thinking"}
                aria-label={
                  orbState === "listening"
                    ? "Stop recording and send to Zoya"
                    : orbState === "speaking"
                      ? "Interrupt Zoya and speak"
                      : "Tap microphone to speak"
                }
                className="flex flex-col items-center gap-1 disabled:opacity-50"
              >
                <span
                  className={`flex h-16 w-16 items-center justify-center rounded-full border-2 backdrop-blur-md transition-transform duration-150 active:scale-95 ${
                    orbState === "listening"
                      ? "border-sky-300 bg-sky-600/55 text-white"
                      : orbState === "speaking"
                        ? "border-violet-300 bg-violet-600/55 text-white"
                        : "border-white/40 bg-[#07080D]/40 text-white hover:bg-[#07080D]/60"
                  }`}
                >
                  {orbState === "listening" ? (
                    <Square className="h-6 w-6 fill-white text-white" />
                  ) : orbState === "speaking" ? (
                    <Volume2 className="h-7 w-7 text-white" />
                  ) : (
                    <Mic className="h-7 w-7 text-white" />
                  )}
                </span>
                <span className="text-[11px] font-medium text-white">
                  {orbState === "listening" ? "Stop" : "Speak"}
                </span>
              </button>

              <button
                onClick={() => void handleTriggerQuickCompanionPrompt("Open YouTube")}
                disabled={orbState === "thinking" || orbState === "listening"}
                className="flex flex-col items-center gap-1 text-white/90 disabled:opacity-50"
                aria-label="YouTube"
              >
                <span className="flex h-12 w-12 items-center justify-center rounded-full border border-white/25 bg-[#07080D]/35 text-white backdrop-blur-md transition-colors hover:bg-[#07080D]/55">
                  <PlaySquare className="h-5 w-5" />
                </span>
                <span className="text-[11px] font-medium">YouTube</span>
              </button>

              <button
                onClick={() => {
                  setSettingsOpen((v) => !v);
                  setChatOpen(false);
                }}
                className="flex flex-col items-center gap-1 text-white/90"
                aria-label="Settings"
              >
                <span
                  className={`flex h-12 w-12 items-center justify-center rounded-full border backdrop-blur-md transition-colors ${
                    settingsOpen
                      ? "border-sky-400 bg-violet-600/45 text-white"
                      : "border-white/25 bg-[#07080D]/35 text-white hover:bg-[#07080D]/55"
                  }`}
                >
                  <Settings className="h-5 w-5" />
                </span>
                <span className="text-[11px] font-medium">Settings</span>
              </button>
            </div>
          </div>
        </main>
      ) : (
        <main className="flex-1 flex flex-col">
          {activeTab === "source" ? (
            <AndroidProjectViewer mode="source" />
          ) : (
            <AndroidProjectViewer mode="apk" />
          )}
        </main>
      )}
    </div>
  );
}
