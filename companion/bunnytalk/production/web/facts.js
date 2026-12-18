// What Friend knows: the small things the child has told the Friend, on their own page. A parent searches, corrects and
// removes them here, and can have the Friend learn from the chats that are already stored.
const MAX_CHARS = 90, POLL_MS = 2000, MAX_PEOPLE = 6;
const GROUPS = [['family', 'Family and friends'], ['pets', 'Pets'], ['food', 'Food'], ['hobbies', 'Hobbies'], ['toys', 'Toys'], ['places', 'Places'], ['birthdays', 'Birthdays'], ['school', 'School'], ['feelings', 'Feelings'], ['other', 'Everything else']];
const LEARN = 'Learn from past chats', OTHERS = '*';
const personName = p => p.replace(/(^|[ -])\p{L}/gu, x => x.toUpperCase());

export function initFacts({$, api, json, status, mk, ico, armed}) {
  const body = $('facts-body'), none = $('facts-none'), box = $('facts'), people = $('facts-people'), search = $('facts-search');
  const learn = $('facts-learn'), learnText = learn.querySelector('b'), forget = $('facts-forget'), sheet = $('forget-sheet');
  let facts = [], learning = null, loaded = false, editing = null, person = null, busy = false, turn = 0, timer = 0, open = false, drawn = '';

  const groupOf = f => GROUPS.some(([id]) => id === f.category) ? f.category : 'other';

  function row(f) {
    const r = mk('article', 'fact');
    if (editing === f.id) {
      const form = mk('form', 'song-edit'), t = mk('textarea'), acts = mk('div', 'song-acts');
      t.value = f.text; t.maxLength = MAX_CHARS; t.required = true; t.rows = 2; t.setAttribute('aria-label', 'What Friend knows');
      const save = mk('button', 'pill', 'Save'), cancel = mk('button', 'pill quiet', 'Cancel');
      const close = () => { editing = null; render(); };
      cancel.type = 'button'; cancel.onclick = close;
      t.onkeydown = e => { if (e.key === 'Escape') close(); if (e.key === 'Enter') { e.preventDefault(); form.requestSubmit(); } };
      form.onsubmit = async e => {
        e.preventDefault(); if (busy) return; busy = true;
        try { await api('friend-facts/' + f.id, json('PUT', {text: t.value})); editing = null; await show(); }
        catch (x) { status(x.message === 'private_fact' ? 'Friend can\u2019t keep private details like addresses, full names or numbers' : x.offline ? 'No connection' : 'Could not save'); }
        busy = false;
      };
      acts.append(cancel, save); form.append(t, acts); r.append(form);
      queueMicrotask(() => t.focus());
      return r;
    }
    const text = mk('button', 'fact-text'), del = mk('button', 'del');
    text.append(mk('span', null, f.text), ico('i-edit', 20));
    text.setAttribute('aria-label', 'Edit: ' + f.text);
    text.onclick = () => { editing = f.id; render(); };
    del.setAttribute('aria-label', 'Delete: ' + f.text); del.append(ico('i-trash', 22));
    armed(del, async () => {
      try { await api('friend-facts/' + f.id, {method: 'DELETE'}); } catch (x) { if (x.message !== 'not_found') return status(x.offline ? 'No connection' : 'Could not delete'); }
      await show();
    });
    r.append(text, del);
    return r;
  }

  /** Everybody the facts are about, the child first and then by how much is known; the rest share one button. */
  function counted() {
    const n = new Map();
    for (const f of facts) n.set(f.about, (n.get(f.about) || 0) + 1);
    const all = [...n].sort((a, b) => (b[0] === 'child') - (a[0] === 'child') || b[1] - a[1] || a[0].localeCompare(b[0]));
    if (all.length <= MAX_PEOPLE) return {shown: all, rest: new Set()};
    const rest = all.splice(MAX_PEOPLE - 1);
    return {shown: [...all, [OTHERS, rest.reduce((s, [, c]) => s + c, 0)]], rest: new Set(rest.map(([p]) => p))};
  }

  function render() {
    const {shown, rest} = counted(), order = shown.map(([p]) => p);
    if (person && !order.includes(person)) person = null;
    const pill = (key, label, count) => {
      const b = mk('button', null, label); b.append(' ', mk('span', null, count));
      b.setAttribute('aria-pressed', String(person === key)); b.onclick = () => { person = key; render(); };
      return b;
    };
    people.hidden = shown.length < 2;
    people.replaceChildren(pill(null, 'All', facts.length), ...shown.map(([p, n]) => pill(p, p === OTHERS ? 'Others' : personName(p), n)));
    $('facts-tools').hidden = forget.hidden = !facts.length;

    const words = search.value.toLowerCase().split(/\s+/).filter(Boolean), rank = f => { const i = order.indexOf(f.about); return i < 0 ? order.length : i; };
    const label = new Map(GROUPS), hit = f => { const t = [f.text, f.about, label.get(groupOf(f))].join(' ').toLowerCase(); return words.every(w => t.includes(w)); };
    const rows = facts.filter(f => f.id === editing || ((!person || (person === OTHERS ? rest.has(f.about) : f.about === person)) && hit(f)));
    const out = [];
    for (const [id, name] of GROUPS) {
      const mine = rows.filter(f => groupOf(f) === id).sort((a, b) => rank(a) - rank(b) || a.about.localeCompare(b.about) || b.created - a.created);
      if (!mine.length) continue;
      const g = mk('section', 'fact-group'), h = mk('h3', null, name), list = mk('div', 'fact-rows');
      h.append(' ', mk('span', null, mine.length)); list.append(...mine.map(row)); g.append(h, list); out.push(g);
    }
    if (!out.length) out.push(mk('p', 'empty-note', facts.length ? 'No matches' : 'Nothing yet'));
    box.replaceChildren(...out);
  }

  function renderLearn() {
    const on = !!learning?.running;
    learn.disabled = on;
    learnText.textContent = on ? 'Learning\u2026 ' + (learning.total ? Math.round(learning.done / learning.total * 100) + '%' : '') : LEARN;
  }
  function finished(l) {
    status(l.found ? 'Friend learned ' + l.found + (l.found === 1 ? ' new thing' : ' new things') : l.failed ? 'Could not read every chat. Try again later.' : 'Nothing new in past chats');
  }

  async function show() {
    open = true; clearTimeout(timer);
    const n = ++turn;
    try {
      const got = await (await api('friend-facts')).json();
      if (n !== turn) return;
      const was = learning?.running;
      facts = got.facts; learning = got.learning; loaded = true;
      none.hidden = true; body.hidden = false;
      // Only a real change redraws, so a refresh never takes away words being typed or a button about to be tapped again.
      const sig = JSON.stringify(facts), form = !!box.querySelector('textarea');
      if (editing && !facts.some(f => f.id === editing)) editing = null;
      if (!(editing && form) && (form || sig !== drawn)) { drawn = sig; render(); }
      renderLearn();
      if (was && !learning?.running && learning) finished(learning);
    } catch (x) {
      if (n !== turn) return;
      if (loaded && learning?.running) { timer = setTimeout(show, POLL_MS * 2); return; } // a blink while learning
      // not connected, or no answer: never an old list that may be wrong
      reset();
      none.textContent = x.message === 'friend_chats_unavailable' ? 'Your Friend is not connected' : x.offline ? 'No connection' : 'Could not load';
      none.hidden = false;
    }
    if (open && learning?.running) timer = setTimeout(show, POLL_MS);
  }
  function hide() { open = false; clearTimeout(timer); turn++; editing = null; drawn = ''; if (sheet.open) sheet.close(); }
  function reset() { facts = []; learning = null; loaded = false; editing = null; drawn = ''; box.replaceChildren(); people.replaceChildren(); body.hidden = true; }
  function clear() { hide(); reset(); person = null; search.value = ''; none.hidden = true; }

  search.oninput = () => { editing = null; render(); };
  search.onkeydown = e => { if (e.key === 'Enter') search.blur(); };
  learn.onclick = async () => {
    learn.disabled = true;
    try { learning = (await (await api('friend-facts/learn', {method: 'POST'})).json()).learning; }
    catch (x) { status(x.offline ? 'No connection' : 'Could not start'); renderLearn(); return; }
    renderLearn();
    if (learning && !learning.running) finished(learning);
    if (open) await show();
  };

  forget.onclick = () => { $('forget-title').textContent = facts.length === 1 ? 'Forget the one thing Friend knows?' : 'Forget all ' + facts.length + ' things?'; sheet.showModal(); $('forget-title').focus({preventScroll: true}); };
  $('forget-no').onclick = () => sheet.close();
  sheet.addEventListener('click', e => { if (e.target === sheet) sheet.close(); });
  $('forget-yes').onclick = async () => {
    sheet.close();
    try { await api('friend-facts', {method: 'DELETE'}); search.value = ''; person = null; status('Friend has forgotten everything'); }
    catch (x) { status(x.offline ? 'No connection' : 'Could not forget'); }
    await show();
  };
  return {show, hide, clear};
}
