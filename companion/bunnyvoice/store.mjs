import { DatabaseSync } from 'node:sqlite';
import { randomBytes, randomUUID, createCipheriv, createDecipheriv } from 'node:crypto';
import { sameFact } from './memory.mjs';

const DAY = 86400000;
export const DEFAULT_RETENTION_DAYS = 90;
export const MAX_RETENTION_DAYS = 365;

/**
 * Encrypted conversation copy for the parent. Each turn's content is AES-256-GCM
 * sealed with the row id as AAD. Only id, time and two bits are plaintext columns:
 * flagged, and whether facts were already learned from the turn.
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
  if (!q('PRAGMA table_info(turns)').all().some((c) => c.name === 'learned')) db.exec('ALTER TABLE turns ADD COLUMN learned INTEGER NOT NULL DEFAULT 0');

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

  function add({ owner, friend, child, reply, mood, flagged, replaced, fallback, category }) {
    const id = randomUUID();
    const body = seal(Buffer.from(JSON.stringify({ owner, friend, child, reply, mood, flagged: !!flagged, replaced: !!replaced, fallback: !!fallback, category: typeof category === 'string' ? category : undefined })), id);
    q('INSERT INTO turns(id,created,flagged,body) VALUES(?,?,?,?)').run(id, now(), flagged || replaced || category ? 1 : 0, body);
    return id;
  }

  function list({ since = 0, limit = 100, flaggedOnly = false } = {}) {
    purge();
    const n = Math.min(Math.max(1, limit | 0), 200);
    const rows = q(`SELECT id,created,body FROM turns WHERE created>? ${flaggedOnly ? 'AND flagged=1' : ''} ORDER BY created DESC, rowid DESC LIMIT ?`).all(Number(since) || 0, n);
    return rows.map((r) => {
      const { owner, ...turn } = JSON.parse(open(r.body, r.id).toString());
      return { id: r.id, created: r.created, ...turn };
    });
  }

  // Learning from stored turns. Flagged and replaced ones are never learned from. `row` is the place to go on from.
  const UNLEARNED = 'FROM turns WHERE learned=0 AND flagged=0';
  const unlearnedCount = () => { purge(); return Number(q(`SELECT COUNT(*) AS n ${UNLEARNED}`).get().n); };
  function unlearned(after, limit) {
    return q(`SELECT rowid AS row,id,created,body ${UNLEARNED} AND rowid>? ORDER BY rowid LIMIT ?`).all(after, limit)
      .map((r) => ({ row: r.row, id: r.id, created: r.created, ...JSON.parse(open(r.body, r.id).toString()) }));
  }
  function setLearned(ids) {
    const set = q('UPDATE turns SET learned=1 WHERE id=?');
    for (const id of ids) set.run(id);
  }

  function remove(id) {
    return Number(q('DELETE FROM turns WHERE id=?').run(id).changes) > 0;
  }

  // What Friend knows. `owner` is one child's watch; a fact's key and words are sealed like a turn. Kept until a parent
  // forgets them. Every parent change moves `forgets` on, so a fact still being worked out can not bring back what was just deleted.
  let forgets = 0;
  const factRow = (r) => ({ id: r.id, created: r.created, updated: r.updated, ...JSON.parse(open(r.body, r.id).toString()) });
  const sealFact = (id, { key: k, text, category, about }) => seal(Buffer.from(JSON.stringify({ key: k, text, category, about })), id);

  /** Newest first; every child's when no owner is named. */
  function facts(owner) {
    const rows = owner === undefined
      ? q('SELECT * FROM facts ORDER BY created DESC, rowid DESC').all()
      : q('SELECT * FROM facts WHERE owner=? ORDER BY created DESC, rowid DESC').all(owner);
    return rows.map(factRow);
  }
  /**
   * Keeps a fact, in place of an older telling of the same thing. Past `max`, the one not told for longest goes.
   * `at` is when it was said: something told or corrected since then stands. True when the list gained a fact.
   */
  function keepFact(owner, fact, max, at = now()) {
    const same = sameFact(facts(owner), fact), had = same?.fact;
    if (had) {
      if (had.updated <= at) q('UPDATE facts SET updated=?,body=? WHERE id=?').run(at, sealFact(had.id, same.richer ? had : fact), had.id);
      return false;
    }
    const id = randomUUID();
    q('INSERT INTO facts(id,owner,created,updated,body) VALUES(?,?,?,?,?)').run(id, owner, at, at, sealFact(id, fact));
    q('DELETE FROM facts WHERE owner=? AND id NOT IN (SELECT id FROM facts WHERE owner=? ORDER BY updated DESC, rowid DESC LIMIT ?)').run(owner, owner, max);
    return !!q('SELECT 1 FROM facts WHERE id=?').get(id);
  }
  function editFact(id, text) {
    const r = q('SELECT * FROM facts WHERE id=?').get(id);
    if (!r) return null;
    forgets++;
    q('UPDATE facts SET updated=?,body=? WHERE id=?').run(now(), sealFact(id, { ...factRow(r), text }), id);
    return factRow(q('SELECT * FROM facts WHERE id=?').get(id));
  }
  /** The fact that is now gone, or null. */
  function forgetFact(id) {
    const r = q('SELECT * FROM facts WHERE id=?').get(id);
    if (!r) return null;
    forgets++;
    q('DELETE FROM facts WHERE id=?').run(id);
    return { owner: r.owner, ...factRow(r) };
  }
  /** Also lets every stored chat be learned from again, for a parent who wants to start over. */
  function forgetAllFacts() {
    forgets++;
    q('UPDATE turns SET learned=0 WHERE learned=1').run();
    return Number(q('DELETE FROM facts').run().changes);
  }

  // The emergency contact a parent set, sealed like everything else. Only the parent API writes it; nothing a child says does.
  const CONTACT = 'emergency_contact';
  function contact() {
    const r = q('SELECT v FROM meta WHERE k=?').get(CONTACT);
    return r ? JSON.parse(open(Buffer.from(r.v, 'base64'), CONTACT).toString()) : null;
  }
  function setContact({ name, number }) {
    q('INSERT INTO meta(k,v) VALUES(?,?) ON CONFLICT(k) DO UPDATE SET v=excluded.v').run(CONTACT, seal(Buffer.from(JSON.stringify({ name, number })), CONTACT).toString('base64'));
  }
  const removeContact = () => Number(q('DELETE FROM meta WHERE k=?').run(CONTACT).changes) > 0;

  return { contact, setContact, removeContact, add, list, remove, unlearnedCount, unlearned, setLearned, facts, keepFact, editFact, forgetFact, forgetAllFacts, forgets: () => forgets, purge, retentionDays, setRetentionDays, close: () => db.close() };
}
