#!/usr/bin/env node
// Mock BunnyVoice gateway for testing the watch app without OpenAI. Node 18+, no dependencies.
//
//   node tools/voice/mock-gateway.mjs [--port 8789] [--host 127.0.0.1] [--token-file F | --token T]
//        [--mode normal|slow|fail|flagged|error] [--delay-ms 6000] [--speak-delay-ms 0]
//        [--speak-gap-ms 40] [--speak-stall-ms 0]   a slow network: wait between pieces of 0.2 s of sound, and one long stall a second or so in
//
// Protocol (same as companion/bunnyvoice):
//   POST /v1/talk  Authorization: Bearer <token>
//     {text:1-300 chars, friend:[a-z0-9_-]{1,32}, context?:[{role:user|assistant,text}] up to 6}
//     -> {text, mood:idle|happy|surprised|thinking, fallback?:true}
//   POST /v1/speak Authorization: Bearer <token>   {text:1-240 chars, friend}  -> streamed 24 kHz mono 16-bit PCM (a synthesized speech-like tone)
//   GET /healthz -> {"ok":true}
// Modes (all can also be chosen per request by starting the child text with a tag):
//   normal   canned friendly reply, or a story when asked for one                         tag: none
//   slow     canned reply after --delay-ms                 tag: [slow]
//   fail     provider failure: 200 {fallback:true}         tag: [fail]
//   flagged  moderated: kind redirect, no fallback flag    tag: [flag]
//   A child text starting "i fancy hearing" gets the play action for the rest of it, as the real model does for music.
//   Likewise "i fancy seeing" gets the show_place action.
//   error    HTTP 500 {"error":"internal"}                 tag: [error]
// The tag is stripped before the reply is chosen. The log prints method, path, status and mode only,
// never the child text or the token.
import { createServer } from 'node:http';
import { readFileSync } from 'node:fs';
import { timingSafeEqual } from 'node:crypto';
import { mockSpeechProvider, voiceFor, PCM_TYPE } from '../../companion/bunnyvoice/speech.mjs';

const args = process.argv.slice(2);
const opt = (name, fallback) => { const i = args.indexOf('--' + name); return i >= 0 && args[i + 1] !== undefined ? args[i + 1] : fallback; };
if (args.includes('--help') || args.includes('-h')) { console.log(readFileSync(new URL(import.meta.url), 'utf8').split('\n').filter((l) => l.startsWith('//')).map((l) => l.slice(3)).join('\n')); process.exit(0); }

const port = Number(opt('port', process.env.PORT || 8789));
const host = opt('host', '127.0.0.1');
const defaultMode = opt('mode', 'normal');
const delayMs = Number(opt('delay-ms', 6000));
const speakDelayMs = Number(opt('speak-delay-ms', 0));
const speakGapMs = Number(opt('speak-gap-ms', 40));
const speakStallMs = Number(opt('speak-stall-ms', 0));
const speechMock = mockSpeechProvider();
const tokenFile = opt('token-file', process.env.BUNNYVOICE_TOKEN_FILE);
const tokens = (tokenFile ? readFileSync(tokenFile, 'utf8') : opt('token', 'mock-token')).split('\n').map((s) => s.trim()).filter(Boolean);
const MODES = ['normal', 'slow', 'fail', 'flagged', 'error'];
if (!MODES.includes(defaultMode) || !tokens.length || !Number.isFinite(port) || !Number.isFinite(delayMs)) { console.error('bad arguments, see --help'); process.exit(2); }

const TAGS = { '[slow]': 'slow', '[fail]': 'fail', '[flag]': 'flagged', '[error]': 'error' };
const replies = [
  ['Hello! I am so happy to talk with you.', 'happy'],
  ['Wow, that is a big idea! Tell me more.', 'surprised'],
  ['I wonder what the moon has for breakfast.', 'thinking'],
  ['That sounds like a lovely day.', 'happy'],
  ['I am here, and I am listening.', 'idle'],
];
const FALLBACK = 'Hmm, my thinking is a bit slow. Let us try again in a moment.';
const STORY = 'Once upon a time a little rabbit lived by a quiet pond. ' + 'She hopped through the soft grass and said good night to the ducks. '.repeat(6) + 'Then she curled up, snug and warm, and fell fast asleep.';
const REDIRECT = 'Let us talk about something else. Do you like animals or games?';
let n = 0;

const sameToken = (given) => tokens.some((t) => { const a = Buffer.from(t), b = Buffer.from(given); return a.length === b.length && timingSafeEqual(a, b); });
const send = (res, status, body) => { const s = JSON.stringify(body); res.writeHead(status, { 'content-type': 'application/json', 'content-length': Buffer.byteLength(s) }); res.end(s); };
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

function validate(b) {
  if (!b || typeof b !== 'object' || Array.isArray(b)) return false;
  if (typeof b.text !== 'string' || b.text.trim().length < 1 || b.text.length > 300) return false;
  if (typeof b.friend !== 'string' || !/^[a-z0-9_-]{1,32}$/.test(b.friend)) return false;
  if (b.context !== undefined) {
    if (!Array.isArray(b.context) || b.context.length > 6) return false;
    for (const c of b.context) if (!c || !['user', 'assistant'].includes(c.role) || typeof c.text !== 'string' || c.text.length > 300) return false;
  }
  return true;
}

const server = createServer(async (req, res) => {
  const path = (req.url || '').split('?')[0];
  let mode = '-', status = 0;
  const done = (s, body) => { status = s; send(res, s, body); };
  try {
    if (path === '/healthz') { if (req.method !== 'GET') done(405, { error: 'method_not_allowed' }); else done(200, { ok: true }); }
    else if (path === '/v1/speak') {
      const m = /^Bearer (.+)$/.exec(req.headers.authorization || '');
      if (req.method !== 'POST') done(405, { error: 'method_not_allowed' });
      else if (!m || !sameToken(m[1])) done(401, { error: 'unauthorized' });
      else {
        let raw = '';
        for await (const chunk of req) { raw += chunk; if (raw.length > 8192) break; }
        let b = null;
        try { b = JSON.parse(raw); } catch { /* bad */ }
        if (!b || typeof b.text !== 'string' || !b.text.trim() || b.text.length > 240 || typeof b.friend !== 'string' || !/^[a-z0-9_-]{1,32}$/.test(b.friend)) done(400, { error: 'bad_request' });
        else {
          mode = 'speak';
          if (speakDelayMs) await sleep(speakDelayMs);
          const v = voiceFor(b.friend);
          const out = await speechMock.open({ text: b.text, voice: v.voice, speed: v.speed });
          status = 200;
          res.writeHead(200, { 'content-type': PCM_TYPE });
          let sent = 0;
          for await (const c of out.chunks) { res.write(c); await sleep(++sent === 8 && speakStallMs ? speakStallMs : speakGapMs); }
          res.end();
        }
      }
    }
    else if (path !== '/v1/talk') done(404, { error: 'not_found' });
    else if (req.method !== 'POST') done(405, { error: 'method_not_allowed' });
    else {
      const m = /^Bearer (.+)$/.exec(req.headers.authorization || '');
      if (!m || !sameToken(m[1])) { done(401, { error: 'unauthorized' }); }
      else {
        let raw = '', big = false;
        for await (const chunk of req) { raw += chunk; if (raw.length > 8192) { big = true; break; } }
        let body = null;
        if (!big) { try { body = JSON.parse(raw); } catch { /* fall through */ } }
        if (big) done(413, { error: 'too_large' });
        else if (!validate(body)) done(400, { error: 'bad_request' });
        else {
          let text = body.text.trim();
          mode = defaultMode;
          for (const [tag, tagMode] of Object.entries(TAGS)) if (text.toLowerCase().startsWith(tag)) { mode = tagMode; text = text.slice(tag.length).trim(); }
          if (mode === 'slow') await sleep(delayMs);
          if (mode === 'error') done(500, { error: 'internal' });
          else if (mode === 'fail') done(200, { text: FALLBACK, mood: 'idle', fallback: true });
          else if (mode === 'flagged') done(200, { text: REDIRECT, mood: 'idle' });
          else if (/^i fancy hearing /i.test(text)) done(200, { text: 'To hear music, say: play a song!', mood: 'happy', action: { type: 'play', query: text.slice(16) } });
          else if (/^i fancy seeing /i.test(text)) done(200, { text: 'That is a place on our big round Earth!', mood: 'happy', action: { type: 'show_place', place: text.slice(15) } });
          else if (/\bstory\b/i.test(text)) done(200, { text: STORY, mood: 'idle' });
          else { const [t, mood] = replies[n++ % replies.length]; done(200, { text: t, mood }); }
        }
      }
    }
  } catch { if (!res.headersSent) done(500, { error: 'internal' }); }
  console.log(`${new Date().toISOString().slice(11, 19)} ${req.method} ${path} ${status} ${mode}`);
});
server.listen(port, host, () => console.log(`mock gateway on http://${host}:${port} mode=${defaultMode} (emulator: http://10.0.2.2:${port})`));
