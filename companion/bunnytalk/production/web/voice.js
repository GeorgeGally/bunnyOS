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
