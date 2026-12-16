// Only static assets. Never cache messages, credentials or audio.
const CACHE='bunnytalk-pilot-v1';
const ASSETS=['/','/app.js','/style.css','/manifest.webmanifest','/icon.svg'];
self.addEventListener('install',e=>e.waitUntil(caches.open(CACHE).then(c=>c.addAll(ASSETS))));
self.addEventListener('activate',e=>e.waitUntil(caches.keys().then(keys=>Promise.all(keys.filter(k=>k.startsWith('bunnytalk-pilot-')&&k!==CACHE).map(k=>caches.delete(k))))));
self.addEventListener('fetch',e=>{const url=new URL(e.request.url);if(e.request.method==='GET'&&url.origin===location.origin&&ASSETS.includes(url.pathname))e.respondWith(fetch(e.request).catch(()=>caches.match(url.pathname)));});
