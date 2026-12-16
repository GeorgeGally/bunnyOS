const $=id=>document.getElementById(id), apiBase='/api/v1/';
let me=null,epoch=0,busy=false,recording=null,draft=null,player=null,playerUrl=null,config=null,registration=null;
const status=s=>$('status').textContent=s;
const api=async(path,opts={})=>{
  const r=await fetch(apiBase+path,{credentials:'same-origin',cache:'no-store',...opts});
  if(!r.ok){let code='http_'+r.status;try{code=(await r.json()).error||code;}catch{}throw Object.assign(Error(code),{status:r.status});}
  return r;
};
const json=(method,body)=>({method,headers:{'Content-Type':'application/json'},body:JSON.stringify(body)});
const dbp=new Promise((resolve,reject)=>{const q=indexedDB.open('bunnytalk-family-v2',1);q.onupgradeneeded=()=>{q.result.createObjectStore('outbox',{keyPath:'id'});q.result.createObjectStore('received',{keyPath:'id'});q.result.createObjectStore('keys',{keyPath:'id'});};q.onsuccess=()=>resolve(q.result);q.onerror=()=>reject(q.error);});
async function db(store,mode,fn){const d=await dbp;return new Promise((resolve,reject)=>{const t=d.transaction(store,mode),r=fn(t.objectStore(store));t.oncomplete=()=>resolve(r.result);t.onabort=t.onerror=()=>reject(t.error);});}
const all=s=>db(s,'readonly',x=>x.getAll()),put=(s,x)=>db(s,'readwrite',o=>o.put(x)),del=(s,id)=>db(s,'readwrite',o=>o.delete(id));
const get=(s,id)=>db(s,'readonly',o=>o.get(id));
async function draftKey(device){let row=await get('keys',device);if(row)return row.key;const key=await crypto.subtle.generateKey({name:'AES-GCM',length:256},false,['encrypt','decrypt']);try{await db('keys','readwrite',o=>o.add({id:device,key}));return key;}catch(e){const existing=await get('keys',device);if(existing)return existing.key;throw e;}}
async function protect(blob,device,id){const key=await draftKey(device),iv=crypto.getRandomValues(new Uint8Array(12)),aad=new TextEncoder().encode(device+':'+id);return {iv,encrypted:await crypto.subtle.encrypt({name:'AES-GCM',iv,additionalData:aad},key,await blob.arrayBuffer())};}
async function unprotect(item){const row=await get('keys',item.device);if(!row)throw Error('Draft key missing');return new Blob([await crypto.subtle.decrypt({name:'AES-GCM',iv:item.iv,additionalData:new TextEncoder().encode(item.device+':'+item.id)},row.key,item.encrypted)],{type:item.type});}
async function purgeDevice(device){for(const s of ['outbox','received'])for(const x of await all(s))if(x.device===device)await del(s,x.id);await del('keys',device);}
async function purgeOld(active){for(const x of await all('outbox'))if(x.device!==active||Date.now()-x.created>86400000)await del('outbox',x.id);for(const x of await all('received'))if(x.device!==active||x.expires<Date.now())await del('received',x.id);for(const x of await all('keys'))if(x.id!==active)await del('keys',x.id);}
function stopPlayer(){if(player){player.pause();player.src='';player=null;}if(playerUrl){URL.revokeObjectURL(playerUrl);playerUrl=null;}}
function stopRecord(cancel=false){const r=recording;if(!r)return;r.cancel=r.cancel||cancel;clearInterval(r.timer);clearTimeout(r.limit);if(r.rec?.state==='recording'){try{r.rec.stop();}catch{r.cancel=true;r.stream?.getTracks().forEach(t=>t.stop());recording=null;}}else{r.cancel=true;r.stream?.getTracks().forEach(t=>t.stop());recording=null;}renderRecorder();}
function renderRecorder(){
  const live=!!recording; $('record').classList.toggle('recording',live);$('record').setAttribute('aria-label',live?'Stop recording':'Start recording');$('record').disabled=!!draft||!me;
  $('record-label').textContent=live?'Listening…':draft?'Ready to send':'A little message for the watch';
  $('duration').textContent=live?'Recording…':draft?Math.ceil(draft.duration/1000)+' sec · voice note':'Tap to record';
  $('draft').hidden=!draft;
}
function signedOut(){epoch++;me=null;stopRecord(true);stopPlayer();draft=null;$('notes').replaceChildren();$('queue').replaceChildren();$('family').hidden=true;$('settings-panel').hidden=true;$('settings').hidden=true;$('enroll').hidden=false;renderRecorder();}
function displayName(m){return ({'child':'Watch','parent-a':'Dad','parent-b':'Mum'})[m]||'Family';}
async function init(){
  const info=await(await api('me')).json();if(info.member==='child')throw Error('Parent device only');
  epoch++;me=info;$('identity').textContent='SIGNED IN AS '+info.label.toUpperCase();$('enroll').hidden=true;$('family').hidden=false;$('settings').hidden=false;renderRecorder();
  await purgeOld(info.id).catch(()=>{});await sync();void reconcilePush();
}
async function startRecording(){
  if(!me||draft||recording)return;stopPlayer();const e=epoch,r={cancel:false,stream:null,rec:null,parts:[],started:0};recording=r;renderRecorder();
  try{
    if(!navigator.mediaDevices?.getUserMedia||!window.MediaRecorder)throw Error('Recording unsupported in this browser');
    r.stream=await navigator.mediaDevices.getUserMedia({audio:{channelCount:1,echoCancellation:true}});
    if(r.cancel||recording!==r||e!==epoch||document.hidden){r.stream.getTracks().forEach(t=>t.stop());if(recording===r)recording=null;renderRecorder();return;}
    const preferred=['audio/mp4','audio/webm;codecs=opus','audio/webm','audio/ogg;codecs=opus'].find(t=>MediaRecorder.isTypeSupported(t));
    r.rec=preferred?new MediaRecorder(r.stream,{mimeType:preferred,audioBitsPerSecond:48000}):new MediaRecorder(r.stream);
    r.rec.ondataavailable=x=>{if(x.data.size)r.parts.push(x.data);};
    r.rec.onerror=()=>{r.cancel=true;stopRecord(true);status('Recording failed');};
    r.rec.onstop=()=>{
      clearInterval(r.timer);clearTimeout(r.limit);r.stream.getTracks().forEach(t=>t.stop());if(recording===r)recording=null;
      const duration=Math.min(32000,Date.now()-r.started),blob=new Blob(r.parts,{type:r.rec.mimeType||r.parts[0]?.type||''});
      if(!r.cancel&&e===epoch&&duration>=300&&blob.size>0&&blob.size<=2*1024*1024){draft={blob,duration};status('Preview or send your voice note.');}
      else if(!r.cancel)status('Recording too short or invalid.');
      renderRecorder();
    };
    r.rec.start();r.started=Date.now();r.timer=setInterval(()=>{if(recording===r)$('duration').textContent=Math.floor((Date.now()-r.started)/1000)+' / 30 sec';},250);
    r.limit=setTimeout(()=>stopRecord(false),30000);
  }catch(e){r.stream?.getTracks().forEach(t=>t.stop());if(recording===r)recording=null;renderRecorder();status('Microphone unavailable: '+e.message);}
}
function playBlob(blob,onEnd){stopPlayer();playerUrl=URL.createObjectURL(blob);const p=new Audio(playerUrl);player=p;p.addEventListener('ended',()=>{if(player===p){stopPlayer();onEnd?.();}},{once:true});return p.play();}
async function sendDraft(){
  if(!draft||!me||busy)return;const d=draft,m=me.member,id=crypto.randomUUID(),e=epoch;$('send').disabled=true;
  try{const device=me.id;const encrypted=await protect(d.blob,device,id);await put('outbox',{id,member:m,device,created:Date.now(),...encrypted,type:d.blob.type.split(';')[0]});if(e!==epoch)return;draft=null;renderRecorder();status('Voice note queued');await sync();}
  catch(x){status('Could not save message: '+x.message);}finally{$('send').disabled=false;}
}
function showQueue(items){
  $('queue').replaceChildren(...items.map(x=>{const a=document.createElement('article'),p=document.createElement('p'),b=document.createElement('button');p.textContent=x.failed?'Not sent · '+x.failed:'Waiting to send';b.textContent='Discard';b.onclick=async()=>{if(busy)return;await del('outbox',x.id);await sync();};a.append(p,b);return a;}));
}
function showNotes(notes,e){
  if(e!==epoch)return;
  $('notes').replaceChildren(...notes.map(n=>{
    const a=document.createElement('article'),h=document.createElement('strong'),meta=document.createElement('small'),receipt=document.createElement('small'),b=document.createElement('button');
    const own=n.sender===me.member;h.textContent=own?'You → Watch':displayName(n.sender)+' → You';
    meta.textContent=new Date(n.created).toLocaleString()+' · '+Math.ceil(n.durationMs/1000)+' sec';
    receipt.textContent=n.receipts.map(r=>displayName(r.recipient)+': '+(r.listened?'Listened':r.received?'Received':'Sent')).join(' · ');
    b.textContent='▶ Play';b.onclick=async()=>{try{if(e!==epoch)return;stopPlayer();const p=new Audio(apiBase+'messages/'+n.id+'/audio');player=p;p.addEventListener('ended',async()=>{if(player!==p)return;stopPlayer();if(!own&&e===epoch){try{await api('messages/'+n.id+'/receipt',json('PUT',{state:'listened'}));await sync();}catch{status('Listening receipt could not be saved');}}},{once:true});await p.play();}catch(x){status('Playback unavailable: '+x.message);}};
    a.append(h,meta,b,receipt);
    if(own){const remove=document.createElement('button');remove.className='quiet';remove.textContent='Delete';remove.onclick=async()=>{if(!confirm('Delete this voice note for everyone?'))return;try{await api('messages/'+n.id,{method:'DELETE'});await sync();}catch(x){status(x.message);}};a.append(remove);}
    return a;
  }));
  if(!notes.length){const p=document.createElement('p');p.textContent='No voice notes yet.';$('notes').append(p);}
}
async function sync(){
  if(!me||busy)return;const m=me.member,device=me.id,e=epoch;busy=true;$('logout').disabled=true;
  try{
    const items=(await all('outbox')).filter(x=>x.member===m&&x.device===device);
    for(const x of items){
      if(e!==epoch)return;
      if(Date.now()-x.created>86400000){await del('outbox',x.id);continue;}
      if(x.failed)continue;
      try{const blob=await unprotect(x).catch(()=>null);if(!blob){await put('outbox',{...x,failed:'draft unavailable'});continue;}await api('messages',{method:'POST',headers:{'Content-Type':x.type,'X-Client-Id':x.id,'X-Recipients':'child'},body:blob});await del('outbox',x.id);}
      catch(err){if([400,403,409,410,413,415,422].includes(err.status)){await put('outbox',{...x,failed:err.message});continue;}throw err;}
    }
    const {messages}=await(await api('messages')).json();if(e!==epoch)return;
    const valid=new Set(messages.map(x=>x.id));
    for(const old of await all('received'))if(old.device===device&&!valid.has(old.note))await del('received',old.id);
    for(const n of messages)if(n.sender!==m&&!n.receipts[0]?.received){
      await put('received',{id:device+':'+n.id,device,note:n.id,expires:n.expires});
      try{await api('messages/'+n.id+'/receipt',json('PUT',{state:'received'}));}catch{}
    }
    showNotes(messages,e);if(navigator.clearAppBadge)await navigator.clearAppBadge().catch(()=>{});status('Up to date');
  }catch(x){if(e===epoch){if(x.status===401){await purgeDevice(device).catch(()=>{});signedOut();status('Session expired or revoked. Reconnect with an invitation.');}else status('Offline or unavailable. Pending notes stay saved.');}}
  finally{busy=false;$('logout').disabled=false;if(me){try{showQueue((await all('outbox')).filter(x=>x.member===me.member&&x.device===me.id));}catch{status('Local storage unavailable');}}}
}
async function reconcilePush(){
  if(!me||!registration)return;
  try{const sub=await registration.pushManager.getSubscription();if(sub&&Notification.permission==='granted'){await api('devices/me/push',json('PUT',sub.toJSON()));$('push-state').textContent='Notifications enabled';}else{$('push-state').textContent='Notifications not enabled';if(me.push)await api('devices/me/push',{method:'DELETE'});}}
  catch{$('push-state').textContent='Notifications unavailable; open app to check messages.';}
}
function vapid(s){const a=atob(s.replace(/-/g,'+').replace(/_/g,'/').padEnd(Math.ceil(s.length/4)*4,'='));return Uint8Array.from(a,c=>c.charCodeAt(0));}
$('push').onclick=async()=>{try{
  if(!registration||!config?.vapidPublic||!('Notification'in window))throw Error('Install to Home Screen and reopen first');
  const permission=await Notification.requestPermission();if(permission!=='granted')throw Error('Notification permission not granted');
  let sub=await registration.pushManager.getSubscription();if(!sub)sub=await registration.pushManager.subscribe({userVisibleOnly:true,applicationServerKey:vapid(config.vapidPublic)});
  await api('devices/me/push',json('PUT',sub.toJSON()));$('push-state').textContent='Notifications enabled';
}catch(e){$('push-state').textContent=e.message;}};
$('test-push').onclick=async()=>{try{await api('devices/me/test-push',{method:'POST'});status('Test notification requested.');}catch(e){status(e.message);}};
async function showDevices(){try{const {devices}=await(await api('devices')).json();$('devices').replaceChildren(...devices.filter(d=>!d.revoked&&d.expires>Date.now()).map(d=>{const a=document.createElement('article'),p=document.createElement('p'),b=document.createElement('button');p.textContent=displayName(d.member)+' · '+d.kind+' · '+(d.push?'Push registered':'Push not registered')+(d.id===me.id?' (this phone)':'');b.textContent='Revoke';b.disabled=d.id===me.id;b.onclick=async()=>{if(!confirm('Disconnect this device?'))return;try{await api('devices/'+d.id,{method:'DELETE'});await showDevices();}catch(x){status(x.message);}};a.append(p,b);return a;}));}catch(e){status(e.message);}}
$('settings').onclick=()=>{const p=$('settings-panel');p.hidden=!p.hidden;if(!p.hidden){void showDevices();void reconcilePush();}};
document.querySelectorAll('[data-invite]').forEach(b=>b.onclick=async()=>{try{const {code}=await(await api('invites',json('POST',{member:b.dataset.invite}))).json();$('invite').textContent=code;status('Invitation created; share privately.');}catch(e){status(e.message);}});
$('enroll-form').onsubmit=async e=>{e.preventDefault();const code=$('code').value.trim().toLowerCase();$('code').value='';try{await api('enroll',json('POST',{code,kind:'pwa'}));await init();}catch(x){status('Unable to connect: '+x.message);}};
$('record').onclick=()=>recording?stopRecord(false):void startRecording();
$('preview').onclick=async()=>{if(draft)try{await playBlob(draft.blob);}catch{status('Preview unavailable');}};
$('discard-draft').onclick=()=>{stopPlayer();draft=null;renderRecorder();};
$('send').onclick=sendDraft;$('refresh').onclick=sync;
$('logout').onclick=async()=>{if(!me||busy||!confirm('Disconnect this phone and discard its local drafts?'))return;const d=me.id;try{
  await api('session',{method:'DELETE'});stopRecord(true);stopPlayer();draft=null;
  try{const sub=await registration?.pushManager.getSubscription();await sub?.unsubscribe();}catch{}
  await purgeDevice(d);
  signedOut();status('Disconnected');
}catch(e){status('Disconnect failed; retry while online.');}};
let resuming=false,resumeAgain=false;
async function resumeSession(){if(resuming){resumeAgain=true;return;}resuming=true;try{if(me){await sync();void reconcilePush();return;}await init();}catch(e){if(e.status===401)signedOut();else status('Offline. Reconnect to restore your family inbox.');}finally{resuming=false;if(resumeAgain){resumeAgain=false;void resumeSession();}}}
window.addEventListener('online',()=>{void resumeSession();});
document.addEventListener('visibilitychange',()=>{if(document.hidden){stopRecord(true);stopPlayer();}else{void resumeSession();}});
navigator.serviceWorker?.addEventListener('message',e=>{if(e.data?.type==='bunnytalk-push')void sync();});
if('serviceWorker'in navigator){navigator.serviceWorker.register('/sw.js').then(()=>navigator.serviceWorker.ready).then(r=>{registration=r;void reconcilePush();}).catch(()=>{});}
api('config').then(r=>r.json()).then(x=>config=x).catch(()=>{});
void resumeSession();
