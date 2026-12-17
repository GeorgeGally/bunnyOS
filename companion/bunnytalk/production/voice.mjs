// Friend voice switch. A parent turns it on or off; the watch reads the switch at sync and, only while it is on,
// receives the gateway token and URL. The token lives in server config, never in the database or in a parent response.
export const VOICE_KEY = 'friend_voice';
export const NAMES_KEY = 'friend_voice_names';
export const MAX_NAMES = 3;
const NAME_SHAPE = /^[\p{L}][\p{L} '\u2019-]{0,23}$/u;

/** Up to three short names the Friend may greet the child with: trimmed, one word or two, no duplicates. Null when the list is not acceptable. */
export function cleanNames(list) {
  if (!Array.isArray(list) || list.length > MAX_NAMES) return null;
  const out = [];
  for (const raw of list) {
    if (typeof raw !== 'string') return null;
    const n = raw.trim().replace(/ {2,}/g, ' ');
    if (!n) continue;
    if (!NAME_SHAPE.test(n)) return null;
    if (!out.some(x => x.toLowerCase() === n.toLowerCase())) out.push(n);
  }
  return out;
}

/** voice: {token, url} or null when the gateway is not configured. */
export function createVoiceSettings({ q, voice }) {
  const configured = !!(voice && voice.token && voice.url);
  const enabled = () => { const r = q('SELECT v FROM meta WHERE k=?').get(VOICE_KEY); return !!r && Buffer.from(r.v).toString() === '1'; };
  const names = () => {
    const r = q('SELECT v FROM meta WHERE k=?').get(NAMES_KEY);
    if (!r) return [];
    try { return cleanNames(JSON.parse(Buffer.from(r.v).toString())) || []; } catch { return []; }
  };
  function setNames(list) {
    q('INSERT INTO meta VALUES(?,?) ON CONFLICT(k) DO UPDATE SET v=excluded.v').run(NAMES_KEY, Buffer.from(JSON.stringify(list)));
  }
  function set(on) {
    q('INSERT INTO meta VALUES(?,?) ON CONFLICT(k) DO UPDATE SET v=excluded.v').run(VOICE_KEY, Buffer.from(on ? '1' : '0'));
  }
  /** Answer for one authenticated device. member 'child' is the watch. */
  function read(member) {
    const on = configured && enabled();
    if (member !== 'child') return { enabled: on, configured, names: names() };
    return on ? { enabled: true, gatewayUrl: voice.url, gatewayToken: voice.token, names: names() } : { enabled: false };
  }
  /** body: {enabled?: boolean, names?: string[]}; at least one. Returns a failure or null. */
  function write(body) {
    const has = k => body && typeof body === 'object' && k in body;
    if (!has('enabled') && !has('names')) return { status: 400, code: 'invalid_voice' };
    if (has('enabled') && typeof body.enabled !== 'boolean') return { status: 400, code: 'invalid_voice' };
    const list = has('names') ? cleanNames(body.names) : undefined;
    if (list === null) return { status: 400, code: 'invalid_names' };
    if (!configured) return { status: 503, code: 'voice_unavailable' };
    if (has('enabled')) set(body.enabled);
    if (list) setNames(list);
    return null;
  }
  return { read, write };
}
