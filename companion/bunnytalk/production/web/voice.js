// Friend voice switch in Settings. Parents only; chats are saved for them.
export function initVoice({$, api, json, status}) {
  const sw = $('voice'), note = $('voice-state');
  let on = false;
  const paint = (text = '') => { sw.setAttribute('aria-checked', String(on)); note.textContent = text; };
  async function show() {
    try {
      const v = await (await api('voice')).json();
      on = !!v.enabled; sw.disabled = !v.configured;
      paint(v.configured ? 'Chats are saved for you under Friend chats.' : 'Friend voice is not set up on the server.');
    } catch (e) { sw.disabled = true; paint(''); }
  }
  sw.onclick = async () => {
    sw.disabled = true;
    try { on = !!(await (await api('voice', json('PUT', {enabled: !on}))).json()).enabled; paint('Chats are saved for you under Friend chats.'); }
    catch (e) { status(e.message); }
    sw.disabled = false;
  };
  return {show};
}
