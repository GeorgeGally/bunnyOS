#!/usr/bin/env node
// The real BunnyTalk family server (companion/bunnytalk/production) on https://localhost for tools/track/e2e-track.sh: an empty
// database in memory, one parent, one paired watch. Synthetic data only.
//   node tools/track/track-server.mjs --cert C.pem --key K.pem --port 8449
// Prints {"id","token"} of the watch. Parent side, localhost only:
//   /__on  /__off  /__precise  /__clear  -> the parent's settings      /__state -> settings, positions of the last day, last seen
import https from 'node:https';
import http from 'node:http';
import { readFileSync } from 'node:fs';
import { randomBytes } from 'node:crypto';
import { createFamily } from '../../companion/bunnytalk/production/family.mjs';
const a = Object.fromEntries(process.argv.slice(2).reduce((r, v, i, all) => (v.startsWith('--') ? [...r, [v.slice(2), all[i + 1]]] : r), []));
const port = Number(a.port || 8449), inner = port + 1, origin = 'https://localhost:' + port;
const app = createFamily({ key: randomBytes(32), origin, normalize: async () => { throw Error('unused'); }, deliver: async () => {}, autoWorker: false });
await new Promise(r => app.server.listen(inner, '127.0.0.1', r));
const call = (path, { method = 'GET', body, headers = {} } = {}) => new Promise((resolve, reject) => {
  const data = body === undefined ? null : JSON.stringify(body);
  const q = http.request({ host: '127.0.0.1', port: inner, path: '/api/v1/' + path, method, headers: { host: 'localhost:' + port, origin, ...(data && { 'content-type': 'application/json' }), ...headers } }, s => {
    let t = ''; s.on('data', d => t += d).on('end', () => resolve({ headers: s.headers, json: JSON.parse(t) })); });
  q.on('error', reject); q.end(data);
});
const parent = { cookie: (await call('enroll', { method: 'POST', body: { code: app.invite('parent-a'), kind: 'pwa' } })).headers['set-cookie'][0].split(';')[0] };
const c = (await call('pair/challenge', { method: 'POST' })).json;
await call('pair/authorize', { method: 'POST', body: { code: c.code }, headers: parent });
const watch = (await call('pair/poll', { method: 'POST', body: { id: c.id, secret: c.secret } })).json;
const put = body => call('track', { method: 'PUT', body, headers: parent });
const control = {
  '/__on': () => put({ enabled: true }), '/__off': () => put({ enabled: false }), '/__precise': () => put({ precise: true }),
  '/__clear': () => call('track', { method: 'DELETE', headers: parent }),
  '/__state': async () => {
    const now = Date.now(), [t, f, p] = await Promise.all([call('track', { headers: parent }), call('find', { headers: parent }), call(`track/trail?from=${now - 86400000}&to=${now + 1}`, { headers: parent })]);
    return { json: { enabled: t.json.enabled, state: t.json.watches[0]?.state, lastSeen: f.json.watches[0]?.lastSeen, battery: f.json.watches[0]?.battery, points: p.json.points } };
  },
};
https.createServer({ cert: readFileSync(a.cert), key: readFileSync(a.key) }, async (req, res) => {
  if (control[req.url]) { const r = await control[req.url](); res.setHeader('content-type', 'application/json'); return res.end(JSON.stringify(r.json)); }
  const q = http.request({ host: '127.0.0.1', port: inner, path: req.url, method: req.method, headers: req.headers }, r => { console.error(req.method, req.url.split('?')[0], r.statusCode); res.writeHead(r.statusCode, r.headers); r.pipe(res); });
  q.on('error', () => res.destroy()); req.pipe(q);
}).listen(port, '127.0.0.1', () => console.log(JSON.stringify({ id: watch.id, token: watch.token })));
