export interface WakeGreetingMatch {
  triggerPhrase: "Hello Zoya" | "Hey Zoya" | "Hi Zoya" | "Zoya Zoya";
  greetingText: string;
}

export const WAKE_GREETINGS = {
  HELLO: "Hello Rehan Boss! 😊 Aaj aapse baat karke achha laga. Aaj ka din kaisa raha?",
  HEY: "Arey Rehan Boss! ❤️ Kaise hain aap? Aaj ka din kaisa raha?",
  HI: "Haan ji Rehan Boss! Aapki tabiyat kaisi hai? Aaj kya special hua? 😊",
  ZOYA_ZOYA: "Haan ji Rehan Boss! ❤️ Bataiye, abhi kya kar rahe hain?",
} as const;

const ZOYA_TOKEN = "(?:zoya|zoia|ज़ोया|जोया)";
const HELLO_REGEX = new RegExp(`^(?:hello|hallo|हेलो|हैलो)\\s+${ZOYA_TOKEN}$`);
const HEY_REGEX = new RegExp(`^(?:hey|हे)\\s+${ZOYA_TOKEN}$`);
const HI_REGEX = new RegExp(`^(?:hi|हाय|हाई)\\s+${ZOYA_TOKEN}$`);
const ZOYA_ZOYA_REGEX = new RegExp(`^${ZOYA_TOKEN}\\s+${ZOYA_TOKEN}$`);

export function matchWakeGreeting(transcript: string, enabled = true): WakeGreetingMatch | null {
  if (!enabled) {
    return null;
  }

  const normalized = transcript
    .trim()
    .toLowerCase()
    .replace(/[.,!?।"'`~:;]+/g, " ")
    .replace(/\s+/g, " ")
    .trim();

  if (!normalized) {
    return null;
  }

  if (HELLO_REGEX.test(normalized)) {
    return { triggerPhrase: "Hello Zoya", greetingText: WAKE_GREETINGS.HELLO };
  }
  if (HEY_REGEX.test(normalized)) {
    return { triggerPhrase: "Hey Zoya", greetingText: WAKE_GREETINGS.HEY };
  }
  if (HI_REGEX.test(normalized)) {
    return { triggerPhrase: "Hi Zoya", greetingText: WAKE_GREETINGS.HI };
  }
  if (ZOYA_ZOYA_REGEX.test(normalized)) {
    return { triggerPhrase: "Zoya Zoya", greetingText: WAKE_GREETINGS.ZOYA_ZOYA };
  }

  return null;
}

export function pickNonRepeatingWakeGreeting(
  triggerPhrase: WakeGreetingMatch["triggerPhrase"],
  lastGreeting: string | null | undefined,
  bossName = "Rehan Boss"
): string {
  const name = bossName.trim() || "Rehan Boss";
  const poolByPhrase: Record<WakeGreetingMatch["triggerPhrase"], string[]> = {
    "Hey Zoya": [
      `Arey ${name}! ❤️ Kaise hain aap? Aaj ka din kaisa raha?`,
      `Haan ji ${name}! Aapki tabiyat kaisi hai? Aaj kya special hua? 😊`,
      `Arey ${name}! Abhi kya kar rahe hain? Aapne khana khaya ya nahi?`,
    ],
    "Hello Zoya": [
      `Hello ${name}! 😊 Aaj aapse baat karke achha laga. Aaj ka din kaisa raha?`,
      `Haan ji ${name}! Aap thake hue toh nahi hain? Apna khayal bhi rakha kijiye.`,
      `Arey ${name}! ❤️ Kaise hain aap? Aaj kuch mazedaar hua kya?`,
    ],
    "Hi Zoya": [
      `Haan ji ${name}! Aapki tabiyat kaisi hai? Aaj kya special hua? 😊`,
      `Arey ${name}! Abhi kya kar rahe hain? Sab badhiya chal raha hai na?`,
      `Hello ${name}! Aaj aapse baat karke achha laga. ❤️`,
    ],
    "Zoya Zoya": [
      `Haan ji ${name}! ❤️ Bataiye, abhi kya kar rahe hain?`,
      `Arey ${name}! Main sun rahi hoon, aaj kya baatein karni hain? 😊`,
    ],
  };

  const options = poolByPhrase[triggerPhrase] ?? [WAKE_GREETINGS.HEY];
  const candidate = options.find((line) => line !== lastGreeting?.trim());
  return candidate ?? options[0];
}
