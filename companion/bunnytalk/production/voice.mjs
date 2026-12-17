// Friend voice switch. A parent turns it on or off; the watch reads the switch at sync and, only while it is on,
// receives the gateway token and URL. The token lives in server config, never in the database or in a parent response.
export const VOICE_KEY = 'friend_voice';

/** voice: {token, url} or null when the gateway is not configured. */
export function createVoiceSettings({ q, voice }) {
  const configured = !!(voice && voice.token && voice.url);
  const enabled = () => { const r = q('SELECT v FROM meta WHERE k=?').get(VOICE_KEY); return !!r && Buffer.from(r.v).toString() === '1'; };
  function set(on) {
    q('INSERT INTO meta VALUES(?,?) ON CONFLICT(k) DO UPDATE SET v=excluded.v').run(VOICE_KEY, Buffer.from(on ? '1' : '0'));
  }
  /** Answer for one authenticated device. member 'child' is the watch. */
  function read(member) {
    const on = configured && enabled();
    if (member !== 'child') return { enabled: on, configured };
    return on ? { enabled: true, gatewayUrl: voice.url, gatewayToken: voice.token } : { enabled: false };
  }
  function write(on) {
    if (!configured) return { status: 503, code: 'voice_unavailable' };
    set(on);
    return null;
  }
  return { read, write };
}
