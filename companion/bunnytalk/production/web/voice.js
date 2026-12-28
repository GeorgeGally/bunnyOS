// Friend voice switch in Settings. Parents only; chats are saved for them.
export function initVoice({$, api, json, status}) {
  const sw = $('voice'), note = $('voice-state'), box = $('voice-names');
  const fields = [0, 1, 2].map(i => $('voice-name-' + i));
  const fill = names => fields.forEach((f, i) => { f.value = (names || [])[i] || ''; });
  let on = false;
  const paint = (text = '') => { sw.setAttribute('aria-checked', String(on)); note.textContent = text; };
  async function show() {
    try {
      const v = await (await api('voice')).json();
      on = !!v.enabled; sw.disabled = !v.configured;
      box.hidden = !v.configured; fill(v.names);
      paint(v.configured ? 'Chats are saved for you under Friend chats.' : 'Friend voice is not set up on the server.');
    } catch (e) { sw.disabled = true; paint(''); }
  }
  sw.onclick = async () => {
    sw.disabled = true;
    try { on = !!(await (await api('voice', json('PUT', {enabled: !on}))).json()).enabled; paint('Chats are saved for you under Friend chats.'); }
    catch (e) { status(e.message); }
    sw.disabled = false;
  };
  // Names are typed by a parent only; the watch greets with them and sends them with each question, so Friend knows them.
  const saveNames = async () => {
    try {
      const r = await (await api('voice', json('PUT', {names: fields.map(f => f.value.trim()).filter(Boolean)}))).json();
      fill(r.names);
    } catch (e) { status(e.message); }
  };
  fields.forEach(f => { f.onchange = saveNames; });
  return {show};
}

// The grown-up's number the Friend says to a child who is lost or asks for it. Typed by a parent only; the gateway keeps it.
export function initContact({$, api, json, status, armed}) {
  const form = $('contact'), name = $('contact-name'), number = $('contact-number'), remove = $('contact-remove');
  const paint = c => { name.value = c?.name || ''; number.value = c?.number || ''; remove.hidden = !c; mark(false); };
  const mark = bad => { for (const f of [name, number]) bad ? f.setAttribute('aria-invalid', 'true') : f.removeAttribute('aria-invalid'); };
  const failed = e => status(e.offline ? 'No connection' : 'Could not save');
  async function show() {
    form.hidden = true;
    try { paint((await (await api('friend-contact')).json()).contact); form.hidden = false; } catch { clear(); }
  }
  /** Signed out: the number does not stay in the page. */
  function clear() { form.hidden = true; paint(null); }
  form.onsubmit = async e => {
    e.preventDefault();
    try { paint((await (await api('friend-contact', json('PUT', {name: name.value, number: number.value}))).json()).contact); status('Saved'); }
    catch (x) { if (x.message !== 'invalid_contact') return failed(x); mark(true); status('Enter a name and a full phone number'); }
  };
  armed(remove, async () => {
    try { await api('friend-contact', {method: 'DELETE'}); paint(null); status('Removed'); } catch (x) { failed(x); }
  });
  return {show, clear};
}
