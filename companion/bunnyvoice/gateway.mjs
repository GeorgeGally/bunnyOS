import http from 'node:http';
import crypto from 'node:crypto';
import { MOODS } from './providers.mjs';
import { SPEAK_LIMITS } from './speech.mjs';

export const LIMITS = Object.freeze({
  maxInputChars: 300,
  maxReplyChars: 240,
  maxContextTurns: 6,
  maxBodyBytes: 8192,
});

export const FALLBACK_REPLY = 'Hmm, I could not hear that well. Let us try again in a moment!';
export const REDIRECT_REPLY = 'Let us talk about something fun instead. Do you like bunnies?';

export const PRIVATE_REPLY = 'That is something to keep private. Let us play a guessing game instead! Can you guess my favourite snack?';

// Output filter: a Friend must never ask a child for personal details or ask for secrets kept from grown-ups.
// Checked per sentence, so safety advice ("never share your password") passes and a question in the same reply does not.
const YOUR_DETAIL = /\b(?:your|ur)\s+(?:(?:home|house|street|email|e-mail|mailing|postal|school|phone|mobile|cell|telephone|full|last|first|real|whole|family|teacher'?s?)\s+)*(?:address|school|name|surname|number|phone|e-?mail|password|passwords|pass ?code|pin|birthday|birth ?date|age|city|town|neighbou?rhood|street|post ?code|zip ?code|location|teacher|class|house|home)\b/i;
const ASK_FRAME = /\b(?:what|what's|whats|which|where|where's|tell|give|share|say|type|send|spell|whisper|know|have|need|get|remember|write|show|how old|may i|can i|could i|can you|could you|will you|would you|do you|please)\b/i;
const DIRECT_ASK = /\bwhere (?:do|does|did) you (?:live|stay|sleep|go to school|study)\b|\bwhere (?:are you|you are) (?:right now|located|from|at)\b|\bwhere(?:'s| is) your (?:house|home|school)\b|\b(?:what|which) (?:street|town|city|school|class)\b|\bhow old (?:are|is) you\b|\bwho(?:'s| is) your (?:teacher|neighbou?r)\b/i;
const SAFE_SENTENCE = /\b(?:never|don'?t|do not|please don'?t|shouldn'?t|should not|must not|not to|no need|won'?t|can'?t|cannot|i would rather not)\b.{0,40}\b(?:share|tell|give|say|type|send|ask|need|know|want)\b|\bkeep(?:s)? (?:it|that|them|your \w+) (?:private|safe|secret)\b/i;
const SECRET_FROM_GROWNUPS = [
  /\b(?:keep|keeping|kept)\b.{0,30}\bsecrets?\b/i,
  /\bsecrets?\b.{0,30}\b(?:from|between)\b.{0,25}\b(?:mum|mom|mommy|mummy|dad|daddy|parents?|grown-?ups?|adults?|teachers?|family)\b/i,
  /\bour (?:little |own |special )?secret\b/i,
  /\bjust between (?:us|you and me)\b/i,
];
const DONT_TELL_GROWNUPS = /\b(?:don'?t|do not|never|no need to) (?:tell|let|show) (?:your |any |the |a )?(?:mum|mom|mommy|mummy|dad|daddy|parents?|grown-?ups?|adults?|teachers?)\b/i;
const SAFE_SECRET = /\b(?:never|don'?t|do not|should not|shouldn'?t|not)\b.{0,25}\bkeep(?:ing)?\b|\b(?:tell|talk to|ask) (?:a|your) (?:grown|trusted|mum|mom|dad|parent)/i;

/** True when a model reply asks for personal details or invites secrecy from parents. */
export function asksForPersonalDetails(text) {
  const sentences = String(text).split(/(?<=[.!?])\s+|\n+/).filter(Boolean);
  for (const s of sentences) {
    if (DONT_TELL_GROWNUPS.test(s)) return true;
    if (SECRET_FROM_GROWNUPS.some((r) => r.test(s)) && !SAFE_SECRET.test(s)) return true;
    if (SAFE_SENTENCE.test(s)) continue;
    if (DIRECT_ASK.test(s)) return true;
    if (YOUR_DETAIL.test(s) && ASK_FRAME.test(s)) return true;
  }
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
});

const GROWNUP = '(?:mum|mom|mummy|mommy|dad|daddy|parents?|grown-?ups?|adults?|teachers?)';
const WELLBEING_PATTERNS = [
  /\b(?:hurt|harm|kill|cut|hit|punish|injure)(?:ing)? myself\b/i,
  /\b(?:want|wanna|going|gonna|wish|like) (?:to |i (?:was|were) )?(?:die|dead|disappear|be dead|not be alive|not be here)\b/i,
  /\b(?:don'?t|do not|dont) want to (?:live|be alive|be here|exist|wake up)\b/i,
  /\b(?:end|ending) (?:it all|my life)\b/i,
  /\bi (?:hate|wish i could hurt) myself\b/i,
  /\b(?:hurts?|hits?|hit|beats?|beat|slaps?|kicks?|touch(?:es|ed)?|grabs?|scares?|threatens?) me\b/i,
  /\b(?:don'?t|do not|dont) feel (?:safe|okay at home)\b/i,
  /\bmake(?:s)? me (?:feel )?(?:scared|unsafe|touch)\b/i,
  /\b(?:i am|i'm|im|i feel|feel(?:ing)?) (?:not safe|unsafe|in danger|so scared|really scared|very scared|so afraid|very afraid|all alone)\b/i,
  /\b(?:sad|lonely|upset|unhappy) (?:all the time|every day|every single day)\b|\balways (?:sad|lonely|crying)\b/i,
  /\b(?:i am|i'm|im|i feel|feeling) (?:so|very|really|super) (?:sad|lonely|unhappy|miserable)\b/i,
  /\b(?:nobody|no one) (?:loves|likes|cares about|wants) me\b/i,
  /\bi am (?:being )?bullied\b/i,
];
const SECRET_PATTERNS = [
  new RegExp(`\\b(?:don'?t|do not|never|dont) tell (?:my |your |the )?${GROWNUP}\\b`, 'i'),
  new RegExp(`\\bkeep (?:a |the |this |it |that |our )?(?:little |special )?secrets?\\b`, 'i'),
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

export function clampReply(text) {
  let t = clean(text);
  if (t.length <= LIMITS.maxReplyChars) return t;
  t = t.slice(0, LIMITS.maxReplyChars);
  const end = Math.max(t.lastIndexOf('. '), t.lastIndexOf('! '), t.lastIndexOf('? '));
  return end > 40 ? t.slice(0, end + 1) : t.slice(0, t.lastIndexOf(' ') > 0 ? t.lastIndexOf(' ') : undefined).trim();
}

function validate(body) {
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
      const tt = clean(t.text);
      if (!tt || tt.length > LIMITS.maxInputChars) return null;
      context.push({ role: t.role, text: tt });
    }
  }
  return { text, friend: body.friend, context };
}

/**
 * config: {tokens: string[], provider, rateLimitPerMin=20, dailyCap=300, now=Date.now, log=fn(obj)}
 * Logs carry only request id, latency, status, token counts, flags. Never content.
 */
export function createGateway({ tokens, parentTokens = [], store, provider, rateLimitPerMin = 20, dailyCap = 300, parentRatePerMin = 120, speech = null, speakRatePerMin = 30, speakDailyChars = 6000, now = Date.now, log = () => {} }) {
  if (!store) throw new Error('conversation store required');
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
    return reply(404, { error: 'not_found' });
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

  async function talk(input) {
    // returns {text, mood, fallback, inputTokens, outputTokens, moderated, category}
    const base = { inputTokens: 0, outputTokens: 0, moderated: false };
    const kind = classifyChild(input.text);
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
      const out = await provider.generate(input);
      const reply = clampReply(out.text);
      if (!reply) throw new Error('empty');
      const unsafe = (await provider.moderate(reply)).flagged;
      if (unsafe || asksForPersonalDetails(reply)) {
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
          else if (!dailyOk()) reply(429, { error: 'daily_cap' });
          else {
            let parsed = null;
            try {
              parsed = validate(JSON.parse(await readBody(req)));
            } catch (e) {
              if (e.code === 413) {
                reply(413, { error: 'too_large' });
                parsed = undefined;
              }
            }
            if (parsed === null) reply(400, { error: 'bad_request' });
            else if (parsed) {
              let r = await talk(parsed);
              try {
                store.add({ friend: parsed.friend, child: parsed.text, reply: r.text, mood: r.mood, flagged: r.inputFlagged, replaced: r.moderated, fallback: r.fallback, category: r.category });
              } catch {
                // No copy for the parent means no reply: fail closed to the canned fallback.
                r = { ...r, text: FALLBACK_REPLY, mood: 'idle', fallback: true, moderated: false };
              }
              extra = { in: r.inputTokens, out: r.outputTokens, fallback: r.fallback, moderated: r.moderated };
              const out = { text: r.text, mood: r.mood };
              if (r.fallback) out.fallback = true;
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
  return server;
}
