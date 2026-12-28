// Songs for the watch. A parent adds songs the family owns from this phone or computer; the server checks each one is
// really audio and the watch fetches them on Wi-Fi while charging, or straight away after Send now.
const TYPES = {mp3: 'audio/mpeg', m4a: 'audio/mp4', mp4: 'audio/mp4', aac: 'audio/aac', wav: 'audio/wav', ogg: 'audio/ogg', oga: 'audio/ogg'};
// What a proxy's own answer means when it carries no code of ours.
const BY_STATUS = {401: 'unauthorized', 413: 'song_too_large', 415: 'unsupported_audio', 507: 'library_full'};
// Trying the same file again cannot help with these: Try again picks another one.
const WRONG_FILE = ['invalid_audio', 'song_unreadable', 'song_too_long', 'unsupported_audio', 'song_too_large'];
const SIGNED_OUT = 'This phone is signed out. Connect it again with an invitation.';
const OFFLINE = 'No connection. Check the internet, then try again.';
const CHANGE_MS = 20000;
/** One plain line for a failed upload. The numbers come from the library as it is now. */
export function failure(code, lib, size = 0) {
  if (code === 'too_many_songs' || code === 'library_full') {
    if (!lib) return 'The music library is full. Delete a song, then try again.';
    const used = lib.songs.length + ' of ' + lib.limits.songs + ' songs and ' + mb(lib.used) + ' of ' + mb(lib.limits.bytes) + ' used';
    if (lib.songs.length >= lib.limits.songs || lib.used >= lib.limits.bytes) return 'The music library is full: ' + used + '. Delete a song, then try again.';
    return code === 'too_many_songs' ? 'There is room for this song now.' : 'Not enough room for this song: ' + used + '. Delete a song, then try again.';
  }
  const most = mb(lib?.limits.songBytes || 25 * 1048576);
  return {
    invalid_audio: 'This file is not a song the watch can play.',
    song_unreadable: 'This file is damaged or incomplete.',
    song_too_long: 'This file is too long. A song can be up to 20 minutes.',
    unsupported_audio: 'This kind of file does not work. Use mp3, m4a, aac, wav or ogg.',
    song_too_large: 'This file is too big' + (size ? ' (' + mb(size) + ')' : '') + '. A song can be up to ' + most + '.',
    rate_limit: 'Too many songs today. Try again tomorrow.',
    decoder_busy: 'Another song is still being added. Try again in a minute.',
    unauthorized: SIGNED_OUT,
    offline: OFFLINE,
  }[code] || 'Could not add this song.';
}
export const typeOf = name => TYPES[String(name).split('.').pop().toLowerCase()] || null;
export const mb = n => n <= 0 ? '0 MB' : n >= 1024 * 1048576 ? +(n / 1073741824).toFixed(1) + ' GB' : n < 1024 * 1024 ? Math.max(1, Math.round(n / 1024)) + ' KB' : (n / 1048576).toFixed(n < 10 * 1048576 ? 1 : 0) + ' MB';
const len = ms => { const s = Math.round(ms / 1000); return Math.floor(s / 60) + ':' + String(s % 60).padStart(2, '0'); };

export function initMusic({$, api, upload, json, status, mk, ico}) {
  const box = $('music');
  let replacing = null, lib = null, adding = [], editing = null, busy = false, running = false;
  const change = (path, opts) => api(path, {...opts, signal: AbortSignal.timeout(CHANGE_MS)});
  const why = (x, other) => x.status === 401 ? SIGNED_OUT : x.offline ? 'No connection' : other;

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
        try { await change('music/' + s.id, json('PATCH', {title: t.value, artist: a.value})); editing = null; await load(); }
        catch (x) { status(why(x, 'Could not rename the song')); }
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
      try { await change('music/' + s.id, {method: 'DELETE'}); }
      // Already gone, deleted on the other parent's phone: the fresh list shows it.
      catch (x) { if (x.status !== 404) { status(why(x, 'Could not delete the song')); return; } }
      await load();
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

  function addingRow(a, input) {
    const p = mk('article', 'song adding' + (a.code ? ' failed' : '')), note = mk('p', 'sub', a.code ? failure(a.code, lib, a.file.size) : 'Adding…');
    p.append(mk('b', null, a.name), note);
    if (!a.code) return p;
    note.setAttribute('role', 'alert');
    const acts = mk('div', 'song-acts'), cancel = mk('button', 'pill quiet', 'Cancel'), again = mk('button', 'pill', 'Try again');
    const drop = () => { adding = adding.filter(x => x !== a); };
    cancel.setAttribute('aria-label', 'Cancel ' + a.name); again.setAttribute('aria-label', 'Try again: ' + a.name);
    cancel.onclick = () => { drop(); render(); };
    again.onclick = () => {
      if (WRONG_FILE.includes(a.code)) { replacing = a; input.click(); return; }
      a.code = ''; a.started = false; render(); void addFiles([]);
    };
    acts.append(cancel, again); p.append(acts);
    return p;
  }

  function render() {
    const kids = [meter()];
    const add = mk('label', 'primary music-add'), input = mk('input');
    input.type = 'file'; input.multiple = true; input.accept = '.mp3,.m4a,.aac,.wav,.ogg,audio/mpeg,audio/mp4,audio/aac,audio/wav,audio/ogg'; input.id = 'music-file'; input.className = 'sr';
    input.onchange = () => { const files = [...input.files]; input.value = ''; if (files.length && replacing) adding = adding.filter(x => x !== replacing); replacing = null; void addFiles(files); };
    input.oncancel = () => { replacing = null; };
    add.append(input, ico('i-add', 24), mk('span', null, 'Add songs'));
    kids.push(add);
    if (adding.length) {
      const list = mk('div', 'music-adding');
      for (const a of adding) list.append(addingRow(a, input));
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
    for (const f of files) adding.push({file: f, name: f.name, code: '', started: false});
    render();
    if (running) return;
    running = true;
    // One at a time, in order; songs picked meanwhile join the end. A failed song keeps its row until the parent answers it.
    for (let a; (a = adding.find(x => !x.code && !x.started));) {
      a.started = true;
      a.code = await add(a);
      if (!a.code) adding = adding.filter(x => x !== a);
      render();
      await load();
    }
    running = false;
  }

  /** Sends one song; the reason it failed, or '' when it is in. */
  async function add(a) {
    const type = typeOf(a.name) || (Object.values(TYPES).includes(a.file.type) ? a.file.type : null);
    if (!type) return 'unsupported_audio';
    if (a.file.size > (lib?.limits.songBytes || 25 * 1048576)) return 'song_too_large';
    // Nothing is sent to a library known to be full.
    if (lib && lib.songs.length >= lib.limits.songs) { await load(); if (lib.songs.length >= lib.limits.songs) return 'too_many_songs'; }
    for (let tries = 0; ; tries++) {
      try { await upload('music', type, a.name, a.file); return ''; }
      catch (x) {
        // One song is decoded at a time on the server: wait and try again.
        if (x.message === 'decoder_busy' && tries < 6) { await new Promise(r => setTimeout(r, 3000)); continue; }
        if (/^http_/.test(x.message)) return BY_STATUS[x.status] || (x.offline ? 'offline' : 'failed');
        return x.message || 'failed';
      }
    }
  }

  async function sendNow() {
    try { const r = await (await change('music/send', {method: 'POST'})).json(); status(r.pushed ? 'Sent. The watch fetches the songs on Wi-Fi.' : 'The watch gets them next time it charges on Wi-Fi.'); }
    catch (x) { status(x.message === 'no_watch_push' ? 'The watch gets them next time it charges on Wi-Fi.' : x.message === 'rate_limit' ? 'Sent a moment ago. Give the watch a minute.' : why(x, 'Could not reach the watch')); }
  }

  function failedLoad(e) {
    const again = mk('button', 'primary music-retry', 'Try again');
    again.onclick = () => { loading(); void load(); };
    box.replaceChildren(mk('p', 'empty-note', why(e, 'Could not load the songs')), again);
  }
  const loading = () => box.replaceChildren(mk('p', 'empty-note', 'Loading…'));

  async function load() {
    try { lib = await (await api('music')).json(); }
    catch (e) { if (!lib) { failedLoad(e); return; } }
    render();
  }

  return {
    show() { if (lib) render(); else loading(); void load(); },
    hide() { editing = null; },
  };
}
