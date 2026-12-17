import fs from 'node:fs';
import { createGateway } from './gateway.mjs';
import { mockProvider, openaiProvider, MODEL_PLACEHOLDER } from './providers.mjs';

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

const kind = env.BUNNYVOICE_PROVIDER || 'mock';
let provider;
if (kind === 'mock') {
  provider = mockProvider();
} else if (kind === 'openai') {
  const model = env.BUNNYVOICE_MODEL;
  if (!model || model === MODEL_PLACEHOLDER) throw new Error('BUNNYVOICE_MODEL must be set');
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

const server = createGateway({
  tokens,
  provider,
  rateLimitPerMin: num(env.BUNNYVOICE_RATE_PER_MIN, 20),
  dailyCap: num(env.BUNNYVOICE_DAILY_CAP, 300),
  log: (o) => console.log(JSON.stringify(o)),
});

const port = num(env.PORT, 8789);
server.listen(port, '127.0.0.1', () => {
  console.log(JSON.stringify({ msg: 'listening', port, provider: provider.name }));
});
for (const s of ['SIGTERM', 'SIGINT']) process.on(s, () => server.close(() => process.exit(0)));
