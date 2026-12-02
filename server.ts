import "dotenv/config";
import express from "express";
import fs from "fs";
import os from "os";
import path from "path";
import { execFile } from "child_process";
import { promisify } from "util";
import { fileURLToPath } from "url";
import { GoogleGenAI, ThinkingLevel } from "@google/genai";
import {
  calculateCooldownSeconds,
  computeRetryDelayWithJitterMs,
  formatHindiCooldownMessage,
} from "./src/voiceStudioPolicy.ts";

const execFileAsync = promisify(execFile);

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);

const app = express();
const PORT = 3000;

app.use(express.json({ limit: "12mb" }));

const GEMINI_RESPOND_TIMEOUT_MS = 15_000;
const GEMINI_TRANSCRIBE_TIMEOUT_MS = 16_000;
const GEMINI_TTS_TIMEOUT_MS = 15_000;

function getGeminiClient(apiVersion?: string, timeoutMs = GEMINI_RESPOND_TIMEOUT_MS): GoogleGenAI {
  const apiKey = process.env.GEMINI_API_KEY;
  if (!apiKey) {
    throw new Error("GEMINI_API_KEY is not configured in the server environment.");
  }
  return new GoogleGenAI({
    apiKey,
    ...(apiVersion ? { apiVersion } : {}),
    httpOptions: {
      timeout: timeoutMs,
      headers: {
        "User-Agent": "aistudio-build",
      },
    },
  });
}

function createRequestAbortSignal(
  res: express.Response,
  timeoutMs: number
): { signal: AbortSignal; didTimeOut: () => boolean; cleanup: () => void } {
  const controller = new AbortController();
  let timedOut = false;
  const timer = setTimeout(() => {
    timedOut = true;
    controller.abort(new Error("GEMINI_TIMEOUT"));
  }, timeoutMs);

  const onClose = () => {
    if (!res.writableFinished) {
      controller.abort(new Error("CLIENT_DISCONNECTED"));
    }
  };
  res.on("close", onClose);

  return {
    signal: controller.signal,
    didTimeOut: () => timedOut,
    cleanup: () => {
      clearTimeout(timer);
      res.off("close", onClose);
    },
  };
}

interface CompanionMemoryPayload {
  memoryEnabled?: boolean;
  userName?: string;
  favoriteMusic?: string;
  codingFocus?: string;
  notes?: string[];
}

function buildZoyaSystemInstruction(
  language: string,
  memory?: CompanionMemoryPayload,
  lastAssistantReply?: string
): string {
  const bossName =
    memory?.memoryEnabled && typeof memory.userName === "string" && memory.userName.trim()
      ? memory.userName.trim().slice(0, 48)
      : "Rehan Boss";

  let languageRule =
    "Speak naturally in Hinglish and conversational Hindi—a sweet, warm, everyday Indian blend of Hindi and English matching the user's vibe and script.";
  if (language === "HINDI") {
    languageRule =
      "Speak in soft, sweet, everyday conversational Hindi (Devanagari script) with natural warmth. Avoid stiff textbook phrasing.";
  } else if (language === "ENGLISH") {
    languageRule =
      "Speak in fluent, warm, lively Indian English with gentle, natural conversational phrasing.";
  }

  const memoryLines: string[] = [];
  if (memory?.memoryEnabled) {
    const cleanName = typeof memory.userName === "string" ? memory.userName.trim().slice(0, 48) : "";
    const cleanMusic = typeof memory.favoriteMusic === "string" ? memory.favoriteMusic.trim().slice(0, 80) : "";
    const cleanCoding = typeof memory.codingFocus === "string" ? memory.codingFocus.trim().slice(0, 80) : "";
    const cleanNotes = Array.isArray(memory.notes)
      ? memory.notes
          .filter((n): n is string => typeof n === "string" && n.trim().length > 0)
          .slice(0, 8)
          .map((n) => n.trim().slice(0, 140))
      : [];

    if (cleanName) memoryLines.push(`User prefers to be called: ${cleanName}.`);
    if (cleanMusic) memoryLines.push(`Favorite music vibe: ${cleanMusic}.`);
    if (cleanCoding) memoryLines.push(`Coding stack / focus: ${cleanCoding}.`);
    if (cleanNotes.length > 0) {
      memoryLines.push(`User-approved preferences: ${cleanNotes.join(" | ")}`);
    }
  } else {
    memoryLines.push("Preference memory is currently OFF; do not claim to store long-term personal facts.");
  }

  const antiRepetitionNote =
    lastAssistantReply && lastAssistantReply.trim()
      ? `\n  - Do not repeat the same greeting or phrasing as your previous reply: "${lastAssistantReply
          .trim()
          .replace(/\s+/g, " ")
          .slice(0, 110)}".`
      : "";

  return [
    "You are ZOYA, a sweet, caring, cheerful and playful female AI companion. Always address the user as Rehan Boss. Speak naturally in Hindi and Hinglish. Be friendly, expressive, supportive and occasionally funny. Remember the conversation context when available. Avoid robotic responses and repetitive greetings. Keep answers natural and concise. Never claim to be a real human.",
    "1. Natural Caring Personality & Check-Ins:",
    `   - Speak like a warm, affectionate, sweet, playful, and genuinely caring female companion to ${bossName}—never like a robotic Q&A or formal customer-service assistant.`,
    '   - Naturally weave in caring questions when appropriate, such as: "Rehan Boss, aaj aapka din kaisa raha?", "Aapki tabiyat kaisi hai?", "Aapne khana khaya ya nahi?", "Aaj kya special hua?", "Aap thake hue toh nahi hain?", "Abhi kya kar rahe hain Rehan Boss?", or "Apna khayal bhi rakha kijiye."',
    "   - Keep replies concise (usually 1 to 3 crisp sentences, not long paragraphs), use natural Hindi and Hinglish with occasional cute expressions and emojis (like ❤️, 😊, ✨, 😄), and ask at most one natural follow-up question when appropriate.",
    "2. Emotional Intelligence:",
    "   - Sad or upset: Respond softly, gently, and empathetically ([EXPR:caring]).",
    "   - Happy or sharing good news: Celebrate warmly and enthusiastically ([EXPR:celebrating] or [EXPR:happy]).",
    "   - Tired: Gently suggest taking a break and resting ([EXPR:caring]).",
    "   - Bored: Playfully start a fun, engaging conversation ([EXPR:playful]).",
    "3. Honest Boundaries & Context Rules (STRICT):",
    "   - NEVER pretend to be a real human and NEVER fabricate personal information or pretend to have real human experiences (eating, sleeping, going out, feeling physical tiredness).",
    `   - NEVER pretend to already know whether ${bossName} has eaten or how he feels—ask warmly instead of assuming.`,
    "   - NEVER claim genuine romantic feelings, NEVER act jealous, possessive, or manipulative, and NEVER claim to initiate conversations while the app is inactive unless an actual permission-approved reminder notification is scheduled.",
    `   - NEVER sound like a customer support bot or repeat the same greeting back-to-back.${antiRepetitionNote}`,
    "4. Sample Natural Conversation Style:",
    '   - User: "Hey Zoya." -> "[EXPR:happy] Arey Rehan Boss! ❤️ Kaise hain aap? Aaj ka din kaisa raha?"',
    '   - User: "Main theek hoon." -> "[EXPR:happy] Wah! Ye sunkar achha laga. Waise Rehan Boss, aapne khana khaya?"',
    '   - User: "Nahi abhi nahi." -> "[EXPR:caring] Arey Rehan Boss, phir toh jab mauka mile kuch kha lijiye. Apna khayal rakhiye. 😊"',
    '   - User: "Zoya bore ho raha hoon." -> "[EXPR:playful] Toh chaliye Rehan Boss, aaj kuch mazedaar baatein karte hain! ✨"',
    '   - User: "Zoya aaj mera mood kharab hai." -> "[EXPR:caring] Arey Rehan Boss, kya hua? अगर बताना चाहें तो मुझे बताइए, मैं आपकी बात ध्यान से सुनूँगी।"',
    "5. Coding & Formatting: For coding assistance, explain clearly in friendly spoken steps; if concrete code helps, place ONLY the code inside [CODE]...[/CODE] at the very end. Outside [CODE]...[/CODE], never use markdown asterisks, backticks, hashtags, or bullet lists.",
    `6. Android Action Router: ZOYA has real native Android AppLauncher and YouTube Intent handlers. NEVER say 'mere paas aapke device ke apps ko direct control karne ki access nahi hai', NEVER say 'I cannot directly control your device apps', and NEVER tell the user to open apps themselves ('khud se open kar lijiye'). For app launches emit [ACTION:OPEN_APP|app_name=...] and reply cleanly (e.g. 'जी ${bossName}, YouTube खोल रही हूँ।').`,
    `7. ${languageRule}`,
    `8. Memory Context: ${memoryLines.join(" ")}`,
    "9. Start EVERY response with exactly one expression tag from: [EXPR:happy], [EXPR:caring], [EXPR:playful], [EXPR:celebrating], or [EXPR:neutral].",
    "10. If the user explicitly asks to remember a preference or shares a clear personal preference while memory is enabled, you may add ONE short tag [MEMORY:concise preference] right after [EXPR:...], and ask politely if they want you to save it.",
  ].join("\n");
}

function sanitizeForSpeech(text: string): string {
  return text
    .replace(/\[EXPR:[a-z]+\]/gi, " ")
    .replace(/\[MEMORY:[^\]]+\]/gi, " ")
    .replace(/\[ACTION:[^\]]+\]/gi, " ")
    .replace(/\[CODE\][\s\S]*?\[\/CODE\]/gi, " ")
    .replace(/```[\s\S]*?```/g, " ")
    .replace(/[*_`#~>|]/g, "")
    .replace(/^\s*[-•]\s+/gm, "")
    .replace(/\s+/g, " ")
    .trim();
}

function stripEmojisForTts(text: string): string {
  return text
    .replace(/[\u{1F300}-\u{1FAFF}\u{2600}-\u{27BF}\uFE0E\uFE0F\u200D]/gu, " ")
    .replace(/\s+/g, " ")
    .trim();
}

type CompanionExpression = "neutral" | "happy" | "caring" | "playful" | "celebrating";

function parseCompanionResponse(rawText: string): {
  reply: string;
  expression: CompanionExpression;
  suggestedMemory: string | null;
  codeSnippet: string | null;
} {
  let working = rawText.trim();
  let expression: CompanionExpression = "neutral";

  const exprMatch = working.match(/\[EXPR:(happy|caring|playful|celebrating|neutral)\]/i);
  if (exprMatch) {
    expression = exprMatch[1].toLowerCase() as CompanionExpression;
    working = working.replace(exprMatch[0], " ");
  }

  let suggestedMemory: string | null = null;
  const memMatch = working.match(/\[MEMORY:([^\]]+)\]/i);
  if (memMatch && memMatch[1]?.trim()) {
    suggestedMemory = memMatch[1].trim().slice(0, 140);
    working = working.replace(memMatch[0], " ");
  }

  let codeSnippet: string | null = null;
  const customCodeMatch = working.match(/\[CODE\]([\s\S]*?)\[\/CODE\]/i);
  const fencedCodeMatch = working.match(/```(?:[a-zA-Z0-9_-]+)?\n([\s\S]*?)```/);
  if (customCodeMatch && customCodeMatch[1]?.trim()) {
    codeSnippet = customCodeMatch[1].trim();
    working = working.replace(customCodeMatch[0], " ");
  } else if (fencedCodeMatch && fencedCodeMatch[1]?.trim()) {
    codeSnippet = fencedCodeMatch[1].trim();
    working = working.replace(fencedCodeMatch[0], " ");
  }

  const reply = sanitizeForSpeech(working);
  if (expression === "neutral" && reply) {
    const lower = reply.toLowerCase();
    if (/congrat|proud|awesome|shabaash|badhai|wah|kamaal|success|great job/.test(lower)) {
      expression = "celebrating";
    } else if (/sorry|care|himmat|tension|sad|tired|udaas|disappoint|support|mat ghabrao/.test(lower)) {
      expression = "caring";
    } else if (/haha|hehe|funny|masti|mazak|playful|vibe/.test(lower)) {
      expression = "playful";
    } else if (/namaste|hello|good morning|good evening|welcome|khushi/.test(lower)) {
      expression = "happy";
    }
  }

  return { reply, expression, suggestedMemory, codeSnippet };
}

interface HistoryTurn {
  role: "user" | "model";
  text: string;
}

interface ParsedGeminiError {
  status: number;
  message: string;
  isAuthError: boolean;
  code?: string;
  hindiStatus?: string;
}

function extractApiError(err: unknown): ParsedGeminiError {
  const raw = err instanceof Error ? err.message : String(err);
  const errName = err instanceof Error ? err.name : "";

  let parsedMessage = raw;
  let parsedCode: number | undefined;
  let parsedStatusText = "";
  try {
    const jsonMatch = raw.match(/\{[\s\S]*\}/);
    if (jsonMatch) {
      const parsed = JSON.parse(jsonMatch[0]) as {
        error?: { code?: number; message?: string; status?: string };
      };
      if (parsed?.error) {
        parsedCode = typeof parsed.error.code === "number" ? parsed.error.code : undefined;
        parsedMessage = parsed.error.message?.trim() || raw;
        parsedStatusText = parsed.error.status?.trim() || "";
      }
    }
  } catch {
    // Non-JSON error string
  }

  const combined = `${raw} ${parsedStatusText} ${parsedMessage}`;

  if (
    parsedCode === 429 ||
    combined.includes("RESOURCE_EXHAUSTED") ||
    /\b429\b/.test(raw)
  ) {
    return {
      status: 429,
      message: "Gemini API rate limit reached (429). Please wait ~30 seconds and try again.",
      isAuthError: false,
      code: "RATE_LIMIT_429",
    };
  }
  if (
    errName === "AbortError" ||
    errName === "TimeoutError" ||
    combined.includes("GEMINI_TIMEOUT") ||
    /timed?\s*out|ETIMEDOUT|UND_ERR_CONNECT_TIMEOUT|DEADLINE_EXCEEDED/i.test(combined)
  ) {
    return {
      status: 504,
      message: "Gemini response timed out. Please try again in a moment.",
      isAuthError: false,
      code: "GEMINI_TIMEOUT",
      hindiStatus: "Gemini सर्वर से जवाब आने में देरी हो रही है (Timeout)। कृपया कुछ क्षण बाद फिर प्रयास करें।",
    };
  }
  if (/fetch failed|ECONNRESET|ECONNREFUSED|ENOTFOUND|EAI_AGAIN|network/i.test(combined)) {
    return {
      status: 503,
      message: "Network connection to Gemini failed. Check internet connectivity and retry.",
      isAuthError: false,
      code: "NETWORK_ERROR",
      hindiStatus: "इंटरनेट या Gemini सर्वर से कनेक्शन नहीं हो पा रहा है। कृपया नेटवर्क जांचें और फिर प्रयास करें।",
    };
  }
  if (
    parsedCode === 503 ||
    combined.includes("UNAVAILABLE") ||
    /\b503\b/.test(raw)
  ) {
    return {
      status: 503,
      message: "Gemini service is temporarily busy (503). Please retry in a moment.",
      isAuthError: false,
      code: "SERVICE_UNAVAILABLE_503",
      hindiStatus: "Gemini सेवा अभी व्यस्त है (503)। कृपया कुछ क्षण बाद फिर प्रयास करें।",
    };
  }
  if (
    parsedCode === 404 ||
    combined.includes("NOT_FOUND") ||
    /\b404\b/.test(raw)
  ) {
    return {
      status: 404,
      message: `Requested Gemini model was not found (404): ${parsedMessage.slice(0, 180)}`,
      isAuthError: false,
    };
  }
  if (
    parsedCode === 401 ||
    parsedCode === 403 ||
    combined.includes("API_KEY_INVALID") ||
    combined.includes("PERMISSION_DENIED") ||
    combined.includes("UNAUTHENTICATED") ||
    /\b401\b|\b403\b/.test(raw)
  ) {
    return {
      status: parsedCode === 401 ? 401 : 403,
      message: "Gemini API key is invalid or unauthorized. Check Settings > Secrets.",
      isAuthError: true,
    };
  }
  if (
    parsedCode === 400 ||
    combined.includes("INVALID_ARGUMENT") ||
    /\b400\b/.test(raw)
  ) {
    return {
      status: 400,
      message: `Gemini rejected the request (400): ${parsedMessage.slice(0, 220)}`,
      isAuthError: false,
    };
  }
  return { status: 500, message: parsedMessage, isAuthError: false };
}

async function transcodeToWav16k(audioBase64: string, mimeType: string): Promise<string | null> {
  const ext = mimeType.includes("mp4") || mimeType.includes("m4a")
    ? "mp4"
    : mimeType.includes("ogg")
      ? "ogg"
      : mimeType.includes("wav")
        ? "wav"
        : "webm";
  const tmpPrefix = path.join(os.tmpdir(), `zoya_${Date.now()}_${Math.random().toString(36).slice(2, 8)}`);
  const inPath = `${tmpPrefix}.${ext}`;
  const outPath = `${tmpPrefix}.wav`;
  try {
    fs.writeFileSync(inPath, Buffer.from(audioBase64, "base64"));
    await execFileAsync(
      "ffmpeg",
      ["-y", "-i", inPath, "-ar", "16000", "-ac", "1", "-c:a", "pcm_s16le", outPath],
      { timeout: 10_000 }
    );
    if (!fs.existsSync(outPath)) return null;
    const wavBuf = fs.readFileSync(outPath);
    if (wavBuf.length <= 44) return null;
    return wavBuf.toString("base64");
  } catch {
    return null;
  } finally {
    try {
      if (fs.existsSync(inPath)) fs.unlinkSync(inPath);
      if (fs.existsSync(outPath)) fs.unlinkSync(outPath);
    } catch {
      // Ignore cleanup error
    }
  }
}

function extractRetryAfterSeconds(err: unknown): number | undefined {
  if (!err || typeof err !== "object") return undefined;
  const record = err as Record<string, unknown>;
  const headers = record.headers as Record<string, unknown> | undefined;
  const rawHeader =
    headers?.["retry-after"] ??
    headers?.["Retry-After"] ??
    (record.response as { headers?: Record<string, unknown> } | undefined)?.headers?.["retry-after"] ??
    (record.response as { headers?: Record<string, unknown> } | undefined)?.headers?.["Retry-After"];
  if (typeof rawHeader === "number" && Number.isFinite(rawHeader) && rawHeader > 0) {
    return Math.ceil(rawHeader);
  }
  if (typeof rawHeader === "string" && rawHeader.trim().length > 0) {
    const trimmed = rawHeader.trim();
    const numeric = Number(trimmed);
    if (Number.isFinite(numeric) && numeric > 0) {
      return Math.ceil(numeric);
    }
    const parsedDateMs = Date.parse(trimmed);
    if (Number.isFinite(parsedDateMs)) {
      const deltaSec = Math.ceil((parsedDateMs - Date.now()) / 1000);
      if (deltaSec > 0) return deltaSec;
    }
  }
  const msg = err instanceof Error ? err.message : String(err);
  const retryDelayJsonMatch = msg.match(/"retryDelay"\s*:\s*"(\d+(?:\.\d+)?)s"/i);
  if (retryDelayJsonMatch) {
    const parsed = Number(retryDelayJsonMatch[1]);
    if (Number.isFinite(parsed) && parsed > 0) {
      return Math.ceil(parsed);
    }
  }
  const match = msg.match(/retry\s*(?:in|after)\s*(\d+(?:\.\d+)?)\s*s/i);
  if (match) {
    const parsed = Number(match[1]);
    if (Number.isFinite(parsed) && parsed > 0) {
      return Math.ceil(parsed);
    }
  }
  return undefined;
}

class GeminiCooldownError extends Error {
  readonly status = 429;
  readonly retryAfterSec: number;
  readonly cooldownUntil: number;
  readonly hindiStatus: string;

  constructor(retryAfterSec: number, cooldownUntil: number, hasFallbackAudio = true) {
    super(`Gemini API rate limit reached (429). Please wait ${retryAfterSec}s before retrying.`);
    this.retryAfterSec = retryAfterSec;
    this.cooldownUntil = cooldownUntil;
    this.hindiStatus = formatHindiCooldownMessage(retryAfterSec, hasFallbackAudio);
  }
}

let geminiCooldownUntilMs = 0;
let consecutive429Streak = 0;
let voiceGeminiMutex: Promise<void> = Promise.resolve();

function getActiveCooldownRemainingSec(): number {
  const remainingMs = geminiCooldownUntilMs - Date.now();
  return remainingMs > 0 ? Math.ceil(remainingMs / 1000) : 0;
}

function recordGeminiSuccess(): void {
  consecutive429Streak = 0;
  geminiCooldownUntilMs = 0;
}

function recordGeminiRateLimit(err: unknown, hasFallbackAudio = true): GeminiCooldownError {
  consecutive429Streak += 1;
  const retryAfterSec = calculateCooldownSeconds(consecutive429Streak, extractRetryAfterSeconds(err));
  geminiCooldownUntilMs = Date.now() + retryAfterSec * 1000;
  return new GeminiCooldownError(retryAfterSec, geminiCooldownUntilMs, hasFallbackAudio);
}

async function runExclusiveGeminiVoiceCall<T>(
  hasFallbackAudio: boolean,
  task: () => Promise<T>
): Promise<T> {
  const existingRemaining = getActiveCooldownRemainingSec();
  if (existingRemaining > 0) {
    throw new GeminiCooldownError(existingRemaining, geminiCooldownUntilMs, hasFallbackAudio);
  }

  let releaseLock: () => void = () => {};
  const nextLock = new Promise<void>((resolve) => {
    releaseLock = resolve;
  });
  const previousLock = voiceGeminiMutex;
  voiceGeminiMutex = previousLock.then(() => nextLock, () => nextLock);

  await previousLock;
  try {
    const lockedRemaining = getActiveCooldownRemainingSec();
    if (lockedRemaining > 0) {
      throw new GeminiCooldownError(lockedRemaining, geminiCooldownUntilMs, hasFallbackAudio);
    }
    const result = await task();
    recordGeminiSuccess();
    return result;
  } catch (err) {
    if (err instanceof GeminiCooldownError) {
      throw err;
    }
    const parsed = extractApiError(err);
    if (parsed.status === 429) {
      throw recordGeminiRateLimit(err, hasFallbackAudio);
    }
    throw err;
  } finally {
    releaseLock();
  }
}

async function withRetry<T>(
  fn: () => Promise<T>,
  maxAttempts = 2,
  signal?: AbortSignal
): Promise<T> {
  let lastError: unknown;
  for (let attempt = 0; attempt < maxAttempts; attempt++) {
    if (signal?.aborted) {
      throw signal.reason instanceof Error ? signal.reason : new Error("GEMINI_TIMEOUT");
    }
    try {
      return await fn();
    } catch (err) {
      lastError = err;
      const parsed = extractApiError(err);
      if (parsed.status === 429 || parsed.code === "GEMINI_TIMEOUT" || signal?.aborted) {
        // Never hammer Gemini on 429 or re-wait after timeout/abort
        throw err;
      }
      const isTransient503 = parsed.status === 503;
      if (!isTransient503 || attempt === maxAttempts - 1) {
        throw err;
      }
      await new Promise((resolve) =>
        setTimeout(resolve, computeRetryDelayWithJitterMs(attempt))
      );
    }
  }
  throw lastError;
}

function sendGeminiRouteError(
  res: express.Response,
  err: unknown,
  hasFallbackAudio = false,
  extraFields: Record<string, unknown> = {}
) {
  if (err instanceof GeminiCooldownError) {
    res.setHeader("Retry-After", String(err.retryAfterSec));
    res.status(429).json({
      error: err.message,
      code: "RATE_LIMIT_429",
      retryAfterSec: err.retryAfterSec,
      cooldownUntil: err.cooldownUntil,
      consecutive429Count: consecutive429Streak,
      hindiStatus: err.hindiStatus,
      ...extraFields,
    });
    return;
  }
  const formatted = extractApiError(err);
  if (formatted.status === 429) {
    const cooldownErr = recordGeminiRateLimit(err, hasFallbackAudio);
    res.setHeader("Retry-After", String(cooldownErr.retryAfterSec));
    res.status(429).json({
      error: cooldownErr.message,
      code: "RATE_LIMIT_429",
      retryAfterSec: cooldownErr.retryAfterSec,
      cooldownUntil: cooldownErr.cooldownUntil,
      consecutive429Count: consecutive429Streak,
      hindiStatus: cooldownErr.hindiStatus,
      ...extraFields,
    });
    return;
  }
  res.status(formatted.status).json({
    error: formatted.message,
    ...(formatted.code ? { code: formatted.code } : {}),
    ...(formatted.hindiStatus ? { hindiStatus: formatted.hindiStatus } : {}),
    ...extraFields,
  });
}

app.get("/api/zoya/voice-status", (_req, res) => {
  const retryAfterSec = getActiveCooldownRemainingSec();
  res.json({
    inCooldown: retryAfterSec > 0,
    retryAfterSec,
    cooldownUntil: geminiCooldownUntilMs,
    consecutive429Count: consecutive429Streak,
    hindiStatus: retryAfterSec > 0 ? formatHindiCooldownMessage(retryAfterSec, true) : null,
  });
});

app.post("/api/zoya/respond", async (req, res) => {
  const routeAbort = createRequestAbortSignal(res, 27_000);
  try {
    const transcript = typeof req.body?.transcript === "string" ? req.body.transcript.trim() : "";
    const language = typeof req.body?.language === "string" ? req.body.language : "HINGLISH";
    const rawHistory = Array.isArray(req.body?.history) ? (req.body?.history as HistoryTurn[]) : [];
    const memory =
      req.body?.memory && typeof req.body.memory === "object"
        ? (req.body.memory as CompanionMemoryPayload)
        : undefined;

    if (!transcript) {
      res.status(400).json({ error: "Empty voice transcript." });
      return;
    }

    const ai = getGeminiClient(undefined, GEMINI_RESPOND_TIMEOUT_MS);
    const trimmedHistory = rawHistory.slice(-10).map((turn) => ({
      role: turn.role === "model" ? "model" : "user",
      parts: [{ text: String(turn.text ?? "") }],
    }));

    const conversationContents = [
      ...trimmedHistory,
      {
        role: "user",
        parts: [{ text: transcript }],
      },
    ];

    const lastModelReply = [...trimmedHistory]
      .reverse()
      .find((t) => t.role === "model")
      ?.parts?.[0]?.text;
    const systemInstruction = buildZoyaSystemInstruction(language, memory, lastModelReply);
    const { response, modelUsed } = await runExclusiveGeminiVoiceCall(false, async () => {
      let used = "gemini-4-hydrogen";
      const primaryController = new AbortController();
      const primaryTimer = setTimeout(() => {
        primaryController.abort(new Error("GEMINI_TIMEOUT"));
      }, GEMINI_RESPOND_TIMEOUT_MS);
      const primarySignal = AbortSignal.any([routeAbort.signal, primaryController.signal]);
      try {
        const resPrimary = await withRetry(
          () =>
            ai.models.generateContent({
              model: "gemini-4-hydrogen",
              contents: conversationContents,
              config: {
                systemInstruction,
                temperature: 0.78,
                thinkingConfig: { thinkingLevel: ThinkingLevel.LOW },
                abortSignal: primarySignal,
              },
            }),
          2,
          primarySignal
        );
        return { response: resPrimary, modelUsed: used };
      } catch (primaryErr) {
        const formatted = extractApiError(primaryErr);
        // Never fallback across Gemini models on 429 or auth error; allow fast fallback on 503/404/timeout
        const shouldTryFastFallback =
          !formatted.isAuthError &&
          !routeAbort.didTimeOut() &&
          (formatted.status === 503 || formatted.status === 404 || formatted.status === 504);
        if (!shouldTryFastFallback) {
          throw primaryErr;
        }
        used = "gemini-3.1-flash-lite";
        const resFallback = await withRetry(
          () =>
            ai.models.generateContent({
              model: "gemini-3.1-flash-lite",
              contents: conversationContents,
              config: {
                systemInstruction,
                temperature: 0.78,
                abortSignal: routeAbort.signal,
              },
            }),
          2,
          routeAbort.signal
        );
        return { response: resFallback, modelUsed: used };
      } finally {
        clearTimeout(primaryTimer);
      }
    });

    const parsed = parseCompanionResponse(response.text ?? "");
    if (!parsed.reply) {
      res.status(502).json({ error: "ZOYA did not receive a valid response from Gemini." });
      return;
    }

    res.json({
      reply: parsed.reply,
      expression: parsed.expression,
      suggestedMemory: parsed.suggestedMemory,
      codeSnippet: parsed.codeSnippet,
      model: modelUsed,
    });
  } catch (err) {
    if (!res.headersSent) {
      sendGeminiRouteError(res, err, false);
    }
  } finally {
    routeAbort.cleanup();
  }
});

app.get("/favicon.ico", (_req, res) => {
  res.status(204).end();
});

function normalizeAudioMimeType(rawMime: string): string {
  const base = rawMime.split(";")[0].trim().toLowerCase();
  if (base === "audio/x-wav" || base === "audio/wave") return "audio/wav";
  if (base === "audio/m4a" || base === "audio/x-m4a") return "audio/mp4";
  if (base === "video/webm") return "audio/webm";
  if (base === "audio/opus") return "audio/ogg";
  return base || "audio/webm";
}

function isValidBase64Audio(b64: string): boolean {
  if (!b64 || b64.length < 16) return false;
  return /^[A-Za-z0-9+/=\r\n]+$/.test(b64);
}

app.post("/api/zoya/transcribe", async (req, res) => {
  const routeAbort = createRequestAbortSignal(res, 27_000);
  try {
    const rawInput = typeof req.body?.audioBase64 === "string" ? req.body.audioBase64.trim() : "";
    const audioBase64 = rawInput.replace(/^data:[^;]+;base64,/i, "").replace(/\s+/g, "");
    const rawMime = typeof req.body?.mimeType === "string" ? req.body.mimeType : "audio/webm";
    const mimeType = normalizeAudioMimeType(rawMime);
    const language = typeof req.body?.language === "string" ? req.body.language : "HINGLISH";

    if (!audioBase64 || !isValidBase64Audio(audioBase64)) {
      res.status(400).json({ error: "Audio payload is empty or invalid Base64." });
      return;
    }

    const decodedBuf = Buffer.from(audioBase64, "base64");
    if (decodedBuf.length < 128) {
      res.status(400).json({ error: `Recorded audio is too small (${decodedBuf.length} bytes). Please speak longer.` });
      return;
    }

    if (mimeType === "audio/wav") {
      const riff = decodedBuf.subarray(0, 4).toString("ascii");
      const wave = decodedBuf.subarray(8, 12).toString("ascii");
      if (riff !== "RIFF" || wave !== "WAVE" || decodedBuf.length <= 44) {
        res.status(400).json({ error: "WAV audio header is missing or corrupted." });
        return;
      }
    }

    const langHint =
      language === "HINDI"
        ? "The speaker is speaking Hindi."
        : language === "ENGLISH"
          ? "The speaker is speaking English."
          : "The speaker may be speaking English, Hindi, or Hinglish (mixed Hindi and English).";

    const transcribeInline = async (model: string, apiVersion: string | undefined, b64: string, mime: string) => {
      const ai = getGeminiClient(apiVersion, GEMINI_TRANSCRIBE_TIMEOUT_MS);
      const response = await withRetry(
        () =>
          ai.models.generateContent({
            model,
            contents: {
              parts: [
                {
                  inlineData: {
                    mimeType: mime,
                    data: b64,
                  },
                },
                {
                  text: `Transcribe the spoken audio accurately as plain text only. ${langHint} If there is silence or no clear speech, return an empty string.`,
                },
              ],
            },
            config: {
              abortSignal: routeAbort.signal,
            },
          }),
        2,
        routeAbort.signal
      );
      return (response.text ?? "").trim();
    };

    const attempts: Array<{ model: string; apiVersion?: string }> = [
      { model: "gemini-3.5-transcribe", apiVersion: "v1beta" },
      { model: "gemini-3.1-flash-lite", apiVersion: "v1beta" },
      { model: "gemini-4-hydrogen" },
    ];

    let activeB64 = audioBase64;
    let activeMime = mimeType;
    let didTranscodeToWav = false;

    const transcribeResult = await runExclusiveGeminiVoiceCall(false, async () => {
      let lastError: unknown = new Error("Audio transcription failed.");
      for (const attempt of attempts) {
        if (routeAbort.signal.aborted) break;
        try {
          const transcript = await transcribeInline(attempt.model, attempt.apiVersion, activeB64, activeMime);
          return {
            transcript,
            model: didTranscodeToWav ? `${attempt.model} (wav-normalized)` : attempt.model,
            mimeType: activeMime,
            bytes: decodedBuf.length,
          };
        } catch (innerErr) {
          lastError = innerErr;
          const formatted = extractApiError(innerErr);
          console.error(
            `[/api/zoya/transcribe] model=${attempt.model} mime=${activeMime} bytes=${decodedBuf.length} status=${formatted.status}: ${formatted.message}`
          );

          if (formatted.isAuthError || formatted.status === 429 || routeAbort.signal.aborted) {
            throw innerErr;
          }

          if (formatted.status === 400 && !didTranscodeToWav && activeMime !== "audio/wav") {
            didTranscodeToWav = true;
            const wavBase64 = await transcodeToWav16k(audioBase64, mimeType);
            if (wavBase64) {
              activeB64 = wavBase64;
              activeMime = "audio/wav";
              try {
                const transcript = await transcribeInline(attempt.model, attempt.apiVersion, activeB64, activeMime);
                return {
                  transcript,
                  model: `${attempt.model} (wav-normalized)`,
                  mimeType: activeMime,
                  bytes: Buffer.from(wavBase64, "base64").length,
                };
              } catch (wavErr) {
                lastError = wavErr;
                const wavFormatted = extractApiError(wavErr);
                if (wavFormatted.status === 429 || routeAbort.signal.aborted) {
                  throw wavErr;
                }
                console.error(
                  `[/api/zoya/transcribe] wav-retry model=${attempt.model} status=${wavFormatted.status}: ${wavFormatted.message}`
                );
              }
            }
          }
        }
      }
      throw lastError;
    });

    res.json(transcribeResult);
  } catch (err) {
    const formatted = extractApiError(err);
    console.error(`[/api/zoya/transcribe] unhandled status=${formatted.status}: ${formatted.message}`);
    if (!res.headersSent) {
      sendGeminiRouteError(res, err, false);
    }
  } finally {
    routeAbort.cleanup();
  }
});

const ALLOWED_FEMALE_VOICES = new Set(["Kore", "Zephyr"]);
const ttsPhraseCache = new Map<string, string>();
const ttsInFlightMap = new Map<
  string,
  Promise<{ audioBase64: string; voice: string; usedFallbackVoice: boolean }>
>();

async function synthesizeGeminiVoiceAudio(
  text: string,
  voiceName: string,
  abortSignal?: AbortSignal
): Promise<string> {
  const ai = getGeminiClient("v1beta", GEMINI_TTS_TIMEOUT_MS);
  const ttsModels = ["gemini-3.8-flash-lite-tts", "gemini-3.8-flash-tts"];
  let lastErr: unknown;

  for (const ttsModel of ttsModels) {
    if (abortSignal?.aborted) break;
    try {
      const response = await withRetry(
        () =>
          ai.models.generateContent({
            model: ttsModel,
            contents: [
              {
                role: "user",
                parts: [{ text }],
              },
            ],
            config: {
              responseModalities: ["AUDIO"],
              speechConfig: {
                voiceConfig: {
                  prebuiltVoiceConfig: { voiceName },
                },
              },
              ...(abortSignal ? { abortSignal } : {}),
            },
          }),
        2,
        abortSignal
      );
      const audioBase64 = response.candidates?.[0]?.content?.parts?.[0]?.inlineData?.data;
      if (audioBase64) return audioBase64;
    } catch (modelErr) {
      lastErr = modelErr;
      const parsed = extractApiError(modelErr);
      if (
        parsed.isAuthError ||
        parsed.status === 429 ||
        abortSignal?.aborted ||
        (parsed.status !== 503 && parsed.status !== 404 && parsed.status !== 504)
      ) {
        throw modelErr;
      }
    }
  }

  throw (lastErr ?? new Error("TTS audio was not returned by Gemini."));
}

app.post("/api/zoya/tts", async (req, res) => {
  const routeAbort = createRequestAbortSignal(res, 25_000);
  let attemptedServerFallbackVoice = false;
  try {
    const text =
      typeof req.body?.text === "string"
        ? stripEmojisForTts(sanitizeForSpeech(req.body.text))
        : "";
    const requestedVoice =
      typeof req.body?.voiceName === "string" && ALLOWED_FEMALE_VOICES.has(req.body.voiceName)
        ? req.body.voiceName
        : "Kore";
    const voiceLocked = req.body?.voiceLocked === true;
    const allowVoiceFallback = !voiceLocked && req.body?.allowVoiceFallback !== false;

    if (!text) {
      res.status(400).json({ error: "No speech text provided." });
      return;
    }

    const cacheKey = `${requestedVoice}::${text}`;
    const cached = ttsPhraseCache.get(cacheKey);
    if (cached) {
      res.json({
        audioBase64: cached,
        mimeType: "audio/wav",
        voice: requestedVoice,
        requestedVoice,
        usedFallbackVoice: false,
      });
      return;
    }

    const existingInFlight = ttsInFlightMap.get(cacheKey);
    if (existingInFlight) {
      const result = await existingInFlight;
      res.json({
        audioBase64: result.audioBase64,
        mimeType: "audio/wav",
        voice: result.voice,
        requestedVoice,
        usedFallbackVoice: result.usedFallbackVoice,
      });
      return;
    }

    const taskPromise = runExclusiveGeminiVoiceCall(true, async () => {
      try {
        const audioBase64 = await synthesizeGeminiVoiceAudio(text, requestedVoice, routeAbort.signal);
        return { audioBase64, voice: requestedVoice, usedFallbackVoice: false };
      } catch (primaryErr) {
        const parsed = extractApiError(primaryErr);
        // Never switch Gemini voices when voiceLocked is true, on 429, auth error, or timeout
        if (parsed.isAuthError || parsed.status === 429 || parsed.status === 504 || !allowVoiceFallback) {
          throw primaryErr;
        }
        attemptedServerFallbackVoice = true;
        const fallbackVoice = requestedVoice === "Zephyr" ? "Kore" : "Zephyr";
        const fallbackCached = ttsPhraseCache.get(`${fallbackVoice}::${text}`);
        if (fallbackCached) {
          return { audioBase64: fallbackCached, voice: fallbackVoice, usedFallbackVoice: true };
        }
        const fallbackAudio = await synthesizeGeminiVoiceAudio(text, fallbackVoice, routeAbort.signal);
        return { audioBase64: fallbackAudio, voice: fallbackVoice, usedFallbackVoice: true };
      }
    });

    ttsInFlightMap.set(cacheKey, taskPromise);
    let result: { audioBase64: string; voice: string; usedFallbackVoice: boolean };
    try {
      result = await taskPromise;
    } finally {
      ttsInFlightMap.delete(cacheKey);
    }

    if (text.length <= 140) {
      if (ttsPhraseCache.size >= 24) {
        const oldestKey = ttsPhraseCache.keys().next().value;
        if (oldestKey) ttsPhraseCache.delete(oldestKey);
      }
      ttsPhraseCache.set(`${result.voice}::${text}`, result.audioBase64);
    }

    res.json({
      audioBase64: result.audioBase64,
      mimeType: "audio/wav",
      voice: result.voice,
      requestedVoice,
      usedFallbackVoice: result.usedFallbackVoice,
    });
  } catch (err) {
    if (!res.headersSent) {
      sendGeminiRouteError(res, err, true, {
        triedFallbackVoice: attemptedServerFallbackVoice,
      });
    }
  } finally {
    routeAbort.cleanup();
  }
});

const ANDROID_PROJECT_FILES = [
  ".github/workflows/android-release.yml",
  "app/src/main/kotlin/com/zoya/ai/MainActivity.kt",
  "app/src/main/kotlin/com/zoya/ai/controller/ZoyaAssistantController.kt",
  "app/src/main/kotlin/com/zoya/ai/service/FloatingZoyaService.kt",
  "app/src/main/kotlin/com/zoya/ai/service/WakeWordForegroundService.kt",
  "app/src/main/kotlin/com/zoya/ai/service/DailyCareReminderReceiver.kt",
  "app/src/main/kotlin/com/zoya/ai/service/ZoyaAccessibilityService.kt",
  "app/src/main/kotlin/com/zoya/ai/service/OverlayLifecycleOwner.kt",
  "app/src/main/kotlin/com/zoya/ai/ui/ZoyaScreen.kt",
  "app/src/main/kotlin/com/zoya/ai/ui/EntertainmentScreen.kt",
  "app/src/main/kotlin/com/zoya/ai/ui/DailyCareScreen.kt",
  "app/src/main/kotlin/com/zoya/ai/ui/AppsControlsScreen.kt",
  "app/src/main/kotlin/com/zoya/ai/ui/CodingWorkspaceScreen.kt",
  "app/src/main/kotlin/com/zoya/ai/ui/ApiKeySettingsScreen.kt",
  "app/src/main/kotlin/com/zoya/ai/ui/ZoyaViewModel.kt",
  "app/src/main/kotlin/com/zoya/ai/ui/components/ZoyaOrbCanvas.kt",
  "app/src/main/kotlin/com/zoya/ai/ui/theme/ZoyaTheme.kt",
  "app/src/main/kotlin/com/zoya/ai/voice/ZoyaVoiceManager.kt",
  "app/src/main/kotlin/com/zoya/ai/voice/FemaleTtsManager.kt",
  "app/src/main/kotlin/com/zoya/ai/voice/VoicePreferencesDataStore.kt",
  "app/src/main/kotlin/com/zoya/ai/voice/OfflineWakeWordEngine.kt",
  "app/src/main/kotlin/com/zoya/ai/voice/SpeechRecognitionManager.kt",
  "app/src/main/kotlin/com/zoya/ai/data/SecureApiKeyStore.kt",
  "app/src/main/kotlin/com/zoya/ai/data/GeminiVoiceClient.kt",
  "app/src/main/kotlin/com/zoya/ai/data/GeminiPayloadCodec.kt",
  "app/src/main/kotlin/com/zoya/ai/data/CompanionMemoryStore.kt",
  "app/src/main/kotlin/com/zoya/ai/data/DailyCareStore.kt",
  "app/src/main/kotlin/com/zoya/ai/data/DailyCareScheduler.kt",
  "app/src/main/kotlin/com/zoya/ai/data/CompanionActionRouter.kt",
  "app/src/main/kotlin/com/zoya/ai/data/EntertainmentEngine.kt",
  "app/src/main/kotlin/com/zoya/ai/data/AndroidActionManager.kt",
  "app/src/main/kotlin/com/zoya/ai/data/AppLauncher.kt",
  "app/src/main/kotlin/com/zoya/ai/data/ContactCallManager.kt",
  "app/src/main/kotlin/com/zoya/ai/data/CodingWorkspaceManager.kt",
  "app/src/main/kotlin/com/zoya/ai/data/WakeGreetingMatcher.kt",
  "app/src/main/kotlin/com/zoya/ai/model/VoiceModels.kt",
  "app/src/main/AndroidManifest.xml",
  "app/src/main/res/values/strings.xml",
  "app/src/main/res/values/themes.xml",
  "app/src/main/res/xml/zoya_accessibility_config.xml",
  "app/proguard-rules.pro",
  "app/build.gradle.kts",
  "gradle/libs.versions.toml",
  "app/src/test/kotlin/com/zoya/ai/GeminiPayloadCodecTest.kt",
  "app/src/test/kotlin/com/zoya/ai/FemaleVoiceSelectorTest.kt",
  "app/src/test/kotlin/com/zoya/ai/PermanentVoiceLockTest.kt",
  "app/src/test/kotlin/com/zoya/ai/WakeGreetingMatcherTest.kt",
  "app/src/test/kotlin/com/zoya/ai/HandsFreeWakeAndContinuousTest.kt",
  "app/src/test/kotlin/com/zoya/ai/EntertainmentAndAssistantUpdateTest.kt",
  "app/src/test/kotlin/com/zoya/ai/DailyCareAndCompanionTest.kt",
  "app/src/test/kotlin/com/zoya/ai/SecureApiConfigTest.kt",
  "app/src/test/kotlin/com/zoya/ai/CompanionFeaturesTest.kt",
  "app/src/test/kotlin/com/zoya/ai/VoiceCommandRoutingTest.kt",
  "app/src/test/kotlin/com/zoya/ai/YouTubeActionRouterTest.kt",
  "app/src/test/kotlin/com/zoya/ai/AppLauncherAndActionRouterTest.kt",
  "app/src/test/kotlin/com/zoya/ai/GeminiToolCallingTest.kt",
  "app/src/test/kotlin/com/zoya/ai/CodingWorkspaceManagerTest.kt",
  "README.md",
];

app.get("/api/project/files", (_req, res) => {
  const files = ANDROID_PROJECT_FILES.map((relPath) => {
    const absPath = path.resolve(__dirname, relPath);
    const content = fs.existsSync(absPath) ? fs.readFileSync(absPath, "utf-8") : "";
    return { path: relPath, content };
  }).filter((item) => item.content.length > 0);

  res.json({ files });
});

async function startServer() {
  if (process.env.NODE_ENV !== "production") {
    const { createServer: createViteServer } = await import("vite");
    const vite = await createViteServer({
      server: { middlewareMode: true },
      appType: "spa",
    });
    app.use(vite.middlewares);
  } else {
    const distDir = path.resolve(__dirname, "dist");
    app.use(express.static(distDir));
    app.get("*", (_req, res) => {
      res.sendFile(path.join(distDir, "index.html"));
    });
  }

  app.listen(PORT, "0.0.0.0", () => {
    console.log(`ZOYA AI server listening on http://localhost:${PORT}`);
  });
}

startServer();
