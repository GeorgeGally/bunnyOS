import fs from 'node:fs';
import { mkdirSync, chmodSync } from 'node:fs';
import { resolve } from 'node:path';
import { createStore } from './store.mjs';
import { createGateway } from './gateway.mjs';
import { mockProvider, openaiProvider, MODEL_PLACEHOLDER, DEFAULT_MODEL } from './providers.mjs';
import { createSpeech, mockSpeechProvider, openaiSpeechProvider, TTS_MODEL_PLACEHOLDER, DEFAULT_TTS_MODEL } from './speech.mjs';

function readSecret(path, name) {
  if (!path) throw new Error(`${name} is not set`);
  const v = fs.readFileSync(path, 'utf8').trim();
  if (!v) throw new Error(`${name} file is empty`);
  return v;
}

const env = process.env;
const num = (v, d) => (v === undefined || v === '' ? d : Number(v));

const tokens = readSecret(env.BUNNYVOICE_TOKEN_FILE, 'BUNNYVOICE_TOKEN_FILE')
  .split('\n')
  .map((s) => s.trim())
  .filter(Boolean);

const parentTokens = readSecret(env.BUNNYVOICE_PARENT_TOKEN_FILE, 'BUNNYVOICE_PARENT_TOKEN_FILE')
  .split('\n')
  .map((s) => s.trim())
  .filter(Boolean);

const dataKey = readSecret(env.BUNNYVOICE_DATA_KEY_FILE, 'BUNNYVOICE_DATA_KEY_FILE');
if (!/^[a-f0-9]{64}$/.test(dataKey)) throw new Error('BUNNYVOICE_DATA_KEY_FILE must hold 64 hex characters');
const dataDir = resolve(env.BUNNYVOICE_DATA_DIR || '/var/lib/bunnyvoice');
mkdirSync(dataDir, { recursive: true, mode: 0o700 });
chmodSync(dataDir, 0o700);
const store = createStore({ dbPath: resolve(dataDir, 'conversations.sqlite'), key: Buffer.from(dataKey, 'hex') });
store.purge();
setInterval(() => store.purge(), 3600000).unref();

const kind = env.BUNNYVOICE_PROVIDER || 'mock';
let provider;
if (kind === 'mock') {
  provider = mockProvider();
} else if (kind === 'openai') {
  const model = env.BUNNYVOICE_MODEL || DEFAULT_MODEL;
  if (model === MODEL_PLACEHOLDER) throw new Error('BUNNYVOICE_MODEL must be set');
  provider = openaiProvider({
    apiKey: readSecret(env.BUNNYVOICE_OPENAI_KEY_FILE, 'BUNNYVOICE_OPENAI_KEY_FILE'),
    model,
    moderationModel: env.BUNNYVOICE_MODERATION_MODEL || 'omni-moderation-latest',
    maxOutputTokens: num(env.BUNNYVOICE_MAX_OUTPUT_TOKENS, 100),
    temperature: num(env.BUNNYVOICE_TEMPERATURE, 0.7),
  });
} else {
  throw new Error('BUNNYVOICE_PROVIDER must be mock or openai');
}

let speechProvider;
if (kind === 'mock') {
  speechProvider = mockSpeechProvider();
} else {
  const ttsModel = env.BUNNYVOICE_TTS_MODEL || DEFAULT_TTS_MODEL;
  if (ttsModel === TTS_MODEL_PLACEHOLDER) throw new Error('BUNNYVOICE_TTS_MODEL must be set');
  speechProvider = openaiSpeechProvider({
    apiKey: readSecret(env.BUNNYVOICE_OPENAI_KEY_FILE, 'BUNNYVOICE_OPENAI_KEY_FILE'),
    model: ttsModel,
  });
}
const speech = createSpeech({ provider: speechProvider, cacheBytes: num(env.BUNNYVOICE_TTS_CACHE_MB, 32) * 1024 * 1024 });

const server = createGateway({
  tokens,
  parentTokens,
  store,
  provider,
  rateLimitPerMin: num(env.BUNNYVOICE_RATE_PER_MIN, 20),
  dailyCap: num(env.BUNNYVOICE_DAILY_CAP, 300),
  speech,
  speakRatePerMin: num(env.BUNNYVOICE_TTS_RATE_PER_MIN, 30),
  speakDailyChars: num(env.BUNNYVOICE_TTS_DAILY_CHARS, 30000),
  log: (o) => console.log(JSON.stringify(o)),
});

const port = num(env.PORT, 8789);
server.listen(port, '127.0.0.1', () => {
  console.log(JSON.stringify({ msg: 'listening', port, provider: provider.name }));
});
for (const s of ['SIGTERM', 'SIGINT']) process.on(s, () => server.close(() => process.exit(0)));
