import http from 'node:http';
import crypto from 'node:crypto';
import { MOODS } from './providers.mjs';

export const LIMITS = Object.freeze({
  maxInputChars: 300,
  maxReplyChars: 240,
  maxContextTurns: 6,
  maxBodyBytes: 8192,
});

export const FALLBACK_REPLY = 'Hmm, I could not hear that well. Let us try again in a moment!';
export const REDIRECT_REPLY = 'Let us talk about something fun instead. Do you like bunnies?';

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
export function createGateway({ tokens, provider, rateLimitPerMin = 20, dailyCap = 300, now = Date.now, log = () => {} }) {
  const tokenDigests = tokens.map(sha);
  const windows = new Map(); // token index -> timestamps (ms)
  let day = '';
  let dayCount = 0;

  function authenticate(header) {
    const m = /^Bearer (.+)$/.exec(header || '');
    if (!m) return -1;
    const d = sha(m[1]);
    let found = -1;
    for (let i = 0; i < tokenDigests.length; i++) {
      if (crypto.timingSafeEqual(d, tokenDigests[i]) && found < 0) found = i;
    }
    return found;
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
    // returns {text, mood, fallback, inputTokens, outputTokens, moderated}
    const base = { inputTokens: 0, outputTokens: 0, moderated: false };
    try {
      const all = [input.text, ...input.context.map((c) => c.text)].join('\n');
      if ((await provider.moderate(all)).flagged) {
        return { ...base, text: REDIRECT_REPLY, mood: 'idle', fallback: false, moderated: true };
      }
      const out = await provider.generate(input);
      const reply = clampReply(out.text);
      if (!reply) throw new Error('empty');
      if ((await provider.moderate(reply)).flagged) {
        return { ...base, inputTokens: out.inputTokens, outputTokens: out.outputTokens, text: REDIRECT_REPLY, mood: 'idle', fallback: false, moderated: true };
      }
      const mood = MOODS.includes(out.mood) ? out.mood : 'idle';
      return { ...base, inputTokens: out.inputTokens, outputTokens: out.outputTokens, text: reply, mood, fallback: false };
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
    try {
      const url = (req.url || '').split('?')[0];
      if (req.method === 'GET' && url === '/healthz') {
        reply(200, { ok: true });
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
              const r = await talk(parsed);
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
