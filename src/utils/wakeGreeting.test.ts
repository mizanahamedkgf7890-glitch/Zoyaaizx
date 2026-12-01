import assert from "node:assert/strict";
import test from "node:test";
import {
  WAKE_GREETINGS,
  matchWakeGreeting,
  pickNonRepeatingWakeGreeting,
} from "./wakeGreeting.ts";

test("wake greetings sound like a warm companion rather than customer support", () => {
  for (const line of Object.values(WAKE_GREETINGS)) {
    assert.equal(line.includes("क्या मदद कर सकती हूँ"), false);
    assert.equal(line.includes("How can I help"), false);
  }
});

test("matchWakeGreeting detects Hello/Hey/Hi/Zoya Zoya when enabled", () => {
  assert.equal(matchWakeGreeting("Hey Zoya!")?.triggerPhrase, "Hey Zoya");
  assert.equal(matchWakeGreeting("Hello Zoya")?.triggerPhrase, "Hello Zoya");
  assert.equal(matchWakeGreeting("हाय ज़ोया")?.triggerPhrase, "Hi Zoya");
  assert.equal(matchWakeGreeting("Zoya Zoya")?.triggerPhrase, "Zoya Zoya");
  assert.equal(matchWakeGreeting("Hey Zoya", false), null);
});

test("pickNonRepeatingWakeGreeting avoids repeating the previous greeting", () => {
  const first = pickNonRepeatingWakeGreeting("Hey Zoya", null, "Rehan Boss");
  const second = pickNonRepeatingWakeGreeting("Hey Zoya", first, "Rehan Boss");
  assert.notEqual(second, first);
  assert.equal(first.includes("Rehan Boss"), true);
  assert.equal(second.includes("Rehan Boss"), true);
});
