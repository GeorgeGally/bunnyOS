// Natural Friend voices. The watch asks POST /v1/speak {text, friend}; the gateway returns short audio.
// Only the reply text goes to the speech provider: never what the child said, never names or ids.
// Audio is 16-bit mono WAV so the watch can decode it with no libraries and measure its loudness
// to move the mouth. Nothing about content is logged.
import crypto from 'node:crypto';

// Placeholder only. The owner sets BUNNYVOICE_TTS_MODEL to a text-to-speech model the OpenAI project allows.
export const TTS_MODEL_PLACEHOLDER = 'SET-BUNNYVOICE_TTS_MODEL-FROM-ALLOWED-LIST';

export const SPEAK_LIMITS = Object.freeze({ maxChars: 240, maxAudioBytes: 4 * 1024 * 1024 });

const STYLE = 'Speak as a warm, gentle, playful friend talking to a young child. Use clear, simple pacing, a smile in the voice, a little animation and no baby talk.';

// One distinct voice and a short speaking style per Friend. Speed is a small nudge (OpenAI allows 0.25 to 4).
export const FRIEND_VOICES = Object.freeze({
  bunny:  { voice: 'coral',   speed: 1.04, style: `${STYLE} Bright and quick, light and giggly.` },
  cat:    { voice: 'shimmer', speed: 0.98, style: `${STYLE} Soft and lilting, a little purr in the warmth.` },
  bear:   { voice: 'echo',    speed: 0.92, style: `${STYLE} Low, slow and cuddly, like a big hug.` },
  wolf:   { voice: 'onyx',    speed: 0.95, style: `${STYLE} Deep and steady but kind, never scary.` },
  cub:    { voice: 'nova',    speed: 1.06, style: `${STYLE} Small, eager and curious.` },
  calico: { voice: 'sage',    speed: 0.96, style: `${STYLE} Cosy and gentle, like a bedtime story.` },
  pear:   { voice: 'fable',   speed: 0.97, style: `${STYLE} Round, cheerful and relaxed.` },
  sprout: { voice: 'ballad',  speed: 1.08, style: `${STYLE} Tiny, chirpy and excited.` },
  fox:    { voice: 'ash',     speed: 1.07, style: `${STYLE} Sly, brisk and playful.` },
});

export const DEFAULT_FRIEND = 'bunny';

export function voiceFor(friend, table = FRIEND_VOICES) {
  return table[friend] || table[DEFAULT_FRIEND];
}

// ---- mock provider: a short speech-like wav so tests and the emulator run offline ----
const RATE = 24000;

function wav(samples) {
  const data = Buffer.alloc(samples.length * 2);
  for (let i = 0; i < samples.length; i++) data.writeInt16LE(Math.max(-32768, Math.min(32767, Math.round(samples[i] * 32767))), i * 2);
  const head = Buffer.alloc(44);
  head.write('RIFF', 0);
  head.writeUInt32LE(36 + data.length, 4);
  head.write('WAVEfmt ', 8);
  head.writeUInt32LE(16, 16);
  head.writeUInt16LE(1, 20);
  head.writeUInt16LE(1, 22);
  head.writeUInt32LE(RATE, 24);
  head.writeUInt32LE(RATE * 2, 28);
  head.writeUInt16LE(2, 32);
  head.writeUInt16LE(16, 34);
  head.write('data', 36);
  head.writeUInt32LE(data.length, 40);
  return Buffer.concat([head, data]);
}

/** One burst per word with silence between, pitch from the voice name: it moves the mouth like speech does. */
export function mockSpeechProvider() {
  return {
    name: 'mock',
    async synthesize({ text, voice, speed }) {
      let h = 0;
      for (const ch of voice) h = (h * 31 + ch.charCodeAt(0)) >>> 0;
      const base = 140 + (h % 120);
      const words = text.split(/\s+/).filter(Boolean).slice(0, 60);
      const out = [];
      let phase = 0;
      for (const w of words) {
        const len = Math.round((0.12 + 0.035 * w.length) / speed * RATE);
        for (let i = 0; i < len; i++) {
          const t = i / len;
          const env = Math.sin(Math.PI * t) ** 0.7 * (0.55 + 0.45 * Math.sin(2 * Math.PI * 4 * t));
          phase += 2 * Math.PI * (base * (1 + 0.15 * Math.sin(2 * Math.PI * t))) / RATE;
          out.push(0.45 * env * (Math.sin(phase) + 0.4 * Math.sin(2 * phase)) / 1.4);
        }
        for (let i = 0; i < Math.round(0.07 * RATE); i++) out.push(0);
      }
      if (!out.length) for (let i = 0; i < RATE / 10; i++) out.push(0);
      return { audio: wav(out), contentType: 'audio/wav' };
    },
  };
}

// ---- OpenAI text-to-speech over plain fetch ----
export function openaiSpeechProvider({
  apiKey,
  model,
  baseUrl = 'https://api.openai.com',
  fetchImpl = fetch,
  timeoutMs = 10000,
}) {
  const takesStyle = !/^tts-1/.test(model); // tts-1 and tts-1-hd reject `instructions`
  return {
    name: 'openai',
    async synthesize({ text, voice, speed, style }) {
      let lastErr;
      for (let attempt = 0; attempt < 2; attempt++) {
        try {
          const res = await fetchImpl(`${baseUrl}/v1/audio/speech`, {
            method: 'POST',
            headers: { 'content-type': 'application/json', authorization: `Bearer ${apiKey}` },
            body: JSON.stringify({ model, voice, input: text, speed, response_format: 'wav', ...(takesStyle ? { instructions: style } : {}) }),
            signal: AbortSignal.timeout(timeoutMs),
          });
          if (res.status === 429 || res.status >= 500) {
            await res.arrayBuffer().catch(() => {});
            lastErr = new Error(`speech status ${res.status}`);
            continue;
          }
          if (!res.ok) {
            await res.arrayBuffer().catch(() => {});
            throw Object.assign(new Error(`speech status ${res.status}`), { final: true });
          }
          const audio = Buffer.from(await res.arrayBuffer());
          if (audio.length < 64 || audio.length > SPEAK_LIMITS.maxAudioBytes || audio.toString('latin1', 0, 4) !== 'RIFF') throw Object.assign(new Error('bad audio'), { final: true });
          return { audio, contentType: 'audio/wav' };
        } catch (e) {
          if (e.final) throw e;
          lastErr = e;
        }
      }
      throw new Error(`speech failed: ${lastErr?.name || 'error'}`);
    },
  };
}

/**
 * Voice map, provider and an in-memory cache keyed by voice + speed + text (never by child or token),
 * capped in bytes so repeated jokes and greetings are free. Least recently used goes first.
 */
export function createSpeech({ provider, voices = FRIEND_VOICES, cacheBytes = 32 * 1024 * 1024 }) {
  const cache = new Map();
  let size = 0;
  const key = (v, text) => crypto.createHash('sha256').update(`${v.voice}|${v.speed}|${text}`).digest('hex');

  return {
    name: provider.name,
    async speak(friend, text) {
      const v = voiceFor(friend, voices);
      const k = key(v, text);
      const hit = cache.get(k);
      if (hit) {
        cache.delete(k);
        cache.set(k, hit);
        return { ...hit, cached: true };
      }
      const out = await provider.synthesize({ text, voice: v.voice, speed: v.speed, style: v.style });
      if (out.audio.length <= cacheBytes) {
        cache.set(k, out);
        size += out.audio.length;
        while (size > cacheBytes) {
          const [oldKey, old] = cache.entries().next().value;
          cache.delete(oldKey);
          size -= old.audio.length;
        }
      }
      return { ...out, cached: false };
    },
    has: (friend, text) => cache.has(key(voiceFor(friend, voices), text)),
    stats: () => ({ entries: cache.size, bytes: size }),
  };
}
