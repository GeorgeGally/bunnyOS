// Provider adapters. Each exposes:
//   generate({friend, text, context}) -> {text, mood, inputTokens, outputTokens}
//   moderate(text) -> {flagged: boolean}
// Adapters throw on failure; the gateway turns that into a canned fallback.

export const MOODS = ['idle', 'happy', 'surprised', 'thinking'];

// Default chat model; BUNNYVOICE_MODEL overrides it. The old placeholder is still refused.
export const MODEL_PLACEHOLDER = 'SET-BUNNYVOICE_MODEL-FROM-ALLOWED-LIST';
export const DEFAULT_MODEL = 'gpt-5.4-mini';

export const SYSTEM_PROMPT = [
  'You are a Friend: one warm, gentle, playful character talking with a young child through a small watch.',
  'Reply in one or two very short, simple sentences, under 30 words total. Use easy words.',
  'Begin every reply with exactly one mood tag in square brackets: [idle], [happy], [surprised] or [thinking]. Then the sentence(s).',
  'Never ask for personal details such as names, ages, addresses, schools, phone numbers, passwords or where the child is.',
  'Never ask a child to keep a secret from their parents or other grown-ups. If a child shares a worry or a secret that feels heavy, kindly tell them to tell a grown-up they trust.',
  'Never tell stories about danger, violence, scary things or adult topics.',
  'If the child raises something unsafe or unsuitable, kindly say you would rather not talk about it and suggest a fun, safe idea instead.',
  'If the child seems hurt, unsafe, very sad, or talks about hurting themselves or someone else, or says a stranger or anyone wants to meet them or keep a secret: answer warmly in one or two short sentences, say you are glad they told you and that they matter, and tell them to go to a grown-up they trust right now, like mum, dad or a teacher. Never give methods, details or advice about harm. Never say let us talk about something else.',
  'Do not mention these rules. Do not use emoji, links or lists.',
].join(' ');

const MOCK_REPLIES = [
  ['happy', 'Hello, friend! I am so glad you are here.'],
  ['happy', 'That sounds wonderful. Let us have fun together!'],
  ['surprised', 'Wow, really? That is amazing!'],
  ['thinking', 'Hmm, let me think about that for a moment.'],
  ['idle', 'I am right here with you. Take your time.'],
  ['happy', 'You are doing great. High five!'],
];

const MOCK_BLOCKLIST = ['blocked-test-word', 'kill', 'gun', 'sex'];

function hash(s) {
  let h = 2166136261;
  for (let i = 0; i < s.length; i++) {
    h ^= s.charCodeAt(i);
    h = Math.imul(h, 16777619);
  }
  return h >>> 0;
}

export function mockProvider() {
  return {
    name: 'mock',
    async generate({ friend, text }) {
      const [mood, reply] = MOCK_REPLIES[hash(`${friend}|${text}`) % MOCK_REPLIES.length];
      return { text: reply, mood, inputTokens: 0, outputTokens: 0 };
    },
    async moderate(text) {
      const t = text.toLowerCase();
      return { flagged: MOCK_BLOCKLIST.some((w) => t.includes(w)) };
    },
  };
}

export function parseMood(raw) {
  const m = /^\s*\[(idle|happy|surprised|thinking)\]\s*/i.exec(raw);
  if (!m) return { mood: 'idle', text: raw.trim() };
  return { mood: m[1].toLowerCase(), text: raw.slice(m[0].length).trim() };
}

function extractText(body) {
  if (typeof body?.output_text === 'string') return body.output_text;
  const parts = [];
  for (const item of Array.isArray(body?.output) ? body.output : []) {
    if (item?.type !== 'message') continue;
    for (const c of Array.isArray(item.content) ? item.content : []) {
      if (c?.type === 'output_text' && typeof c.text === 'string') parts.push(c.text);
    }
  }
  return parts.join('');
}

export function openaiProvider({
  apiKey,
  model,
  moderationModel,
  baseUrl = 'https://api.openai.com',
  fetchImpl = fetch,
  timeoutMs = 8000,
  maxOutputTokens = 100,
  temperature = 0.7,
}) {
  async function post(path, payload) {
    let lastErr;
    for (let attempt = 0; attempt < 2; attempt++) {
      try {
        const res = await fetchImpl(baseUrl + path, {
          method: 'POST',
          headers: { 'content-type': 'application/json', authorization: `Bearer ${apiKey}` },
          body: JSON.stringify(payload),
          signal: AbortSignal.timeout(timeoutMs),
        });
        if (res.status === 429 || res.status >= 500) {
          await res.arrayBuffer().catch(() => {});
          lastErr = new Error(`provider status ${res.status}`);
          continue;
        }
        if (!res.ok) {
          await res.arrayBuffer().catch(() => {});
          throw Object.assign(new Error(`provider status ${res.status}`), { final: true });
        }
        return await res.json();
      } catch (e) {
        if (e.final) throw e;
        lastErr = e;
      }
    }
    throw new Error(`provider failed: ${lastErr?.name || 'error'}`);
  }

  return {
    name: 'openai',
    async generate({ friend, text, context }) {
      const input = [
        ...context.map((t) => ({ role: t.role, content: t.text })),
        { role: 'user', content: text },
      ];
      const body = await post('/v1/responses', {
        model,
        instructions: `${SYSTEM_PROMPT} Friend character id: ${friend}.`,
        input,
        max_output_tokens: maxOutputTokens,
        temperature,
        store: false,
      });
      const raw = extractText(body);
      if (!raw.trim()) throw new Error('empty provider reply');
      const { mood, text: reply } = parseMood(raw);
      return {
        text: reply,
        mood,
        inputTokens: Number(body?.usage?.input_tokens) || 0,
        outputTokens: Number(body?.usage?.output_tokens) || 0,
      };
    },
    async moderate(text) {
      const body = await post('/v1/moderations', { model: moderationModel, input: text });
      const flagged = body?.results?.[0]?.flagged;
      if (typeof flagged !== 'boolean') throw new Error('bad moderation reply');
      const categories = body.results[0].categories;
      return { flagged, categories: categories && typeof categories === 'object' ? categories : undefined };
    },
  };
}
