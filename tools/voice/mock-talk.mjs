#!/usr/bin/env node
// Mock BunnyTalk for the watch's Friend voice switch. https on localhost, synthetic data only.
//   node tools/voice/mock-talk.mjs --cert C.pem --key K.pem --token T --gateway-token G [--port 8443]
// GET /api/v1/voice (Bearer T)  -> the parent's switch; 401 for any other token
// GET /__set?on=1|0             -> flips the switch, as a parent does on the phone (localhost only)
// GET /__revoke                 -> the server forgets the watch: its token now gets 401, as after a lost pairing
// POST /api/v1/pair/challenge, /api/v1/pair/poll -> a synthetic pairing; GET /__authorize stands in for the parent entering the code
// GET /api/v1/messages          -> an empty inbox for a known token
// Every request is logged without any token.
import https from 'node:https';
import { readFileSync } from 'node:fs';
const a = Object.fromEntries(process.argv.slice(2).reduce((r, v, i, all) => (v.startsWith('--') ? [...r, [v.slice(2), all[i + 1]]] : r), []));
const port = Number(a.port || 8443);
let on = false, token = a.token, pairing = null, authorized = false, n = 0;
const known = req => req.headers.authorization === `Bearer ${token}`;
https.createServer({ cert: readFileSync(a.cert), key: readFileSync(a.key) }, (req, res) => {
  const u = new URL(req.url, 'https://localhost');
  const send = (s, b) => { console.log(new Date().toISOString(), req.method, u.pathname, s, on ? 'on' : 'off'); res.writeHead(s, { 'content-type': 'application/json' }); res.end(JSON.stringify(b)); };
  if (u.pathname === '/__set') { on = u.searchParams.get('on') === '1'; return send(200, { on }); }
  if (u.pathname === '/__revoke') { token = `${a.token}-gone-${++n}`; return send(200, { revoked: true }); }
  if (u.pathname === '/__authorize') { authorized = !!pairing; return send(authorized ? 200 : 404, { authorized }); }
  if (u.pathname === '/api/v1/pair/challenge' && req.method === 'POST') {
    pairing = { id: '00000000-0000-4000-8000-00000000000' + (++n % 10), secret: 'b'.repeat(64) }; authorized = false;
    return send(201, { id: pairing.id, code: '000000', secret: pairing.secret, ttlMs: 300000 });
  }
  if (u.pathname === '/api/v1/pair/poll' && req.method === 'POST') {
    if (!pairing) return send(404, { error: 'pair_expired' });
    if (!authorized) return send(200, { status: 'pending', ttlMs: 300000 });
    token = `${a.token}-paired-${++n}`; const id = '11111111-1111-4111-8111-11111111111' + (n % 10); pairing = null;
    return send(200, { status: 'paired', id, member: 'child', token });
  }
  if (u.pathname === '/api/v1/messages' && req.method === 'GET') return known(req) ? send(200, { messages: [] }) : send(401, { error: 'unauthorized' });
  if (u.pathname === '/api/v1/voice' && req.method === 'GET') {
    if (!known(req)) return send(401, { error: 'unauthorized' });
    return send(200, on ? { enabled: true, gatewayUrl: 'https://localhost:8789', gatewayToken: a['gateway-token'], names: [] } : { enabled: false });
  }
  send(404, { error: 'not_found' });
}).listen(port, '127.0.0.1', () => console.log('mock BunnyTalk on', port));
