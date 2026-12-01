export type AnimeExpression =
  | "neutral"
  | "happy"
  | "caring"
  | "playful"
  | "celebrating";

export interface CompanionMemoryState {
  memoryEnabled: boolean;
  wakeGreetingEnabled: boolean;
  userName: string;
  favoriteMusic: string;
  codingFocus: string;
  notes: string[];
}

export interface CompanionAction {
  kind: "youtube" | "music" | "android_app";
  label: string;
  detail: string;
  externalUrl?: string;
}

export interface PendingMemorySuggestion {
  fact: string;
}

export const COMPANION_MEMORY_STORAGE_KEY = "zoya_companion_memory_v1";

export const DEFAULT_COMPANION_MEMORY: CompanionMemoryState = {
  memoryEnabled: true,
  wakeGreetingEnabled: true,
  userName: "Rehan Boss",
  favoriteMusic: "",
  codingFocus: "",
  notes: [],
};

export function loadCompanionMemory(): CompanionMemoryState {
  try {
    const raw = window.localStorage.getItem(COMPANION_MEMORY_STORAGE_KEY);
    if (!raw) return DEFAULT_COMPANION_MEMORY;
    const parsed = JSON.parse(raw) as Partial<CompanionMemoryState>;
    return {
      memoryEnabled:
        typeof parsed.memoryEnabled === "boolean"
          ? parsed.memoryEnabled
          : DEFAULT_COMPANION_MEMORY.memoryEnabled,
      wakeGreetingEnabled:
        typeof parsed.wakeGreetingEnabled === "boolean"
          ? parsed.wakeGreetingEnabled
          : DEFAULT_COMPANION_MEMORY.wakeGreetingEnabled,
      userName:
        typeof parsed.userName === "string" && parsed.userName.trim()
          ? parsed.userName.trim().slice(0, 48)
          : DEFAULT_COMPANION_MEMORY.userName,
      favoriteMusic:
        typeof parsed.favoriteMusic === "string"
          ? parsed.favoriteMusic.trim().slice(0, 80)
          : "",
      codingFocus:
        typeof parsed.codingFocus === "string"
          ? parsed.codingFocus.trim().slice(0, 80)
          : "",
      notes: Array.isArray(parsed.notes)
        ? parsed.notes
            .filter((item): item is string => typeof item === "string" && item.trim().length > 0)
            .map((item) => item.trim().slice(0, 140))
            .slice(0, 8)
        : [],
    };
  } catch {
    return DEFAULT_COMPANION_MEMORY;
  }
}

export function saveCompanionMemory(memory: CompanionMemoryState): void {
  try {
    window.localStorage.setItem(COMPANION_MEMORY_STORAGE_KEY, JSON.stringify(memory));
  } catch {
    // Ignore storage failures in restricted browsing modes
  }
}

export function sanitizeExternalHttpsUrl(rawUrl: string): string | null {
  try {
    const parsed = new URL(rawUrl);
    if (parsed.protocol !== "https:") return null;
    return parsed.toString();
  } catch {
    return null;
  }
}

export interface ParsedCompanionIntent {
  action: CompanionAction | null;
  spokenAck?: string;
  expression?: AnimeExpression;
  explicitMemoryCandidate?: string;
}

const KNOWN_ANDROID_APPS = [
  "whatsapp",
  "youtube",
  "spotify",
  "chrome",
  "camera",
  "settings",
  "calculator",
  "clock",
  "gmail",
  "maps",
  "calendar",
  "telegram",
  "instagram",
  "notes",
];

export function parseCompanionCommand(transcript: string): ParsedCompanionIntent {
  const clean = transcript.trim();
  if (!clean) return { action: null };

  // 1. YouTube search / play commands (Hindi, Hinglish & English)
  const ytMatch =
    clean.match(
      /^(?:(?:hey|hello|hi)\s+)?(?:zoya[\s,:-]+)?(?:(?:play|search|open|find|chalao|sunao|lagao|bajao)\s+)?(.+?)\s+(?:on|in|pe|par)\s+youtube(?:\s+(?:search\s+karo|play\s+karo|chalao|lagao|bajao|sunao|please|karo))*[.!?]*$/i
    ) ||
    clean.match(/^(?:(?:hey|hello|hi)\s+)?(?:zoya[\s,:-]+)?youtube\s+(?:pe|par|on|search|play)\s+(.+?)[.!?]*$/i) ||
    clean.match(/^(?:(?:hey|hello|hi)\s+)?(?:zoya[\s,:-]+)?(.+?)\s+(?:search\s+karo|खोजो|सर्च\s+करो)[.!?]*$/i) ||
    clean.match(
      /^(?:(?:hey|hello|hi)\s+)?(?:zoya[\s,:-]+)?(.+?)\s+(?:(?:ka|ke|ki)\s+)?(?:gana|gaana|gane|gaane|song|songs)\s+(?:chalao|lagao|bajao|sunao|play|search\s+karo)[.!?]*$/i
    );

  if (ytMatch && ytMatch[1]?.trim()) {
    const rawQuery = ytMatch[1]
      .trim()
      .replace(/^(?:play|search|find|chalao|lagao|sunao|bajao)\s+/i, "")
      .replace(/\s+(?:search\s+karo|play\s+karo|chalao|lagao|bajao|sunao|please|karo)$/i, "")
      .trim();

    const genericOnly = /^(?:(?:koi|ek|a|some|kuch|achha|acha)\s+)*(?:gana|gaana|gane|song|songs|music|video)$/i.test(
      rawQuery
    );
    if (!rawQuery || genericOnly) {
      return {
        action: null,
        expression: "happy",
        spokenAck:
          "Aap kaunsa gana ya kis singer ka gana sunna chahte hain? Naam bataiye, main YouTube par search kar dungi.",
      };
    }

    const cleanedPossessive = rawQuery.replace(/\s+(?:ka|ke|ki)\s+(?:gana|gaana|gane|gaane|song|songs)$/i, "").trim();
    const displaySubject = cleanedPossessive || rawQuery;
    const searchQuery =
      displaySubject !== rawQuery ? `${displaySubject} song` : rawQuery;

    const safeUrl = sanitizeExternalHttpsUrl(
      `https://www.youtube.com/results?search_query=${encodeURIComponent(searchQuery)}`
    );
    return {
      action: safeUrl
        ? {
            kind: "youtube",
            label: `YouTube Search: ${displaySubject}`,
            detail: "Open YouTube search results",
            externalUrl: safeUrl,
          }
        : null,
      expression: "happy",
      spokenAck: `Ji, YouTube par "${displaySubject}" search kar rahi hoon.`,
    };
  }

  if (
    /^(?:(?:hey|hello|hi)\s+)?(?:zoya[\s,:-]+)?(?:(?:koi|ek|a|some)\s+)?(?:gana|gaana|song|songs)\s+(?:lagao|chalao|bajao|sunao|play\s+karo)[.!?]*$/i.test(
      clean
    )
  ) {
    return {
      action: null,
      expression: "happy",
      spokenAck:
        "Aap kaunsa gana ya kis artist ka gana sunna chahte hain? Naam bataiye, main YouTube par search kar dungi.",
    };
  }

  // 2. Music play command (non-YouTube explicit -> YouTube Music / YouTube search shortcut)
  const musicMatch = clean.match(
    /^(?:zoya[\s,:-]+)?(?:play|sunao|chalao|lagao)\s+(?:some\s+|ek\s+)?(.+?(?:music|playlist|lofi|lo-fi|beats).*)$/i
  );
  if (musicMatch && musicMatch[1]?.trim()) {
    const query = musicMatch[1].trim();
    const safeUrl = sanitizeExternalHttpsUrl(
      `https://music.youtube.com/search?q=${encodeURIComponent(query)}`
    );
    return {
      action: safeUrl
        ? {
            kind: "music",
            label: `Play Music: ${query}`,
            detail: "Open in YouTube Music",
            externalUrl: safeUrl,
          }
        : null,
      expression: "playful",
      spokenAck: `Bilkul! "${query}" ke liye music link ready hai. Aaj vibe set karte hain!`,
    };
  }

  // 3. Open YouTube / Spotify / Android Apps
  const openAppMatch =
    clean.match(
      /^(?:(?:hey|hello|hi)\s+)?(?:zoya[\s,:-]+)?(?:open|launch|start|kholo|khol\s*do)\s+([a-zA-Z0-9 ._-]{2,28})[.!?]*$/i
    ) ||
    clean.match(
      /^(?:(?:hey|hello|hi)\s+)?(?:zoya[\s,:-]+)?([a-zA-Z0-9 ._-]{2,24})\s+(?:kholo|khol\s*do|open\s+karo|open\s+kar\s*do|chalu\s+karo|chala\s*do)[.!?]*$/i
    );

  if (openAppMatch && openAppMatch[1]) {
    const rawTarget = openAppMatch[1].trim().toLowerCase();
    const matchedApp = KNOWN_ANDROID_APPS.find(
      (app) => rawTarget === app || rawTarget.includes(app)
    );
    if (matchedApp === "youtube") {
      const safeUrl = sanitizeExternalHttpsUrl("https://www.youtube.com");
      return {
        action: safeUrl
          ? {
              kind: "youtube",
              label: "Open YouTube",
              detail: "Launches YouTube app in Android APK / opens YouTube in browser",
              externalUrl: safeUrl,
            }
          : null,
        expression: "happy",
        spokenAck: "Ji Rehan Boss, YouTube open kar rahi hoon!",
      };
    }
    if (matchedApp === "spotify") {
      const safeUrl = sanitizeExternalHttpsUrl("https://open.spotify.com");
      return {
        action: safeUrl
          ? {
              kind: "music",
              label: "Open Spotify",
              detail: "Tap to open Spotify",
              externalUrl: safeUrl,
            }
          : null,
        expression: "happy",
        spokenAck: "Ji Rehan Boss, Spotify khol rahi hoon!",
      };
    }
    if (matchedApp) {
      const appTitle = matchedApp.charAt(0).toUpperCase() + matchedApp.slice(1);
      return {
        action: {
          kind: "android_app",
          label: `Android AppLauncher: ${appTitle}`,
          detail: "Native startActivity() launch inside the ZOYA Android APK",
        },
        expression: "happy",
        spokenAck: `Ji Rehan Boss, Android APK me ${appTitle} turant AppLauncher se khol diya jayega (web preview me native Android intents browser se launch nahi hote).`,
      };
    }
  }

  // 4. Explicit "remember that..." user command
  const memoryMatch = clean.match(
    /(?:remember\s+(?:that\s+)?|yaad\s+rakhna\s+(?:ki\s+)?|save\s+to\s+memory[:\s]+)(.+)$/i
  );
  if (memoryMatch && memoryMatch[1]?.trim().length >= 3) {
    return {
      action: null,
      explicitMemoryCandidate: memoryMatch[1].trim().slice(0, 140),
    };
  }

  return { action: null };
}

export function inferExpressionFromText(text: string): AnimeExpression {
  const lower = text.toLowerCase();
  if (
    /congrat|proud|awesome|amazing|celebrat|shabaash|badhai|wah|kamaal|jeeta|success|great job|yay/.test(
      lower
    )
  ) {
    return "celebrating";
  }
  if (
    /sorry|care|hug|don't worry|mat ghabrao|himmat|tension|sad|tired|stress|bura|udaas|disappoint|support|saath hoon/.test(
      lower
    )
  ) {
    return "caring";
  }
  if (
    /haha|hehe|joke|funny|cute|masti|mazak|chuckle|smile|playful|vibe|music/.test(lower)
  ) {
    return "playful";
  }
  if (/namaste|hello|hi|hey|happy|welcome|khushi|good morning|good evening/.test(lower)) {
    return "happy";
  }
  return "neutral";
}

export function buildCompanionWelcomeLine(memory: CompanionMemoryState): string {
  const hour = new Date().getHours();
  const name = memory.memoryEnabled && memory.userName ? memory.userName : "Rehan Boss";
  if (hour >= 5 && hour < 12) {
    return `Good morning ${name}! Aaj ka din achha rahe. Aapki tabiyat kaisi hai? 😊`;
  }
  if (hour >= 12 && hour < 16) {
    return `${name}, lunch kar liya? Apna khayal bhi rakha kijiye. 😊`;
  }
  if (hour >= 16 && hour < 21) {
    return `Arey ${name}! ❤️ Aaj aapka din kaisa raha? Aaj kya special hua?`;
  }
  return `Good night ${name}! Achhe se rest kijiye, aap thake hue toh nahi hain? 😊`;
}
