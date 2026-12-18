// What Friend knows: the small things the child has told the Friend. A parent reads, corrects and removes them here.
const FIRST = 6, MAX_CHARS = 90;
export function initFacts({$, api, json, status, mk, ico, armed}) {
  const panel = $('facts-panel'), box = $('facts'), forget = $('facts-forget');
  let facts = [], editing = null, all = false, busy = false, turn = 0;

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
        catch (x) { status(x.message === 'private_fact' ? 'Friend can\u2019t keep private details like names, places or numbers' : x.offline ? 'No connection' : 'Could not save'); }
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

  function render() {
    const rows = (all ? facts : facts.slice(0, FIRST)).map(row);
    if (!facts.length) rows.push(mk('p', 'empty-note', 'Nothing yet'));
    if (!all && facts.length > FIRST) {
      const more = mk('button', 'quiet', 'Show all ' + facts.length);
      more.onclick = () => { all = true; render(); };
      rows.push(more);
    }
    box.replaceChildren(...rows);
    forget.hidden = !facts.length;
  }

  async function show() {
    const n = ++turn;
    try {
      const got = (await (await api('friend-facts')).json()).facts;
      if (n !== turn) return;
      facts = got; panel.hidden = false; render();
    } catch (x) {
      if (n !== turn) return;
      // not connected, or no answer: never an old list that may be wrong
      clear();
    }
  }
  function clear() { turn++; facts = []; editing = null; all = false; box.replaceChildren(); panel.hidden = true; }

  armed(forget, async () => {
    try { await api('friend-facts', {method: 'DELETE'}); status('Friend has forgotten everything'); }
    catch (x) { status(x.offline ? 'No connection' : 'Could not forget'); }
    await show();
  }, 'Tap again to forget it all');
  return {show, clear};
}
