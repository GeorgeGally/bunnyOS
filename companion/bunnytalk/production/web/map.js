// A small still map: OpenStreetMap raster tiles the browser loads itself, a pin for the watch, its accuracy circle and, when
// the phone shares it, a dot for the parent. No library, no key. Tiles are kept only by the browser's own cache.
const TILE = 256, MAX_Z = 17, NEAR_Z = 13, HALF_W = 240, HALF_H = 130;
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

export function mapView({mk, face}, watch, me) {
  const p = plan(watch, me), box = mk('div', 'map'), mid = mk('div', 'map-mid'), tiles = mk('div', 'map-tiles');
  mid.setAttribute('role', 'img');
  mid.setAttribute('aria-label', p.me ? 'Map with the watch and you' : 'Map with the watch');
  const put = (e, {x, y}) => { e.style.left = x + 'px'; e.style.top = y + 'px'; return e; };
  for (const t of p.tiles) {
    const img = mk('img'); img.alt = ''; img.decoding = 'async'; img.draggable = false;
    // The page sends no referrer; the tile servers refuse requests without one, so these say which site asks, and no more.
    img.referrerPolicy = 'strict-origin';
    img.onerror = () => { img.style.visibility = 'hidden'; };
    img.src = `https://tile.openstreetmap.org/${t.z}/${t.x}/${t.y}.png`;
    tiles.append(put(img, {x: t.left, y: t.top}));
  }
  const circle = put(mk('i', 'map-circle'), p.watch); circle.style.width = circle.style.height = p.radius * 2 + 'px';
  const pin = put(mk('span', 'map-pin'), p.watch); pin.append(face('child', 'md'));
  mid.append(tiles, circle);
  if (p.me) mid.append(put(mk('i', 'map-me'), p.me));
  mid.append(pin);
  const credit = mk('a', 'map-credit', '© OpenStreetMap');
  credit.href = 'https://www.openstreetmap.org/copyright'; credit.target = '_blank'; credit.rel = 'noopener';
  box.append(mid, credit);
  return box;
}
