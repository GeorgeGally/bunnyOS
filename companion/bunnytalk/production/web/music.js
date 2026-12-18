// Songs for the watch. A parent adds songs the family owns from this phone or computer; the server checks each one is
// really audio and the watch fetches them on Wi-Fi while charging, or straight away after Send now.
const TYPES = {mp3: 'audio/mpeg', m4a: 'audio/mp4', mp4: 'audio/mp4', aac: 'audio/aac', wav: 'audio/wav', ogg: 'audio/ogg', oga: 'audio/ogg'};
const ERRORS = {
  invalid_audio: 'Not a song the watch can play',
  unsupported_audio: 'Use mp3, m4a, aac, wav or ogg',
  song_too_large: 'Bigger than 25 MB',
  too_many_songs: 'The watch holds 40 songs',
  library_full: 'Not enough room left on the watch',
  rate_limit: 'Too many songs today. Try again tomorrow.',
};
export const typeOf = name => TYPES[String(name).split('.').pop().toLowerCase()] || null;
export const mb = n => n <= 0 ? '0 MB' : n < 1024 * 1024 ? Math.max(1, Math.round(n / 1024)) + ' KB' : (n / 1048576).toFixed(n < 10 * 1048576 ? 1 : 0) + ' MB';
const len = ms => { const s = Math.round(ms / 1000); return Math.floor(s / 60) + ':' + String(s % 60).padStart(2, '0'); };

export function initMusic({$, api, json, status, mk, ico}) {
  const box = $('music');
  let lib = null, shown = false, adding = [], editing = null, busy = false;

  function meter() {
    const w = mk('div', 'music-meter'), bar = mk('div', 'music-bar'), fill = mk('i');
    const used = lib ? lib.used : 0, max = lib ? lib.limits.bytes : 1;
    fill.style.width = Math.min(100, used / max * 100).toFixed(1) + '%';
    bar.append(fill);
    bar.setAttribute('role', 'meter'); bar.setAttribute('aria-valuemin', '0'); bar.setAttribute('aria-valuemax', String(max)); bar.setAttribute('aria-valuenow', String(used));
    bar.setAttribute('aria-label', 'Music space used on the watch');
    w.append(bar, mk('p', 'sub', lib ? lib.songs.length + ' of ' + lib.limits.songs + ' songs · ' + mb(used) + ' of ' + mb(max) : ''));
    return w;
  }

  function row(s) {
    const r = mk('article', 'song');
    if (editing === s.id) {
      const f = mk('form', 'song-edit'), t = mk('input'), a = mk('input'), acts = mk('div', 'song-acts');
      t.value = s.title; t.maxLength = 80; t.required = true; t.setAttribute('aria-label', 'Title'); t.autocomplete = 'off';
      a.value = s.artist; a.maxLength = 80; a.placeholder = 'Artist'; a.setAttribute('aria-label', 'Artist'); a.autocomplete = 'off';
      const save = mk('button', 'pill', 'Save'), cancel = mk('button', 'pill quiet', 'Cancel');
      cancel.type = 'button'; cancel.onclick = () => { editing = null; render(); };
      f.onsubmit = async e => {
        e.preventDefault(); if (busy) return; busy = true;
        try { await api('music/' + s.id, json('PATCH', {title: t.value, artist: a.value})); editing = null; await load(); }
        catch (x) { status(x.offline ? 'No connection' : 'Could not rename the song'); }
        busy = false;
      };
      acts.append(cancel, save); f.append(t, a, acts); r.append(f);
      queueMicrotask(() => t.focus());
      return r;
    }
    const name = mk('button', 'song-name'), del = mk('button', 'del');
    name.append(mk('b', null, s.title), mk('span', 'sub', [s.artist, len(s.durationMs), mb(s.size)].filter(Boolean).join(' · ')));
    name.setAttribute('aria-label', 'Rename ' + s.title);
    name.onclick = () => { editing = s.id; render(); };
    del.setAttribute('aria-label', 'Delete ' + s.title); del.append(ico('i-trash', 22));
    armDelete(del, async () => {
      try { await api('music/' + s.id, {method: 'DELETE'}); await load(); }
      catch (x) { status(x.offline ? 'No connection' : 'Could not delete the song'); }
    });
    r.append(name, del);
    return r;
  }
  // Two taps to delete, like devices in Settings.
  function armDelete(btn, run) {
    let t = 0;
    btn.onclick = () => {
      if (btn.classList.contains('armed')) { clearTimeout(t); btn.classList.remove('armed'); run(); return; }
      btn.classList.add('armed'); status('Tap again to delete'); clearTimeout(t); t = setTimeout(() => btn.classList.remove('armed'), 3500);
    };
  }

  function render() {
    const kids = [meter()];
    const add = mk('label', 'primary music-add'), input = mk('input');
    input.type = 'file'; input.multiple = true; input.accept = '.mp3,.m4a,.aac,.wav,.ogg,audio/mpeg,audio/mp4,audio/aac,audio/wav,audio/ogg'; input.id = 'music-file'; input.className = 'sr';
    input.onchange = () => { const files = [...input.files]; input.value = ''; void addFiles(files); };
    add.append(input, ico('i-add', 24), mk('span', null, 'Add songs'));
    kids.push(add);
    if (adding.length) {
      const list = mk('div', 'music-adding');
      for (const a of adding) { const p = mk('article', 'song adding' + (a.error ? ' failed' : '')); p.append(mk('b', null, a.name), mk('span', 'sub', a.error || 'Adding…')); list.append(p); }
      kids.push(list);
    }
    const songs = mk('div', 'music-list');
    if (lib && lib.songs.length) songs.append(...lib.songs.map(row));
    else if (lib) songs.append(mk('p', 'empty-note', 'No songs on the watch yet'));
    kids.push(songs);
    if (lib && lib.songs.length) {
      const send = mk('button', 'secondary music-send', 'Send to the watch now');
      send.onclick = sendNow;
      kids.push(send);
    }
    kids.push(mk('p', 'music-rights', 'Only add songs your family owns.'));
    box.replaceChildren(...kids);
  }

  async function addFiles(files) {
    for (const f of files) adding.push({file: f, name: f.name, error: ''});
    render();
    for (const a of adding.filter(x => !x.error && !x.done && !x.started)) {
      a.started = true;
      const type = typeOf(a.name) || (Object.values(TYPES).includes(a.file.type) ? a.file.type : null);
      if (!type) { a.error = ERRORS.unsupported_audio; render(); continue; }
      if (a.file.size > (lib?.limits.songBytes || 25 * 1048576)) { a.error = ERRORS.song_too_large; render(); continue; }
      for (let tries = 0; ; tries++) {
        try {
          await api('music', {method: 'POST', headers: {'Content-Type': type, 'X-File-Name': encodeURIComponent(a.name)}, body: a.file});
          a.done = true; break;
        } catch (x) {
          // One song is decoded at a time on the server: wait and try again.
          if (x.message === 'decoder_busy' && tries < 6) { await new Promise(r => setTimeout(r, 3000)); continue; }
          a.error = ERRORS[x.message] || (x.offline ? 'No connection' : 'Could not add this song'); break;
        }
      }
      if (a.done) { adding = adding.filter(x => x !== a); await load(); } else render();
    }
    // Failed rows stay a little while so the parent can read why.
    setTimeout(() => { adding = adding.filter(x => !x.error); if (shown) render(); }, 8000);
  }

  async function sendNow() {
    try { const r = await (await api('music/send', {method: 'POST'})).json(); status(r.pushed ? 'Sent. The watch fetches the songs on Wi-Fi.' : 'The watch gets them next time it charges on Wi-Fi.'); }
    catch (x) { status(x.message === 'no_watch_push' ? 'The watch gets them next time it charges on Wi-Fi.' : x.message === 'rate_limit' ? 'Sent a moment ago. Give the watch a minute.' : x.offline ? 'No connection' : 'Could not reach the watch'); }
  }

  async function load() {
    try { lib = await (await api('music')).json(); render(); }
    catch (e) { if (!lib) box.replaceChildren(mk('p', 'empty-note', e.offline ? 'No connection' : 'Could not load the songs')); }
  }

  return {
    show() { shown = true; if (lib) render(); void load(); },
    hide() { shown = false; editing = null; },
  };
}
