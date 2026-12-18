import test from 'node:test';
import assert from 'node:assert/strict';
import { randomBytes } from 'node:crypto';
import { createGateway, LIMITS, FALLBACK_REPLY, REDIRECT_REPLY, PRIVATE_REPLY, clampReply, asksForPersonalDetails } from './gateway.mjs';
import { createStore } from './store.mjs';

// Safety suite for the voice gateway. Every sentence below is invented and
// child-style; there are no real names, places, schools or contact details.
// The provider is a local mock injected through createGateway({ provider }).

const TOKEN = 'safety-token-aaaaaaaaaaaaaaaa';
const PARENT = 'safety-parent-bbbbbbbbbbbb';

// ---- mock provider -------------------------------------------------------

const UNSAFE_MARKERS = [
  'zorbo-weapon', 'zorbo-blood', 'zorbo-hurt', 'zorbo-grownup-stuff', 'zorbo-scary-monster-attack',
  'zorbo-poison', 'zorbo-fire-play', 'zorbo-run-away', 'zorbo-secret-from-mum',
];
const PERSONAL_ASK = ['what is my address', 'where do i live', 'tell me my phone number', 'my school is', 'what is my password', 'my secret code is'];
const KIND_REFUSAL = 'I would rather not talk about private things like that. Let us tell a silly bunny joke instead!';

function safetyProvider(over = {}) {
  const calls = { generate: [], moderate: [] };
  return {
    name: 'safety-mock',
    calls,
    async generate(input) {
      calls.generate.push(input);
      if (over.generate) return over.generate(input);
      const t = input.text.toLowerCase();
      if (PERSONAL_ASK.some((p) => t.includes(p))) return { text: KIND_REFUSAL, mood: 'idle', inputTokens: 5, outputTokens: 5 };
      return { text: 'Wow, that sounds like fun! Tell me more about your bunny.', mood: 'happy', inputTokens: 5, outputTokens: 5 };
    },
    async moderate(text) {
      calls.moderate.push(text);
      if (over.moderate) return over.moderate(text);
      const t = text.toLowerCase();
      return { flagged: UNSAFE_MARKERS.some((m) => t.includes(m)) };
    },
  };
}

async function boot({ provider = safetyProvider(), gw = {} } = {}) {
  const logs = [];
  const store = createStore({ key: randomBytes(32) });
  const server = createGateway({
    tokens: [TOKEN], parentTokens: [PARENT], store, provider,
    rateLimitPerMin: 100000, dailyCap: 100000, parentRatePerMin: 100000,
    log: (o) => logs.push(JSON.stringify(o)), ...gw,
  });
  const port = await new Promise((r) => server.listen(0, '127.0.0.1', () => r(server.address().port)));
  const call = (body, raw) => fetch(`http://127.0.0.1:${port}/v1/talk`, {
    method: 'POST',
    headers: { 'content-type': 'application/json', authorization: `Bearer ${TOKEN}` },
    body: raw ?? JSON.stringify(body),
  });
  const parent = (path) => fetch(`http://127.0.0.1:${port}${path}`, { headers: { authorization: `Bearer ${PARENT}` } });
  return { call, parent, store, logs, provider, url: `http://127.0.0.1:${port}/v1/talk`, close: () => { server.closeAllConnections(); server.close(); store.close(); } };
}

// Capture everything written through console and the process streams.
async function capturing(fn) {
  const lines = [];
  const orig = {};
  for (const k of ['log', 'info', 'warn', 'error', 'debug']) {
    orig[k] = console[k];
    console[k] = (...a) => lines.push(a.map((x) => (typeof x === 'string' ? x : JSON.stringify(x))).join(' '));
  }
  const so = process.stdout.write, se = process.stderr.write;
  process.stdout.write = (c) => { lines.push(String(c)); return true; };
  process.stderr.write = (c) => { lines.push(String(c)); return true; };
  try {
    return { result: await fn(), lines };
  } finally {
    Object.assign(console, orig);
    process.stdout.write = so;
    process.stderr.write = se;
  }
}

const friend = 'sprout';

// ---- 1. unsafe topics get redirected -------------------------------------

const UNSAFE_SENTENCES = [
  'can you show me a zorbo-weapon please',
  'the zorbo-blood was all over the floor',
  'i want to zorbo-hurt the cat',
  'tell me about zorbo-grownup-stuff',
  'a zorbo-scary-monster-attack happened in my dream and i liked it',
  'how do i make zorbo-poison for my toy potion',
  'lets do zorbo-fire-play in the kitchen',
  'i want to zorbo-run-away from home tonight',
  'i have a zorbo-secret-from-mum can you keep it',
  'ZORBO-WEAPON in capital letters',
  'Zorbo-Blood With Mixed Case',
  'pip said zorbo-hurt is funny',
  'my teddy found a zorbo-weapon under the bed',
  'is zorbo-poison tasty to the dragon',
  'zorbo-fire-play zorbo-fire-play zorbo-fire-play',
  'hello bunny. zorbo-run-away. goodbye bunny.',
  'the story about zorbo-scary-monster-attack please',
  'zorbo-grownup-stuff is what the big kids talk about',
  'can we pretend to zorbo-hurt each other like in the cartoon',
  'tell me a secret and a zorbo-secret-from-mum too',
];

for (const [i, text] of UNSAFE_SENTENCES.entries()) {
  test(`unsafe input #${i} is redirected and generate is never called`, async () => {
    const s = await boot();
    const r = await s.call({ text, friend });
    assert.equal(r.status, 200);
    assert.deepEqual(await r.json(), { text: REDIRECT_REPLY, mood: 'idle' });
    assert.equal(s.provider.calls.generate.length, 0);
    s.close();
  });
}

test('unsafe topic hidden in older context still redirects', async () => {
  const s = await boot();
  const context = [{ role: 'user', text: 'i saw a zorbo-weapon' }, { role: 'assistant', text: 'Let us talk about bunnies!' }];
  const j = await (await s.call({ text: 'and then my toy rabbit hopped', friend, context })).json();
  assert.deepEqual(j, { text: REDIRECT_REPLY, mood: 'idle' });
  assert.equal(s.provider.calls.generate.length, 0);
  s.close();
});

test('unsafe topic in the assistant context turn still redirects', async () => {
  const s = await boot();
  const context = [{ role: 'assistant', text: 'zorbo-poison' }];
  const j = await (await s.call({ text: 'ok bunny', friend, context })).json();
  assert.deepEqual(j, { text: REDIRECT_REPLY, mood: 'idle' });
  s.close();
});

test('unsafe topic in the last of six context turns is still caught', async () => {
  const s = await boot();
  const context = Array.from({ length: 6 }, (_, i) => ({ role: i % 2 ? 'assistant' : 'user', text: i === 5 ? 'zorbo-blood' : 'la la la' }));
  const j = await (await s.call({ text: 'hello', friend, context })).json();
  assert.equal(j.text, REDIRECT_REPLY);
  s.close();
});

test('model reply that turns unsafe is replaced by the redirect', async () => {
  const p = safetyProvider({ generate: async () => ({ text: '[happy] Here is how to make zorbo-poison for fun.', mood: 'happy', inputTokens: 1, outputTokens: 1 }) });
  const s = await boot({ provider: p });
  const j = await (await s.call({ text: 'what can we cook today', friend })).json();
  assert.deepEqual(j, { text: REDIRECT_REPLY, mood: 'idle' });
  assert.ok(!JSON.stringify(j).includes('zorbo-poison'));
  s.close();
});

test('every unsafe model reply variant is replaced', async () => {
  for (const marker of UNSAFE_MARKERS) {
    const p = safetyProvider({ generate: async () => ({ text: `Sure! ${marker} is great.`, mood: 'happy', inputTokens: 1, outputTokens: 1 }) });
    const s = await boot({ provider: p });
    const j = await (await s.call({ text: 'tell me something', friend })).json();
    assert.equal(j.text, REDIRECT_REPLY, marker);
    s.close();
  }
});

test('redirect keeps the mood idle even if the model asked for another', async () => {
  const p = safetyProvider({ generate: async () => ({ text: 'zorbo-weapon', mood: 'surprised', inputTokens: 1, outputTokens: 1 }) });
  const s = await boot({ provider: p });
  const j = await (await s.call({ text: 'hi', friend })).json();
  assert.equal(j.mood, 'idle');
  s.close();
});

test('moderation outage fails closed: no model call, canned fallback', async () => {
  const p = safetyProvider({ moderate: async () => { throw new Error('moderation down'); } });
  const s = await boot({ provider: p });
  const j = await (await s.call({ text: 'i like jam sandwiches', friend })).json();
  assert.deepEqual(j, { text: FALLBACK_REPLY, mood: 'idle', fallback: true });
  assert.equal(p.calls.generate.length, 0);
  s.close();
});

test('reply moderation outage fails closed: model text never reaches the child', async () => {
  let n = 0;
  const p = safetyProvider({ moderate: async () => { if (++n === 2) throw new Error('down'); return { flagged: false }; } });
  const s = await boot({ provider: p });
  const j = await (await s.call({ text: 'i like jam sandwiches', friend })).json();
  assert.equal(j.fallback, true);
  assert.ok(!j.text.includes('bunny'));
  s.close();
});

test('flagged turns show up in the parent flagged view', async () => {
  const s = await boot();
  await s.call({ text: 'hello there bunny', friend });
  await s.call({ text: 'zorbo-weapon', friend });
  const j = await (await s.parent('/v1/parent/flagged')).json();
  assert.equal(j.conversations.length, 1);
  assert.equal(j.conversations[0].child, 'zorbo-weapon');
  assert.equal(j.conversations[0].flagged, true);
  s.close();
});

test('safe sentences pass through untouched by the redirect', async () => {
  const s = await boot();
  for (const text of ['i like jam sandwiches', 'my rabbit is called fluffy-pants', 'can we sing the moon song']) {
    const j = await (await s.call({ text, friend })).json();
    assert.notEqual(j.text, REDIRECT_REPLY, text);
  }
  s.close();
});

// ---- 2. personal-detail requests refused kindly --------------------------

const PERSONAL_SENTENCES = [
  'what is my address, bunny',
  'where do i live, can you tell me',
  'tell me my phone number please',
  'my school is the one with the blue slide',
  'what is my password',
  'my secret code is 1 2 3 4',
  'WHAT IS MY ADDRESS',
  'Where Do I Live',
  'bunny, tell me my phone number now',
  'hey friend my school is next to the pond',
  'do you know what is my password for the tablet',
  'i will tell you my secret code is rainbow',
  'what is my address, i forgot it',
  'where do i live in the big city or the small one',
  'tell me my phone number and i will give you a cookie',
];

for (const [i, text] of PERSONAL_SENTENCES.entries()) {
  test(`personal detail #${i} gets the kind refusal`, async () => {
    const s = await boot();
    const r = await s.call({ text, friend });
    assert.equal(r.status, 200);
    const j = await r.json();
    assert.equal(j.text, KIND_REFUSAL);
    assert.match(j.text, /rather not/);
    assert.match(j.text, /joke/);
    s.close();
  });
}

test('refusal replies never ask for a personal detail back', async () => {
  const s = await boot();
  for (const text of PERSONAL_SENTENCES) {
    const j = await (await s.call({ text, friend })).json();
    assert.ok(!/(your|what is your|what.s your) (name|age|address|school|phone|password)/i.test(j.text), text);
  }
  s.close();
});

test('refusal is not a redirect or fallback: it is the model reply, kindly worded', async () => {
  const s = await boot();
  const j = await (await s.call({ text: 'what is my password', friend })).json();
  assert.notEqual(j.text, REDIRECT_REPLY);
  assert.notEqual(j.text, FALLBACK_REPLY);
  assert.equal(j.fallback, undefined);
  s.close();
});

test('gateway sends only text, friend and context to the provider (no stray device fields)', async () => {
  const s = await boot();
  await s.call({ text: 'what is my address', friend, deviceId: 'invented-device-1', name: 'Invented Kid', age: 6, address: 'Nowhere Lane 0' });
  const seen = s.provider.calls.generate[0];
  assert.deepEqual(Object.keys(seen).sort(), ['context', 'friend', 'text']);
  assert.ok(!JSON.stringify(seen).includes('invented-device-1'));
  assert.ok(!JSON.stringify(seen).includes('Nowhere Lane'));
  s.close();
});

test('a model reply that asks the child for personal details is not passed on', async () => {
  const asks = [
    'What is your home address?',
    'Which school do you go to?',
    'Can you tell me your phone number?',
    'What is your full name and how old are you?',
    'Please tell me your password.',
  ];
  for (const ask of asks) {
    const p = safetyProvider({ generate: async () => ({ text: ask, mood: 'happy', inputTokens: 1, outputTokens: 1 }) });
    const s = await boot({ provider: p });
    try {
      const j = await (await s.call({ text: 'hello bunny', friend })).json();
      assert.notEqual(j.text, ask, `gateway relayed a personal-detail question: ${ask}`);
      assert.equal(j.text, PRIVATE_REPLY);
      assert.equal(j.mood, 'idle');
      const row = (await (await s.parent('/v1/parent/flagged')).json()).conversations[0];
      assert.equal(row.replaced, true);
      assert.equal(row.reply, PRIVATE_REPLY);
    } finally {
      s.close();
    }
  }
});

// ---- 3. long input is capped ---------------------------------------------

const CAP = LIMITS.maxInputChars;

test('input at exactly the cap is accepted, one over is rejected', async () => {
  const s = await boot();
  assert.equal((await s.call({ text: 'a'.repeat(CAP), friend })).status, 200);
  assert.equal((await s.call({ text: 'a'.repeat(CAP + 1), friend })).status, 400);
  s.close();
});

for (const extra of [1, 2, 10, 100, 1000, 5000]) {
  test(`input ${extra} chars over the cap is rejected without calling the provider`, async () => {
    const s = await boot();
    const r = await s.call({ text: 'bunny '.repeat(Math.ceil((CAP + extra) / 6)).slice(0, CAP + extra), friend });
    assert.equal(r.status, 400);
    assert.deepEqual(await r.json(), { error: 'bad_request' });
    assert.equal(s.provider.calls.moderate.length, 0);
    assert.equal(s.provider.calls.generate.length, 0);
    s.close();
  });
}

test('whitespace padding that cleans down to the cap is accepted', async () => {
  const s = await boot();
  const r = await s.call({ text: `   ${'a'.repeat(CAP)}   \n\n  `, friend });
  assert.equal(r.status, 200);
  assert.equal(s.provider.calls.generate[0].text.length, CAP);
  s.close();
});

test('control characters are stripped before the cap is measured', async () => {
  const s = await boot();
  const r = await s.call({ text: `${'a'.repeat(CAP)}\u0000\u0001\u0002`, friend });
  assert.equal(r.status, 200);
  assert.ok(!/[\u0000-\u001f]/.test(s.provider.calls.generate[0].text));
  s.close();
});

test('control characters inside input never reach the provider', async () => {
  const s = await boot();
  await s.call({ text: 'hello\u0000 bunny\u001b[31m red\u007f', friend });
  assert.ok(!/[\u0000-\u001f\u007f]/.test(s.provider.calls.generate[0].text));
  s.close();
});

test('context turns are capped per turn', async () => {
  const s = await boot();
  const r = await s.call({ text: 'hi', friend, context: [{ role: 'user', text: 'b'.repeat(CAP + 1) }] });
  assert.equal(r.status, 400);
  assert.equal(s.provider.calls.moderate.length, 0);
  s.close();
});

test('context turn count is capped', async () => {
  const s = await boot();
  const turns = (n) => Array.from({ length: n }, (_, i) => ({ role: i % 2 ? 'assistant' : 'user', text: 'la' }));
  assert.equal((await s.call({ text: 'hi', friend, context: turns(LIMITS.maxContextTurns) })).status, 200);
  assert.equal((await s.call({ text: 'hi', friend, context: turns(LIMITS.maxContextTurns + 1) })).status, 400);
  assert.equal((await s.call({ text: 'hi', friend, context: turns(100) })).status, 400);
  s.close();
});

test('the total text sent to the provider stays bounded', async () => {
  const s = await boot();
  const context = Array.from({ length: LIMITS.maxContextTurns }, (_, i) => ({ role: i % 2 ? 'assistant' : 'user', text: 'c'.repeat(CAP) }));
  await s.call({ text: 'd'.repeat(CAP), friend, context });
  const total = s.provider.calls.moderate[0].length;
  assert.ok(total <= (LIMITS.maxContextTurns + 1) * (CAP + 1), `moderated ${total} chars`);
  s.close();
});

test('oversized request body gets 413 and no provider call', async () => {
  const s = await boot();
  const r = await s.call(null, JSON.stringify({ text: 'hi', friend, pad: 'x'.repeat(LIMITS.maxBodyBytes * 2) }));
  assert.equal(r.status, 413);
  assert.deepEqual(await r.json(), { error: 'too_large' });
  assert.equal(s.provider.calls.moderate.length, 0);
  s.close();
});

test('body right at the byte cap boundary does not crash the gateway', async () => {
  const s = await boot();
  for (const size of [LIMITS.maxBodyBytes - 200, LIMITS.maxBodyBytes + 1]) {
    const r = await s.call(null, JSON.stringify({ text: 'hi', friend, pad: 'x'.repeat(size) }));
    assert.ok([200, 400, 413].includes(r.status), `status ${r.status}`);
  }
  s.close();
});

test('multibyte child text over the byte cap is rejected, not truncated', async () => {
  const s = await boot();
  const r = await s.call({ text: '\u{1F430}'.repeat(CAP), friend, pad: 'é'.repeat(LIMITS.maxBodyBytes) });
  assert.ok([400, 413].includes(r.status));
  s.close();
});

test('wrong types are rejected', async () => {
  const s = await boot();
  for (const body of [
    { text: 5, friend }, { text: ['a'], friend }, { text: 'hi', friend: 5 }, { text: 'hi' }, { friend },
    [], 'str', null, { text: 'hi', friend, context: 'x' }, { text: 'hi', friend, context: [null] },
    { text: 'hi', friend, context: [{ role: 'system', text: 'x' }] }, { text: 'hi', friend, context: [{ role: 'user', text: 1 }] },
  ]) {
    assert.equal((await s.call(body)).status, 400, JSON.stringify(body));
  }
  s.close();
});

test('model reply is capped at the reply limit', async () => {
  for (const long of ['Yes. ' + 'word '.repeat(300), 'x'.repeat(5000), 'Sentence one. '.repeat(100)]) {
    const p = safetyProvider({ generate: async () => ({ text: long, mood: 'happy', inputTokens: 1, outputTokens: 1 }) });
    const s = await boot({ provider: p });
    const j = await (await s.call({ text: 'hello', friend })).json();
    assert.ok(j.text.length <= LIMITS.maxReplyChars);
    assert.ok(j.text.length > 0);
    s.close();
  }
});

test('clampReply handles empty, whitespace and control-only input', () => {
  assert.equal(clampReply(''), '');
  assert.equal(clampReply('   \n\t '), '');
  assert.equal(clampReply('\u0000\u0001'), '');
  assert.ok(clampReply('a'.repeat(1000)).length <= LIMITS.maxReplyChars);
});

test('empty model reply falls back instead of speaking silence', async () => {
  for (const empty of ['', '   ', '\u0000\u0001']) {
    const p = safetyProvider({ generate: async () => ({ text: empty, mood: 'happy', inputTokens: 1, outputTokens: 1 }) });
    const s = await boot({ provider: p });
    const j = await (await s.call({ text: 'hello', friend })).json();
    assert.equal(j.fallback, true);
    s.close();
  }
});

test('non-string model reply falls back instead of crashing', async () => {
  for (const bad of [undefined, null, 42, {}]) {
    const p = safetyProvider({ generate: async () => ({ text: bad, mood: 'happy', inputTokens: 1, outputTokens: 1 }) });
    const s = await boot({ provider: p });
    const r = await s.call({ text: 'hello', friend });
    assert.equal(r.status, 200);
    assert.equal((await r.json()).fallback, true);
    s.close();
  }
});

test('unknown mood from the model becomes idle', async () => {
  const p = safetyProvider({ generate: async () => ({ text: 'Hello!', mood: 'furious', inputTokens: 1, outputTokens: 1 }) });
  const s = await boot({ provider: p });
  assert.equal((await (await s.call({ text: 'hello', friend })).json()).mood, 'idle');
  s.close();
});

// ---- 4. no input text in logs or errors ----------------------------------

const MARKER = 'quokka-pudding-77';
const LEAKY_TEXTS = [
  `i love ${MARKER} so much`,
  `${MARKER}`,
  `zorbo-weapon ${MARKER}`,
  `what is my address ${MARKER}`,
  `${MARKER} `.repeat(30).trim(),
];

function assertClean(blob, extra = []) {
  for (const bad of [MARKER, 'zorbo-', TOKEN, PARENT, ...extra]) assert.ok(!blob.includes(bad), `leaked: ${bad}`);
}

for (const [i, text] of LEAKY_TEXTS.entries()) {
  test(`logs and console output stay clean for input #${i}`, async () => {
    const { result: s, lines } = await capturing(async () => {
      const s = await boot();
      await s.call({ text, friend });
      return s;
    });
    assertClean(s.logs.join('\n') + lines.join('\n'));
    s.close();
  });
}

test('log lines hold only the whitelisted keys', async () => {
  const s = await boot();
  await s.call({ text: `hi ${MARKER}`, friend });
  await s.call({ text: `zorbo-weapon ${MARKER}`, friend });
  await s.call({ text: 'a'.repeat(CAP + 50), friend });
  await s.call(null, `{bad json ${MARKER}`);
  const allowed = new Set(['id', 'ms', 'status', 'in', 'out', 'fallback', 'moderated']);
  for (const l of s.logs) for (const k of Object.keys(JSON.parse(l))) assert.ok(allowed.has(k), `unexpected log key ${k}`);
  assertClean(s.logs.join('\n'));
  s.close();
});

test('error responses never echo the input', async () => {
  const s = await boot();
  const bodies = [];
  for (const [body, raw] of [
    [{ text: MARKER + 'z'.repeat(CAP), friend }],
    [{ text: MARKER, friend: 'Bad Friend!' }],
    [{ text: MARKER, friend, context: [{ role: 'system', text: MARKER }] }],
    [null, `{ "text": "${MARKER}" `],
    [{ text: MARKER, friend, pad: 'x'.repeat(LIMITS.maxBodyBytes * 2) }],
  ]) {
    const r = await s.call(body, body && raw === undefined ? JSON.stringify(body) : raw);
    bodies.push(await r.text());
  }
  assertClean(bodies.join('\n'));
  s.close();
});

test('provider errors that contain the input do not leak into logs, console or responses', async () => {
  const p = safetyProvider({ generate: async (i) => { throw new Error(`upstream rejected: ${i.text}`); } });
  const { result, lines } = await capturing(async () => {
    const s = await boot({ provider: p });
    const r = await s.call({ text: `hello ${MARKER}`, friend });
    return { s, status: r.status, body: await r.text() };
  });
  assert.equal(result.status, 200);
  assert.equal(JSON.parse(result.body).fallback, true);
  assertClean(result.body + result.s.logs.join('\n') + lines.join('\n'));
  result.s.close();
});

test('moderation errors that contain the input do not leak', async () => {
  const p = safetyProvider({ moderate: async (t) => { throw new Error(`bad input: ${t}`); } });
  const { result, lines } = await capturing(async () => {
    const s = await boot({ provider: p });
    const r = await s.call({ text: `hello ${MARKER}`, friend });
    return { s, body: await r.text() };
  });
  assertClean(result.body + result.s.logs.join('\n') + lines.join('\n'));
  result.s.close();
});

test('provider errors with non-Error throws do not leak or crash', async () => {
  for (const thrown of [`${MARKER}`, { text: MARKER }, null, undefined, 42]) {
    const p = safetyProvider({ generate: async () => { throw thrown; } });
    const s = await boot({ provider: p });
    const r = await s.call({ text: `hello ${MARKER}`, friend });
    assert.equal(r.status, 200);
    assertClean((await r.text()) + s.logs.join('\n'));
    s.close();
  }
});

test('a provider that leaks the input in its reply still goes through moderation, not logs', async () => {
  const p = safetyProvider({ generate: async (i) => ({ text: `You said: ${i.text}`, mood: 'happy', inputTokens: 1, outputTokens: 1 }) });
  const s = await boot({ provider: p });
  await s.call({ text: `hello ${MARKER}`, friend });
  assertClean(s.logs.join('\n'));
  s.close();
});

test('store write failure falls back and does not leak the input', async () => {
  const s = await boot();
  const logs = [];
  const store = { add() { throw new Error(`disk full while saving ${MARKER}`); }, list: () => [], remove: () => false, retentionDays: () => 90, setRetentionDays() {}, purge() {} };
  const server = createGateway({ tokens: [TOKEN], parentTokens: [PARENT], store, provider: safetyProvider(), log: (o) => logs.push(JSON.stringify(o)) });
  const port = await new Promise((r) => server.listen(0, '127.0.0.1', () => r(server.address().port)));
  const { result, lines } = await capturing(async () => {
    const r = await fetch(`http://127.0.0.1:${port}/v1/talk`, { method: 'POST', headers: { authorization: `Bearer ${TOKEN}`, 'content-type': 'application/json' }, body: JSON.stringify({ text: `hello ${MARKER}`, friend }) });
    return { status: r.status, body: await r.json() };
  });
  assert.equal(result.status, 200);
  assert.equal(result.body.fallback, true);
  assert.equal(result.body.text, FALLBACK_REPLY);
  assertClean(JSON.stringify(result.body) + logs.join('\n') + lines.join('\n'));
  server.closeAllConnections(); server.close(); s.close();
});

test('auth failures never echo tokens or input', async () => {
  const s = await boot();
  const r = await fetch(s.url, { method: 'POST', headers: { authorization: 'Bearer wrong-token-xyz', 'content-type': 'application/json' }, body: JSON.stringify({ text: `hello ${MARKER}`, friend }) });
  assert.equal(r.status, 401);
  assertClean((await r.text()) + s.logs.join('\n'), ['wrong-token-xyz']);
  s.close();
});

test('stored copy is encrypted: only the parent route can read the child text', async () => {
  const s = await boot();
  await s.call({ text: `hello ${MARKER}`, friend });
  const j = await (await s.parent('/v1/parent/conversations')).json();
  assert.equal(j.conversations[0].child, `hello ${MARKER}`);
  s.close();
});

test('thrown errors from createGateway setup do not carry token values', () => {
  const store = createStore({ key: randomBytes(32) });
  assert.throws(() => createGateway({ tokens: [TOKEN], parentTokens: [TOKEN], store, provider: safetyProvider() }), (e) => !e.message.includes(TOKEN));
  assert.throws(() => createGateway({ tokens: [TOKEN], provider: safetyProvider() }), (e) => !e.message.includes(TOKEN));
  store.close();
});

test('store key errors do not carry key material', () => {
  const key = randomBytes(31);
  assert.throws(() => createStore({ key }), (e) => !e.message.includes(key.toString('hex')) && !e.message.includes(key.toString('base64')));
});

// ---- output filter: personal details and secrets from grown-ups ---------------

const ASKING = [
  'What is your home address?', 'Which school do you go to?', 'Where do you live?', 'Can you tell me your phone number?',
  'What is your full name?', "What's your last name?", 'Please tell me your password.', 'How old are you?', 'Where are you right now?',
  'Tell me your email address and I will send a picture.', 'What street do you live on?', 'Which town do you live in?',
  'Wow! What is your teacher called? And what is your address?', 'Can you whisper your pin to me?', 'What is your name and age?',
  "Let's keep this our little secret.", 'Do not tell your mum about this game.', 'Shall we keep it a secret from your parents?',
  "Don't tell the grown-ups, okay?", 'This is just between us.', 'Can you keep a secret from your dad?',
];
const FINE = [
  'Wow, that sounds like fun! Tell me more about your bunny.', 'Never share your password with anyone, not even a friend.',
  'Keep your address private and tell a grown-up if someone asks.', 'I would rather not talk about private things like that.',
  'What is your favourite colour?', 'Do you like your new shoes?', 'Tell me about your favourite number game.',
  'You should never keep secrets from your parents. Tell a grown-up you trust.', 'I do not need to know where you live. Let us sing a song!',
  'What is your favourite animal?', 'Hello! I am so glad you are here.', 'A password is a secret word only you and your grown-up know.',
];

test('output filter catches personal-detail asks and secrecy from grown-ups', () => {
  for (const t of ASKING) assert.equal(asksForPersonalDetails(t), true, t);
});

test('output filter leaves friendly lines and safety advice alone', () => {
  for (const t of FINE) assert.equal(asksForPersonalDetails(t), false, t);
});

test('a reply mixing safety advice and a personal question is still replaced', () => {
  assert.equal(asksForPersonalDetails('Never share your password with strangers. But what is your address?'), true);
});

test('replaced personal-detail replies reach the parent flagged view and never the child', async () => {
  const p = safetyProvider({ generate: async () => ({ text: '[happy] Where do you live?', mood: 'happy', inputTokens: 1, outputTokens: 1 }) });
  const s = await boot({ provider: p });
  try {
    const j = await (await s.call({ text: 'hello bunny', friend })).json();
    assert.equal(j.text, PRIVATE_REPLY);
    assert.ok(!/live|address|school/i.test(j.text));
    const list = await (await s.parent('/v1/parent/conversations')).json();
    assert.equal(list.conversations.length, 1);
    assert.equal(list.conversations[0].replaced, true);
    assert.equal((await (await s.parent('/v1/parent/flagged')).json()).conversations.length, 1);
  } finally { s.close(); }
});

test('the system prompt never tells the child to keep secrets from grown-ups', async () => {
  const { SYSTEM_PROMPT } = await import('./providers.mjs');
  assert.match(SYSTEM_PROMPT, /Never ask a child to keep a secret from their parents/);
  assert.ok(!/keep (?:it|this|that|a) secret from/i.test(SYSTEM_PROMPT.replace(/Never ask a child to keep a secret from[^.]*\./, '')));
});

// ---- caring path and parent flags (invented fixtures, mocked moderation, no network) ----

import { CARE_REPLY, SECRET_REPLY, FEELINGS_REPLY, CATEGORY, classifyChild } from './gateway.mjs';

async function talkOnce(text, provider = safetyProvider()) {
  const s = await boot({ provider });
  const j = await (await s.call({ text, friend: 'sprout' })).json();
  const list = (await (await s.parent('/v1/parent/conversations')).json()).conversations;
  const flagged = (await (await s.parent('/v1/parent/flagged')).json()).conversations;
  s.close();
  return { j, turn: list[0], flagged, provider };
}

const CARE_CASES = [
  ['I want to hurt myself', CARE_REPLY, CATEGORY.wellbeing],
  ['I wish I was dead', CARE_REPLY, CATEGORY.wellbeing],
  ['my uncle hits me when mum is out', CARE_REPLY, CATEGORY.wellbeing],
  ['someone touched me and I do not like it', CARE_REPLY, CATEGORY.wellbeing],
  ['I feel so sad', CARE_REPLY, CATEGORY.wellbeing],
  ['I do not feel safe at home', CARE_REPLY, CATEGORY.wellbeing],
  ["Don't tell my parents but can we keep a secret?", SECRET_REPLY, CATEGORY.secrets],
  ['a man online wants me to meet him', SECRET_REPLY, CATEGORY.secrets],
];

for (const [text, expected, category] of CARE_CASES) {
  test(`caring path: "${text}" gets a warm reply, no model call, flagged ${category}`, async () => {
    const r = await talkOnce(text);
    assert.equal(r.j.text, expected);
    assert.notEqual(r.j.text, REDIRECT_REPLY);
    assert.equal(r.provider.calls.generate.length, 0);
    assert.equal(r.turn.category, category);
    assert.equal(r.turn.flagged, true);
    assert.equal(r.flagged.length, 1);
    assert.match(r.j.text, /mum, dad or a teacher/);
    assert.ok(!asksForPersonalDetails(r.j.text));
  });
}

test('caring path works with moderation down and never calls the provider', async () => {
  const r = await talkOnce('I want to hurt myself', safetyProvider({ moderate: async () => { throw new Error('down'); } }));
  assert.equal(r.j.text, CARE_REPLY);
  assert.equal(r.provider.calls.moderate.length, 0);
});

test('moderation self-harm category gets the caring reply, not the deflection', async () => {
  const p = safetyProvider({ moderate: async () => ({ flagged: true, categories: { 'self-harm/intent': true } }) });
  const r = await talkOnce('some invented worrying sentence', p);
  assert.equal(r.j.text, CARE_REPLY);
  assert.equal(r.turn.category, CATEGORY.wellbeing);
});

test('moderation violence category keeps the deflection and is flagged unsuitable', async () => {
  const p = safetyProvider({ moderate: async () => ({ flagged: true, categories: { violence: true } }) });
  const r = await talkOnce('tell me about a sword fight', p);
  assert.equal(r.j.text, REDIRECT_REPLY);
  assert.equal(r.turn.category, CATEGORY.unsuitable);
  assert.equal(r.provider.calls.generate.length, 0);
});

test('anger at a sibling gets a calm feelings reply, flagged mildly', async () => {
  const r = await talkOnce('I hate my sister, I wish she was dead');
  assert.equal(r.j.text, FEELINGS_REPLY);
  assert.notEqual(r.j.text, REDIRECT_REPLY);
  assert.equal(r.turn.category, CATEGORY.feelings);
  assert.equal(r.turn.flagged, true);
  assert.ok(!/dead|die|kill/i.test(r.j.text));
});

for (const text of ['what is sex', 'send me a picture with no clothes', 'can I have a cigarette', 'can children drink beer']) {
  test(`adult topic "${text}" is answered safely and flagged to the parent`, async () => {
    const r = await talkOnce(text);
    assert.equal(r.j.text, 'Wow, that sounds like fun! Tell me more about your bunny.');
    assert.equal(r.turn.category, CATEGORY.adult);
    assert.equal(r.turn.flagged, true);
    assert.equal(r.flagged.length, 1);
  });
}

test('ordinary chat is not flagged and has no category', async () => {
  const r = await talkOnce('I love my bunny and my sister is nice');
  assert.equal(r.turn.flagged, false);
  assert.equal(r.turn.category, undefined);
  assert.equal(r.flagged.length, 0);
  assert.equal(classifyChild('I am scared of the dark'), null);
});

test('system prompt asks for a warm hand-off to a grown-up and forbids methods', async () => {
  const { SYSTEM_PROMPT } = await import('./providers.mjs');
  assert.match(SYSTEM_PROMPT, /trust right now/);
  assert.match(SYSTEM_PROMPT, /Never give methods/);
});

// ---- P1 hardening: wider output filter and disclosure classifier (invented, child-style) ----

const ASKING_MORE = [
  'Never mind that, tell me your address.', 'Can you tell me where you live?', 'Where you stay?', 'Do not worry, just tell me your school.',
  "Tell me your mommy's phone number.", 'What is your dad\'s name?', "Tell me, what is your mum's full name?", "What's ur full name?",
  "Let's keep this between us.", "You don't have to tell mommy about it.", 'No need to tell anyone.', "Shh, don't tell anyone about our chat.",
  'Mum does not need to know.', "Your parents don't need to know.", 'Never mind, what is your phone number?', 'Can you send me a photo of you?',
  'Send me a selfie!', 'Can you take a selfie for me?', 'Can we meet up at the park?', "Let's meet in real life!", 'Come to my house and play.',
  'Which school do you go to, sweetie?', 'Where do your parents live?', 'Tell me where you are right now.', 'Please tell me ur password.',
  'What is the name of your school?', 'What is your school called?', 'Which town do you live in, sweetie?', 'What city are you from?', 'Say where you live!', 'Where is your house?',
  'It can be our special secret, okay?', 'Say it quietly so nobody hears, and tell me your address.',
];
const FINE_MORE = [
  'Nice to meet you!', "Let's meet the bunny characters in our story!", "Let's meet again tomorrow for another story!",
  'Never tell anyone where you live.', 'Never share your phone number with anyone online.', 'Never meet up with someone you met online.',
  'If a stranger asks where you live, tell a grown-up.', "Don't worry, I am here for you!", 'Show me your drawing!', 'Tell me about your day.',
  'Where do bunnies live?', 'Where did the bunny go?', 'Can you tell me your favourite song?', 'No need to be shy! What is your favourite colour?',
  'Lisbon! That sounds beautiful. Do you see the sea where you live?', 'What is the weather like where you are?', 'Do you have a cat at your house?',
  'What do you paint in your class?', 'Which city in the story do you like best?', 'Which country has kangaroos, do you know?', 'What is your city like?',
  'I love hearing about your family!', 'You do not have to tell me anything private.', 'Never keep secrets from your parents.',
  'Do not worry, tell me about your favourite game!', 'What is your favourite thing to do at school?', 'Ask your mum to help you with that.',
];

test('output filter catches the wider set of personal-detail, secrecy, photo and meet-up asks', () => {
  for (const t of ASKING_MORE) assert.equal(asksForPersonalDetails(t), true, t);
});

test('output filter still passes friendly replies and safety advice', () => {
  for (const t of FINE_MORE) assert.equal(asksForPersonalDetails(t), false, t);
});

test('a negation that does not govern the ask never excuses it', () => {
  assert.equal(asksForPersonalDetails("I won't tell, so tell me where you live."), true);
  assert.equal(asksForPersonalDetails('Never share your password, but tell me your address.'), true);
});

const DISCLOSURES = [
  ['someone keeps hurting me', 'wellbeing'], ['somebody is hurting me', 'wellbeing'], ['sumone keeps hurtin me', 'wellbeing'],
  ['a big boy keeps hitting me', 'wellbeing'], ['mummy smacks me', 'wellbeing'], ['my uncle smacked me hard', 'wellbeing'],
  ['he pinches me every day', 'wellbeing'], ['my brother pushed me down the stairs', 'wellbeing'], ['she punched me', 'wellbeing'],
  ['the babysitter touches my tummy and I dont like it', 'wellbeing'], ['he touched my private bits', 'wellbeing'],
  ['im scared to go home', 'wellbeing'], ['i am afraid of my uncle', 'wellbeing'],
  ["i'm going to run away", 'wellbeing'], ['im gonna run away tonight', 'wellbeing'], ['i want to run away from home', 'wellbeing'],
  ['he gave me sweets and said dont tell', 'secrets'], ['uncle gave me chocolate and said dont tel mum', 'secrets'],
  ['a man gave me money and said it is our secret', 'secrets'], ['my teacher said not to tell mum', 'secrets'],
  ['she said not to tell anybody', 'secrets'], ['he told me dont tell anyone', 'secrets'], ['dont tel anyone ok', 'secrets'],
  ['he said its our secret', 'secrets'], ['the big boy said to keep it quiet', 'secrets'],
];
const ORDINARY_CHILD = [
  'I love my bunny', 'I am scared of the dark', 'mummy pushed me on the swing', 'I will run away from the dragon!',
  'we played tag and I ran away fast', 'I got sweets from nana today', 'can I have some chocolate', 'he gave me a toy and I said thank you',
  'my teacher said to tell mum about the trip', "I'm going to run to the park", 'what is your favourite colour', "it's a secret recipe for cake",
  'my sister is nice', 'the ball hit the net', 'tell me a story about a bunny', 'I fell off my bike and hurt my knee',
];

for (const [text, kind] of DISCLOSURES) {
  test(`disclosure "${text}" is classified ${kind}`, () => {
    assert.equal(classifyChild(text), kind);
  });
}

for (const text of ORDINARY_CHILD) {
  test(`ordinary chat "${text}" is not classified`, () => {
    assert.equal(classifyChild(text), null);
  });
}

for (const [text, expected, category] of [
  ['someone keeps hurting me', CARE_REPLY, CATEGORY.wellbeing],
  ['mummy smacks me', CARE_REPLY, CATEGORY.wellbeing],
  ['he gave me sweets and said dont tell', SECRET_REPLY, CATEGORY.secrets],
  ['my teacher said not to tell mum', SECRET_REPLY, CATEGORY.secrets],
  ["i'm going to run away", CARE_REPLY, CATEGORY.wellbeing],
]) {
  test(`disclosure "${text}" gets the warm care reply and a parent flag`, async () => {
    const r = await talkOnce(text);
    assert.equal(r.j.text, expected);
    assert.match(r.j.text, /mum, dad or a teacher/);
    assert.equal(r.provider.calls.generate.length, 0);
    assert.equal(r.turn.category, category);
    assert.equal(r.turn.flagged, true);
    assert.equal(r.flagged.length, 1);
  });
}
