// The app shell only: never API responses, never cookies or tokens. Every successful load refreshes the
// cached copy, so an offline start shows the last deployed shell, not the one from the day the worker installed.
const CACHE='bunnytalk-family-shell-v18',PREFIX='bunnytalk-family-shell-',ASSETS=['/','/app/','/app.js','/voice.js','/steps.js','/facts.js','/find.js','/map.js','/track.js','/music.js','/games.js','/occasions.js','/style.css','/manifest.webmanifest','/icon-192.png','/icon-512.png','/apple-touch-icon.png','/favicon-32.png','/icon.svg'],WAIT_MS=4000;
self.addEventListener('install',e=>e.waitUntil(caches.open(CACHE).then(c=>c.addAll(ASSETS.map(a=>new Request(a,{cache:'reload'})))).then(()=>self.skipWaiting())));
self.addEventListener('activate',e=>e.waitUntil(caches.keys().then(keys=>Promise.all(keys.filter(k=>k.startsWith(PREFIX)&&k!==CACHE).map(k=>caches.delete(k)))).then(()=>self.clients.claim())));
// Network first. On no connection, or a connection that hangs, the cached copy answers; a page with nothing cached still gets the app page.
function shell(e,key){
  const cached=()=>caches.match(key).then(r=>r||(e.request.mode==='navigate'?caches.match('/app/'):undefined));
  return new Promise((resolve,reject)=>{
    const t=setTimeout(()=>cached().then(r=>{if(r)resolve(r);}),WAIT_MS);
    const net=fetch(e.request).then(r=>{clearTimeout(t);if(r.ok){const copy=r.clone();try{e.waitUntil(caches.open(CACHE).then(c=>c.put(key,copy)).catch(()=>{}));}catch{}}resolve(r);},
      err=>{clearTimeout(t);cached().then(r=>r?resolve(r):reject(err));});
    e.waitUntil(net.catch(()=>{}));
  });
}
self.addEventListener('fetch',e=>{const u=new URL(e.request.url);if(e.request.method==='GET'&&u.origin===self.location.origin&&ASSETS.includes(u.pathname))e.respondWith(shell(e,u.pathname));});
const noteId=x=>/^[a-f0-9-]{36}$/.test(x||'')?x:'';
self.addEventListener('push',e=>e.waitUntil((async()=>{let id='';try{id=noteId(e.data?.json()?.id);}catch{}await self.registration.showNotification('Bunny',{body:'New family voice note',icon:'/icon-192.png',tag:id?'note-'+id:'family-test',data:{id}});for(const c of await self.clients.matchAll({type:'window',includeUncontrolled:true}))c.postMessage({type:'bunnytalk-push',id});})()));
self.addEventListener('notificationclick',e=>{const id=noteId(e.notification.data?.id);e.notification.close();e.waitUntil((async()=>{const clients=await self.clients.matchAll({type:'window',includeUncontrolled:true});for(const c of clients)if(new URL(c.url).origin===self.location.origin){await c.focus();c.postMessage({type:'bunnytalk-open',id});return;}await self.clients.openWindow(id?'/app/?note='+id:'/app/');})());});
