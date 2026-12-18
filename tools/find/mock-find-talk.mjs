#!/usr/bin/env node
// Mock BunnyTalk for "find the watch". https on localhost, synthetic data only.
//   node tools/find/mock-find-talk.mjs --cert C.pem --key K.pem --token T [--port 8443]
// Watch side (Bearer T), as the real server:  GET /api/v1/find/pending   POST /api/v1/find/:id/report
// Parent side (localhost only, stands in for the PWA):  GET /__ring -> {id}   GET /__locate -> {id}   GET /__stop   GET /__state
// Any other watch request answers 404. Every request is logged without any token.
import https from 'node:https';
import { readFileSync } from 'node:fs';
import { randomUUID } from 'node:crypto';
const a = Object.fromEntries(process.argv.slice(2).reduce((r, v, i, all) => (v.startsWith('--') ? [...r, [v.slice(2), all[i + 1]]] : r), []));
const port = Number(a.port || 8443);
let find = null, locate = null; const reports = [];
const live = () => find && ['sent', 'ringing'].includes(find.state);
https.createServer({ cert: readFileSync(a.cert), key: readFileSync(a.key) }, (req, res) => {
  const u = new URL(req.url, 'https://localhost'); let body = '';
  req.on('data', c => { body += c; }); req.on('end', () => {
    const send = (s, b, note = '') => { console.log(new Date().toISOString(), req.method, u.pathname, s, 'battery=' + (req.headers['x-bunny-battery'] ?? '-'), note); res.writeHead(s, { 'content-type': 'application/json' }); res.end(JSON.stringify(b)); };
    if (u.pathname === '/__ring') { if (!live()) find = { id: randomUUID(), by: 'parent-b', byLabel: 'Mum', created: Date.now(), state: 'sent' }; return send(200, { id: find.id }); }
    if (u.pathname === '/__locate') { locate = { id: randomUUID(), by: 'parent-a', byLabel: 'Dad', created: Date.now(), state: 'sent' }; return send(200, { id: locate.id }); }
    if (u.pathname === '/__stop') { if (live()) { find.state = 'stopped'; find.endedBy = 'parent-b'; } return send(200, { find }); }
    if (u.pathname === '/__state') return send(200, { find, reports });
    if (req.headers.authorization !== `Bearer ${a.token}`) return send(401, { error: 'unauthorized' });
    if (u.pathname === '/api/v1/find/pending' && req.method === 'GET') return send(200, { find: live() ? find : null, locate: locate && ['sent', 'locating'].includes(locate.state) ? locate : null }, live() ? 'live=' + find.id.slice(0, 8) : 'none');
    const m = /^\/api\/v1\/find\/([0-9a-f-]{36})\/report$/.exec(u.pathname);
    if (m && req.method === 'POST') {
      const quiet = locate?.id === m[1];
      if (!quiet && find?.id !== m[1]) return send(404, { error: 'not_found' });
      let r; try { r = JSON.parse(body); } catch { return send(400, { error: 'invalid_json' }); }
      reports.push({ at: Date.now(), kind: quiet ? 'locate' : 'ring', ...r });
      if (quiet) {
        if (['sent', 'locating'].includes(locate.state)) locate.state = r.state === 'location' ? 'located' : r.state;
        return send(200, { state: locate.state, ring: false }, 'locate=' + r.state + (r.reason ? ' reason=' + r.reason : '') + (r.location ? ' acc=' + Math.round(r.location.accuracy) : '') + ' battery=' + (r.battery ?? '-'));
      }
      if (r.state === 'ringing' && find.state === 'sent') find.state = 'ringing';
      if (['found', 'timeout', 'failed'].includes(r.state) && live()) find.state = r.state;
      const loc = r.location ? ` lat=${r.location.lat.toFixed(4)} lon=${r.location.lon.toFixed(4)} acc=${Math.round(r.location.accuracy)}` : r.locationOff ? ' locationOff' : '';
      return send(200, { state: find.state, ring: live() }, 'report=' + r.state + ' battery=' + (r.battery ?? '-') + loc);
    }
    send(404, { error: 'not_found' });
  });
}).listen(port, '127.0.0.1', () => console.log('mock BunnyTalk (find) on', port));
