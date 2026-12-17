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
    CREATE INDEX IF NOT EXISTS turns_created ON turns(created DESC);`);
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

  return { add, list, remove, purge, retentionDays, setRetentionDays, close: () => db.close() };
}
