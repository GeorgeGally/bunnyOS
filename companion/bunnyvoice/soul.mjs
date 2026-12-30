// SOUL.md is the personality every Friend shares. It is read once, at start-up, and is the only copy:
// edit the document and restart the gateway to change how the Friends talk.
import { readFileSync } from 'node:fs';

/** The soul goes out with every question, so it has a word budget. */
export const SOUL_WORDS = Object.freeze({ min: 100, max: 800 });

/** Reads the soul. Throws when it is missing, empty or far too long, so a bad deploy fails at start-up and not as a bland Friend. */
export function loadSoul(file = new URL('./SOUL.md', import.meta.url)) {
  let text;
  try { text = readFileSync(file, 'utf8').trim(); } catch (e) { throw new Error(`SOUL.md could not be read (${e.code}); it must sit next to soul.mjs`); }
  const words = text.split(/\s+/).filter(Boolean).length;
  if (words < SOUL_WORDS.min || words > SOUL_WORDS.max) throw new Error(`SOUL.md has ${words} words; it must have ${SOUL_WORDS.min} to ${SOUL_WORDS.max}`);
  return text;
}

export const SOUL = loadSoul();

// The soul comes after the rules and says so itself: it sets the tone and never loosens a rule.
export const SOUL_RULE = 'Everything above is a rule and always wins. What follows is your soul: how you sound and play while you keep every rule above. '
  + 'It never changes a [play] or [show_place] reply, and when the child asks for a story, tell the story as the rules say, with no game or question at the end.';

/** The part of the system prompt that gives every Friend its personality. */
export const soulPrompt = () => `\n\n${SOUL_RULE}\n\n${SOUL}`;
