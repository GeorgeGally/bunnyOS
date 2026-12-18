// Find the watch. Parents ring a paired watch, stop it, and see when it was last online, its battery and where it last rang.
// Nothing here talks to anyone but the family server; "distance from me" is worked out on this phone.
const ago = ms => {
  const s = Math.max(0, Math.round((Date.now() - ms) / 1000));
  if (s < 60) return 'just now';
  if (s < 3600) return Math.floor(s / 60) + ' min ago';
  if (s < 86400) return Math.floor(s / 3600) + ' h ago';
  return new Date(ms).toLocaleDateString([], {day: 'numeric', month: 'short'});
};
const at = ms => {
  const d = new Date(ms), today = d.toDateString() === new Date().toDateString();
  const time = d.toLocaleTimeString([], {hour: 'numeric', minute: '2-digit'});
  return today ? time : d.toLocaleDateString([], {weekday: 'short'}) + ' ' + time;
};
const who = {'parent-a': 'Dad', 'parent-b': 'Mum', child: 'the watch'};
const OUTCOME = {found: 'Found', stopped: 'Stopped', timeout: 'No one tapped it', expired: 'The watch did not answer', failed: 'Could not ring'};
const DIRS = ['north', 'north-east', 'east', 'south-east', 'south', 'south-west', 'west', 'north-west'];

/** Metres and compass direction from (a) to (b). */
export function distance(a, b) {
  const R = 6371000, rad = x => x * Math.PI / 180;
  const dLat = rad(b.lat - a.lat), dLon = rad(b.lon - a.lon);
  const h = Math.sin(dLat / 2) ** 2 + Math.cos(rad(a.lat)) * Math.cos(rad(b.lat)) * Math.sin(dLon / 2) ** 2;
  const m = 2 * R * Math.asin(Math.min(1, Math.sqrt(h)));
  const y = Math.sin(dLon) * Math.cos(rad(b.lat)), x = Math.cos(rad(a.lat)) * Math.sin(rad(b.lat)) - Math.sin(rad(a.lat)) * Math.cos(rad(b.lat)) * Math.cos(dLon);
  const bearing = (Math.atan2(y, x) * 180 / Math.PI + 360) % 360;
  return {m, dir: DIRS[Math.round(bearing / 45) % 8]};
}
export const far = m => m < 1000 ? 'About ' + Math.max(5, Math.round(m / 5) * 5) + ' m' : 'About ' + (m / 1000).toFixed(m < 10000 ? 1 : 0) + ' km';

export function initFind({$, api, json, status, mk, ico, face, ios}) {
  const box = $('find');
  let watches = [], timer = 0, busy = false, shown = false, here = new Map();
  const live = w => w.active && ['sent', 'ringing'].includes(w.active.state);

  function line(w) {
    const bits = [];
    if (w.lastSeen) bits.push('Online ' + ago(w.lastSeen)); else bits.push('Not online yet');
    if (w.battery != null) bits.push(w.battery + '%' + (w.charging ? ' charging' : ''));
    return bits.join(' · ');
  }
  function stateText(w) {
    if (live(w)) return w.active.state === 'ringing' ? 'Ringing' : 'Waiting for the watch';
    const last = w.recent?.[0];
    if (!last || !last.ended) return '';
    const by = last.state === 'found' ? '' : last.state === 'stopped' && last.endedBy ? ' by ' + (who[last.endedBy] || 'a parent') : '';
    return (OUTCOME[last.state] || '') + by + ' · ' + at(last.ended);
  }

  function card(w, i) {
    const c = mk('article', 'find-card'), top = mk('div', 'find-top'), g = mk('div', 'grow');
    g.append(mk('b', null, watches.length > 1 ? 'Watch ' + (i + 1) : 'Watch'), mk('p', 'sub', line(w)));
    top.append(face('child', 'lg'), g);
    const state = mk('p', 'find-state' + (live(w) ? ' on' : ''), stateText(w));
    state.setAttribute('role', 'status');
    const ring = mk('button', live(w) ? 'secondary find-btn' : 'primary find-btn', live(w) ? 'Stop' : 'Ring');
    ring.dataset.watch = w.id;
    ring.onclick = () => act(w, live(w) ? 'stop' : 'ring');
    c.append(top, state, ring);

    const loc = mk('div', 'find-loc');
    if (w.location) {
      const l = w.location;
      const coords = mk('p', 'coords', l.lat.toFixed(5) + ', ' + l.lon.toFixed(5));
      const meta = mk('p', 'sub', 'Within ' + l.accuracy + ' m · ' + at(l.at));
      const near = mk('p', 'find-near', here.get(w.id) || '');
      const acts = mk('div', 'find-acts');
      const d = mk('button', 'pill', 'Distance from me');
      d.onclick = () => measure(w, near);
      const map = mk('a', 'pill', 'Open in Maps');
      map.href = ios ? 'maps:?q=' + l.lat + ',' + l.lon : 'geo:' + l.lat + ',' + l.lon + '?q=' + l.lat + ',' + l.lon;
      acts.append(d, map);
      loc.append(coords, meta, near, acts);
    } else {
      loc.append(mk('p', 'sub', w.locationOff ? 'Location is off on the watch' : 'Ring the watch to see where it is'));
    }
    c.append(loc);

    const past = (w.recent || []).filter(r => r.ended).slice(0, 5);
    if (past.length) {
      const list = mk('ul', 'find-log');
      for (const r of past) {
        const li = mk('li');
        li.append(mk('span', null, (who[r.by] || 'Parent') + ' · ' + at(r.created)), mk('span', 'sub', OUTCOME[r.state] || r.state));
        list.append(li);
      }
      c.append(list);
    }
    return c;
  }

  function render() {
    if (!watches.length) { box.replaceChildren(mk('p', 'empty-note', 'No watch paired yet')); return; }
    box.replaceChildren(...watches.map(card));
  }

  function measure(w, out) {
    if (!('geolocation' in navigator)) { status('This phone cannot share its location'); return; }
    out.textContent = 'Finding you…';
    navigator.geolocation.getCurrentPosition(p => {
      const {m, dir} = distance({lat: p.coords.latitude, lon: p.coords.longitude}, w.location);
      const text = m < Math.max(25, w.location.accuracy) ? 'Very close to you' : far(m) + ' ' + dir + ' of you';
      here.set(w.id, text); out.textContent = text;
    }, () => { out.textContent = ''; status('Location is off on this phone'); }, {enableHighAccuracy: true, timeout: 15000, maximumAge: 10000});
  }

  async function load() {
    try { watches = (await (await api('find')).json()).watches || []; render(); }
    catch (e) { if (!watches.length) box.replaceChildren(mk('p', 'empty-note', e.offline ? 'No connection' : 'Could not load the watch')); }
    schedule();
  }
  // Refresh quickly only while a ring is open and the page is visible; otherwise on open and resume.
  function schedule() {
    clearTimeout(timer);
    if (shown && !document.hidden && watches.some(live)) timer = setTimeout(load, 3000);
  }

  async function act(w, action) {
    if (busy) return; busy = true;
    try {
      const r = await (await api('find', json('POST', {action, device: w.id}))).json();
      if (action === 'ring' && r.pushed === false) status('Notifications are off on the watch. It rings when it next comes online.');
      await load();
    } catch (e) { status(e.message === 'rate_limit' ? 'Too many rings. Try again in a few minutes.' : e.offline ? 'No connection' : 'Could not reach the watch'); }
    busy = false;
  }

  document.addEventListener('visibilitychange', () => { if (shown && !document.hidden) void load(); else schedule(); });
  return {
    show() { shown = true; void load(); },
    hide() { shown = false; clearTimeout(timer); },
  };
}
