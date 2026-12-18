// A small map: OpenStreetMap raster tiles the browser loads itself, a pin for the watch, its accuracy circle, the day's trail and,
// when the phone shares it, a dot for the parent. Drag, pinch or the buttons move it. No library, no key. A tile request names
// only a square of the world grid, never a position. Tiles are kept only by the browser's own cache.
const TILE = 256, MIN_Z = 3, MAX_Z = 17, MOST_Z = 19, NEAR_Z = 13, HALF_W = 240, HALF_H = 130;
const rad = x => x * Math.PI / 180;

/** Web Mercator: pixels from the north-west corner of the world at zoom z. */
export function project({lat, lon}, z) {
  const n = TILE * 2 ** z, s = Math.sin(rad(Math.max(-85.0511, Math.min(85.0511, lat))));
  return {x: (lon + 180) / 360 * n, y: (0.5 - Math.log((1 + s) / (1 - s)) / (4 * Math.PI)) * n};
}

/**
 * Everything to draw, in pixels from the middle of the map. Zooms out until the accuracy circle fits, and to fit the parent
 * too while they are near; a parent further away is left off, so the streets around the watch stay readable.
 */
export function plan(watch, me) {
  const radius = z => watch.accuracy / (40075016.686 * Math.cos(rad(watch.lat)) / (TILE * 2 ** z));
  let z = MAX_Z; while (z > 3 && radius(z) > 80) z--;
  let mid = project(watch, z), near = false;
  if (me) for (let k = z; k >= NEAR_Z && !near; k--) {
    const a = project(watch, k), b = project(me, k);
    if (Math.abs(a.x - b.x) / 2 <= 105 && Math.abs(a.y - b.y) / 2 <= 50) { near = true; z = k; mid = {x: (a.x + b.x) / 2, y: (a.y + b.y) / 2}; }
  }
  const off = p => { const q = project(p, z); return {x: Math.round(q.x - mid.x), y: Math.round(q.y - mid.y)}; };
  const n = 2 ** z, tiles = [];
  for (let ty = Math.floor((mid.y - HALF_H) / TILE); ty * TILE < mid.y + HALF_H; ty++) {
    if (ty < 0 || ty >= n) continue;
    for (let tx = Math.floor((mid.x - HALF_W) / TILE); tx * TILE < mid.x + HALF_W; tx++)
      tiles.push({z, x: ((tx % n) + n) % n, y: ty, left: Math.round(tx * TILE - mid.x), top: Math.round(ty * TILE - mid.y)});
  }
  return {z, tiles, watch: off(watch), me: near ? off(me) : null, radius: Math.round(radius(z))};
}

/** The position under a point of the world at zoom z, the other way round from project(). */
export function unproject({x, y}, z) {
  const n = TILE * 2 ** z;
  return {lon: x / n * 360 - 180, lat: Math.atan(Math.sinh(Math.PI * (1 - 2 * y / n))) * 180 / Math.PI};
}
/** The closest zoom that shows every point, and the middle of them. */
export function fit(points, halfW = 130, halfH = 110) {
  for (let z = MAX_Z; ; z--) {
    const p = points.map(a => project(a, z)), xs = p.map(a => a.x), ys = p.map(a => a.y);
    const [l, r, t, b] = [Math.min(...xs), Math.max(...xs), Math.min(...ys), Math.max(...ys)];
    if (z <= MIN_Z || (r - l <= halfW * 2 && b - t <= halfH * 2)) return {z, mid: unproject({x: (l + r) / 2, y: (t + b) / 2}, z)};
  }
}
// A position this rough says which part of town, not which street: it would only scribble over the trail.
const ROUGH = 200, GAP_MS = 25 * 60000;
/** The trail in pieces: {points, known}. Where the watch recorded nothing for a while the way between is not known. */
export function pieces(points) {
  const good = points.filter(p => p.accuracy <= ROUGH), out = [];
  let run = [];
  for (const p of good) {
    const last = run.at(-1);
    if (last && p.at - last.at > GAP_MS) { out.push({known: true, points: run}, {known: false, points: [last, p]}); run = []; }
    run.push(p);
  }
  if (run.length) out.push({known: true, points: run});
  return out;
}

const NS = 'http://www.w3.org/2000/svg';
/** A map that stays: show() draws what changed and leaves the view alone once a parent has moved it, until reset. */
export function createMap({mk, face, ico}) {
  const box = mk('div', 'map'), mid = mk('div', 'map-mid'), tiles = mk('div', 'map-tiles'), svg = document.createElementNS(NS, 'svg');
  const circle = mk('i', 'map-circle'), dot = mk('i', 'map-me'), pin = mk('span', 'map-pin'), time = mk('span', 'map-time');
  pin.append(face('child', 'md')); svg.setAttribute('class', 'map-trail');
  mid.setAttribute('role', 'img'); mid.append(tiles, svg, circle, dot, pin, time);
  const credit = mk('a', 'map-credit', '© OpenStreetMap');
  credit.href = 'https://www.openstreetmap.org/copyright'; credit.target = '_blank'; credit.rel = 'noopener';
  const control = (label, icon, run) => { const b = mk('button', 'map-btn'); b.type = 'button'; b.setAttribute('aria-label', label); b.append(ico(icon, 24)); b.onclick = run; return b; };
  const back = control('Back to the watch', 'i-target', () => { moved = false; home(); draw(); });
  const zooms = mk('div', 'map-zoom');
  zooms.append(back, control('Zoom in', 'i-plus', () => zoom(1)), control('Zoom out', 'i-minus', () => zoom(-1)));
  box.append(mid, credit, zooms);

  let data = {watch: null, me: null, trail: []}, z = MAX_Z, at = null, moved = false, frame = 0, picked = null, key = '';
  const loaded = new Map(), fingers = new Map();
  let start = null;

  function home() {
    if (data.watch) { const p = plan(data.watch, data.me); z = p.z; const w = project(data.watch, z); at = unproject({x: w.x - p.watch.x, y: w.y - p.watch.y}, z); }
    else if (data.trail.length) ({z, mid: at} = fit(data.trail));
  }
  function zoom(by) { const next = Math.max(MIN_Z, Math.min(MOST_Z, z + by)); if (next === z) return; z = next; moved = true; picked = null; draw(); }

  function draw() {
    if (!at) return;
    const m = project(at, z), n = 2 ** z, halfW = Math.max(240, box.clientWidth / 2), halfH = Math.max(170, box.clientHeight / 2);
    const off = p => { const q = project(p, z); return {x: Math.round(q.x - m.x), y: Math.round(q.y - m.y)}; };
    const put = (e, p) => { e.hidden = !p; if (p) { e.style.left = p.x + 'px'; e.style.top = p.y + 'px'; } };
    const want = new Set();
    for (let ty = Math.max(0, Math.floor((m.y - halfH) / TILE)); ty < n && ty * TILE < m.y + halfH; ty++)
      for (let tx = Math.floor((m.x - halfW) / TILE); tx * TILE < m.x + halfW; tx++) {
        const id = z + '/' + tx + '/' + ty; want.add(id);
        let img = loaded.get(id);
        if (!img) {
          img = mk('img'); img.alt = ''; img.decoding = 'async'; img.draggable = false;
          // The page sends no referrer; the tile servers refuse requests without one, so these say which site asks, and no more.
          img.referrerPolicy = 'strict-origin';
          img.onerror = () => { img.style.visibility = 'hidden'; };
          img.src = `https://tile.openstreetmap.org/${z}/${((tx % n) + n) % n}/${ty}.png`;
          loaded.set(id, img); tiles.append(img);
        }
        put(img, {x: Math.round(tx * TILE - m.x), y: Math.round(ty * TILE - m.y)});
      }
    for (const [id, img] of loaded) if (!want.has(id)) { img.remove(); loaded.delete(id); }

    svg.replaceChildren(...pieces(data.trail).flatMap(({known, points}) => {
      const line = points.map(p => { const o = off(p); return o.x + ',' + o.y; }).join(' ');
      return (known ? ['edge', 'line'] : ['gap']).map(cls => { const e = document.createElementNS(NS, 'polyline'); e.setAttribute('class', cls); e.setAttribute('points', points.length > 1 ? line : line + ' ' + line); return e; });
    }));
    put(circle, data.watch && off(data.watch)); put(pin, data.watch && off(data.watch)); put(dot, data.me && off(data.me)); put(time, picked && off(picked));
    if (data.watch) circle.style.width = circle.style.height = Math.round(data.watch.accuracy / (40075016.686 * Math.cos(rad(data.watch.lat)) / (TILE * 2 ** z))) * 2 + 'px';
    if (picked) time.textContent = new Date(picked.at).toLocaleTimeString([], {hour: 'numeric', minute: '2-digit'});
    back.hidden = !moved;
    mid.setAttribute('aria-label', 'Map with ' + [data.watch && 'the watch', data.trail.length && 'its trail', data.me && 'you'].filter(Boolean).join(', '));
  }
  const soon = () => { if (!frame) frame = requestAnimationFrame(() => { frame = 0; draw(); }); };

  const spread = () => { const [a, b] = [...fingers.values()]; return Math.hypot(a.x - b.x, a.y - b.y); };
  box.addEventListener('pointerdown', e => {
    if (!at || e.target.closest('a,button')) return;
    fingers.set(e.pointerId, {x: e.clientX, y: e.clientY}); box.setPointerCapture(e.pointerId);
    start = {x: e.clientX, y: e.clientY, mid: project(at, z), tap: fingers.size === 1, spread: fingers.size === 2 ? spread() : 0};
  });
  box.addEventListener('pointermove', e => {
    const f = fingers.get(e.pointerId); if (!f || !start) return;
    f.x = e.clientX; f.y = e.clientY;
    if (fingers.size === 2) { const s = spread(), r = s / start.spread; if (r > 1.5 || r < 0.67) { start.spread = s; zoom(r > 1 ? 1 : -1); } return; }
    const dx = e.clientX - start.x, dy = e.clientY - start.y;
    if (start.tap && Math.hypot(dx, dy) < 8) return;
    start.tap = false; moved = true; at = unproject({x: start.mid.x - dx, y: start.mid.y - dy}, z); soon();
  });
  const lift = e => {
    if (!fingers.delete(e.pointerId) || !start) return;
    if (start.tap && e.type === 'pointerup') tap(e);
    // The finger that stays goes on from here.
    const rest = [...fingers.values()][0]; start = rest ? {...rest, mid: project(at, z), tap: false, spread: 0} : null;
  };
  box.addEventListener('pointerup', lift); box.addEventListener('pointercancel', lift); box.addEventListener('lostpointercapture', lift);
  /** A tap on the trail says when that was. */
  function tap(e) {
    const r = box.getBoundingClientRect(), m = project(at, z), x = e.clientX - r.left - r.width / 2, y = e.clientY - r.top - r.height / 2;
    let best = null, near = 28;
    for (const p of data.trail) { if (p.accuracy > ROUGH) continue; const q = project(p, z), d = Math.hypot(q.x - m.x - x, q.y - m.y - y); if (d < near) { near = d; best = p; } }
    picked = best; draw();
  }
  new ResizeObserver(() => { if (at) soon(); }).observe(box);

  return {
    el: box,
    get busy() { return fingers.size > 0; },
    /** watch: the last known place or null; trail: the day's positions; view: changes when another day is shown. */
    show({watch, me, trail = [], view = ''}) {
      const next = JSON.stringify([watch && [watch.lat, watch.lon, watch.accuracy], me, trail.length, trail[0]?.at, trail.at(-1)?.at, view]);
      if (next === key) return;
      if (view !== data.view) { moved = false; picked = null; }
      key = next; data = {watch, me, trail, view};
      if (!moved) home();
      draw();
    },
  };
}
