import test from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import { randomBytes } from 'node:crypto';
import { spawnSync } from 'node:child_process';
import { mkdtempSync, writeFileSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { createGateway } from './gateway.mjs';
import { mockProvider } from './providers.mjs';
import { createStore } from './store.mjs';
import { createSpeech, mockSpeechProvider, openaiSpeechProvider, FRIEND_VOICES, voiceFor, PCM_TYPE } from './speech.mjs';

const collect = async (open) => Buffer.concat(await Array.fromAsync((await open).chunks));

const TOKEN = 'test-token-aaaaaaaaaaaaaaaa';
const PARENT = 'parent-token-bbbbbbbbbbbb';
const KEY = 'sk-test-secret-key-zzzz';
const listen = (server) => new Promise((r) => server.listen(0, '127.0.0.1', () => r(server.address().port)));

async function setup({ speechProvider = mockSpeechProvider(), gw = {}, cacheBytes } = {}) {
  const logs = [];
  const speech = createSpeech({ provider: speechProvider, ...(cacheBytes ? { cacheBytes } : {}) });
  const server = createGateway({ tokens: [TOKEN], parentTokens: [PARENT], store: createStore({ key: randomBytes(32) }), provider: mockProvider(), speech, log: (o) => logs.push(JSON.stringify(o)), ...gw });
  const port = await listen(server);
  const call = (body, { token = TOKEN, raw, method = 'POST' } = {}) =>
    fetch(`http://127.0.0.1:${port}/v1/speak`, { method, headers: { 'content-type': 'application/json', ...(token ? { authorization: `Bearer ${token}` } : {}) }, body: method === 'POST' ? raw ?? JSON.stringify(body) : undefined });
  return { call, logs, speech, close: () => { server.closeAllConnections(); server.close(); } };
}

const line = { text: 'Hello, little friend! I am so glad you are here.', friend: 'bunny' };

test('speak: needs the child token, a POST and a good body', async () => {
  const s = await setup();
  assert.equal((await s.call(line, { token: null })).status, 401);
  assert.equal((await s.call(line, { token: 'wrong' })).status, 401);
  assert.equal((await s.call(line, { token: PARENT })).status, 401);
  assert.equal((await s.call(null, { method: 'GET' })).status, 405);
  assert.equal((await s.call(null, { raw: 'nope' })).status, 400);
  assert.equal((await s.call({ text: '', friend: 'bunny' })).status, 400);
  assert.equal((await s.call({ text: 'x'.repeat(241), friend: 'bunny' })).status, 400);
  assert.equal((await s.call({ text: 'hi', friend: 'Not A Slug!' })).status, 400);
  assert.equal((await s.call({ text: 'hi' })).status, 400);
  const big = await s.call(null, { raw: JSON.stringify({ text: 'a'.repeat(9000), friend: 'bunny' }) });
  assert.equal(big.status, 413);
  s.close();
});

test('speak: streams 24 kHz mono 16-bit PCM in chunks the watch can play as they arrive', async () => {
  const s = await setup();
  const r = await s.call(line);
  assert.equal(r.status, 200);
  assert.equal(r.headers.get('content-type'), PCM_TYPE);
  assert.equal(r.headers.get('content-length'), null, 'streamed, no length up front');
  let chunks = 0, total = 0;
  for await (const c of r.body) { chunks++; total += c.length; }
  assert.ok(chunks >= 2, 'more than one chunk');
  assert.equal(total % 2, 0);
  assert.ok(total > 20000 && total < 400000);
  s.close();
});

test('speak: the first chunk leaves before the provider has finished', async () => {
  let release;
  const gate = new Promise((r) => { release = r; });
  const provider = { name: 'slow', open: async () => ({ contentType: PCM_TYPE, chunks: (async function* () { yield Buffer.alloc(4800); await gate; yield Buffer.alloc(4800); })() }) };
  const s = await setup({ speechProvider: provider });
  const r = await s.call(line);
  const reader = r.body.getReader();
  const first = await reader.read();
  assert.equal(first.value.length, 4800);
  release();
  let rest = 0;
  for (let x = await reader.read(); !x.done; x = await reader.read()) rest += x.value.length;
  assert.equal(rest, 4800);
  s.close();
});

test('voice map: ten Friends, light voices only, no two alike', () => {
  const names = ['bunny', 'hopper', 'cat', 'bear', 'wolf', 'cub', 'calico', 'pear', 'sprout', 'fox'];
  assert.deepEqual(Object.keys(FRIEND_VOICES).sort(), [...names].sort());
  assert.equal(new Set(Object.values(FRIEND_VOICES).map((v) => `${v.voice} ${v.speed}`)).size, 10);
  for (const v of Object.values(FRIEND_VOICES)) {
    assert.ok(v.speed >= 0.9 && v.speed <= 1.1, 'gentle speed');
    assert.ok(['coral', 'nova', 'sage', 'shimmer'].includes(v.voice), `${v.voice} is not a light voice`);
    assert.match(v.style, /warm/);
    assert.match(v.style, /no baby talk/);
  }
  assert.equal(voiceFor('somebody-new'), FRIEND_VOICES.bunny);
});

test('speak: the provider gets the voice for that Friend and only the reply text', async () => {
  const seen = [];
  const provider = { name: 'spy', open: async (a) => { seen.push(a); return mockSpeechProvider().open(a); } };
  const s = await setup({ speechProvider: provider });
  await s.call({ text: 'A wolf voice line.', friend: 'wolf' });
  await s.call({ text: 'A fox voice line.', friend: 'fox' });
  assert.deepEqual(seen.map((a) => a.voice), [FRIEND_VOICES.wolf.voice, FRIEND_VOICES.fox.voice]);
  assert.deepEqual(Object.keys(seen[0]).sort(), ['speed', 'style', 'text', 'voice']);
  s.close();
});

test('cache: a repeated line is served from memory, per voice, and does not use the daily characters', async () => {
  let n = 0;
  const provider = { name: 'count', open: async (a) => { n++; return mockSpeechProvider().open(a); } };
  const s = await setup({ speechProvider: provider, gw: { speakDailyChars: 100 } });
  const a = Buffer.from(await (await s.call(line)).arrayBuffer());
  const b = Buffer.from(await (await s.call(line)).arrayBuffer());
  assert.equal(n, 1);
  assert.deepEqual(a, b);
  await s.call({ ...line, friend: 'cat' });
  assert.equal(n, 2, 'another voice is another entry');
  assert.equal((await s.call(line)).status, 200, 'cached line still works after the cap is nearly used');
  s.close();
});

test('cache: capped in bytes, oldest line goes first', async () => {
  const speech = createSpeech({ provider: mockSpeechProvider(), cacheBytes: 100000 });
  for (const t of ['one two three four five six', 'seven eight nine ten eleven', 'twelve thirteen fourteen fifteen']) await collect(speech.open('bunny', t));
  assert.ok(speech.stats().bytes <= 100000);
  assert.ok(speech.stats().entries < 3);
});

test('daily character cap and per-minute rate', async () => {
  let t = Date.parse('2026-12-17T10:00:00Z');
  const s = await setup({ gw: { speakDailyChars: 50, speakRatePerMin: 100, now: () => t } });
  assert.equal((await s.call({ text: 'a'.repeat(30), friend: 'bunny' })).status, 200);
  const over = await s.call({ text: 'b'.repeat(30), friend: 'bunny' });
  assert.equal(over.status, 429);
  assert.deepEqual(await over.json(), { error: 'daily_cap' });
  t += 24 * 3600 * 1000;
  assert.equal((await s.call({ text: 'b'.repeat(30), friend: 'bunny' })).status, 200);
  s.close();

  const r = await setup({ gw: { speakRatePerMin: 2 } });
  assert.equal((await r.call(line)).status, 200);
  assert.equal((await r.call(line)).status, 200);
  assert.deepEqual(await (await r.call(line)).json(), { error: 'rate_limited' });
  r.close();
});

test('speaking does not use up the talk limits', async () => {
  const s = await setup({ gw: { rateLimitPerMin: 1, dailyCap: 1 } });
  for (let i = 0; i < 3; i++) assert.equal((await s.call({ text: `line number ${i}`, friend: 'bunny' })).status, 200);
  s.close();
});

test('provider failure: 502 with nothing leaked, and logs hold no text or key', async () => {
  const secretText = 'purple umbrella marmalade';
  const provider = { name: 'broken', open: async () => { throw new Error(`boom ${secretText} ${KEY}`); } };
  const s = await setup({ speechProvider: provider });
  const r = await s.call({ text: secretText, friend: 'bunny' });
  assert.equal(r.status, 502);
  const body = await r.text();
  assert.deepEqual(JSON.parse(body), { error: 'speech_unavailable' });
  assert.ok(!body.includes(secretText) && !body.includes(KEY));
  await s.call({ text: secretText, friend: 'bunny' });
  const ok = await setup();
  await ok.call({ text: secretText, friend: 'bunny' });
  for (const l of [...s.logs, ...ok.logs]) assert.ok(!l.includes(secretText) && !l.includes(KEY) && !l.includes(TOKEN));
  s.close(); ok.close();
});

test('speak is not found when the gateway has no speech provider', async () => {
  const server = createGateway({ tokens: [TOKEN], store: createStore({ key: randomBytes(32) }), provider: mockProvider() });
  const port = await listen(server);
  const r = await fetch(`http://127.0.0.1:${port}/v1/speak`, { method: 'POST', headers: { authorization: `Bearer ${TOKEN}` }, body: '{}' });
  assert.equal(r.status, 404);
  server.closeAllConnections(); server.close();
});

async function fakeOpenAI(handler) {
  const seen = [];
  const server = http.createServer(async (req, res) => {
    const chunks = [];
    for await (const c of req) chunks.push(c);
    seen.push({ path: req.url, auth: req.headers.authorization, body: JSON.parse(Buffer.concat(chunks).toString()) });
    const out = await handler(seen.length);
    res.writeHead(out.status, { 'content-type': out.type || 'application/json' });
    res.end(out.body);
  });
  const port = await listen(server);
  return { seen, port, close: () => { server.closeAllConnections(); server.close(); } };
}

test('openai adapter: plain fetch, streamed pcm, style only for models that take it', async () => {
  const pcm = await collect(mockSpeechProvider().open({ text: 'hi there', voice: 'coral', speed: 1 }));
  const fake = await fakeOpenAI(() => ({ status: 200, type: 'audio/pcm', body: pcm }));
  const base = `http://127.0.0.1:${fake.port}`;
  const styled = openaiSpeechProvider({ apiKey: KEY, model: 'tts-model-x', baseUrl: base });
  const got = await collect(styled.open({ text: 'hello', voice: 'coral', speed: 1.04, style: 'warm' }));
  assert.deepEqual(got, pcm);
  const plain = openaiSpeechProvider({ apiKey: KEY, model: 'tts-1', baseUrl: base });
  await collect(plain.open({ text: 'hello', voice: 'coral', speed: 1.04, style: 'warm' }));
  assert.equal(fake.seen[0].path, '/v1/audio/speech');
  assert.equal(fake.seen[0].auth, `Bearer ${KEY}`);
  assert.deepEqual(fake.seen[0].body, { model: 'tts-model-x', voice: 'coral', input: 'hello', speed: 1.04, response_format: 'pcm', instructions: 'warm' });
  assert.equal('instructions' in fake.seen[1].body, false);
  const dflt = openaiSpeechProvider({ apiKey: KEY, baseUrl: base });
  await collect(dflt.open({ text: 'hello', voice: 'coral', speed: 1, style: 's' }));
  assert.equal(fake.seen[2].body.model, 'gpt-4o-mini-tts');
  fake.close();
});

test('openai adapter: retries once on 5xx, fails closed on a refusal without leaking', async () => {
  const pcm = Buffer.alloc(9600);
  const flaky = await fakeOpenAI((n) => (n === 1 ? { status: 503, body: '{}' } : { status: 200, type: 'audio/pcm', body: pcm }));
  const p = openaiSpeechProvider({ apiKey: KEY, model: 'm', baseUrl: `http://127.0.0.1:${flaky.port}` });
  assert.equal((await collect(p.open({ text: 'hello', voice: 'coral', speed: 1, style: 's' }))).length, 9600);
  assert.equal(flaky.seen.length, 2);
  flaky.close();

  const rejected = await fakeOpenAI(() => ({ status: 400, body: `{"error":"model ${KEY}"}` }));
  const q = openaiSpeechProvider({ apiKey: KEY, model: 'm', baseUrl: `http://127.0.0.1:${rejected.port}` });
  await assert.rejects(q.open({ text: 'hello', voice: 'coral', speed: 1, style: 's' }), (e) => !e.message.includes(KEY));
  assert.equal(rejected.seen.length, 1);
  rejected.close();
});

test('an empty provider answer is a 502, and a clip that fails midway is not cached', async () => {
  const empty = { name: 'empty', open: async () => ({ contentType: PCM_TYPE, chunks: (async function* () {})() }) };
  const s = await setup({ speechProvider: empty });
  assert.equal((await s.call(line)).status, 502);
  s.close();
  const speech = createSpeech({ provider: { name: 'cut', open: async () => ({ contentType: PCM_TYPE, chunks: (async function* () { yield Buffer.alloc(4800); throw new Error('cut'); })() }) } });
  await assert.rejects(collect(speech.open('bunny', 'hello there')));
  assert.equal(speech.has('bunny', 'hello there'), false);
});

test('startup: openai mode refuses the text-to-speech placeholder', () => {
  const dir = mkdtempSync(join(tmpdir(), 'bv-'));
  try {
    for (const f of ['token', 'parent', 'openai']) writeFileSync(join(dir, f), `${f}-secret-value-123456\n`);
    writeFileSync(join(dir, 'key'), 'a'.repeat(64));
    const env = {
      PATH: process.env.PATH, BUNNYVOICE_PROVIDER: 'openai', BUNNYVOICE_MODEL: 'some-chat-model',
      BUNNYVOICE_TOKEN_FILE: join(dir, 'token'), BUNNYVOICE_PARENT_TOKEN_FILE: join(dir, 'parent'),
      BUNNYVOICE_DATA_KEY_FILE: join(dir, 'key'), BUNNYVOICE_DATA_DIR: join(dir, 'data'), BUNNYVOICE_OPENAI_KEY_FILE: join(dir, 'openai'),
      BUNNYVOICE_TTS_MODEL: 'SET-BUNNYVOICE_TTS_MODEL-FROM-ALLOWED-LIST',
    };
    const r = spawnSync(process.execPath, [new URL('./main.mjs', import.meta.url).pathname], { env, encoding: 'utf8', timeout: 10000 });
    assert.notEqual(r.status, 0);
    assert.match(r.stderr, /BUNNYVOICE_TTS_MODEL must be set/);
    assert.ok(!r.stderr.includes('secret-value'));
  } finally {
    rmSync(dir, { recursive: true, force: true });
  }
});
