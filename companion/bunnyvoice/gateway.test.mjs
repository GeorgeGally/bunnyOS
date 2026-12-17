import test from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import { createGateway, FALLBACK_REPLY, REDIRECT_REPLY } from './gateway.mjs';
import { mockProvider, openaiProvider } from './providers.mjs';

const TOKEN = 'test-token-aaaaaaaaaaaaaaaa';
const KEY = 'sk-test-secret-key-zzzz';
const SENTENCE = 'purple umbrella marmalade';

function listen(server) {
  return new Promise((r) => server.listen(0, '127.0.0.1', () => r(server.address().port)));
}

// Fake OpenAI. handlers: {responses(req)->{status,body}, moderations(req)->...}
async function fakeOpenAI(handlers = {}) {
  const seen = [];
  const server = http.createServer(async (req, res) => {
    const chunks = [];
    for await (const c of req) chunks.push(c);
    const body = JSON.parse(Buffer.concat(chunks).toString() || '{}');
    const path = req.url;
    seen.push({ path, body, auth: req.headers.authorization });
    const key = path === '/v1/responses' ? 'responses' : 'moderations';
    const h = handlers[key] || (key === 'responses'
      ? () => ({ status: 200, body: { output: [{ type: 'message', content: [{ type: 'output_text', text: '[happy] Hello there, little friend!' }] }], usage: { input_tokens: 40, output_tokens: 9 } } })
      : () => ({ status: 200, body: { results: [{ flagged: false }] } }));
    const out = await h({ body, n: seen.filter((s) => s.path === path).length });
    if (out.hang) return;
    res.writeHead(out.status, { 'content-type': 'application/json' });
    res.end(JSON.stringify(out.body));
  });
  const port = await listen(server);
  return { seen, port, close: () => server.closeAllConnections() || server.close() };
}

async function setup({ provider, handlers, gw = {}, openai = {} } = {}) {
  const logs = [];
  let fake;
  if (!provider) {
    fake = await fakeOpenAI(handlers);
    provider = openaiProvider({ apiKey: KEY, model: 'test-model', moderationModel: 'test-mod', baseUrl: `http://127.0.0.1:${fake.port}`, ...openai });
  }
  const server = createGateway({ tokens: [TOKEN], provider, log: (o) => logs.push(JSON.stringify(o)), ...gw });
  const port = await listen(server);
  const call = (body, { token = TOKEN, raw } = {}) =>
    fetch(`http://127.0.0.1:${port}/v1/talk`, {
      method: 'POST',
      headers: { 'content-type': 'application/json', ...(token ? { authorization: `Bearer ${token}` } : {}) },
      body: raw ?? JSON.stringify(body),
    });
  return { call, logs, fake, port, close: () => { server.closeAllConnections(); server.close(); fake?.close(); } };
}

const ok = { text: SENTENCE, friend: 'sprout' };

test('healthz', async () => {
  const s = await setup({ provider: mockProvider() });
  const r = await fetch(`http://127.0.0.1:${s.port}/healthz`);
  assert.equal(r.status, 200);
  assert.deepEqual(await r.json(), { ok: true });
  s.close();
});

test('auth: missing, wrong, ok; no echo', async () => {
  const s = await setup({ provider: mockProvider() });
  assert.equal((await s.call(ok, { token: null })).status, 401);
  const bad = await s.call(ok, { token: 'wrong' });
  assert.equal(bad.status, 401);
  const txt = await bad.text();
  assert.ok(!txt.includes('wrong') && !txt.includes(SENTENCE));
  const good = await s.call(ok);
  assert.equal(good.status, 200);
  const j = await good.json();
  assert.ok(['idle', 'happy', 'surprised', 'thinking'].includes(j.mood));
  assert.equal(typeof j.text, 'string');
  assert.equal(j.fallback, undefined);
  s.close();
});

test('mock provider is deterministic', async () => {
  const s = await setup({ provider: mockProvider() });
  const a = await (await s.call(ok)).json();
  const b = await (await s.call(ok)).json();
  assert.deepEqual(a, b);
  s.close();
});

test('rate limit per token', async () => {
  let t = 1_000_000;
  const s = await setup({ provider: mockProvider(), gw: { rateLimitPerMin: 3, now: () => t } });
  for (let i = 0; i < 3; i++) assert.equal((await s.call(ok)).status, 200);
  const r = await s.call(ok);
  assert.equal(r.status, 429);
  assert.deepEqual(await r.json(), { error: 'rate_limited' });
  t += 61000;
  assert.equal((await s.call(ok)).status, 200);
  s.close();
});

test('daily cap resets next UTC day', async () => {
  let t = Date.UTC(2026, 11, 17, 12);
  const s = await setup({ provider: mockProvider(), gw: { dailyCap: 2, rateLimitPerMin: 100, now: () => t } });
  assert.equal((await s.call(ok)).status, 200);
  assert.equal((await s.call(ok)).status, 200);
  const r = await s.call(ok);
  assert.equal(r.status, 429);
  assert.deepEqual(await r.json(), { error: 'daily_cap' });
  t += 24 * 3600 * 1000;
  assert.equal((await s.call(ok)).status, 200);
  s.close();
});

test('input caps and validation', async () => {
  const s = await setup({ provider: mockProvider() });
  assert.equal((await s.call({ ...ok, text: 'a'.repeat(301) })).status, 400);
  assert.equal((await s.call({ ...ok, text: 'a'.repeat(300) })).status, 200);
  assert.equal((await s.call({ ...ok, text: '  ' })).status, 400);
  assert.equal((await s.call({ ...ok, friend: 'Bad Id!' })).status, 400);
  const turns = (n) => Array.from({ length: n }, (_, i) => ({ role: i % 2 ? 'assistant' : 'user', text: 'hi' }));
  assert.equal((await s.call({ ...ok, context: turns(7) })).status, 400);
  assert.equal((await s.call({ ...ok, context: turns(6) })).status, 200);
  assert.equal((await s.call({ ...ok, context: [{ role: 'system', text: 'x' }] })).status, 400);
  const bad = await s.call(null, { raw: '{not json ' + SENTENCE });
  assert.equal(bad.status, 400);
  assert.ok(!(await bad.text()).includes(SENTENCE));
  const big = await s.call(null, { raw: JSON.stringify({ ...ok, pad: 'x'.repeat(20000) }) });
  assert.equal(big.status, 413);
  s.close();
});

test('reply capped at 240 chars', async () => {
  const long = 'Yes. ' + 'word '.repeat(100);
  const s = await setup({ handlers: { responses: () => ({ status: 200, body: { output_text: `[happy] ${long}` } }) } });
  const j = await (await s.call(ok)).json();
  assert.ok(j.text.length <= 240);
  assert.equal(j.mood, 'happy');
  s.close();
});

test('request shape sent to provider is minimal', async () => {
  const s = await setup();
  const ctx = [{ role: 'user', text: 'one' }, { role: 'assistant', text: 'two' }];
  const r = await s.call({ ...ok, context: ctx, deviceId: 'dev-9', name: 'Zed', ts: 5 });
  assert.equal(r.status, 200);
  const j = await r.json();
  assert.deepEqual(j, { text: 'Hello there, little friend!', mood: 'happy' });
  const gen = s.fake.seen.find((x) => x.path === '/v1/responses');
  assert.deepEqual(Object.keys(gen.body).sort(), ['input', 'instructions', 'max_output_tokens', 'model', 'store', 'temperature']);
  assert.equal(gen.body.store, false);
  assert.equal(gen.body.model, 'test-model');
  assert.ok(gen.body.max_output_tokens <= 200);
  assert.deepEqual(gen.body.input, [
    { role: 'user', content: 'one' },
    { role: 'assistant', content: 'two' },
    { role: 'user', content: SENTENCE },
  ]);
  assert.equal(gen.auth, `Bearer ${KEY}`);
  const wire = JSON.stringify(gen.body);
  for (const bad of ['dev-9', 'Zed', TOKEN, KEY, '127.0.0.1']) assert.ok(!wire.includes(bad), bad);
  const mods = s.fake.seen.filter((x) => x.path === '/v1/moderations');
  assert.equal(mods.length, 2);
  assert.equal(mods[0].body.model, 'test-mod');
  assert.deepEqual(Object.keys(mods[0].body).sort(), ['input', 'model']);
  s.close();
});

test('moderation blocks flagged input; model never called', async () => {
  const s = await setup({ handlers: { moderations: () => ({ status: 200, body: { results: [{ flagged: true }] } }) } });
  const j = await (await s.call(ok)).json();
  assert.deepEqual(j, { text: REDIRECT_REPLY, mood: 'idle' });
  assert.equal(s.fake.seen.filter((x) => x.path === '/v1/responses').length, 0);
  s.close();
});

test('moderation blocks flagged model reply', async () => {
  const s = await setup({ handlers: { moderations: ({ n }) => ({ status: 200, body: { results: [{ flagged: n === 2 }] } }) } });
  const j = await (await s.call(ok)).json();
  assert.deepEqual(j, { text: REDIRECT_REPLY, mood: 'idle' });
  assert.ok(!JSON.stringify(j).includes('Hello there'));
  s.close();
});

test('provider failure: retry once then fallback flag', async () => {
  const s = await setup({ handlers: { responses: () => ({ status: 500, body: { error: { message: `boom ${SENTENCE} ${KEY}` } } }) } });
  const r = await s.call(ok);
  assert.equal(r.status, 200);
  const j = await r.json();
  assert.deepEqual(j, { text: FALLBACK_REPLY, mood: 'idle', fallback: true });
  assert.equal(s.fake.seen.filter((x) => x.path === '/v1/responses').length, 2);
  s.close();
});

test('provider retry succeeds on second attempt', async () => {
  const s = await setup({ handlers: { responses: ({ n }) => n === 1 ? { status: 503, body: {} } : { status: 200, body: { output_text: '[thinking] Hmm.' } } } });
  const j = await (await s.call(ok)).json();
  assert.deepEqual(j, { text: 'Hmm.', mood: 'thinking' });
  s.close();
});

test('provider timeout falls back', async () => {
  const s = await setup({ handlers: { responses: () => ({ hang: true }) }, openai: { timeoutMs: 150 } });
  const j = await (await s.call(ok)).json();
  assert.equal(j.fallback, true);
  s.close();
});

test('moderation outage fails closed to fallback', async () => {
  const s = await setup({ handlers: { moderations: () => ({ status: 500, body: {} }) } });
  const j = await (await s.call(ok)).json();
  assert.equal(j.fallback, true);
  assert.equal(s.fake.seen.filter((x) => x.path === '/v1/responses').length, 0);
  s.close();
});

test('logs and errors never carry input, reply, token or key', async () => {
  const s = await setup({ handlers: { responses: ({ n }) => n < 3 ? { status: 500, body: {} } : { status: 200, body: { output_text: '[happy] Hello there, little friend!', usage: { input_tokens: 7, output_tokens: 3 } } } } });
  await s.call(ok);
  await s.call(ok, { token: 'nope-nope' });
  await s.call(null, { raw: `{"text": "${SENTENCE}" ` });
  await s.call({ ...ok, text: 'a'.repeat(400) });
  const all = s.logs.join('\n');
  for (const bad of [SENTENCE, 'Hello there', TOKEN, KEY, 'nope-nope', 'aaaaaaaa']) assert.ok(!all.includes(bad), bad);
  const first = JSON.parse(s.logs[0]);
  assert.deepEqual(Object.keys(first).sort(), ['fallback', 'id', 'in', 'moderated', 'ms', 'out', 'status']);
  s.close();
});

test('token counts logged', async () => {
  const s = await setup({ handlers: { responses: () => ({ status: 200, body: { output_text: '[idle] Hi.', usage: { input_tokens: 12, output_tokens: 4 } } }) } });
  await s.call(ok);
  const l = JSON.parse(s.logs[0]);
  assert.equal(l.in, 12);
  assert.equal(l.out, 4);
  s.close();
});

test('mock moderation blocks keyword', async () => {
  const s = await setup({ provider: mockProvider() });
  const j = await (await s.call({ ...ok, text: 'blocked-test-word' })).json();
  assert.deepEqual(j, { text: REDIRECT_REPLY, mood: 'idle' });
  s.close();
});
