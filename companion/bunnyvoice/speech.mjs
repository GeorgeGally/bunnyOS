// Natural Friend voices. The watch asks POST /v1/speak {text, friend}; the gateway returns short audio.
// Only the reply text goes to the speech provider: never what the child said, never ids. A reply may say the child's name.
// Audio is raw 16-bit little-endian mono PCM at 24 kHz, streamed as it is made: the watch needs no decoder,
// starts playing from the first chunk and measures the loudness of what it plays to move the mouth.
// Nothing about content is logged.
import crypto from 'node:crypto';

// The default text-to-speech model; BUNNYVOICE_TTS_MODEL overrides it. The old placeholder is still refused.
export const TTS_MODEL_PLACEHOLDER = 'SET-BUNNYVOICE_TTS_MODEL-FROM-ALLOWED-LIST';
export const DEFAULT_TTS_MODEL = 'gpt-4o-mini-tts';
export const PCM_RATE = 24000;
export const PCM_TYPE = `audio/pcm; rate=${PCM_RATE}`;

export const SPEAK_LIMITS = Object.freeze({ maxChars: 240, maxAudioBytes: 4 * 1024 * 1024 });

const STYLE = 'Voice: a little cartoon child of about five, talking to their best friend. Small, bright and high, with a light, young tone from the front of the mouth, never a grown-up reading to a child. '
  + 'Energy: lively and bouncy, full of wonder, with big ups and downs in the tune and a smile you can hear. '
  + 'Clarity: every word clear and easy to follow, unhurried, with tiny pauses between sentences. Always warm and kind. No shouting, no whispering, no baby talk, never deep or breathy.';

// A light voice and a short speaking style per Friend. Only OpenAI's lighter voices are used (coral, nova, sage, shimmer;
// echo, onyx, ash, ballad and fable sound like men), the brighter two for the smallest Friends, so Friends share them and
// differ in speed and style. The watch then plays each Friend at its own pitch (FriendVoices.kt): between 6% and
// 18% higher and quicker, so these speeds are the Friend's pace divided by that lift. Keep the two tables together.
export const FRIEND_VOICES = Object.freeze({
  bunny:  { voice: 'coral',   speed: 0.93, style: `${STYLE} Character: a bouncy bunny, quick and giggly, as if hopping on the spot.` },
  hopper: { voice: 'nova',    speed: 0.96, style: `${STYLE} Character: a cheery little hopper who is always on the move and delighted by everything.` },
  cat:    { voice: 'shimmer', speed: 0.93, style: `${STYLE} Character: a playful kitten, curious and lilting, with a happy purr in the warmth.` },
  bear:   { voice: 'coral',   speed: 0.91, style: `${STYLE} Character: a cuddly bear cub, a little slower and snugglier, but still small and bright.` },
  wolf:   { voice: 'nova',    speed: 0.93, style: `${STYLE} Character: a fluffy wolf pup, brave and eager, with a wagging tail.` },
  cub:    { voice: 'shimmer', speed: 0.95, style: `${STYLE} Character: a tiny mouse, squeaky, eager and amazed.` },
  calico: { voice: 'sage',    speed: 0.92, style: `${STYLE} Character: a gentle calico kitten, softer and cosier, as if sharing a blanket.` },
  pear:   { voice: 'coral',   speed: 0.92, style: `${STYLE} Character: a round little hamster, jolly and chuckling.` },
  sprout: { voice: 'nova',    speed: 0.95, style: `${STYLE} Character: the tiniest and chirpiest of all, like an excited little bird.` },
  fox:    { voice: 'sage',    speed: 0.94, style: `${STYLE} Character: a cheeky fox kit, brisk and full of mischief.` },
});

export const DEFAULT_FRIEND = 'bunny';

export function voiceFor(friend, table = FRIEND_VOICES) {
  return table[friend] || table[DEFAULT_FRIEND];
}

// ---- mock provider: speech-like PCM in small chunks so tests and the emulator run offline ----
function pcm(samples) {
  const data = Buffer.alloc(samples.length * 2);
  for (let i = 0; i < samples.length; i++) data.writeInt16LE(Math.max(-32768, Math.min(32767, Math.round(samples[i] * 32767))), i * 2);
  return data;
}

/** One burst per word with silence between, pitch from the voice name: it moves the mouth like speech does. */
export function mockSpeechProvider({ delayMs = 0 } = {}) {
  return {
    name: 'mock',
    async open({ text, voice, speed }) {
      let h = 0;
      for (const ch of voice) h = (h * 31 + ch.charCodeAt(0)) >>> 0;
      const base = 140 + (h % 120);
      const words = text.split(/\s+/).filter(Boolean).slice(0, 60);
      const out = [];
      let phase = 0;
      for (const w of words) {
        const len = Math.round((0.12 + 0.035 * w.length) / speed * PCM_RATE);
        for (let i = 0; i < len; i++) {
          const t = i / len;
          const env = Math.sin(Math.PI * t) ** 0.7 * (0.55 + 0.45 * Math.sin(2 * Math.PI * 4 * t));
          phase += 2 * Math.PI * (base * (1 + 0.15 * Math.sin(2 * Math.PI * t))) / PCM_RATE;
          out.push(0.45 * env * (Math.sin(phase) + 0.4 * Math.sin(2 * phase)) / 1.4);
        }
        for (let i = 0; i < Math.round(0.07 * PCM_RATE); i++) out.push(0);
      }
      if (!out.length) for (let i = 0; i < PCM_RATE / 10; i++) out.push(0);
      const all = pcm(out);
      return {
        contentType: PCM_TYPE,
        chunks: (async function* () {
          if (delayMs) await new Promise((r) => setTimeout(r, delayMs));
          for (let at = 0; at < all.length; at += 9600) yield all.subarray(at, at + 9600);
        })(),
      };
    },
  };
}

// ---- OpenAI text-to-speech over plain fetch, streamed ----
export function openaiSpeechProvider({
  apiKey,
  model = DEFAULT_TTS_MODEL,
  baseUrl = 'https://api.openai.com',
  fetchImpl = fetch,
  timeoutMs = 10000,
}) {
  const takesStyle = !/^tts-1/.test(model); // tts-1 and tts-1-hd reject `instructions`
  return {
    name: 'openai',
    /** Resolves once OpenAI has started answering; the audio then arrives as `chunks`. */
    async open({ text, voice, speed, style }) {
      let lastErr;
      for (let attempt = 0; attempt < 2; attempt++) {
        try {
          const res = await fetchImpl(`${baseUrl}/v1/audio/speech`, {
            method: 'POST',
            headers: { 'content-type': 'application/json', authorization: `Bearer ${apiKey}` },
            body: JSON.stringify({ model, voice, input: text, speed, response_format: 'pcm', ...(takesStyle ? { instructions: style } : {}) }),
            signal: AbortSignal.timeout(timeoutMs),
          });
          if (res.status === 429 || res.status >= 500) {
            await res.arrayBuffer().catch(() => {});
            lastErr = new Error(`speech status ${res.status}`);
            continue;
          }
          if (!res.ok || !res.body) {
            await res.arrayBuffer().catch(() => {});
            throw Object.assign(new Error(`speech status ${res.status}`), { final: true });
          }
          return {
            contentType: PCM_TYPE,
            chunks: (async function* () {
              for await (const c of res.body) yield Buffer.from(c);
            })(),
          };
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
 * Voice map, provider and an in-memory cache keyed by voice + speed + style + text (never by child or token),
 * capped in bytes so repeated jokes and greetings are free. Least recently used goes first.
 * `open` returns {contentType, cached, chunks}: a hit is one chunk; a miss streams from the provider and is
 * cached only if the whole clip arrived and is not over the size cap.
 */
export function createSpeech({ provider, voices = FRIEND_VOICES, cacheBytes = 32 * 1024 * 1024 }) {
  const cache = new Map();
  let size = 0;
  const key = (v, text) => crypto.createHash('sha256').update(`${v.voice}|${v.speed}|${v.style}|${text}`).digest('hex');

  function store(k, audio) {
    if (audio.length > cacheBytes || audio.length < 2) return;
    cache.set(k, audio);
    size += audio.length;
    while (size > cacheBytes) {
      const [oldKey, old] = cache.entries().next().value;
      cache.delete(oldKey);
      size -= old.length;
    }
  }

  return {
    name: provider.name,
    async open(friend, text) {
      const v = voiceFor(friend, voices);
      const k = key(v, text);
      const hit = cache.get(k);
      if (hit) {
        cache.delete(k);
        cache.set(k, hit);
        return { contentType: PCM_TYPE, cached: true, chunks: (async function* () { yield hit; })() };
      }
      const out = await provider.open({ text, voice: v.voice, speed: v.speed, style: v.style });
      return {
        contentType: out.contentType,
        cached: false,
        chunks: (async function* () {
          const parts = [];
          let total = 0;
          for await (const c of out.chunks) {
            total += c.length;
            if (total > SPEAK_LIMITS.maxAudioBytes) throw new Error('audio too large');
            parts.push(c);
            yield c;
          }
          store(k, Buffer.concat(parts));
        })(),
      };
    },
    has: (friend, text) => cache.has(key(voiceFor(friend, voices), text)),
    stats: () => ({ entries: cache.size, bytes: size }),
  };
}
