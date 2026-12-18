// Step goals in Settings: how many steps in a day earn the watch's bronze, silver and gold badge.
export const MIN_GOAL = 500, MAX_GOAL = 50000;

/** The three typed values as goals, or the reason they cannot be saved. */
export function readGoals(values) {
  const n = values.map(v => (/^\d{1,6}$/.test(v.trim()) ? Number(v.trim()) : NaN));
  if (n.some(x => !Number.isInteger(x) || x < MIN_GOAL || x > MAX_GOAL)) return {error: 'Use whole numbers from 500 to 50,000.'};
  if (!(n[0] < n[1] && n[1] < n[2])) return {error: 'Each badge needs more steps than the one before.'};
  return {goals: {bronze: n[0], silver: n[1], gold: n[2]}};
}

export function initSteps({$, api, json, status}) {
  const fields = ['bronze', 'silver', 'gold'].map(k => $('goal-' + k)), note = $('goals-state');
  const fill = g => { fields[0].value = g.bronze; fields[1].value = g.silver; fields[2].value = g.gold; };
  const say = text => { note.textContent = text; note.hidden = !text; fields.forEach(f => f.setAttribute('aria-invalid', String(!!text))); };
  async function show() {
    try { fill(await (await api('steps')).json()); say(''); fields.forEach(f => { f.disabled = false; }); }
    catch (e) { fields.forEach(f => { f.disabled = true; }); }
  }
  const save = async () => {
    const r = readGoals(fields.map(f => f.value));
    if (r.error) { status(''); say(r.error); return; }
    say('');
    try { fill(await (await api('steps', json('PUT', r.goals))).json()); status('Step goals saved'); }
    catch (e) { status(e.message); }
  };
  fields.forEach(f => { f.onchange = save; });
  $('step-goals').onsubmit = e => { e.preventDefault(); void save(); };
  return {show};
}
