// Location tracking for parents: the switches, the day's trail, and why a place may be old. The map itself is map.js.
const DAY = 86400000;
const clock = ms => new Date(ms).toLocaleTimeString([], {hour: 'numeric', minute: '2-digit'});
const midnight = (back = 0) => { const d = new Date(); d.setHours(0, 0, 0, 0); d.setDate(d.getDate() - back); return d.getTime(); };
const PAUSED = {
  not_worn: 'The watch is not being worn. Tracking goes on when it is.',
  low_battery: 'Watch battery under 10%. Tracking goes on after charging.',
  permission: 'The watch does not let Bunny use location all the time. Open Bunny on the watch and tap Allow.',
  location_off: 'Location is off on the watch',
  no_fix: 'The watch cannot find its position right now. This is the last known place.',
};

/** When the watch went quiet, as a parent reads it. */
export function since(ms) {
  const day = new Date(ms).toDateString() === new Date().toDateString();
  return clock(ms) + (day ? '' : ' on ' + new Date(ms).toLocaleDateString([], {weekday: 'long'}));
}
/** {text, offline} to show above the map, or null when the place is current. */
export function notice(track, w, now = Date.now()) {
  if (!track?.enabled) return null;
  const s = track.watches.find(x => x.id === w.id);
  if (!w.lastSeen || now - w.lastSeen > track.offlineAfterMs)
    return {offline: true, text: w.lastSeen ? `Offline since ${since(w.lastSeen)}: showing the last known place. The trail uploads when it reconnects.` : 'The watch has not been online yet'};
  if (!s?.state) return {offline: false, text: 'Waiting for the watch to start'};
  return PAUSED[s.state] ? {offline: false, text: PAUSED[s.state]} : null;
}

export function initTrack({$, api, json, status, armed, mk, ico, changed, reload}) {
  let track = null, saving = 0;
  const trails = new Map(), days = new Map();
  const back = w => days.get(w.id) || 0;

  function paint() {
    $('track').hidden = !track;
    if (!track) return;
    $('track-on').setAttribute('aria-checked', String(track.enabled));
    $('track-precise').setAttribute('aria-checked', String(track.precise));
    $('track-precise-row').hidden = !track.enabled;
    $('track-clear').hidden = !track.history && !track.enabled;
  }
  async function save(change) {
    const mine = ++saving;
    // The switch moves at once and goes back if the server says no.
    if (track) { track = {...track, ...change}; paint(); }
    try { const t = await (await api('track', json('PUT', change))).json(); if (mine === saving) track = t; }
    catch (e) { status(e.offline ? 'No connection' : 'Could not save'); if (mine === saving) try { track = await (await api('track')).json(); } catch {} }
    paint(); changed();
  }
  $('track-on').onclick = () => track && void save({enabled: !track.enabled});
  $('track-precise').onclick = () => track && void save({precise: !track.precise});
  armed($('track-clear'), async () => {
    try { track = await (await api('track', {method: 'DELETE'})).json(); trails.clear(); paint(); status('Location history cleared'); reload(); }
    catch (e) { status(e.offline ? 'No connection' : 'Could not clear it'); }
  }, 'Tap again to clear');

  async function loadTrail(w) {
    const n = back(w), from = midnight(n), to = n ? midnight(n - 1) : from + DAY + 3600000;
    const points = (await (await api(`track/trail?device=${w.id}&from=${from}&to=${Math.min(to, from + 25 * 3600000)}`)).json()).points;
    if (back(w) === n) trails.set(w.id, {n, points});
  }
  return {
    get on() { return !!track?.enabled; },
    /** Settings and the shown day of every watch. An error leaves what was there. */
    async load(watches) {
      const mine = saving, t = await (await api('track')).json();
      if (mine === saving) track = t;
      paint();
      if (track.enabled || track.history) await Promise.all(watches.map(loadTrail));
    },
    hide() { $('track').hidden = true; },
    forget() { track = null; trails.clear(); days.clear(); paint(); },
    notice: w => notice(track, w),
    shows: () => !!track && (track.enabled || track.history),
    today: w => !back(w),
    view: w => String(midnight(back(w))),
    trail: w => { const t = trails.get(w.id); return t && t.n === back(w) ? t.points : []; },
    /** Earlier, the day, later. */
    picker(w) {
      const n = back(w), row = mk('div', 'track-day'), t = trails.get(w.id), known = t && t.n === n;
      const name = n === 0 ? 'Today' : n === 1 ? 'Yesterday' : new Date(midnight(n)).toLocaleDateString([], {weekday: 'short', day: 'numeric', month: 'short'});
      const step = (label, icon, by, off) => {
        const b = mk('button', 'track-day-btn'); b.type = 'button'; b.setAttribute('aria-label', label); b.append(ico(icon, 26)); b.disabled = off; b.dataset.key = w.id + ':' + label;
        b.onclick = async () => { days.set(w.id, back(w) + by); changed(); try { await loadTrail(w); } catch (e) { status(e.offline ? 'No connection' : 'Could not load that day'); } changed(); };
        return b;
      };
      const mid = mk('div', 'track-day-name'); mid.setAttribute('aria-live', 'polite'); mid.append(mk('b', null, name));
      if (known && !t.points.length) mid.append(mk('span', 'sub', 'No trail'));
      row.append(step('Day before', 'i-left', 1, n >= (track?.keepDays ?? 14) - 1), mid, step('Day after', 'i-right', -1, n === 0));
      return row;
    },
  };
}
