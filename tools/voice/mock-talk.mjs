#!/usr/bin/env node
// Mock BunnyTalk for the watch's Friend voice switch. https on localhost, synthetic data only.
//   node tools/voice/mock-talk.mjs --cert C.pem --key K.pem --token T --gateway-token G [--port 8443]
// GET /api/v1/voice (Bearer T)  -> the parent's switch; 401 for any other token
// GET /__set?on=1|0             -> flips the switch, as a parent does on the phone (localhost only)
// Every request is logged without any token.
import https from 'node:https';
import { readFileSync } from 'node:fs';
const a = Object.fromEntries(process.argv.slice(2).reduce((r, v, i, all) => (v.startsWith('--') ? [...r, [v.slice(2), all[i + 1]]] : r), []));
const port = Number(a.port || 8443);
let on = false;
https.createServer({ cert: readFileSync(a.cert), key: readFileSync(a.key) }, (req, res) => {
  const u = new URL(req.url, 'https://localhost');
  const send = (s, b) => { console.log(new Date().toISOString(), req.method, u.pathname, s, on ? 'on' : 'off'); res.writeHead(s, { 'content-type': 'application/json' }); res.end(JSON.stringify(b)); };
  if (u.pathname === '/__set') { on = u.searchParams.get('on') === '1'; return send(200, { on }); }
  if (u.pathname === '/api/v1/voice' && req.method === 'GET') {
    if (req.headers.authorization !== `Bearer ${a.token}`) return send(401, { error: 'unauthorized' });
    return send(200, on ? { enabled: true, gatewayUrl: 'https://localhost:8789', gatewayToken: a['gateway-token'], names: [] } : { enabled: false });
  }
  send(404, { error: 'not_found' });
}).listen(port, '127.0.0.1', () => console.log('mock BunnyTalk on', port));
