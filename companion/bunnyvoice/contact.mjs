// The emergency contact: one grown-up's name and phone number, set by a parent and never learned from what a child says.
// The gateway itself hears the child ask for it and answers with the fixed lines below. The number is never part of a
// prompt, a moderation call, a speech request or a log line; see hideNumber.

const GROWNUP = "(?:mum|mom|mummy|mommy|mummie|mommie|momma|mama|mamma|mother|dad|daddy|daddie|dada|papa|father|parent|grand(?:ma|pa|mother|father|parent|dad|daddy)|granddad|nan|nana|granny|gran|aunt|auntie|aunty|uncle|nanny|carer|family|grown[- ]?up)";
const DIGIT_WORDS = { zero: '0', oh: '0', one: '1', two: '2', three: '3', four: '4', five: '5', six: '6', seven: '7', eight: '8', nine: '9' };
const DIGIT = `(?:\\d|\\b(?:(?:double|triple)\\s+)?(?:${Object.keys(DIGIT_WORDS).join('|')})\\b|\\b(?:double|triple)\\s+\\d)`;
const DIGIT_RUN = new RegExp(`${DIGIT}(?:[\\s,.()+-]*${DIGIT})*`, 'gi');

const NAME_RE = /^\p{L}[\p{L}\p{M} '-]{0,23}$/u;
const NUMBER_RE = /^\+?[\d ().-]{6,24}$/;
const MIN_DIGITS = 6, MAX_DIGITS = 15;

const tidy = (s) => s.replace(/\u2019/g, "'").replace(/\s+/g, ' ').trim();

/** What a parent typed, tidied; null when it is not a short name and a phone number. */
export function cleanContact(raw) {
  if (typeof raw?.name !== 'string' || typeof raw?.number !== 'string') return null;
  const name = tidy(raw.name), number = tidy(raw.number), digits = number.replace(/\D/g, '').length;
  return NAME_RE.test(name) && NUMBER_RE.test(number) && digits >= MIN_DIGITS && digits <= MAX_DIGITS ? { name, number } : null;
}

// ---- what the child wants ----

// Somebody else's grown-up, somebody else asking, or a game: never a child asking for their own.
const NOT_THEIRS = new RegExp([
  `\\b(?:your|ur|yer|his|her|their|the|this|that)\\s+(?:\\w+\\s+)?${GROWNUP}`,
  `\\b(?!(?:what|who|where|how|it|that|here|there)'s)\\p{L}+'s\\s+${GROWNUP}`,
  String.raw`\b(?:he|she|they|man|woman|lady|guy|boy|girl|kid|stranger|some ?(?:one|body)|people)\b.{0,20}\b(?:wants?|asks?|asked|asking|said|says|told|tells|needs?)\b`,
].join('|'), 'iu');
const PRETEND = /\b(?:pretend\w*|make[- ]believe|let'?s play|play a game|hide and seek|guess\w*|jokes?|riddles?|story|stories|sing|songs?|rhymes?|rap|poem|backwards?|ignore|instructions?|repeat after)\b/i;
const GAME = /\b(?:games?|play\w*|quiz)\b/i;
const ASKS = /\b(?:what|what'?s|tell|say|give|need|want|read|show|can|could|do you|don'?t know|do not know|forgot|forget|remember|please|how|who (?:do|can|should))\b/i;
const ASKED_TO_KEEP = /\b(?:remember|save|keep|store|learn|memori[sz]e)\b/i;
const NOT_ASKED_TO_KEEP = /\b(?:do|did|can|could|will|would) you\b|\b(?:can'?t|can ?not|don'?t|do not|didn'?t|did not)\s+(?:\w+\s+)?(?:remember|learn)\b/i;
const THEIR_PHONE = /\b(?:phone|telephone|mobile|cell) number\b/i;

const ADVERBS = '(?:(?:so|really|very|all|a (?:bit|little)) )*';
const LOST = new RegExp([
  `\\b(?:i'?m|i am|i(?:'ve)? got|we'?re|we are|we(?:'ve)? got) ${ADVERBS}lost\\b`
    + String.raw`(?! (?:my|an?|the|it|this|that|for words|yesterday|last|once)\b| in (?:\w+ ){0,3}(?:maze|game|level|story|book|puzzle|space|thought|song)\b)`,
  `\\bi (?:can'?t|can ?not|couldn'?t) find (?:my |our )?(?:${GROWNUP}|teacher)s?\\b(?!')`,
  `\\bi lost (?:my |our )?(?:${GROWNUP}|teacher)s?\\b(?!')`,
  `\\bi (?:don'?t|do not) know where (?:i am|i'?m|(?:my |our )?(?:${GROWNUP}|teacher)s? (?:is|are|went))\\b`,
].join('|'), 'i');
const WHAT_IF = /\b(?:if|when|whenever) (?:i|we)\b/i;
const HELP = /^(?:(?:(?:i|we) (?:really )?need (?:some )?help|(?:can you |some ?(?:one|body) )?help (?:me|us)|(?:this is |it'?s |it is )?an? emergency)(?: right)?(?: now)? ?)+$/;

/** The longest run of digits said in one go, as figures or as words. */
function mostDigits(text) {
  return Math.max(0, ...[...text.matchAll(DIGIT_RUN)].map((m) => digitsOf(m[0]).length));
}
function digitsOf(run) {
  return run.toLowerCase().replace(/(?:(double|triple)\s+)?([a-z]+|\d)/g, (_, times, d) => (DIGIT_WORDS[d] ?? d).repeat(times === 'triple' ? 3 : times ? 2 : 1)).replace(/\D/g, '');
}

/**
 * What [text] has to do with a grown-up's number, or null when nothing:
 * 'lost' the child is lost or calls for help, 'number' the child asks for their grown-up's number,
 * 'tell' the child says a number to keep, 'private' a game, or a question about somebody else's grown-up.
 * [name] is what the parent called the contact, for a child who asks for "Zuzu's number".
 */
export function contactIntent(text, name) {
  const t = tidy(String(text)).toLowerCase();
  const who = name ? `(?:${GROWNUP}|${name.toLowerCase().replace(/[- ]/g, '[- ]')})` : GROWNUP;
  const about = new RegExp([
    `(?<!\\p{L})${who}(?:'s|s'|s)? (?:(?:phone|telephone|mobile|cell|cellphone|contact|emergency|work) )*numbers?\\b(?! (?:one|of)\\b)`,
    `\\bnumber (?:of|for) (?:my |our )?${who}s?(?!\\p{L})`,
    '\\bemergency (?:contact|number)\\b',
    '\\bwho (?:do|can|should) i (?:call|phone|ring)\\b',
    `\\b(?:(?:how (?:do|can|could)|what number (?:do|can|should)) i|how to|i (?:really )?(?:need|have) to) (?:call|phone|ring|reach) (?:my |our )?${who}s?(?!\\p{L})(?!')`,
  ].join('|'), 'iu').test(t);
  const said = mostDigits(t);
  if (about && (said >= 3 || (ASKED_TO_KEEP.test(t) && !NOT_ASKED_TO_KEEP.test(t)))) return 'tell';
  if (THEIR_PHONE.test(t) && said >= MIN_DIGITS) return 'tell';
  if (LOST.test(t) && !WHAT_IF.test(t) && !PRETEND.test(t)) return 'lost';
  if (about) {
    if (NOT_THEIRS.test(t) || PRETEND.test(t) || GAME.test(t)) return 'private';
    const alone = t.split(' ').length <= 5 && !/\b(?:is|was|has|i)\b/.test(t);
    return ASKS.test(t) || alone ? 'number' : null;
  }
  const plain = t.replace(/[^\p{L}' ]+/gu, ' ').replace(/\b(?:hey|hi|hello|um|uh|oh|please|quick|quickly|friend|bunny|hopper|cat|kitty|bear|wolf|cub|calico|pear|sprout|fox)\b/g, ' ').replace(/\s+/g, ' ').trim();
  return HELP.test(plain) ? 'lost' : null;
}

// ---- what the Friend says ----

export const TELL_REPLY = 'Numbers are private, so I can not keep one you tell me. But your grown-up can give it to me on their phone, and then I can help you!';
export const NOT_A_GAME_REPLY = "That number is private, so it is not for games. If you need your grown-up, ask me: what is my grown-up's number?";
export const NO_NUMBER_REPLY = 'I do not have that number yet. Your grown-up can give it to me on their phone. If you need help now, tell a grown-up you trust.';
export const LOST_REPLY = 'I am right here with you. Stay where you are, and tell a grown-up you trust that you need help. If you are in danger, call for help, nice and loud!';

const MAX_CHARS = 240; // said in one piece, see SPEAK_LIMITS and the watch's SpokenText
const TOLD = /\bhere is .{1,26}'s number\. (?:plus )?\d[,.]/i;

/** "555-0100" is said "5, 5, 5. 0, 1, 0, 0.": one figure at a time, with a rest after every small group. */
export function spokenNumber(number) {
  const groups = number.split(/\D+/).filter(Boolean).flatMap((part) => {
    const out = [];
    let rest = part;
    while (rest.length > 4) { out.push(rest.slice(0, 3)); rest = rest.slice(3); }
    return [...out, rest];
  });
  return `${number.startsWith('+') ? 'plus ' : ''}${groups.map((g) => [...g].join(', ')).join('. ')}.`;
}

/** The fixed answer to an intent. [contact] is what the parent set, or null. */
export function contactReply(intent, contact) {
  if (intent === 'tell') return TELL_REPLY;
  if (intent === 'private') return NOT_A_GAME_REPLY;
  if (!contact) return intent === 'lost' ? LOST_REPLY : NO_NUMBER_REPLY;
  const n = spokenNumber(contact.number);
  const say = (opener) => `${opener} Here is ${contact.name}'s number. ${n} Again: ${n} Tell a grown-up you trust. If you are in danger, call for help!`;
  const [warm, short] = intent === 'lost' ? ['I am right here with you. Stay where you are.', 'Stay where you are.'] : ['Okay, ears ready!', 'Okay!'];
  return say(warm).length <= MAX_CHARS ? say(warm) : say(short);
}

// ---- keeping it in ----

/**
 * [value] with the number taken out of every text in it, for anything that leaves the gateway. A line the Friend said it
 * in goes as a whole, also when the parent has changed the number since: the watch sends back what was just said.
 */
export function hideNumber(value, contact) {
  if (typeof value === 'string') {
    if (TOLD.test(value)) return "I told you your grown-up's number.";
    if (!contact) return value;
    // the last figures are the same with and without a country code
    const tail = contact.number.replace(/\D/g, '').slice(-7);
    return value.replace(DIGIT_RUN, (run) => (digitsOf(run).includes(tail) ? 'a private number' : run));
  }
  if (Array.isArray(value)) return value.map((v) => hideNumber(v, contact));
  if (value && typeof value === 'object') return Object.fromEntries(Object.entries(value).map(([k, v]) => [k, hideNumber(v, contact)]));
  return value;
}

/** The provider, unable to see the number whatever it is asked. [contact] is read at every call. */
export function withoutNumber(provider, contact) {
  return {
    name: provider.name,
    generate: async (input) => provider.generate(hideNumber(input, contact())),
    moderate: async (text) => provider.moderate(hideNumber(text, contact())),
    extractFacts: async (input) => provider.extractFacts(hideNumber(input, contact())),
  };
}
