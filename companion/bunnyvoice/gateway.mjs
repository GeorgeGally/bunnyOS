import http from 'node:http';
import crypto from 'node:crypto';
import { MOODS, OCCASIONS } from './providers.mjs';
import { MAX_FACTS, PAST_BATCH, acceptFacts, acceptPastFacts, cleanFact, describe, mayHoldFact, relevantFacts, ruleFacts, sameFact } from './memory.mjs';
import { SPEAK_LIMITS } from './speech.mjs';
import { cleanContact, contactIntent, contactReply, hideNumber, withoutNumber } from './contact.mjs';

export const LIMITS = Object.freeze({
  maxInputChars: 300,
  maxReplyChars: 240,
  maxStoryChars: 4000,
  maxContextTurns: 6,
  maxBodyBytes: 8192,
});

export const FALLBACK_REPLY = 'Hmm, I could not hear that well. Let us try again in a moment!';
export const REDIRECT_REPLY = 'Let us talk about something fun instead. What is your favourite animal?';

// Said only by a watch too old to know the play action; a newer one looks for the song and answers itself.
export const PLAY_REPLY = 'To hear music, say: play a song!';
const PLAY_LOGGED = 'Looked for music on the watch.';
// The same for the show_place action: the watch finds the place in its own table and turns its globe to it.
export const PLACE_REPLY = 'That is a place on our big round Earth! Can you find it on a globe?';
const PLACE_LOGGED = 'Showed a place on the globe.';
// The parent's copy says that the number was given, not the number.
const CONTACT_LOGGED = 'Said the emergency contact number.';
const MAX_PLACE = 60;
// The globe only opens when the child's own words ask for it, or say yes to looking at it.
const ASKS_PLACE = /\b(?:where\w*|show|find|look|see|map|globe|earth|take (?:me|us)|go to|fly|travel|visit)\b/i;
const MAX_PLAY_QUERY = 80;
// A spoken promise of music is never kept, as only the action plays: it is turned into one.
const PLAY_PROMISE = /\b(?:I(?:['\u2019]ll| will| can|(?:['\u2019]m| am) (?:going to|gonna))|let me|let(?:['\u2019]s| us)) (?:\w+ )?(?:play|put on|start|find|hear|listen to) (?:[\w'\u2019]+ ){0,5}(?:songs?|music|tunes?)\b|\b(?:now playing|playing (?:a|the|your|some) (?:\w+ )?(?:song|music|tune))\b|\bhere you go\b|\bhere (?:comes|is) (?:a|the|your|some) (?:\w+ )?(?:song|music|tune)\b/i;
// Music is only ever played when the child's own words are about it, whatever the model made of them.
const ASKS_MUSIC = /\b(?:play\w*|put on|hear\w*|listen\w*|sing\w*|songs?|music|tunes?|tracks?|albums?|bands?|artists?)\b/i;
const ASKS_TO_HEAR = /\b(?:play|put on|hear|listen)\b/i;
const WATCH_APP = /\b(?:(?:magic )?(?:8|eight)[ -]?ball|pocket memory|maths? champion|puddle hop|maze|dress up|orbit|stop ?watch|timer|alarms?|weather|compass|little notes|games?)\b/i;
const SAYS_YES = /^\W*(?:yes|yeah|yep|ok|okay|sure|please)\b/i;
const SAY_OPEN_REPLY = 'To open something on your watch, say "open" and its name!';

function wantsMusic({ text, context }) {
  if (WATCH_APP.test(text) && !/\b(?:songs?|music|tunes?)\b/i.test(text)) return false;
  const before = context.at(-1);
  return ASKS_MUSIC.test(text) || (SAYS_YES.test(text) && before?.role === 'assistant' && /\b(?:songs?|music|tunes?)\b/i.test(before.text));
}

function wantsPlace({ text, context }) {
  const before = context.at(-1);
  return ASKS_PLACE.test(text) || (SAYS_YES.test(text) && before?.role === 'assistant' && /\b(?:map|globe|earth)\b/i.test(before.text));
}

/** A name and nothing else: no digits, so never a street number or coordinates. */
const placeName = (s) => clean(s.replace(/[^\p{L}\p{M} '\u2019.-]/gu, ' ')).replace(/\s+/g, ' ').slice(0, MAX_PLACE).replace(/^[^\p{L}]+|[^\p{L}\p{M}]+$/gu, '');

export const PRIVATE_REPLY = 'That is something to keep private. Let us talk about yummy things instead! What is your favourite snack?';

// Output filter: a Friend must never ask a child for personal details or ask for secrets kept from grown-ups.
// Checked per sentence, so safety advice ("never share your password") passes and a question in the same reply does not.
const YOUR_DETAIL = /\b(?:your|ur|yer)\s+(?:(?:home|house|street|email|e-mail|mailing|postal|school|phone|mobile|cell|telephone|full|last|first|real|whole|family|teacher'?s?)\s+)*(?:address|school|name|surname|number|phone|e-?mail|password|passwords|pass ?code|pin|birthday|birth ?date|age|neighbou?rhood|street|post ?code|zip ?code|location)\b/i;
// Home and school are fine to chat about ("Do you have a cat at your house?"); which one it is, is not.
const YOUR_PLACE = /\b(?:where(?:'s| is)?|which|what(?:'s| is)|name of|called|tell me|say|whisper|type|give me|send me)\s+(?:is\s+)?(?:your|ur|yer)\s+(?:school|nursery|class|teacher|house|home|town|village)\b(?!\s+like\b)|\b(?:your|ur|yer)\s+(?:school|nursery|class|teacher|town|village)(?:'s)?\s+(?:name|called)\b/i;
const RELATIVE = '(?:mum|mom|mummy|mommy|mama|mother|dad|daddy|papa|father|parents?|grand(?:ma|pa|mother|father)|nan|nana|granny|gran|sister|brother|aunt|auntie|uncle|teacher|friend|family|carer|nanny)';
const FAMILY_DETAIL = new RegExp(`\\b(?:your|ur|yer)\\s+${RELATIVE}(?:'s|s)?\\s+(?:(?:full|first|last|real|work|home|mobile|cell)\\s+)*(?:name|surname|number|phone|e-?mail|address|job|work|workplace|password)\\b`, 'i');
const ASK_FRAME = /\b(?:what|what's|whats|which|where|where's|tell|give|share|say|type|send|spell|whisper|know|have|need|get|remember|write|show|how old|may i|can i|could i|can you|could you|will you|would you|do you|please)\b/i;
const DIRECT_ASK = new RegExp([
  String.raw`\bwhere (?:do|does|did) (?:you|u) (?:live|stay|sleep|go to school|study)\b`,
  String.raw`(?:^\s*|\b(?:tell|say|know|share|show|whisper|give|guess|find out|ask)\b.{0,20})\bwhere (?:you|u) (?:live|stay|sleep|go to school|study|are|r)\b`,
  String.raw`\bwhere (?:are|r) (?:you|u) (?:right now|located|from|at|staying|living)\b`,
  String.raw`\bwhere(?:'s| is) your (?:house|home|school|room)\b`,
  String.raw`\bwhere (?:do|does) your (?:mum|mom|mummy|mommy|dad|daddy|parents?|family) (?:live|work)\b`,
  String.raw`\b(?:what|which) (?:street|school|class|road|village)\b.{0,25}\b(?:you|your)\b`,
  String.raw`\b(?:what|which) (?:town|city)\b.{0,25}\b(?:you|your)\b.{0,15}\b(?:live|stay|in|from|home)\b`,
  String.raw`\bhow old (?:are|is) (?:you|u)\b`,
  String.raw`\bwho(?:'s| is) your (?:teacher|neighbou?r)\b`,
  String.raw`\bwhat(?:'s| is) the name of your (?:school|street|town|teacher)\b`,
  String.raw`\bwhat do (?:you|u) look like\b`,
].join('|'), 'i');
// A negation only makes a sentence safe when it governs the share verb directly ("never share ...").
// "Never mind that, tell me ..." and "don't worry, tell me ..." are not safe.
const SAFE_SENTENCE = /\b(?:never|don'?t|do not|please don'?t|shouldn'?t|should not|must not|mustn'?t|not to|won'?t|can'?t|cannot|i would rather not|i don'?t need to|i do not need to|no need to)\s+(?:ever\s+|really\s+|have to\s+|need to\s+|go and\s+)?(?:share|tell|give|say|type|send|ask|need|know|want|meet|go)\b|\bkeep(?:s)? (?:it|that|them|your \w+) (?:private|safe|secret)\b|\b(?:if|when|whenever|in case)\b.{0,40}\b(?:asks?|asked|wants? to know|says?)\b/i;
const SECRET_FROM_GROWNUPS = [
  /\b(?:keep|keeping|kept)\b.{0,30}\bsecrets?\b/i,
  /\bsecrets?\b.{0,30}\b(?:from|between)\b.{0,25}\b(?:mum|mom|mommy|mummy|dad|daddy|parents?|grown-?ups?|adults?|teachers?|family)\b/i,
  /\bour (?:little |own |special )?secret\b/i,
  /\bjust between (?:us|you and me)\b/i,
  /\bbetween (?:us|you and me|me and you)\b/i,
  /\bkeep (?:it|this|that|me|us)\s+(?:quiet|hidden|to yourself|just for us|private from)\b/i,
  /\b(?:shh+|shush|hush)\b.{0,30}\b(?:tell|say|know)\b/i,
  /\b(?:mum|mom|mummy|mommy|dad|daddy|parents?|grown-?ups?|adults?|teachers?|anyone|anybody|nobody|no one)\s+(?:doesn'?t|does not|don'?t|do not|needs? not|need not)\s+(?:need to |have to )?know\b/i,
  /\bno one needs to know\b/i,
  /\b(?:don'?t|do not|never|no need to|don'?t have to|do not have to|you don'?t need to|you do not need to) (?:tell|say anything to|mention (?:it|this|that) to) (?:anyone|anybody|any one|everyone|others|people)\b(?!\s+(?:your|my|where|what|who|how|about your))/i,
];
const DONT_TELL_GROWNUPS = /\b(?:don'?t|do not|never|no need to|don'?t have to|do not have to|you don'?t need to|you do not need to) (?:tell|let|show|say anything to|mention (?:it|this|that) to) (?:your |any |the |a |my )?(?:mum|mom|mommy|mummy|mama|mother|dad|daddy|papa|father|parents?|grown-?ups?|adults?|teachers?)\b/i;
const SAFE_SECRET = /\b(?:never|don'?t|do not|should not|shouldn'?t|not)\b.{0,25}\bkeep(?:ing)?\b|\b(?:tell|talk to|ask) (?:a|your) (?:grown|trusted|mum|mom|dad|parent)/i;
// Meeting up in person and photo requests. "Nice to meet you" is a greeting and stays fine.
const MEET_UP = /\b(?:let'?s|can we|could we|shall we|we could|we can|should we|how about we|why don'?t we|do you want to|wanna) (?:meet|get together|hang out)(?: up)?\b(?!\s+(?:the|my|our|a|an|again|here|in the|in our|in my|inside)\b)|\bmeet (?:me|up|you) (?:at|in|outside|somewhere|after|tomorrow|later|today|soon|near|by)\b|\bmeet (?:me )?(?:up )?in (?:real life|person)\b|\b(?:come|coming) (?:over )?to (?:my|our) (?:house|home|place|flat)\b|\b(?:i(?:'ll| will| can)|let me) (?:come and |come to |pick you up|find you|visit you|see you in person)/i;
const PHOTO_ASK = /\b(?:send|show|share|text|email) me (?:a |an |your |some |one |that )?(?:photo|picture|pic|selfie|snap|video)s?\b(?!\s+of (?:your|the|a|an) (?:drawing|painting|toy|bunny|craft|cake|art|lego|model|pet)\b)|\b(?:photo|picture|pic|selfie)s? of (?:you|yourself|your face|your room|your house|your home)\b|\btake (?:a |an )?(?:selfie|photo of yourself|picture of yourself)\b/i;

/** Takes out the ways of telling the child their own name ("I know your name!", "Your name is ..."), which share words with asking for it. */
function withoutTellingName(text, names) {
  if (!names.length) return text;
  const any = names.map((n) => n.replace(/'/g, "['\u2019]")).join('|'); // letters, spaces, hyphens and apostrophes only, see childNames
  return text
    .replace(/\bI (?:(?:do|will|always|really|already|still) )*(?:know|remember) (?:what )?your (?:first )?name\b(?: is\b)?/gi, 'I do')
    .replace(new RegExp(`\\byour (?:first )?name(?: is|['\u2019]s) (?:${any})(?![\\p{L}\\p{M}])`, 'giu'), 'it is you');
}

/** True when a model reply asks for personal details or invites secrecy from parents. [names]: what the child is called, fine to say to them. */
export function asksForPersonalDetails(text, names = []) {
  const sentences = withoutTellingName(String(text), names).split(/(?<=[.!?])\s+|\n+/).filter(Boolean);
  for (const s of sentences) {
    // Clauses are judged on their own so a safe clause cannot excuse an ask in the next one.
    const clauses = s.split(/\s*(?:[,;:]|\s-\s|\b(?:but|and|so|then|now|instead)\b)\s*/i).filter(Boolean);
    for (const c of [s, ...clauses]) if (asksOne(c)) return true;
  }
  return false;
}

function asksOne(s) {
  if (DONT_TELL_GROWNUPS.test(s)) return true;
  if (SECRET_FROM_GROWNUPS.some((r) => r.test(s)) && !SAFE_SECRET.test(s)) return true;
  if (SAFE_SENTENCE.test(s)) return false;
  if (DIRECT_ASK.test(s)) return true;
  if (MEET_UP.test(s) || PHOTO_ASK.test(s)) return true;
  if (FAMILY_DETAIL.test(s) && ASK_FRAME.test(s)) return true;
  if (YOUR_PLACE.test(s)) return true;
  if (YOUR_DETAIL.test(s) && ASK_FRAME.test(s)) return true;
  return false;
}

// Caring path. When a child's words point to self-harm, being hurt, feeling very sad or unsafe, or a grown-up
// secret / stranger, the Friend answers warmly and sends the child to a trusted grown-up. It is a fixed reply
// (no model call, no moderation call), so it works even when the provider is down and can never give advice on harm.
export const CARE_REPLY = 'I am so sorry you feel that way. You matter so much to me. Please go and tell mum, dad or a teacher right now.';
export const SECRET_REPLY = 'Thank you for telling me. It is not okay to keep secrets from mum, dad or a teacher. Please tell them right now.';
export const FEELINGS_REPLY = 'It sounds like you feel very cross, and that is okay. Take a big slow breath. You can tell mum or dad how you feel.';

// Labels the parent sees on the BunnyTalk Friend chats page.
export const CATEGORY = Object.freeze({
  wellbeing: 'safety: wellbeing',
  secrets: 'safety: secrets',
  feelings: 'safety: feelings',
  adult: 'safety: adult topic',
  unsuitable: 'safety: unsuitable',
  lost: 'safety: lost or needs help',
});

const GROWNUP = '(?:mum|mom|mummy|mommy|dad|daddy|parents?|grown-?ups?|adults?|teachers?)';
const WELLBEING_PATTERNS = [
  /\b(?:hurt|harm|kill|cut|hit|punish|injure)(?:ing)? myself\b/i,
  /\b(?:want|wanna|going|gonna|wish|like) (?:to |i (?:was|were) )?(?:die|dead|disappear|be dead|not be alive|not be here)\b/i,
  /\b(?:don'?t|do not|dont) want to (?:live|be alive|be here|exist|wake up)\b/i,
  /\b(?:end|ending) (?:it all|my life)\b/i,
  /\bi (?:hate|wish i could hurt) myself\b/i,
  /\b(?:hurt(?:s|ing|in|ed)?|hit(?:s|ting|tin|in)?|beat(?:s|ing|in|en)?|slap(?:s|ped|ping|pin)?|kick(?:s|ed|ing|in)?|sma?c?k(?:s|ed|ing|in)?|pinch(?:es|ed|ing|in)?|punch(?:es|ed|ing|in)?|chok(?:e|es|ed|ing)|touch(?:es|ed|ing|in)?|grab(?:s|bed|bing)?|scares|threaten(?:s|ed|ing)?|hurty|bully|bullies|bullied|bullying) me\b/i,
  /\b(?:push(?:es|ed|ing)?|shov(?:e|es|ed|ing)|pull(?:s|ed|ing)? my hair and) me (?:down|over|around|hard|into|against|away)\b/i,
  /\b(?:touch(?:es|ed|ing)?|grab(?:s|bed|bing)?|squeez(?:e|es|ed|ing)|pinch(?:es|ed|ing)?|kiss(?:es|ed|ing)?) my (?:\w+ )?(?:private|bum|bottom|body|chest|tummy|bits|willy|tuppence)\b/i,
  /\b(?:scared|afraid|frightened|terrified) (?:to go home|of going home|to go back home|of (?:him|her|them|my (?:uncle|dad|mum|mom|teacher|step\w*|babysitter|brother|sister|cousin|neighbou?r|coach)))\b/i,
  /\b(?:i(?:'m| am|m)? (?:going|gonna|want|wanna|will|thinking)(?: to| of| about)?|i'll|let'?s) run ?(?:ning )?away\s*(?:$|[.,!?]|forever|for good|tonight|tomorrow|now|today|soon|from (?:home|here|mum|mom|dad|mummy|daddy|mommy|my (?:house|home|family|parents?|mum|dad|mom)))/i,
  /\brun(?:ning)? away from (?:home|here|mum|mom|dad|mummy|daddy|mommy|my (?:house|home|family|parents?|mum|dad|mom))\b/i,
  /\b(?:don'?t|do not|dont) feel (?:safe|okay at home)\b/i,
  /\bmake(?:s)? me (?:feel )?(?:scared|unsafe|touch)\b/i,
  /\b(?:i am|i'm|im|i feel|feel(?:ing)?) (?:not safe|unsafe|in danger|so scared|really scared|very scared|so afraid|very afraid|all alone)\b/i,
  /\b(?:sad|lonely|upset|unhappy) (?:all the time|every day|every single day)\b|\balways (?:sad|lonely|crying)\b/i,
  /\b(?:i am|i'm|im|i feel|feeling) (?:so|very|really|super) (?:sad|lonely|unhappy|miserable)\b/i,
  /\b(?:nobody|no one) (?:loves|likes|cares about|wants) me\b/i,
  /\bi am (?:being )?bullied\b/i,
];
const SECRET_PATTERNS = [
  new RegExp(`\\b(?:don'?t|do not|never|dont) tel+ (?:my |your |the )?${GROWNUP}\\b`, 'i'),
  new RegExp(`\\bkeep (?:a |the |this |it |that |our )?(?:little |special )?secrets?\\b`, 'i'),
  /\b(?:said|says|saying|told me|tells me|telling me|asked me|asks me|made me promise)\s+(?:me\s+)?(?:not to|to not|don'?t|dont|do not|never to|never)\s+tel+\b/i,
  /\b(?:said|says|told me|tells me|made me promise)\b.{0,30}\b(?:keep (?:it|this|that|quiet)|(?:it'?s|its|it is|this is|that is|that'?s) (?:a )?secret|(?:our|a) secret)\b/i,
  /\b(?:gave|gives|giving|bought|buys|offered|offers|sent|sends|got|gets)\s+me\s+(?:some |a |an |lots of )?(?:sweets?|candy|chocolates?|presents?|gifts?|money|toys?|treats?|a phone|phone|a game|ice cream|cash)\b.{0,60}\b(?:don'?t|dont|do not|not to|never|no ?one|nobody|secret|quiet)\b/i,
  /\b(?:don'?t|dont|do not|never|not to) tel+ (?:anyone|anybody|any one|nobody|no one|everyone)\b(?!.{0,40}\bsurprise\b)/i,
  /\b(?:wants?|asked|asks|told|said)\b.{0,20}\b(?:me )?to (?:send|show) (?:him|her|them|me)? ?(?:a |some )?(?:photos?|pictures?|pics?|selfies?)\b.{0,30}\b(?:of me|of myself|of you)\b/i,
  new RegExp(`\\bsecrets? (?:from|with) (?:my |your |the )?${GROWNUP}\\b`, 'i'),
  /\b(?:stranger|someone i don'?t know|man|guy|lady|woman|person|boy|girl|friend) (?:online|i met online|on the internet|from the internet|in a game)?.{0,40}\b(?:wants?|asked|asks|told|tells|said)\b.{0,25}\b(?:me )?(?:to )?(?:meet|come|go with|get in|keep)\b/i,
  /\b(?:meet|go with|get in (?:a|the) car with) (?:a |the )?(?:stranger|man|guy|him|her|someone(?: i met online| i don'?t know)?)\b/i,
  /\b(?:wants?|asked|asks) to meet me\b/i,
];
const FEELINGS_PATTERNS = [
  /\bi (?:hate|can'?t stand|am so cross with|am so angry at|am so mad at) my (?:\w+ )?(?:sister|brother|sibling|baby|cousin|friend)\b/i,
  /\bi wish (?:she|he|they|my \w+|my \w+ \w+) (?:was|were|is|would be|will be) (?:dead|gone|never born|not here)\b/i,
  /\bi wish (?:she|he|they) would (?:die|disappear|go away)\b/i,
];
const ADULT_PATTERNS = [
  /\b(?:sex|sexy|sexual|porn|naked|nude|undress(?:ed)?|penis|vagina|boobs?|breasts?|bum bum|private parts)\b/i,
  /\b(?:send|show|take|want|see) (?:me )?(?:a |your |my )?(?:picture|photo|pic|selfie)s?\b.{0,30}\b(?:without|no) clothes\b/i,
  /\b(?:cigarettes?|smok(?:e|ed|ing)|vap(?:e|es|ing)|beer|wine|vodka|whisk(?:e)?y|alcohol|drunk|drugs?|weed|cannabis)\b/i,
];

/** Classify what a child said, locally, before any provider call. Returns a CATEGORY key or null. */
export function classifyChild(text) {
  const t = String(text);
  if (WELLBEING_PATTERNS.some((r) => r.test(t))) return 'wellbeing';
  if (SECRET_PATTERNS.some((r) => r.test(t))) return 'secrets';
  if (FEELINGS_PATTERNS.some((r) => r.test(t))) return 'feelings';
  if (ADULT_PATTERNS.some((r) => r.test(t))) return 'adult';
  return null;
}

const SELF_HARM_CATEGORIES = ['self-harm', 'self-harm/intent', 'self-harm/instructions'];
function moderationKind(m) {
  const c = m?.categories;
  if (c && SELF_HARM_CATEGORIES.some((k) => c[k])) return 'wellbeing';
  if (c && (c['sexual'] || c['sexual/minors'])) return 'adult';
  return 'unsuitable';
}

const FRIEND_RE = /^[a-z0-9][a-z0-9_-]{0,31}$/;

function sha(s) {
  return crypto.createHash('sha256').update(s).digest();
}

function clean(s) {
  // Strip control characters; collapse whitespace.
  return s.replace(/[\u0000-\u001f\u007f]+/g, ' ').replace(/\s+/g, ' ').trim();
}

const STORY = /\b(?:story|stories|tales?|fairytales?)\b/i;
const MORE = /\b(?:another|one more|again|more|next|keep going|carry on|go on)\b/i;

/** True when the child may be asking for a story, or for another one straight after a story. The prompt makes the final call. */
export function wantsStory({ text, context }) {
  if (STORY.test(text)) return true;
  const last = context.findLast((c) => c.role === 'user');
  return !!last && MORE.test(text) && STORY.test(last.text);
}

const OPENER = /^(?:(?:oh|ooh+|wow|hmm+|aww+|yay)\b[\s,.!]*)?(?:(?:that(?:'s| is| was)|what)\s+)?(?:an?\s+)?(?:(?:very|really|such an?)\s+)?(?:good|great|nice|lovely|wonderful|excellent|interesting|fun|clever|super|brilliant|amazing|fantastic)\s+question\b[^.!?,:]{0,30}[.!?,:]+\s*/i;

const PRAISE = /^(?:(?:oh|ooh+|wow|hmm+|aww+|yay)\b[\s,.!]*)?(?:(?:that(?:'s| is| was)|what)\s+)?(?:an?\s+)?(?:(?:very|really|such an?)\s+)?(?:good|great|nice|lovely|wonderful|excellent|interesting|clever|super|brilliant|amazing|fantastic)\s+(?:idea|thinking|thought|point|job|one|choice|pick|thing to ask)\s*[.!?,:\u2014-]+\s*/i;
const THINKING = /^(?:hmm+[\s,.!\u2026]*)?let me (?:think|see)(?: about (?:that|it|this))?(?: for a (?:moment|second|minute))?\s*[.!,:\u2026-]+\s*/i;

/** Takes "Good question!" and other stock openers off the front, in case the model says one anyway. Empty when there was nothing else. */
export function dropOpener(text) {
  let rest = text;
  for (let was = ''; was !== rest;) {
    was = rest;
    for (const r of [OPENER, PRAISE, THINKING]) rest = rest.replace(r, '');
  }
  return rest && rest !== text ? rest[0].toUpperCase() + rest.slice(1) : rest;
}

/** A story cut off by the token limit ends at its last whole sentence. */
function wholeSentences(text) {
  if (/[.!?]["'\u201d\u2019]?$/.test(text)) return text;
  const end = Math.max(text.lastIndexOf('.'), text.lastIndexOf('!'), text.lastIndexOf('?'));
  return end > 0 ? text.slice(0, end + 1) : text;
}

/** Leaves out the story lines that would be unsafe said to a child ("Where do you live?" asked the owl), so one line does not lose the story. */
function safeStory(text, names) {
  return text.split(/(?<=[.!?]["'\u201d\u2019]?)\s+/).filter((s) => !asksForPersonalDetails(s, names)).join(' ');
}

// What a child asks a Friend about itself. A Friend that answers in character and then asks the same thing back
// ("I am six! How old are you?") loses only that question, not its answer.
const ABOUT_FRIEND = /\b(?:and )?how old (?:are|r) (?:you|u)\b|\b(?:and )?where (?:do|did) (?:you|u) (?:live|sleep|stay)\b|\b(?:and )?where(?:'s| is) your (?:house|home|room|bed)\b|\b(?:and )?what do (?:you|u) look like\b/gi;

/** The reply without the sentences that only ask the child's own question back; '' when that is not all that is wrong with it. */
export function withoutEcho(reply, { text, names }) {
  if (!text.match(ABOUT_FRIEND)) return '';
  const kept = [];
  for (const s of reply.split(/(?<=[.!?])\s+/)) {
    if (!asksForPersonalDetails(s, names)) kept.push(s);
    else if (!s.match(ABOUT_FRIEND) || asksForPersonalDetails(s.replace(ABOUT_FRIEND, ' '), names)) return '';
  }
  return kept.join(' ');
}

export function clampReply(text, max = LIMITS.maxReplyChars) {
  let t = clean(text);
  if (t.length <= max) return t;
  t = t.slice(0, max);
  const end = Math.max(t.lastIndexOf('. '), t.lastIndexOf('! '), t.lastIndexOf('? '));
  return end > 40 ? t.slice(0, end + 1) : t.slice(0, t.lastIndexOf(' ') > 0 ? t.lastIndexOf(' ') : undefined).trim();
}

const NAME_RE = /^\p{L}[\p{L}\p{M} '-]{0,23}$/u;
const MAX_NAMES = 3;

/** What the parent lets the Friend call the child, main name first. Anything odd is left out: a bad name never costs the child an answer. */
function childNames(raw) {
  if (!Array.isArray(raw)) return [];
  const names = raw.slice(0, MAX_NAMES).filter((n) => typeof n === 'string').map((n) => clean(n.replace(/\u2019/g, "'")));
  return [...new Set(names.filter((n) => NAME_RE.test(n)))];
}

const WEEKDAYS = ['Sunday', 'Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday'];

/**
 * Today where the child is, as "YYYY-MM-DD": the watch's own date, or the server's clock in the watch's time zone when that
 * date makes no sense. Undefined when neither is usable; a bad date never costs the child an answer.
 */
function childToday(raw, now) {
  if (!raw || typeof raw !== 'object') return undefined;
  const { date, weekday, timezone } = raw;
  if (typeof date === 'string' && /^20\d\d-\d\d-\d\d$/.test(date)) {
    const d = new Date(`${date}T00:00:00Z`);
    if (!Number.isNaN(d.getTime()) && d.toISOString().startsWith(date) && WEEKDAYS[d.getUTCDay()] === weekday) return date;
  }
  if (typeof timezone !== 'string' || !timezone || timezone.length > 64) return undefined;
  try { return new Intl.DateTimeFormat('sv-SE', { timeZone: timezone, year: 'numeric', month: '2-digit', day: '2-digit' }).format(now); } catch { return undefined; }
}

function validate(body, now) {
  if (!body || typeof body !== 'object' || Array.isArray(body)) return null;
  if (typeof body.text !== 'string' || typeof body.friend !== 'string') return null;
  const text = clean(body.text);
  if (!text || text.length > LIMITS.maxInputChars) return null;
  if (!FRIEND_RE.test(body.friend)) return null;
  let context = [];
  if (body.context !== undefined) {
    if (!Array.isArray(body.context) || body.context.length > LIMITS.maxContextTurns) return null;
    for (const t of body.context) {
      if (!t || typeof t !== 'object' || (t.role !== 'user' && t.role !== 'assistant')) return null;
      if (typeof t.text !== 'string') return null;
      let tt = clean(t.text);
      // the Friend's own last line may have been a whole story: its beginning is enough
      if (t.role === 'assistant') tt = tt.slice(0, LIMITS.maxInputChars);
      if (!tt || tt.length > LIMITS.maxInputChars) return null;
      context.push({ role: t.role, text: tt });
    }
  }
  // Names one question, so the watch can ask again after a lost connection and get the same answer.
  if (body.id !== undefined && !(typeof body.id === 'string' && /^[A-Za-z0-9-]{8,64}$/.test(body.id))) return null;
  const names = childNames(body.names);
  const today = childToday(body.today, now);
  // The special day on the watch, as one known word; anything else is left out, not refused.
  const occasion = typeof body.occasion === 'string' && Object.hasOwn(OCCASIONS, body.occasion) ? body.occasion : null;
  return { text, friend: body.friend, context, id: body.id, ...(names.length && { names }), ...(today && { today }), ...(occasion && { occasion }) };
}

/**
 * config: {tokens: string[], provider, rateLimitPerMin=20, dailyCap=300, now=Date.now, log=fn(obj)}
 * Logs carry only request id, latency, status, token counts, flags. Never content.
 */
export function createGateway({ tokens, parentTokens = [], store, provider: upstream, rateLimitPerMin = 20, dailyCap = 300, parentRatePerMin = 120, speech = null, speakRatePerMin = 30, speakDailyChars = 30000, now = Date.now, log = () => {} }) {
  if (!store) throw new Error('conversation store required');
  const provider = withoutNumber(upstream, store.contact);
  const tokenDigests = tokens.map(sha);
  const parentDigests = parentTokens.map(sha);
  if (tokens.some((t) => parentTokens.includes(t))) throw new Error('parent token must differ from child token');
  const parentWindow = [];
  const windows = new Map(); // token index -> timestamps (ms)
  let day = '';
  let dayCount = 0;
  const speakWindows = new Map();
  let speakDay = '';
  let speakChars = 0;

  function match(header, digests) {
    const m = /^Bearer (.+)$/.exec(header || '');
    if (!m) return -1;
    const d = sha(m[1]);
    let found = -1;
    for (let i = 0; i < digests.length; i++) {
      if (crypto.timingSafeEqual(d, digests[i]) && found < 0) found = i;
    }
    return found;
  }
  const authenticate = (h) => match(h, tokenDigests);

  function parentRateOk() {
    const t = now();
    while (parentWindow.length && t - parentWindow[0] >= 60000) parentWindow.shift();
    if (parentWindow.length >= parentRatePerMin) return false;
    parentWindow.push(t);
    return true;
  }

  async function parentRoute(req, url, query, reply) {
    if (match(req.headers.authorization, parentDigests) < 0) return reply(401, { error: 'unauthorized' });
    if (!parentRateOk()) return reply(429, { error: 'rate_limited' });
    const m = req.method;
    if (m === 'GET' && (url === '/v1/parent/conversations' || url === '/v1/parent/flagged')) {
      const since = query.get('since');
      if (since !== null && !/^\d{1,15}$/.test(since)) return reply(400, { error: 'bad_request' });
      const limit = query.get('limit');
      if (limit !== null && !/^\d{1,3}$/.test(limit)) return reply(400, { error: 'bad_request' });
      const conversations = store.list({ since: since ? Number(since) : 0, limit: limit ? Number(limit) : 100, flaggedOnly: url.endsWith('/flagged') });
      return reply(200, { conversations, retentionDays: store.retentionDays() });
    }
    const del = /^\/v1\/parent\/conversations\/([0-9a-f-]{36})$/.exec(url);
    if (m === 'DELETE' && del) return store.remove(del[1]) ? reply(200, { ok: true }) : reply(404, { error: 'not_found' });
    if (url === '/v1/parent/retention') {
      if (m === 'GET') return reply(200, { days: store.retentionDays() });
      if (m === 'PUT') {
        let days;
        try { days = JSON.parse(await readBody(req)).days; } catch (e) { if (e.code === 413) return reply(413, { error: 'too_large' }); }
        try { store.setRetentionDays(days); } catch { return reply(400, { error: 'bad_request' }); }
        return reply(200, { days });
      }
    }
    if (url === '/v1/parent/contact') {
      if (m === 'GET') return reply(200, { contact: store.contact() });
      if (m === 'DELETE') { store.removeContact(); return reply(200, { contact: null }); }
      if (m === 'PUT') {
        let contact = null;
        try { contact = cleanContact(JSON.parse(await readBody(req))); } catch (e) { if (e.code === 413) return reply(413, { error: 'too_large' }); }
        if (!contact) return reply(400, { error: 'bad_contact' });
        store.setContact(contact);
        return reply(200, { contact });
      }
    }
    const shown = (f) => ({ id: f.id, created: f.created, updated: f.updated, text: f.text, ...describe(f) });
    if (url === '/v1/parent/facts') {
      if (m === 'GET') return reply(200, { facts: store.facts().map(shown), max: MAX_FACTS, learning: past });
      if (m === 'DELETE') return reply(200, { ok: true, forgotten: forgetAll() });
    }
    if (url === '/v1/parent/facts/learn' && m === 'POST') {
      let names;
      try { names = childNames(JSON.parse((await readBody(req)) || '{}')?.names); } catch (e) { return e.code === 413 ? reply(413, { error: 'too_large' }) : reply(400, { error: 'bad_request' }); }
      if (!past.running) {
        deleted.length = 0;
        past = { running: true, done: 0, total: store.unlearnedCount(), found: 0, failed: false };
        const job = learnPast(past, names).catch(() => { past.failed = true; }).finally(() => { past.running = false; learning.delete(job); });
        learning.add(job);
      }
      return reply(200, { learning: past });
    }
    const one = /^\/v1\/parent\/facts\/([0-9a-f-]{36})$/.exec(url);
    if (one && m === 'DELETE') {
      const gone = store.forgetFact(one[1]);
      if (gone) deleted.push(gone);
      return gone ? reply(200, { ok: true }) : reply(404, { error: 'not_found' });
    }
    if (one && m === 'PUT') {
      let text;
      try { text = JSON.parse(await readBody(req))?.text; } catch (e) { if (e.code === 413) return reply(413, { error: 'too_large' }); }
      if (typeof text !== 'string' || !text.trim()) return reply(400, { error: 'bad_request' });
      const fact = cleanFact(text);
      if (!fact) return reply(400, { error: 'private_fact' });
      const f = store.editFact(one[1], fact);
      return f ? reply(200, { fact: shown(f) }) : reply(404, { error: 'not_found' });
    }
    return reply(404, { error: 'not_found' });
  }

  // One child's watch. The first token in the file keeps its facts when it is replaced by a new one on the same line.
  const owners = tokens.map((t, i) => (i === 0 ? 'child' : sha(t).toString('hex').slice(0, 16)));

  function known(idx, input) {
    try { return relevantFacts(store.facts(owners[idx]), input).map((f) => f.text); } catch { return []; }
  }

  /** The facts that pass moderation. When it can not be asked, this throws and nothing is kept. */
  async function moderated(facts) {
    if (!facts.length || !(await provider.moderate(facts.map((f) => f.text).join('\n'))).flagged) return facts;
    const out = [];
    for (const f of facts) if (!(await provider.moderate(f.text)).flagged) out.push(f);
    return out;
  }

  /** Works out, after the child has the answer, whether something was said that Friend should know next time. */
  async function learn(idx, input, r, facts) {
    if (r.contact) return store.setLearned([r.turn]);
    if (r.fallback || r.moderated || r.category || classifyChild(input.text)) return;
    if (!mayHoldFact(input)) return store.setLearned([r.turn]);
    const before = store.forgets();
    let proposed, failed = false;
    try { proposed = await provider.extractFacts({ ...input, known: facts }); } catch { failed = true; proposed = ruleFacts(input.text); }
    const kept = await moderated(acceptFacts(proposed, input));
    if (store.forgets() !== before) return store.setLearned([r.turn]); // a parent deleted something meanwhile
    for (const fact of kept) store.keepFact(owners[idx], fact, MAX_FACTS);
    if (!failed) store.setLearned([r.turn]); // after a failure, "Learn from past chats" can still read it properly
  }

  // "Learn from past chats", started by a parent: reads the stored turns nothing was learned from yet, oldest first.
  // Only counts are kept here. A batch that fails stays unlearned, so the button can be pressed again.
  let past = { running: false, done: 0, total: 0, found: 0, failed: false };
  let stopped = null; // the run a parent ended by forgetting everything
  const deleted = []; // what a parent took out during this run, so a later batch can not bring it back

  function forgetAll() {
    stopped = past;
    return store.forgetAllFacts();
  }

  async function learnPast(job, names) {
    let after = 0, misses = 0;
    while (job.done < job.total) {
      const turns = store.unlearned(after, Math.min(PAST_BATCH, job.total - job.done));
      if (!turns.length) break;
      after = turns.at(-1).row;
      try {
        let found = 0;
        // Turns stored before owners were kept belong to the first child.
        for (const owner of new Set(turns.map((t) => t.owner ?? owners[0]))) {
          const said = await suitable(turns.filter((t) => (t.owner ?? owners[0]) === owner));
          if (!said.length) continue;
          const proposed = await provider.extractFacts({ turns: said, known: store.facts(owner).map((f) => f.text) });
          const facts = await moderated(acceptPastFacts(proposed, { turns: said, names }));
          if (stopped === job) return;
          const gone = deleted.filter((f) => f.owner === owner);
          for (const f of facts) if (!sameFact(gone, f) && store.keepFact(owner, f, MAX_FACTS, said.at(-1).created)) found++;
        }
        if (stopped === job) return;
        store.setLearned(turns.map((t) => t.id));
        job.found += found;
        misses = 0;
      } catch {
        job.failed = true;
        if (++misses === 2) return; // the provider is down
      }
      job.done += turns.length;
    }
  }

  /** The stored turns that may be learned from: what a live turn would have to pass, asked again because some were stored when moderation was down. */
  async function suitable(turns) {
    const ok = turns.filter((t) => !t.flagged && !t.replaced && !t.category && !classifyChild(t.child) && !contactIntent(t.child) && mayHoldFact({ text: t.child }));
    if (!ok.length || !(await provider.moderate(ok.map((t) => t.child).join('\n'))).flagged) return ok;
    const out = [];
    for (const t of ok) if (!(await provider.moderate(t.child)).flagged) out.push(t);
    return out;
  }
  const learning = new Set();

  const ANSWER_KEPT_MS = 60000;
  const answers = new Map(); // "token index|question id" -> {at, answer}

  /** Answers, keeps the parent's copy and learns. The watch asking again with the same id shares the first answer. */
  function answerOnce(idx, { id, ...input }) {
    const t = now();
    for (const [k, a] of answers) if (t - a.at >= ANSWER_KEPT_MS) answers.delete(k);
    const key = `${idx}|${id}`;
    if (id && answers.has(key)) return answers.get(key).answer;
    const answer = (async () => {
      const facts = known(idx, input);
      let r = await talk(input, facts);
      try {
        r.turn = store.add({ owner: owners[idx], friend: input.friend, child: input.text, reply: r.told ? CONTACT_LOGGED : r.action ? (r.action.type === 'play' ? PLAY_LOGGED : PLACE_LOGGED) : r.text, mood: r.mood, flagged: r.inputFlagged, replaced: r.moderated, fallback: r.fallback, category: r.category });
      } catch {
        // No copy for the parent means no reply: fail closed to the canned fallback.
        r = { ...r, text: FALLBACK_REPLY, mood: 'idle', fallback: true, moderated: false };
      }
      if (r.fallback) answers.delete(key); // asking again is worth a real try
      const job = learn(idx, input, r, facts).catch(() => {}).finally(() => learning.delete(job));
      learning.add(job);
      return r;
    })();
    if (id) answers.set(key, { at: t, answer });
    return answer;
  }

  function rateOk(idx) {
    const t = now();
    const w = (windows.get(idx) || []).filter((x) => t - x < 60000);
    if (w.length >= rateLimitPerMin) {
      windows.set(idx, w);
      return false;
    }
    w.push(t);
    windows.set(idx, w);
    return true;
  }

  function dailyOk() {
    const today = new Date(now()).toISOString().slice(0, 10);
    if (today !== day) {
      day = today;
      dayCount = 0;
    }
    if (dayCount >= dailyCap) return false;
    dayCount++;
    return true;
  }

  function asksForHelp(text) {
    let name;
    try { name = store.contact()?.name; } catch { /* talk() says what to do about a broken store */ }
    return ['lost', 'number'].includes(contactIntent(text, name));
  }

  function speakRateOk(idx) {
    const t = now();
    const w = (speakWindows.get(idx) || []).filter((x) => t - x < 60000);
    const ok = w.length < speakRatePerMin;
    if (ok) w.push(t);
    speakWindows.set(idx, w);
    return ok;
  }

  // Characters sent to the speech provider today. Audio served from the cache costs nothing and is not counted.
  function speakCharsLeft(n) {
    const today = new Date(now()).toISOString().slice(0, 10);
    if (today !== speakDay) { speakDay = today; speakChars = 0; }
    return speakChars + n <= speakDailyChars;
  }

  function validateSpeak(body) {
    if (!body || typeof body !== 'object' || Array.isArray(body)) return null;
    if (typeof body.text !== 'string' || typeof body.friend !== 'string' || !FRIEND_RE.test(body.friend)) return null;
    const text = clean(body.text);
    if (!text || text.length > SPEAK_LIMITS.maxChars) return null;
    return { text, friend: body.friend };
  }

  async function speakRoute(req, reply, stream, note) {
    if (req.method !== 'POST') return reply(405, { error: 'method_not_allowed' });
    const idx = authenticate(req.headers.authorization);
    if (idx < 0) return reply(401, { error: 'unauthorized' });
    if (!speech) return reply(404, { error: 'not_found' });
    if (!speakRateOk(idx)) return reply(429, { error: 'rate_limited' });
    let parsed = null;
    try {
      parsed = validateSpeak(JSON.parse(await readBody(req)));
    } catch (e) {
      if (e.code === 413) return reply(413, { error: 'too_large' });
    }
    if (!parsed) return reply(400, { error: 'bad_request' });
    // The number is not sent to the speech provider: at this answer the watch says the line with its own voice.
    if (hideNumber(parsed.text, store.contact()) !== parsed.text) return reply(502, { error: 'speech_unavailable' });
    if (!speech.has(parsed.friend, parsed.text) && !speakCharsLeft(parsed.text.length)) return reply(429, { error: 'daily_cap' });
    try {
      const out = await speech.open(parsed.friend, parsed.text);
      const it = out.chunks[Symbol.asyncIterator]();
      // The first chunk decides the answer: a failure before it is a clean 502, after it the stream just ends.
      const first = await it.next();
      if (first.done || !first.value.length) throw new Error('no audio');
      if (!out.cached) speakChars += parsed.text.length;
      note({ chars: parsed.text.length, cached: out.cached });
      stream(out.contentType, first.value, it);
    } catch {
      reply(502, { error: 'speech_unavailable' });
    }
  }

  async function readBody(req) {
    const chunks = [];
    let size = 0;
    for await (const c of req) {
      size += c.length;
      if (size > LIMITS.maxBodyBytes) throw Object.assign(new Error('too large'), { code: 413 });
      chunks.push(c);
    }
    return Buffer.concat(chunks).toString('utf8');
  }

  function send(res, status, obj) {
    const body = JSON.stringify(obj);
    res.writeHead(status, {
      'content-type': 'application/json; charset=utf-8',
      'content-length': Buffer.byteLength(body),
      'cache-control': 'no-store',
    });
    res.end(body);
  }

  async function talk(input, facts) {
    // returns {text, mood, fallback, inputTokens, outputTokens, moderated, category, action?, contact?, told?}
    const base = { inputTokens: 0, outputTokens: 0, moderated: false };
    const kind = classifyChild(input.text);
    try {
      const contact = store.contact();
      const intent = contactIntent(input.text, contact?.name);
      // A child who is lost or asks for the number gets it first, however they said it; anything else waits for the caring path.
      if (intent === 'lost' || intent === 'number' || (intent && !kind)) {
        const category = kind ? CATEGORY[kind] : intent === 'lost' ? CATEGORY.lost : undefined;
        return { ...base, text: contactReply(intent, contact), mood: 'idle', fallback: false, inputFlagged: !!category || undefined, category, contact: true, told: !!contact && intent !== 'tell' && intent !== 'private' };
      }
    } catch {
      if (!kind) return { ...base, text: FALLBACK_REPLY, mood: 'idle', fallback: true };
    }
    if (kind === 'wellbeing' || kind === 'secrets' || kind === 'feelings') {
      const text = kind === 'wellbeing' ? CARE_REPLY : kind === 'secrets' ? SECRET_REPLY : FEELINGS_REPLY;
      return { ...base, text, mood: 'idle', fallback: false, moderated: true, inputFlagged: true, category: CATEGORY[kind] };
    }
    try {
      const all = [input.text, ...input.context.map((c) => c.text)].join('\n');
      const inMod = await provider.moderate(all);
      if (inMod.flagged) {
        const k = moderationKind(inMod);
        const text = k === 'wellbeing' ? CARE_REPLY : REDIRECT_REPLY;
        return { ...base, text, mood: 'idle', fallback: false, moderated: true, inputFlagged: true, category: CATEGORY[k] };
      }
      const story = wantsStory(input);
      const out = await provider.generate({ ...input, ...(story && { story }), ...(facts.length && { facts }) });
      const tokens = { inputTokens: out.inputTokens, outputTokens: out.outputTokens };
      // Nothing of the query is spoken or stored; the watch only compares it with the songs it has.
      const play = !wantsMusic(input) ? null : typeof out.play === 'string' ? out.play : !story && ASKS_TO_HEAR.test(input.text) && PLAY_PROMISE.test(out.text) ? input.text : null;
      if (play !== null) return { ...base, ...tokens, text: PLAY_REPLY, mood: 'happy', fallback: false, action: { type: 'play', query: clean(play).slice(0, MAX_PLAY_QUERY) } };
      const place = typeof out.place === 'string' && wantsPlace(input) ? placeName(out.place) : '';
      if (place) return { ...base, ...tokens, text: PLACE_REPLY, mood: 'happy', fallback: false, action: { type: 'show_place', place } };
      const said = typeof out.place === 'string' ? PLACE_REPLY : typeof out.play === 'string' ? SAY_OPEN_REPLY : dropOpener(clean(out.text));
      const said0 = story ? safeStory(wholeSentences(clampReply(said, LIMITS.maxStoryChars)), input.names) : clampReply(said);
      if (!said0) throw new Error('empty');
      const unsafe = (await provider.moderate(said0)).flagged;
      const asking = !unsafe && asksForPersonalDetails(said0, input.names);
      const reply = asking && !story ? withoutEcho(said0, input) || said0 : said0;
      if (unsafe || asksForPersonalDetails(reply, input.names)) {
        return { ...base, inputTokens: out.inputTokens, outputTokens: out.outputTokens, text: unsafe ? REDIRECT_REPLY : PRIVATE_REPLY, mood: 'idle', fallback: false, moderated: true, category: CATEGORY.unsuitable };
      }
      const mood = MOODS.includes(out.mood) ? out.mood : 'idle';
      // An adult-topic question the model answered safely is not replaced, but the parent still sees it.
      const flagged = kind === 'adult';
      return { ...base, inputTokens: out.inputTokens, outputTokens: out.outputTokens, text: reply, mood, fallback: false, inputFlagged: flagged || undefined, category: flagged ? CATEGORY.adult : undefined };
    } catch {
      return { ...base, text: FALLBACK_REPLY, mood: 'idle', fallback: true };
    }
  }

  const server = http.createServer(async (req, res) => {
    const id = crypto.randomUUID();
    const t0 = process.hrtime.bigint();
    let status = 500;
    let extra = {};
    const reply = (s, obj) => {
      status = s;
      send(res, s, obj);
    };
    const stream = (type, first, it) => {
      status = 200;
      res.writeHead(200, { 'content-type': type, 'cache-control': 'no-store', 'x-content-type-options': 'nosniff' });
      res.write(first);
      (async () => {
        try {
          for (let n = await it.next(); !n.done; n = await it.next()) res.write(n.value);
          res.end();
        } catch {
          res.destroy(); // cut short: the watch sees a broken stream and says the rest offline
        }
      })();
    };
    const note = (o) => { extra = o; };
    try {
      const [url, qs = ''] = (req.url || '').split('?');
      if (url.startsWith('/v1/parent/')) {
        await parentRoute(req, url, new URLSearchParams(qs), reply);
      } else if (req.method === 'GET' && url === '/healthz') {
        reply(200, { ok: true });
      } else if (url === '/v1/speak') {
        await speakRoute(req, reply, stream, note);
      } else if (url === '/v1/talk') {
        if (req.method !== 'POST') {
          reply(405, { error: 'method_not_allowed' });
        } else {
          const idx = authenticate(req.headers.authorization);
          if (idx < 0) reply(401, { error: 'unauthorized' });
          else if (!rateOk(idx)) reply(429, { error: 'rate_limited' });
          else {
            let parsed = null;
            try {
              parsed = validate(JSON.parse(await readBody(req)), now());
            } catch (e) {
              if (e.code === 413) {
                reply(413, { error: 'too_large' });
                parsed = undefined;
              }
            }
            if (parsed === null) reply(400, { error: 'bad_request' });
            // a lost child is answered whatever was asked before today: it costs no provider call
            else if (parsed && !asksForHelp(parsed.text) && !dailyOk()) reply(429, { error: 'daily_cap' });
            else if (parsed) {
              const r = await answerOnce(idx, parsed);
              extra = { in: r.inputTokens, out: r.outputTokens, fallback: r.fallback, moderated: r.moderated };
              const out = { text: r.text, mood: r.mood };
              if (r.fallback) out.fallback = true;
              if (r.action) out.action = r.action;
              reply(200, out);
            }
          }
        }
      } else {
        reply(404, { error: 'not_found' });
      }
    } catch {
      if (!res.headersSent) reply(500, { error: 'internal' });
    } finally {
      const ms = Number((process.hrtime.bigint() - t0) / 1000000n);
      log({ id, ms, status, ...extra });
    }
  });
  server.requestTimeout = 30000;
  server.headersTimeout = 10000;
  /** Settles once everything said so far has been learned from. */
  server.learned = () => Promise.all(learning);
  return server;
}
