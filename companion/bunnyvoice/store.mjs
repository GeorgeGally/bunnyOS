import { DatabaseSync } from 'node:sqlite';
import { randomBytes, randomUUID, createCipheriv, createDecipheriv } from 'node:crypto';

const DAY = 86400000;
export const DEFAULT_RETENTION_DAYS = 90;
export const MAX_RETENTION_DAYS = 365;

/**
 * Encrypted conversation copy for the parent. Each turn's content is AES-256-GCM
 * sealed with the row id as AAD. Only id, time and the flagged bit are plaintext
 * columns (needed for ordering, purge and the flagged filter).
 */
export function createStore({ dbPath = ':memory:', key, now = Date.now }) {
  if (!Buffer.isBuffer(key) || key.length !== 32) throw new Error('32-byte data key required');
  const db = new DatabaseSync(dbPath);
  db.exec('PRAGMA journal_mode=WAL; PRAGMA synchronous=FULL; PRAGMA busy_timeout=5000; PRAGMA secure_delete=ON;');
  db.exec(`CREATE TABLE IF NOT EXISTS meta(k TEXT PRIMARY KEY, v TEXT NOT NULL);
    CREATE TABLE IF NOT EXISTS turns(id TEXT PRIMARY KEY, created INTEGER NOT NULL, flagged INTEGER NOT NULL, body BLOB NOT NULL);
    CREATE INDEX IF NOT EXISTS turns_created ON turns(created DESC);
    CREATE TABLE IF NOT EXISTS facts(id TEXT PRIMARY KEY, owner TEXT NOT NULL, created INTEGER NOT NULL, updated INTEGER NOT NULL, body BLOB NOT NULL);`);
  const q = (s) => db.prepare(s);

  const seal = (value, aad) => {
    const nonce = randomBytes(12);
    const c = createCipheriv('aes-256-gcm', key, nonce);
    c.setAAD(Buffer.from(aad));
    return Buffer.concat([nonce, c.update(value), c.final(), c.getAuthTag()]);
  };
  const open = (value, aad) => {
    const b = Buffer.from(value);
    const c = createDecipheriv('aes-256-gcm', key, b.subarray(0, 12));
    c.setAAD(Buffer.from(aad));
    c.setAuthTag(b.subarray(-16));
    return Buffer.concat([c.update(b.subarray(12, -16)), c.final()]);
  };

  function retentionDays() {
    const r = q("SELECT v FROM meta WHERE k='retention_days'").get();
    return r ? Number(r.v) : DEFAULT_RETENTION_DAYS;
  }
  function setRetentionDays(days) {
    if (!Number.isInteger(days) || days < 1 || days > MAX_RETENTION_DAYS) throw new Error('bad retention');
    q("INSERT INTO meta(k,v) VALUES('retention_days',?) ON CONFLICT(k) DO UPDATE SET v=excluded.v").run(String(days));
    purge();
  }
  function purge() {
    const cutoff = now() - retentionDays() * DAY;
    return Number(q('DELETE FROM turns WHERE created<?').run(cutoff).changes);
  }

  function add({ friend, child, reply, mood, flagged, replaced, fallback, category }) {
    const id = randomUUID();
    const body = seal(Buffer.from(JSON.stringify({ friend, child, reply, mood, flagged: !!flagged, replaced: !!replaced, fallback: !!fallback, category: typeof category === 'string' ? category : undefined })), id);
    q('INSERT INTO turns(id,created,flagged,body) VALUES(?,?,?,?)').run(id, now(), flagged || replaced || category ? 1 : 0, body);
    return id;
  }

  function list({ since = 0, limit = 100, flaggedOnly = false } = {}) {
    purge();
    const n = Math.min(Math.max(1, limit | 0), 200);
    const rows = q(`SELECT id,created,body FROM turns WHERE created>? ${flaggedOnly ? 'AND flagged=1' : ''} ORDER BY created DESC, rowid DESC LIMIT ?`).all(Number(since) || 0, n);
    return rows.map((r) => ({ id: r.id, created: r.created, ...JSON.parse(open(r.body, r.id).toString()) }));
  }

  function remove(id) {
    return Number(q('DELETE FROM turns WHERE id=?').run(id).changes) > 0;
  }

  // What Friend knows. `owner` is one child's watch; a fact's key and words are sealed like a turn. Kept until a parent
  // forgets them. Every parent change moves `forgets` on, so a fact still being worked out can not bring back what was just deleted.
  let forgets = 0;
  const factRow = (r) => ({ id: r.id, created: r.created, updated: r.updated, ...JSON.parse(open(r.body, r.id).toString()) });
  const sealFact = (id, key, text) => seal(Buffer.from(JSON.stringify({ key, text })), id);

  /** Newest first; every child's when no owner is named. */
  function facts(owner) {
    const rows = owner === undefined
      ? q('SELECT * FROM facts ORDER BY created DESC, rowid DESC').all()
      : q('SELECT * FROM facts WHERE owner=? ORDER BY created DESC, rowid DESC').all(owner);
    return rows.map(factRow);
  }
  /** Keeps a fact, in place of an older one with the same key. Past `max`, the one not told for longest goes. */
  function keepFact(owner, { key: k, text }, max) {
    const had = facts(owner).find((f) => f.key === k || f.text.toLowerCase() === text.toLowerCase());
    if (had) q('UPDATE facts SET updated=?,body=? WHERE id=?').run(now(), sealFact(had.id, k, text), had.id);
    else {
      const id = randomUUID();
      q('INSERT INTO facts(id,owner,created,updated,body) VALUES(?,?,?,?,?)').run(id, owner, now(), now(), sealFact(id, k, text));
    }
    q('DELETE FROM facts WHERE owner=? AND id NOT IN (SELECT id FROM facts WHERE owner=? ORDER BY updated DESC, rowid DESC LIMIT ?)').run(owner, owner, max);
  }
  function editFact(id, text) {
    const r = q('SELECT * FROM facts WHERE id=?').get(id);
    if (!r) return null;
    forgets++;
    q('UPDATE facts SET updated=?,body=? WHERE id=?').run(now(), sealFact(id, factRow(r).key, text), id);
    return factRow(q('SELECT * FROM facts WHERE id=?').get(id));
  }
  function forgetFact(id) {
    forgets++;
    return Number(q('DELETE FROM facts WHERE id=?').run(id).changes) > 0;
  }
  function forgetAllFacts() {
    forgets++;
    return Number(q('DELETE FROM facts').run().changes);
  }

  return { add, list, remove, facts, keepFact, editFact, forgetFact, forgetAllFacts, forgets: () => forgets, purge, retentionDays, setRetentionDays, close: () => db.close() };
}
