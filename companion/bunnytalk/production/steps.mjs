// Step goals. A parent sets how many steps in a day earn the bronze, silver and gold badge on the watch;
// the watch reads them at sync and keeps working from its last copy while offline.
export const STEPS_KEY = 'step_goals';
export const DEFAULT_GOALS = Object.freeze({ bronze: 3000, silver: 6000, gold: 10000 });
export const MIN_GOAL = 500;
export const MAX_GOAL = 50000;

/** Three whole numbers in range, each tier above the one before. Null when the goals are not acceptable. */
export function cleanGoals(body) {
  if (!body || typeof body !== 'object' || Array.isArray(body)) return null;
  const { bronze, silver, gold } = body;
  for (const n of [bronze, silver, gold]) if (!Number.isInteger(n) || n < MIN_GOAL || n > MAX_GOAL) return null;
  if (!(bronze < silver && silver < gold)) return null;
  return { bronze, silver, gold };
}

export function createStepGoals({ q }) {
  /** The same answer for every device of the family; the defaults until a parent changes them. */
  function read() {
    const r = q('SELECT v FROM meta WHERE k=?').get(STEPS_KEY);
    if (!r) return { ...DEFAULT_GOALS };
    try { return cleanGoals(JSON.parse(Buffer.from(r.v).toString())) || { ...DEFAULT_GOALS }; } catch { return { ...DEFAULT_GOALS }; }
  }
  /** body: {bronze, silver, gold}. Returns a failure or null. */
  function write(body) {
    const goals = cleanGoals(body);
    if (!goals) return { status: 400, code: 'invalid_goals' };
    q('INSERT INTO meta VALUES(?,?) ON CONFLICT(k) DO UPDATE SET v=excluded.v').run(STEPS_KEY, Buffer.from(JSON.stringify(goals)));
    return null;
  }
  return { read, write };
}
