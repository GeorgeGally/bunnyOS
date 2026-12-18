// Where is she? Parents see a paired watch on a map, when it was last online and its battery; they locate it, ring it and stop it.
// With tracking on, the map also has the day's trail (track.js).
// Only map tiles come from outside the family server; the distance to the parent is worked out on this phone and stays there.
import {createMap} from '/map.js';
import {initTrack} from '/track.js';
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
// Why a locate brought nothing: the sentence on the card, and the short form in the list.
const MISSED = {
  expired: ['The watch did not answer. It may be off or have no Wi-Fi.', 'No answer'],
  timeout: ['The watch did not send its position. Try again.', 'No position'],
  off: ['Location is off on the watch', 'Location off'],
  permission: ['The watch does not let Bunny use location', 'Not allowed'],
  no_fix: ['The watch could not find its position. Try again.', 'No position'],
};
const missed = f => MISSED[f.state === 'failed' ? f.reason : f.state] || MISSED.no_fix;
const MISSED_FOR = 10 * 60000;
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

/**
 * Opens the watch's own pin, never "where I am". The web link drops a pin in Google Maps on any phone or computer; on Android
 * the phone's own map app gets a labelled geo: pin, with the web link behind it for a phone without one.
 */
export function mapLink({lat, lon}, android) {
  const p = lat + ',' + lon, web = 'https://www.google.com/maps/search/?api=1&query=' + encodeURIComponent(p);
  return android ? `intent:${p}?q=${p}(Bunny)#Intent;scheme=geo;S.browser_fallback_url=${encodeURIComponent(web)};end` : web;
}

export function initFind({$, api, json, status, mk, face, ico, armed}) {
  const box = $('find'), android = /Android/.test(navigator.userAgent);
  let watches = [], timer = 0, clock = 0, busy = false, shown = false, me = null;
  const maps = new Map();
  const track = initTrack({$, api, json, status, armed, mk, ico, changed: () => { if (shown) { render(); schedule(); } }, reload: () => void load()});
  const ringing = w => w.active && ['sent', 'ringing'].includes(w.active.state);
  const locating = w => w.locating && ['sent', 'locating'].includes(w.locating.state);
  const live = w => ringing(w) || locating(w);

  // "2 min ago" keeps itself right between refreshes.
  const since = (before, ms) => { const e = mk('span', null, before + ago(ms)); e.dataset.before = before; e.dataset.ago = ms; return e; };
  const tickAgo = () => { for (const e of box.querySelectorAll('[data-ago]')) e.textContent = e.dataset.before + ago(+e.dataset.ago); };

  function line(w) {
    const p = mk('p', 'sub');
    p.append(w.lastSeen ? since('Online ', w.lastSeen) : 'Not online yet');
    if (w.battery != null) p.append(' · ' + w.battery + '%' + (w.charging ? ' charging' : ''));
    return p;
  }
  function stateText(w) {
    if (ringing(w)) return w.active.state === 'ringing' ? 'Ringing' : 'Waiting for the watch';
    if (locating(w)) return '';
    const last = w.recent?.[0];
    if (!last || !last.ended) return '';
    if (last.kind === 'locate') return last.state === 'located' || Date.now() - last.ended > MISSED_FOR ? '' : missed(last)[0];
    const by = last.state === 'stopped' && last.endedBy ? ' by ' + (who[last.endedBy] || 'a parent') : '';
    return (OUTCOME[last.state] || '') + by + ' · ' + at(last.ended);
  }
  function near(l) {
    if (!me) return '';
    const {m, dir} = distance(me, l);
    return m < Math.max(25, l.accuracy) ? 'Very close to you' : far(m) + ' ' + dir + ' of you';
  }
  /** The map is kept between refreshes and only drawn again when something on it moved. */
  function mapOf(w) {
    if (!maps.has(w.id)) maps.set(w.id, createMap({mk, face, ico}));
    const m = maps.get(w.id), today = track.today(w);
    // On an earlier day the map shows that day, not where the watch is now.
    m.show({watch: today ? w.location : null, me: today ? me : null, trail: track.trail(w), view: track.view(w)});
    return m.el;
  }
  function place(w) {
    const l = w.location, loc = mk('div', 'find-loc'), text = mk('div', 'find-where'), today = track.today(w);
    const some = today && l || track.trail(w).length;
    if (some) loc.append(mapOf(w));
    if (track.shows()) loc.append(track.picker(w));
    if (today && l) {
      const meta = mk('p', 'sub');
      meta.append(since('Last seen ', l.at), ' · Your GPS');
      const open = mk('a', 'pill', 'Open in Maps');
      open.href = mapLink(l, android);
      if (!android) { open.target = '_blank'; open.rel = 'noopener'; }
      text.append(mk('p', 'find-near', near(l)), meta, open);
      loc.append(text);
    }
    return loc;
  }
  function button(w, action, cls, text) {
    const b = mk('button', cls + ' find-btn', text);
    b.dataset.key = w.id + (action === 'locate' ? ':locate' : ':ring');
    b.onclick = () => act(w, action);
    return b;
  }

  function card(w, i) {
    const c = mk('article', 'find-card'), top = mk('div', 'find-top'), g = mk('div', 'grow');
    g.append(mk('b', null, watches.length > 1 ? 'Watch ' + (i + 1) : 'Watch'), line(w));
    top.append(face('child', 'lg'), g);
    c.append(top);
    const state = mk('p', 'find-state' + (ringing(w) ? ' on' : ''), stateText(w));
    state.setAttribute('role', 'status');
    const locate = button(w, 'locate', 'primary', locating(w) ? 'Locating…' : 'Locate');
    if (locating(w)) locate.setAttribute('aria-disabled', 'true');
    const acts = mk('div', 'find-acts');
    acts.append(locate, button(w, ringing(w) ? 'stop' : 'ring', 'secondary', ringing(w) ? 'Stop' : 'Ring'));
    c.append(acts, state);
    const note = track.notice(w);
    if (note) { const p = mk('p', 'find-note' + (note.offline ? ' offline' : ''), note.text); p.setAttribute('role', 'status'); c.append(p); }
    if (w.location || track.shows()) c.append(place(w));
    if (!w.location && !locating(w) && !note) c.append(mk('p', 'find-none', 'No location yet. Tap Locate.'));

    // Every ring and locate, by either parent.
    const past = (w.recent || []).filter(r => r.ended);
    if (past.length) {
      const list = mk('ul', 'find-log');
      for (const r of past) {
        const li = mk('li'), loc = r.kind === 'locate';
        const end = !loc ? (r.state === 'expired' ? 'No answer' : OUTCOME[r.state] || r.state) : r.state === 'located' ? 'Located' : missed(r)[1];
        li.append(mk('span', null, (who[r.by] || 'Parent') + (loc ? ' · Locate · ' : ' · Ring · ') + at(r.created)), mk('span', 'sub', end));
        list.append(li);
      }
      c.append(list);
    }
    return c;
  }

  function render() {
    if ([...maps.values()].some(m => m.busy)) return; // not under a finger that is moving the map
    if (!watches.length) { track.hide(); box.replaceChildren(mk('p', 'empty-note', 'No watch paired yet')); return; }
    const focused = box.contains(document.activeElement) ? document.activeElement.dataset.key : null;
    box.replaceChildren(...watches.map(card));
    if (focused) [...box.querySelectorAll('button')].find(b => b.dataset.key === focused)?.focus({preventScroll: true});
  }

  /** Where this phone is, for the dot and the distance. Without it the map simply shows the watch. */
  function findMe() {
    navigator.geolocation?.getCurrentPosition(p => { me = {lat: p.coords.latitude, lon: p.coords.longitude}; if (shown) render(); },
      () => {}, {enableHighAccuracy: true, timeout: 15000, maximumAge: 30000});
  }
  /** On opening the page: only when the phone already allows it, so nothing is asked before a tap on Locate. */
  async function findMeQuietly() {
    try { if ((await navigator.permissions.query({name: 'geolocation'})).state === 'granted') findMe(); } catch {}
  }

  async function load() {
    try {
      watches = (await (await api('find')).json()).watches || [];
      if (watches.length) try { await track.load(watches); } catch {}
      render();
    }
    catch (e) { if (!watches.length) box.replaceChildren(mk('p', 'empty-note', e.offline ? 'No connection' : 'Could not load the watch')); }
    schedule();
  }
  // While the page is visible: quickly while a ring or a locate is open, twice a minute while tracking is on; otherwise on open and resume.
  function schedule() {
    clearTimeout(timer); clearInterval(clock);
    if (!shown || document.hidden) return;
    clock = setInterval(tickAgo, 15000);
    if (watches.some(live)) timer = setTimeout(load, watches.some(locating) ? 2000 : 3000);
    else if (track.on) timer = setTimeout(load, 30000);
  }

  async function act(w, action) {
    if (busy || (action === 'locate' && locating(w))) return;
    busy = true;
    if (action === 'locate') findMe();
    try {
      const r = await (await api('find', json('POST', {action, device: w.id}))).json();
      if (r.pushed === false) status(action === 'ring' ? 'Notifications are off on the watch. It rings when it next comes online.' : 'Notifications are off on the watch, so it may not answer');
      await load();
    } catch (e) { status(e.message === 'rate_limit' ? 'Too many tries. Try again in a few minutes.' : e.offline ? 'No connection' : 'Could not reach the watch'); }
    busy = false;
  }

  document.addEventListener('visibilitychange', () => { if (shown && !document.hidden) void load(); else schedule(); });
  return {
    show() { shown = true; void load(); void findMeQuietly(); },
    hide() { shown = false; clearTimeout(timer); clearInterval(clock); },
    forget() { watches = []; maps.clear(); track.forget(); box.replaceChildren(); },
  };
}
