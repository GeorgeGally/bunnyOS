import {initContact,initVoice} from '/voice.js';
import {initSteps} from '/steps.js';
import {initFacts} from '/facts.js';
import {initFind} from '/find.js';
import {initMusic} from '/music.js';
import {initGames} from '/games.js';
import {initOccasions} from '/occasions.js';
const $=id=>document.getElementById(id), apiBase='/api/v1/';
// The page scrolls inside #page, not the window, so the bottom bar never moves with it (an iPhone drags the whole window when it bounces).
const page=$('page');
let lastNotes='',playingId=null,view='home',held=new Set(),sentNote=null,away=false,again=false,pollTimer=null,pendingTarget=null,freshIds=new Set(),pushOn=false,testSent=false,setupWarn='',watchCode='',watchPaired=false,me=null,epoch=0,busy=false,recording=null,draft=null,player=null,playerUrl=null,config=null,registration=null;
let toastTimer=0;
const status=(s,quiet=false)=>{const t=$('status');if(quiet&&t.classList.contains('show'))return;t.textContent=s;if(quiet)t.dataset.quiet='1';else delete t.dataset.quiet;t.classList.toggle('show',!!s&&!quiet);clearTimeout(toastTimer);if(s&&!quiet)toastTimer=setTimeout(()=>t.classList.remove('show'),4500);};
const NS='http://www.w3.org/2000/svg';
const ico=(name,size=22,cls='ico')=>{const s=document.createElementNS(NS,'svg'),u=document.createElementNS(NS,'use');s.setAttribute('class',cls);s.setAttribute('width',size);s.setAttribute('height',size);s.setAttribute('aria-hidden','true');u.setAttribute('href','#'+name);s.append(u);return s;};
const setIco=(svg,name)=>svg.firstChild.setAttribute('href','#'+name);
const mk=(tag,cls,text)=>{const e=document.createElement(tag);if(cls)e.className=cls;if(text!=null)e.textContent=text;return e;};
const faceOf=m=>m==='child'?'f-bunny':m==='parent-b'?'f-mum':'f-dad';
const face=(m,size='md')=>{const f=mk('span','face '+size),px=size==='md'?44:size==='lg'?52:88,s=ico(faceOf(m),px,'');f.append(s);return f;};
const clock=ms=>{const s=Math.max(0,Math.round(ms/1000));return Math.floor(s/60)+':'+String(s%60).padStart(2,'0');};
const lenOf=ms=>clock(Math.max(1000,Math.ceil(ms/1000)*1000));
function stamp(ms){const d=new Date(ms),n=new Date();if(d.toDateString()===n.toDateString())return d.toLocaleTimeString([],{hour:'numeric',minute:'2-digit'});return n-d<6*864e5?d.toLocaleDateString([],{weekday:'short'}):d.toLocaleDateString([],{day:'numeric',month:'short'});}
const reduced=matchMedia('(prefers-reduced-motion: reduce)');
// A request that cannot reach the server is offline, never signed out: only a real 401 ends the session.
const OFFLINE_HTTP=[502,503,504];
const api=async(path,opts={})=>{
  let r;
  try{r=await fetch(apiBase+path,{credentials:'same-origin',cache:'no-store',...(!opts.method||opts.method==='GET'?{signal:AbortSignal.timeout(15000)}:{}),...opts});}
  catch{throw Object.assign(Error('offline'),{offline:true});}
  if(!r.ok){let code='http_'+r.status;try{code=(await r.json()).error||code;}catch{}throw Object.assign(Error(code),{status:r.status,offline:OFFLINE_HTTP.includes(r.status)});}
  return r;
};
// An upload that always ends: it fails when nothing has moved for 45 s, or when no answer comes within 5 min of the last byte (a long song takes the server up to four to convert).
const upload=(path,type,name,file)=>new Promise((resolve,reject)=>{
  const x=new XMLHttpRequest();let t=0;
  const fail=(code,more)=>{clearTimeout(t);reject(Object.assign(Error(code),more));};
  const wait=ms=>{clearTimeout(t);t=setTimeout(()=>{fail('offline',{offline:true});x.abort();},ms);};
  x.upload.onprogress=()=>wait(45000);x.upload.onload=()=>wait(300000);
  x.onerror=x.onabort=()=>fail('offline',{offline:true});
  x.onload=()=>{
    if(x.status>=200&&x.status<300){clearTimeout(t);resolve();return;}
    let code='http_'+x.status;try{code=JSON.parse(x.responseText).error||code;}catch{}
    fail(code,{status:x.status,offline:OFFLINE_HTTP.includes(x.status)});
  };
  x.open('POST',apiBase+path);x.setRequestHeader('Content-Type',type);x.setRequestHeader('X-File-Name',encodeURIComponent(name));
  wait(45000);x.send(file);
});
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
// Enough to reopen the family screen without a connection: device id and role, and the note list last shown. No token.
const SESSION='bunnytalk-session',notesKey=id=>'bunnytalk-notes-'+id;
const keep=(k,v)=>{try{if(v==null)localStorage.removeItem(k);else localStorage.setItem(k,JSON.stringify(v));}catch{}};
const kept=k=>{try{return JSON.parse(localStorage.getItem(k)||'null');}catch{return null;}};
function forget(){const s=kept(SESSION);if(s?.id)keep(notesKey(s.id),null);keep(SESSION,null);}
let offline=false,retryTimer=0;
function setOffline(on){
  offline=on;$('offline').hidden=!on;document.body.classList.toggle('offline',on);
  clearInterval(retryTimer);retryTimer=on?setInterval(()=>{if(!document.hidden)void resumeSession();},15000):0;
}
function stopPlayer(){if(player){player.pause();player.src='';player=null;}if(playerUrl){URL.revokeObjectURL(playerUrl);playerUrl=null;}setPlaying(null);}
function stopRecord(cancel=false){const r=recording;if(!r)return;r.cancel=r.cancel||cancel;clearInterval(r.timer);clearTimeout(r.limit);if(r.rec?.state==='recording'){try{r.rec.stop();}catch{r.cancel=true;r.stream?.getTracks().forEach(t=>t.stop());recording=null;}}else{r.cancel=true;r.stream?.getTracks().forEach(t=>t.stop());recording=null;}renderRecorder();}
const disc=$('disc'),ARC=$('arc'),PULSE=$('pulse');
function renderRecorder(){
  const live=!!recording;disc.classList.toggle('rec',live);disc.classList.toggle('away',live&&away);$('record').disabled=!me;
  const ready=live&&recording.rec?.state==='recording';
  $('record-label').textContent=live?(away?'Release to cancel':ready?'Release to send':'Getting the mic ready…'):'Hold to talk';
  if(!live){$('duration').textContent='';stopMeter();ARC.setAttribute('stroke-dasharray','0 100');PULSE.setAttribute('r','60');}
  const showSent=!!sentNote,sent=$('sent');
  if(showSent&&sent.hidden){const c=sent.querySelector('.count'),n=c.cloneNode();c.replaceWith(n);}
  sent.hidden=!showSent;
  liveWake();
}
// Level meter and the speaker-grille ripple. Frames only run while recording, playing or settling.
const BASE=1.75;
let ac=null,analyser=null,abuf=null,lvl=0,raf=0,lastDraw=0;
const dots=[...document.querySelectorAll('#dots circle')].map(c=>{const x=+c.getAttribute('cx')-100,y=+c.getAttribute('cy')-100;return {c,k:Math.round((Math.hypot(x,y)-9)/9),a:Math.atan2(y,x),r:BASE,set:BASE};});
function startMeter(stream){try{const AC=window.AudioContext||window.webkitAudioContext;if(!AC)return;ac=new AC();const src=ac.createMediaStreamSource(stream);analyser=ac.createAnalyser();analyser.fftSize=256;src.connect(analyser);abuf=new Uint8Array(analyser.fftSize);if(ac.state==='suspended')void ac.resume().catch(()=>{});}catch{ac=null;analyser=null;}}
function stopMeter(){try{ac?.close();}catch{}ac=null;analyser=null;abuf=null;}
function readLevel(t){
  if(recording){
    if(analyser&&ac?.state==='running'){analyser.getByteTimeDomainData(abuf);let sum=0;for(const v of abuf){const d=(v-128)/128;sum+=d*d;}return Math.min(1,Math.sqrt(sum/abuf.length)*5);}
    return .28+.12*Math.sin(t/110);
  }
  if(player&&!player.paused)return .3+.16*Math.sin(t/95)+.1*Math.sin(t/37);
  return 0;
}
function draw(t){
  const live=!!recording||(player&&!player.paused),target=readLevel(t);
  lvl+=(target-lvl)*(target>lvl?.45:.1);if(!live&&lvl<.015)lvl=0;
  const w=t/150;
  for(const d of dots){const r=lvl?BASE+lvl*2.1*(.55+.45*Math.sin(w*3-d.k*1.15+Math.sin(d.a*3+w*.4)*.8)):BASE;if(Math.abs(r-d.set)>.02){d.c.setAttribute('r',r.toFixed(2));d.set=r;}}
  if(recording?.started){const p=Math.min(1,(Date.now()-recording.started)/30000);ARC.setAttribute('stroke-dasharray',(p*100).toFixed(2)+' 100');PULSE.setAttribute('r',(60+lvl*9).toFixed(1));}
}
function tick(t){raf=0;draw(t);if(recording||(player&&!player.paused)||lvl>0)raf=requestAnimationFrame(tick);}
function liveWake(){
  if(raf)return;
  if(reduced.matches){// no motion: settle the grille, step the arc and clock with the timer
    if(recording?.started){const p=Math.min(1,(Date.now()-recording.started)/30000);ARC.setAttribute('stroke-dasharray',(p*100).toFixed(2)+' 100');}
    for(const d of dots)if(d.set!==BASE){d.c.setAttribute('r',BASE);d.set=BASE;}
    return;
  }
  if(recording||(player&&!player.paused)||lvl>0)raf=requestAnimationFrame(tick);
}
function signedOut(){closeInvite();forget();setOffline(false);epoch++;me=null;view='home';$('chats-panel').hidden=true;$('find-panel').hidden=true;findPanel?.hide();findPanel?.forget();$('music-panel').hidden=true;musicPanel?.hide();$('facts-panel').hidden=true;friendFacts?.clear();friendContact?.clear();away=false;held.clear();clearTimeout(sentNote?.timer);sentNote=null;pendingTarget=null;freshIds.clear();lastNotes='';stopPolling();chatsPoll();chatsAt=0;page.scrollTo(0,0);try{history.replaceState(null,'');}catch{}document.body.classList.remove('wide','broad');document.title='Bunny';pushOn=false;testSent=false;setupWarn='';watchCode='';watchPaired=false;$('pair-title').textContent='Add watch';$('setup').hidden=true;$('talk').hidden=false;stopRecord(true);stopPlayer();$('notes').replaceChildren();$('queue').replaceChildren();$('family').hidden=true;$('settings-panel').hidden=true;$('nav').hidden=true;$('enroll').hidden=false;disc.classList.remove('unread');renderTabs();renderRecorder();}
function displayName(m){return ({'child':'Watch','parent-a':'Dad','parent-b':'Mum'})[m]||'Family';}
function renderTabs(){$('tab-talk').setAttribute('aria-current',view==='home'?'page':'false');$('tab-chats').setAttribute('aria-current',view==='chats'?'page':'false');$('tab-find').setAttribute('aria-current',view==='find'?'page':'false');$('tab-music').setAttribute('aria-current',view==='music'?'page':'false');$('tab-facts').setAttribute('aria-current',view==='facts'?'page':'false');$('settings').setAttribute('aria-current',view==='settings'?'page':'false');}
async function init(){
  let info;
  try{info=await(await api('me')).json();}
  catch(e){if(!e.offline)throw e;offlineStart();return;}
  if(info.member==='child')throw Object.assign(Error('Parent device only'),{status:401});
  setOffline(false);keep(SESSION,{id:info.id,member:info.member});
  if(!config)api('config').then(r=>r.json()).then(x=>config=x).catch(()=>{});
  showFamily(info);
  await purgeOld(info.id).catch(()=>{});startPolling();void loadDevices().catch(()=>{});await sync();void reconcilePush();
}
// No connection at start: the last family screen and notes if this phone was connected, otherwise only the offline note.
function offlineStart(){
  setOffline(true);$('enroll').hidden=true;
  const s=kept(SESSION);if(!s?.id||me)return;
  showFamily({...s,offline:true});
  const notes=(kept(notesKey(s.id))||[]).filter(n=>!(n.expires<Date.now()));
  if(notes.length)showNotes(notes,epoch);
  void showOutbox();
}
function showFamily(info){
  epoch++;me=info;$('identity').textContent=displayName(info.member);setIco($('me-face').firstChild,faceOf(info.member));$('code-error').hidden=true;$('enroll-form').querySelector('input').removeAttribute('aria-invalid');$('enroll').hidden=true;$('family').hidden=false;$('nav').hidden=false;renderTabs();renderRecorder();renderSetup();
}
async function startRecording(){
  if(!me||recording)return;stopPlayer();finalizeSent();away=false;const e=epoch,r={cancel:false,stream:null,rec:null,parts:[],started:0};recording=r;renderRecorder();
  try{
    if(!navigator.mediaDevices?.getUserMedia||!window.MediaRecorder)throw Error('Recording unsupported in this browser');
    r.stream=await navigator.mediaDevices.getUserMedia({audio:{channelCount:{ideal:1},sampleRate:{ideal:48000},echoCancellation:true,noiseSuppression:true,autoGainControl:true}});
    if(r.cancel||recording!==r||e!==epoch||document.hidden){r.stream.getTracks().forEach(t=>t.stop());if(recording===r)recording=null;renderRecorder();return;}
    const apple=/iPhone|iPad|iPod/.test(navigator.userAgent)||(navigator.platform==='MacIntel'&&navigator.maxTouchPoints>1),preferred=(apple?['audio/mp4','audio/webm;codecs=opus']:['audio/webm;codecs=opus','audio/mp4','audio/webm']).concat('audio/ogg;codecs=opus').find(t=>MediaRecorder.isTypeSupported(t));
    r.rec=preferred?new MediaRecorder(r.stream,{mimeType:preferred,audioBitsPerSecond:64000}):new MediaRecorder(r.stream);
    r.rec.ondataavailable=x=>{if(x.data.size)r.parts.push(x.data);};
    r.rec.onerror=()=>{r.cancel=true;stopRecord(true);status('Recording failed');};
    r.rec.onstop=()=>{
      clearInterval(r.timer);clearTimeout(r.limit);r.stream.getTracks().forEach(t=>t.stop());if(recording===r)recording=null;
      const duration=Math.min(32000,Date.now()-r.started),blob=new Blob(r.parts,{type:r.rec.mimeType||r.parts[0]?.type||''});
      if(!r.cancel&&e===epoch&&duration>=300&&blob.size>0&&blob.size<=2*1024*1024)void sendNote(blob,e);
      else if(!r.cancel)status('Hold the button a little longer to talk.');
      renderRecorder();
    };
    startMeter(r.stream);r.rec.start();r.started=Date.now();try{navigator.vibrate?.(14);}catch{}renderRecorder();r.timer=setInterval(()=>{if(recording===r){$('duration').textContent=clock(Date.now()-r.started);if(reduced.matches)liveWake();}},250);
    r.limit=setTimeout(()=>stopRecord(false),30000);
  }catch(e){r.stream?.getTracks().forEach(t=>t.stop());if(recording===r)recording=null;renderRecorder();status('Microphone unavailable: '+e.message);}
}
const UNDO_MS=5000;
async function sendNote(blob,e){
  if(!me||e!==epoch)return;const d=me.id,m=me.member,id=crypto.randomUUID();
  try{
    const encrypted=await protect(blob,d,id);held.add(id);
    await put('outbox',{id,member:m,device:d,created:Date.now(),...encrypted,type:blob.type.split(';')[0]});
    if(e!==epoch){held.delete(id);return;}
    finalizeSent();sentNote={id,timer:setTimeout(finalizeSent,UNDO_MS)};status('Sent',true);try{navigator.vibrate?.(8);}catch{}renderRecorder();
  }catch(x){held.delete(id);status('Could not save message: '+x.message);}
}
function finalizeSent(){const n=sentNote;if(!n)return;clearTimeout(n.timer);sentNote=null;held.delete(n.id);renderRecorder();void sync();}
async function undoSent(){const n=sentNote;if(!n)return;clearTimeout(n.timer);sentNote=null;held.delete(n.id);try{await del('outbox',n.id);status('Undone. Nothing was sent.');}catch{status('Could not undo');}renderRecorder();}
// Round voice bubble: play, grille-dot waveform, length, time.
function wave(seed,n=26){
  let h=0;for(const ch of seed)h=(Math.imul(h,31)+ch.charCodeAt(0))|0;const rnd=()=>{h=(Math.imul(h,1664525)+1013904223)|0;return ((h>>>8)&0xffff)/65535;};
  const s=document.createElementNS(NS,'svg');s.setAttribute('class','wave');s.setAttribute('viewBox','0 0 '+n*5+' 30');s.setAttribute('aria-hidden','true');
  let prev=.5;for(let i=0;i<n;i++){prev=prev*.35+rnd()*.65;const env=.5+.5*Math.pow(Math.sin(Math.PI*(i+.5)/n),.5),r=1.1+2.4*prev*env,c=document.createElementNS(NS,'circle');c.setAttribute('cx',i*5+2.5);c.setAttribute('cy',15);c.setAttribute('r',r.toFixed(2));s.append(c);}
  return s;
}
function markWave(s,frac){if(!s)return;const k=Math.floor(frac*s.children.length);if(s._k===k)return;s._k=k;[...s.children].forEach((c,i)=>c.classList.toggle('p',i<k));}
function armed(btn,run,label){
  let t=0;const text=btn.querySelector('b'),orig=text?.textContent;
  const reset=()=>{btn.classList.remove('armed');if(text&&label)text.textContent=orig;btn.removeAttribute('aria-pressed');};
  btn.onclick=()=>{if(btn.classList.contains('armed')){clearTimeout(t);reset();run();return;}btn.classList.add('armed');btn.setAttribute('aria-pressed','true');if(text&&label)text.textContent=label;else status('Tap again to confirm');clearTimeout(t);t=setTimeout(reset,3500);};
}
function showQueue(items){
  $('queue').replaceChildren(...items.map(x=>{
    const a=mk('article','wait'+(x.failed?' bad':'')),b=mk('div','bubble'),p=mk('span','play'),st=mk('span','stack'),d=mk('button','del');
    p.append(ico(x.failed?'i-alert':'i-refresh',22));
    const small=mk('small',null,x.failed?'Not sent':'Sending'),line=mk('b',null,'');st.append(small);
    b.append(p,wave(x.id),st);
    d.setAttribute('aria-label','Discard this voice note');d.append(ico('i-x',22));d.onclick=async()=>{if(busy)return;await del('outbox',x.id);await sync();};
    a.append(face(me.member),b,d);return a;
  }));
}
function focusTarget(){
  const id=pendingTarget;if(!id)return;pendingTarget=null;
  if(view!=='home')showView('home');
  const el=[...$('notes').children].find(x=>x.dataset.note===id);
  if(!el){status('That voice note is no longer available.');return;}
  el.classList.add('target');el.scrollIntoView({block:'center'});setTimeout(()=>el.classList.remove('target'),4000);
}
const seenKey=()=>'bunnytalk-seen-'+me.id;
function readSeen(){try{const v=localStorage.getItem(seenKey());return v===null?null:new Set(JSON.parse(v));}catch{return new Set();}}
function writeSeen(ids){try{localStorage.setItem(seenKey(),JSON.stringify([...ids].slice(-500)));}catch{}}
const unreadOf=n=>n.sender!==me.member&&!n.receipts.some(r=>r.recipient===me.member&&r.listened);
async function setBadge(count){
  document.title=count?'('+count+') Bunny':'Bunny';
  try{if(count&&navigator.setAppBadge)await navigator.setAppBadge(count);else if(navigator.clearAppBadge)await navigator.clearAppBadge();}catch{}
}
function showNotes(notes,e){
  if(e!==epoch)return;
  const seen=readSeen(),visible=!document.hidden&&view==='home';
  if(seen===null)writeSeen(new Set(notes.map(n=>n.id)));
  else{for(const n of notes)if(n.sender!==me.member&&!seen.has(n.id))freshIds.add(n.id);if(visible){for(const n of notes)seen.add(n.id);writeSeen(seen);}}
  const unread=notes.filter(unreadOf).length;$('unread').textContent=unread+' new';$('unread').hidden=!unread;disc.classList.toggle('unread',unread>0);$('tab-dot').hidden=!unread;
  const key=JSON.stringify(notes.map(n=>[n.id,unreadOf(n),n.receipts.map(r=>[r.recipient,r.received,r.listened])]));
  if(key!==lastNotes){
    lastNotes=key;
    const build=n=>{
      const own=n.sender===me.member,a=mk('article',own?'own':'in'),bub=mk('button','bubble'),pl=mk('span','play'),st=mk('span','stack'),len=mk('b',null,lenOf(n.durationMs)),tm=mk('small');
      pl.append(ico('i-play',24));tm.append(mk('span',null,stamp(n.created)));
      if(own){const r=n.receipts[0],state=r?.listened?'heard':r?.received?'got':'sent',rc=ico(state==='sent'?'i-check':'i-checks',16,'ico rc'+(state==='heard'?' heard':''));rc.setAttribute('role','img');rc.removeAttribute('aria-hidden');rc.setAttribute('aria-label',state==='heard'?'Listened':state==='got'?'Received':'Sent');tm.append(rc);}
      st.append(len,tm);bub.append(pl,wave(n.id),st);
      bub.setAttribute('aria-label',(own?'Your voice note to the watch':'Voice note from '+displayName(n.sender))+', '+Math.ceil(n.durationMs/1000)+' seconds, '+new Date(n.created).toLocaleString());bub.setAttribute('aria-pressed','false');
      bub.onclick=()=>togglePlay(n,own,e);
      a.dataset.note=n.id;a.append(face(n.sender),bub);
      if(unreadOf(n)){a.classList.add('unread');const dot=mk('i','new');dot.append(mk('span','sr','New'));a.append(dot);}
      if(freshIds.has(n.id)&&visible){a.classList.add('fresh');freshIds.delete(n.id);}
      if(own){const rm=mk('button','del');rm.setAttribute('aria-label','Delete this voice note for everyone');rm.append(ico('i-trash',22));armed(rm,async()=>{try{await api('messages/'+n.id,{method:'DELETE'});await sync();}catch(x){status(x.message);}});a.append(rm);}
      return a;
    };
    // Reconcile by note id: a sync must never replace the bubble that is playing, nor move the page.
    const box=$('notes'),x=page.scrollLeft,y=page.scrollTop,have=new Map();let deferred=false;
    for(const c of [...box.children]){if(c.dataset.note)have.set(c.dataset.note,c);else c.remove();}
    const ids=new Set(notes.map(n=>n.id));
    for(const [id,c] of have)if(!ids.has(id)){c.remove();have.delete(id);}
    let prev=null;
    for(const n of notes){
      const sig=JSON.stringify([unreadOf(n),n.receipts.map(r=>[r.recipient,r.received,r.listened])]);let c=have.get(n.id);
      if(c&&c._sig!==sig){if(playingId===n.id)deferred=true;else{const f=build(n);f._sig=sig;c.replaceWith(f);c=f;}}
      else if(!c){c=build(n);c._sig=sig;}
      const want=prev?prev.nextSibling:box.firstChild;if(c!==want)box.insertBefore(c,want);
      prev=c;
    }
    if(deferred)lastNotes='';
    if((page.scrollLeft!==x||page.scrollTop!==y)&&!pendingTarget)page.scrollTo(x,y);
    if(!notes.length){const d=mk('div','empty'),g=mk('div','ghost');g.append(face('child'),mk('span'));d.append(g);$('notes').append(d);}
    if(playingId)setPlaying(playingId);
  }
  focusTarget();
}
async function togglePlay(n,own,e){
  try{
    if(e!==epoch)return;
    if(playingId===n.id){stopPlayer();return;}
    stopPlayer();const p=new Audio(apiBase+'messages/'+n.id+'/audio');player=p;
    p.addEventListener('timeupdate',()=>{const a=[...$('notes').children].find(x=>x.dataset.note===n.id);markWave(a?.querySelector('.wave'),p.duration>0?p.currentTime/p.duration:p.currentTime*1000/n.durationMs);});
    p.addEventListener('pause',()=>{if(player===p&&!p.ended)liveWake();});
    p.addEventListener('ended',async()=>{if(player!==p)return;stopPlayer();if(!own&&e===epoch){try{await api('messages/'+n.id+'/receipt',json('PUT',{state:'listened'}));await sync();}catch{status('Listening receipt could not be saved');}}},{once:true});
    setPlaying(n.id);await p.play();liveWake();
  }catch(x){stopPlayer();status('Playback unavailable: '+x.message);}
}
function setPlaying(id){
  playingId=id;
  for(const a of $('notes').querySelectorAll('article.playing')){if(a.dataset.note===id)continue;a.classList.remove('playing');a.querySelector('.bubble').setAttribute('aria-pressed','false');setIco(a.querySelector('.play svg'),'i-play');markWave(a.querySelector('.wave'),0);}
  if(id){const a=[...$('notes').children].find(x=>x.dataset.note===id);if(a){a.classList.add('playing');a.querySelector('.bubble').setAttribute('aria-pressed','true');setIco(a.querySelector('.play svg'),'i-pause');}}
  liveWake();
}
async function showOutbox(){if(!me)return;try{showQueue((await all('outbox')).filter(x=>x.member===me.member&&x.device===me.id));}catch{status('Local storage unavailable');}}
async function sync(){
  if(!me)return;if(me.offline){void showOutbox();void resumeSession();return;}if(busy){again=true;return;}const m=me.member,device=me.id,e=epoch;busy=true;$('logout').disabled=true;
  let stuck=null;
  try{
    const items=(await all('outbox')).filter(x=>x.member===m&&x.device===device);
    for(const x of items){
      if(e!==epoch)return;
      if(Date.now()-x.created>86400000){await del('outbox',x.id);continue;}
      if(x.failed||held.has(x.id))continue;
      try{const blob=await unprotect(x).catch(()=>null);if(!blob){await put('outbox',{...x,failed:'draft unavailable'});continue;}await api('messages',{method:'POST',headers:{'Content-Type':x.type,'X-Client-Id':x.id,'X-Recipients':'child'},body:blob});await del('outbox',x.id);}
      catch(err){if([400,403,409,410,413,415,422].includes(err.status)){await put('outbox',{...x,failed:err.message});continue;}if(err.status===401)throw err;stuck=err;break;}
    }
    const {messages}=await(await api('messages')).json();if(e!==epoch)return;
    const valid=new Set(messages.map(x=>x.id));
    for(const old of await all('received'))if(old.device===device&&!valid.has(old.note))await del('received',old.id);
    for(const n of messages)if(n.sender!==m&&!n.receipts[0]?.received){
      await put('received',{id:device+':'+n.id,device,note:n.id,expires:n.expires});
      try{await api('messages/'+n.id+'/receipt',json('PUT',{state:'received'}));}catch{}
    }
    showNotes(messages,e);setOffline(false);keep(notesKey(device),messages.map(({id,sender,created,durationMs,expires,receipts})=>({id,sender,created,durationMs,expires,receipts})));await setBadge(messages.filter(unreadOf).length);status('Up to date',true);
  }catch(x){if(e===epoch){if(x.status===401){await purgeDevice(device).catch(()=>{});signedOut();status('Session expired or revoked. Reconnect with an invitation.');}else if(x.offline)setOffline(true);else status('Could not refresh. Pending notes stay saved.');}}
  finally{busy=false;$('logout').disabled=false;await showOutbox();if(again){again=false;if(me)void sync();}}
}
function pushUi(text=''){const on=pushOn;$('push').setAttribute('aria-checked',String(on));$('push-state').textContent=text;}
async function reconcilePush(){
  if(!me||me.offline||!registration)return;
  try{const sub=await registration.pushManager.getSubscription();if(sub&&Notification.permission==='granted'){await api('devices/me/push',json('PUT',sub.toJSON()));pushOn=true;pushUi();}else{pushOn=false;pushUi('Notification' in window&&Notification.permission==='denied'?'Blocked in your phone Settings':'');if(me.push)await api('devices/me/push',{method:'DELETE'});}}
  catch{pushUi('Unavailable. Open the app to check messages.');}
  renderSetup();
}
function vapid(s){const a=atob(s.replace(/-/g,'+').replace(/_/g,'/').padEnd(Math.ceil(s.length/4)*4,'='));return Uint8Array.from(a,c=>c.charCodeAt(0));}
async function enablePush(){
  if(!registration||!config?.vapidPublic||!('Notification'in window))throw Error('Install to Home Screen and reopen first');
  const permission=await Notification.requestPermission();if(permission!=='granted')throw Error('Notification permission not granted');
  let sub=await registration.pushManager.getSubscription();if(!sub)sub=await registration.pushManager.subscribe({userVisibleOnly:true,applicationServerKey:vapid(config.vapidPublic)});
  await api('devices/me/push',json('PUT',sub.toJSON()));pushOn=true;
}
const sendTest=()=>api('devices/me/test-push',{method:'POST'});
const makeInvite=async member=>(await(await api('invites',json('POST',{member}))).json()).code;
$('push').onclick=async()=>{
  const btn=$('push');btn.disabled=true;
  try{
    if(pushOn){const sub=await registration?.pushManager.getSubscription();await sub?.unsubscribe();await api('devices/me/push',{method:'DELETE'});pushOn=false;pushUi();}
    else{await enablePush();pushUi();}
  }catch(e){pushUi(e.message);}
  btn.disabled=false;renderSetup();
};
$('test-push').onclick=async()=>{try{await sendTest();status('Test notification requested.');}catch(e){status(e.status===409?'Turn notifications on first.':e.message);}};
const doneKey=()=>'bunnytalk-setup-'+me.id;
function setupDone(){try{localStorage.setItem(doneKey(),'1');}catch{}renderSetup();}
function renderSetup(){
  const card=$('setup');let skipped=false;
  try{skipped=!!me&&localStorage.getItem(doneKey())==='1';}catch{}
  if(!me||skipped||me.offline){card.hidden=true;$('talk').hidden=false;return;}
  card.hidden=false;$('talk').hidden=true;
  const denied='Notification'in window&&Notification.permission==='denied';
  $('step-alerts').className=pushOn?'done':'current';$('step-test').className=pushOn?(testSent?'done':'current'):'';
  const warn=$('setup-warn');
  let title,text,primary,icon='i-bell',secondary=false,warnText=setupWarn;
  if(!pushOn){
    title='Turn on notifications';text='Your phone will buzz when the watch sends a voice note.';primary='Allow notifications';
    if(denied){warnText='Notifications are blocked for Bunny. Turn them on in your phone Settings, then come back.';primary='Check again';}
  }else if(!testSent){
    title='Check it works';text='We will send one notification to this phone. It should arrive in a few seconds.';primary='Send me a test';secondary=true;
  }else{
    title="You're all set";text='If nothing arrives in a minute, check Focus mode and Wi-Fi.';primary='Done';icon='i-check';secondary=true;
  }
  $('setup-ico').setAttribute('href','#'+icon);$('setup-title').textContent=title;$('setup-text').textContent=text;
  warn.textContent=warnText;warn.hidden=!warnText;warn.classList.toggle('info',warnText===setupWarn&&!denied&&!!warnText&&setupWarn.startsWith('No problem'));
  $('setup-primary').textContent=primary;
  $('setup-secondary').hidden=!secondary||!!watchCode||watchPaired;$('setup-secondary').textContent='Pair the watch';
  $('setup-watch').hidden=!secondary||!!watchCode||!watchPaired;
  $('setup-watchcard').hidden=!secondary;
  $('setup-pair-form').hidden=!watchCode;
  $('setup-skip').hidden=pushOn&&testSent;
}
$('setup-primary').onclick=async()=>{
  const btn=$('setup-primary');setupWarn='';
  if(!pushOn){
    btn.disabled=true;
    try{await enablePush();}
    catch(e){
      if(Notification.permission==='denied')setupWarn='Notifications are blocked for Bunny. Turn them on in your phone Settings, then come back.';
      else if(/Install to Home/.test(e.message))setupWarn='Open Bunny from its Home Screen icon to turn on notifications.';
      else if(/permission/.test(e.message))setupWarn='No problem. You can allow them later. Tap the button to try again.';
      else setupWarn='Could not turn them on. Check your connection and try again.';
    }
    btn.disabled=false;if(pushOn)pushUi();renderSetup();return;
  }
  if(!testSent){
    btn.disabled=true;
    try{await sendTest();testSent=true;}catch{setupWarn='Could not send the test. Check your connection and try again.';}
    btn.disabled=false;renderSetup();return;
  }
  setupDone();
};
$('setup-secondary').onclick=()=>{watchCode='open';setupWarn='';renderSetup();$('setup-pair-code').focus();};
const pairError=x=>!x.status?'Could not reach Bunny. Check your connection and try again.':({invalid_code:'That code is not right. Try again.',pairing_locked:'Too many wrong codes. Tap the orange button on the watch for a new one.',no_pairing:'No watch is waiting. On the watch, open Talk and tap the orange button.',rate_limit:'Too many tries. Wait a few minutes.'})[x.message]||'Could not add the watch ('+x.message+').';
const addWatch=async code=>{await api('pair/authorize',json('POST',{code}));void showDevices();};
const digits=v=>v.replace(/\D/g,'').slice(0,6);
const slotsOf=form=>[...form.querySelectorAll('.slots i')];
function paint(form,input){const d=digits(input.value),sl=slotsOf(form);sl.forEach((x,i)=>{x.textContent=d[i]||'';x.classList.toggle('on',i<d.length);x.classList.toggle('now',i===d.length&&document.activeElement===input);});}
const submit=form=>form.requestSubmit?form.requestSubmit():form.dispatchEvent(new Event('submit',{cancelable:true}));
// Submits the moment the 6th digit lands (typing, paste or autofill); Enter also works. One request at a time.
function autoPair(form,input,state,done){
  let working=false;
  const show=(t,kind='')=>{state.textContent=t;state.className='pair-state '+kind;state.hidden=!t;};
  const check=()=>{const d=digits(input.value);if(input.value!==d)input.value=d;if(input.getAttribute('aria-invalid')){input.removeAttribute('aria-invalid');show('');}paint(form,input);if(d.length===6&&!working)submit(form);};
  input.addEventListener('input',check);input.addEventListener('change',check);input.addEventListener('focus',()=>paint(form,input));input.addEventListener('blur',()=>paint(form,input));
  form.onsubmit=async e=>{
    e.preventDefault();if(working)return;const code=digits(input.value);
    if(code.length!==6){show('Type all 6 digits from the watch.','err');return;}
    working=true;input.disabled=true;paint(form,input);show('Adding watch…');
    let wrong=false;
    try{await addWatch(code);input.value='';show('Watch added','ok');status('Watch added.');done?.(true);}
    catch(x){input.value='';wrong=true;input.setAttribute('aria-invalid','true');show(pairError(x),'err');done?.(false,x);}
    finally{working=false;input.disabled=false;if(wrong)input.focus();paint(form,input);}
  };
}
autoPair($('setup-pair-form'),$('setup-pair-code'),$('setup-pair-state'),ok=>{if(ok)setTimeout(()=>{watchCode='';setupWarn='';renderSetup();},1400);});
autoPair($('pair-form'),$('pair-code'),$('pair-state'));
$('setup-skip').onclick=setupDone;
// A watch already paired to the family: the setup card says so instead of offering to pair again.
async function loadDevices(){const {devices}=await(await api('devices')).json(),live=devices.filter(d=>!d.revoked&&d.expires>Date.now());watchPaired=live.some(d=>d.kind==='watch'||d.member==='child');$('pair-title').textContent=watchPaired?'Add another watch':'Add watch';renderSetup();return live;}
async function showDevices(){try{const devices=await loadDevices();$('devices').replaceChildren(...devices.map(d=>{
  const watch=d.kind==='watch'||d.member==='child',row=mk('div','row'),ic=mk('span','ic'),g=mk('div','grow'),t=mk('b',null,watch?'Watch':displayName(d.member)),sub=mk('p','sub'),self=d.id===me.id;
  ic.append(ico(watch?'i-watch':'i-phone',26));
  if(self)t.append(mk('span','chip','This phone'));
  if(d.push){const dp=mk('i','dot-push');dp.setAttribute('role','img');dp.setAttribute('aria-label','Notifications on');sub.append(dp,'Notifications on');}else sub.textContent='';
  g.append(t,sub);row.append(ic,g);
  if(!self){const b=mk('button','del');b.setAttribute('aria-label','Disconnect this device');b.append(ico('i-x',22));armed(b,async()=>{try{await api('devices/'+d.id,{method:'DELETE'});await showDevices();}catch(x){status(x.message);}});row.append(b);}
  return row;
}));}catch(e){status(e.message);}}
const scrollAt={home:0,settings:0};
const friendVoice=initVoice({$,api,json,status});
const friendContact=initContact({$,api,json,status,armed});
const gamesLimits=initGames({$,api,json,status,mk,ico});
const specialDays=initOccasions({$,api,json,status,mk});
const stepGoals=initSteps({$,api,json,status});
const friendFacts=initFacts({$,api,json,status,mk,ico,armed});
const musicPanel=initMusic({$,api,upload,json,status,mk,ico});
const findPanel=initFind({$,api,json,status,mk,face,ico,armed});
function showView(next,fromPop=false){
  if(!me||next===view)return;
  closeInvite();
  scrollAt[view]=page.scrollTop;const from=view;view=next;
  $('family').hidden=next!=='home';$('settings-panel').hidden=next!=='settings';$('chats-panel').hidden=next!=='chats';$('find-panel').hidden=next!=='find';$('music-panel').hidden=next!=='music';$('facts-panel').hidden=next!=='facts';document.body.classList.toggle('wide',next==='chats');document.body.classList.toggle('broad',next==='facts');renderTabs();
  // One history step above home at most: going from one page to another replaces it, so Back and the mic always land on Talk, never on the page before.
  if(next!=='home'&&!fromPop)try{if(from==='home')history.pushState({view:next},'');else history.replaceState({view:next},'');}catch{}
  if(next==='settings'){void showDevices();void reconcilePush();void friendVoice.show();void friendContact.show();void stepGoals.show();void gamesLimits.show();void specialDays.show();}
  if(next==='chats'){void showChats();}
  chatsPoll();
  if(next==='find')findPanel.show();else findPanel.hide();
  if(next==='music')musicPanel.show();else musicPanel.hide();
  if(next==='facts')void friendFacts.show();else friendFacts.hide();
  page.scrollTo(0,scrollAt[next]||0);
  if(next==='home')void sync();
}
const closeOverlay=()=>{if(history.state?.view===view)history.back();else showView('home');};
$('settings').onclick=()=>{if(view!=='settings')showView('settings');};
$('tab-chats').onclick=()=>{if(view!=='chats')showView('chats');};
$('tab-find').onclick=()=>{if(view!=='find')showView('find');};
$('tab-music').onclick=()=>{if(view!=='music')showView('music');};
$('tab-facts').onclick=()=>{if(view!=='facts')showView('facts');};
$('tab-talk').onclick=()=>{if(view!=='home')closeOverlay();else page.scrollTo({top:0,behavior:reduced.matches?'auto':'smooth'});};
window.addEventListener('popstate',()=>showView(['settings','chats','find','music','facts'].includes(history.state?.view)?history.state.view:'home',true));
let chatsFlagged=false,chatDay=null;
const chatClock=t=>new Date(t).toLocaleTimeString([],{hour:'numeric',minute:'2-digit'});
const dayKey=t=>{const d=new Date(t);return d.getFullYear()+'-'+d.getMonth()+'-'+d.getDate();};
function dayLabel(t){
  const d=new Date(t),n=new Date(),y=new Date(n.getFullYear(),n.getMonth(),n.getDate()-1);
  if(dayKey(d)===dayKey(n))return 'Today';if(dayKey(d)===dayKey(y))return 'Yesterday';
  return d.toLocaleDateString([],{weekday:'long',day:'numeric',month:'long'});
}
const flagTone=c=>c.category==='safety: wellbeing'||c.category==='safety: secrets'||c.category==='safety: lost or needs help'?'alert':c.flagged?'mild':'';
const flagText=c=>c.category?c.category.replace(/^safety:\s*/,'Safety: '):'Flagged';
function chatCard(c,reload){
  const tone=flagTone(c),a=mk('article','chat'+(c.flagged?' flagged':'')+(tone?' '+tone:''));
  const head=mk('div','chat-head'),meta=mk('p','chat-meta');
  const name=c.friend?String(c.friend).replace(/^./,x=>x.toUpperCase()):'Friend';
  meta.textContent=chatClock(c.created)+' \u00b7 '+name;head.append(meta);
  const rm=mk('button','del');rm.setAttribute('aria-label','Delete this chat');rm.append(ico('i-trash',22));
  armed(rm,async()=>{try{await api('friend-chats/'+c.id,{method:'DELETE'});await reload();}catch(x){status(x.message);}});
  head.append(rm);a.append(head);
  if(c.flagged){const f=mk('p','chat-flag');f.append(ico('i-alert',20),mk('span',null,flagText(c)));a.append(f);}
  else if(c.fallback)a.append(mk('p','chat-note','No reply'));
  const line=(who,text,cls)=>{const l=mk('div','chat-line '+cls);l.append(mk('b',null,who),mk('p','chat-text',text));return l;};
  a.append(line('Child',c.child,'child'),line('Friend',c.reply,'friend'));
  return a;
}
function chatPills(days){
  const bar=$('chats-days');bar.hidden=days.length<2;
  const all=[[null,'Any day'],...days];
  bar.replaceChildren(...all.map(([k,label])=>{const b=mk('button',null,label);b.setAttribute('aria-pressed',String(chatDay===k));b.onclick=()=>{chatDay=k;renderChats();};return b;}));
}
let chatRows=[],chatRetention=0,chatsAt=0,chatsTried=0,chatsSeq=0,chatsFailed=false,chatsDrawn='',chatsTimer=null;
const CHATS_MS=20000;
const chatsSig=()=>chatRows.map(c=>c.id+(c.flagged?'!':'')).join()+'|'+chatRetention+'|'+dayKey(Date.now());
function chatsNote(){
  const n=$('chats-updated'),m=chatsAt?Math.floor((Date.now()-chatsAt)/60000):0;
  n.textContent=chatsFailed?'Could not refresh':!chatsAt?'':m<1?'Updated just now':'Updated '+m+' min ago';
  n.classList.toggle('bad',chatsFailed);
}
function renderChats(){
  const box=$('chats'),days=[],seen=new Set();
  for(const c of chatRows){const k=dayKey(c.created);if(!seen.has(k)){seen.add(k);days.push([k,dayLabel(c.created)]);}}
  if(chatDay&&!seen.has(chatDay))chatDay=null;
  chatPills(days);chatsDrawn=chatsSig();
  const rows=chatDay?chatRows.filter(c=>dayKey(c.created)===chatDay):chatRows;
  if(!rows.length){box.replaceChildren(mk('p','empty-note',chatsFlagged?'Nothing flagged':'No chats yet'));$('chats-keep').hidden=true;return;}
  const out=[];let cur=null;
  for(const c of rows){
    const k=dayKey(c.created);
    if(k!==cur){cur=k;out.push(mk('h3','day',dayLabel(c.created)));}
    out.push(chatCard(c,showChats));
  }
  box.replaceChildren(...out);
  const keep=$('chats-keep');keep.hidden=!chatRetention;if(chatRetention)keep.textContent='Chats are kept for '+chatRetention+' days, then deleted.';
}
// Fetches the list. A refresh that fails or brings nothing new leaves the screen as it is (scroll, armed buttons).
async function showChats(soft=false){
  if(soft&&Date.now()-chatsTried<1500)return;
  const box=$('chats'),e=epoch,n=++chatsSeq,had=chatsAt>0;chatsTried=Date.now();
  try{
    const j=await(await api('friend-chats'+(chatsFlagged?'?flagged=1':''))).json();if(e!==epoch||n!==chatsSeq)return;
    const rows=[...j.conversations].sort((x,y)=>y.created-x.created),old=new Set(chatRows.map(c=>c.id)),today=dayKey(Date.now());
    // A day chosen earlier must never hide chats that just arrived today.
    if(had&&chatDay&&chatDay!==today&&rows.some(c=>!old.has(c.id)&&dayKey(c.created)===today))chatDay=null;
    chatRows=rows;chatRetention=Number(j.retentionDays)||0;chatsAt=Date.now();chatsFailed=false;
    if(!had||chatsSig()!==chatsDrawn||(chatDay&&!rows.some(c=>dayKey(c.created)===chatDay)))renderChats();
    chatsNote();
  }catch(x){
    if(e!==epoch||n!==chatsSeq)return;
    if(had){chatsFailed=true;chatsNote();return;}
    chatRows=[];chatsDrawn='';$('chats-days').hidden=true;$('chats-keep').hidden=true;box.replaceChildren(mk('p','empty-note',x.message==='friend_chats_unavailable'||x.message==='http_503'?'Friend chats are not connected':'Could not load chats'));
  }
}
// Every 20 s while the Friend chats screen is showing and the page is visible; nowhere else.
function chatsPoll(){
  clearInterval(chatsTimer);chatsTimer=null;
  if(view==='chats'&&me&&!document.hidden)chatsTimer=setInterval(()=>{if(view==='chats'&&me&&!document.hidden)void showChats();},CHATS_MS);
}
$('chats-refresh').onclick=()=>void showChats();
for(const [id,f] of [['chats-all',false],['chats-flagged',true]])$(id).onclick=()=>{chatsFlagged=f;chatsAt=0;$('chats-all').setAttribute('aria-pressed',String(!f));$('chats-flagged').setAttribute('aria-pressed',String(f));void showChats();};
// An invitation opens as a sheet over the whole page, so the code can never sit under the bottom bar or the toast.
const INVITE_MS=15*60000,sheet=$('invite-sheet');
let inviting=false,inviteCode='',inviteTimer=null,copyTimer=null;
const inviteError=x=>!x.status?'Could not reach Bunny. Check your connection and try again.':x.status===429?'No more codes today. Try again tomorrow.':'Could not make a code ('+x.message+').';
function copyLabel(t){clearTimeout(copyTimer);$('invite-copy').textContent=t;if(t!=='Copy code')copyTimer=setTimeout(()=>copyLabel('Copy code'),2500);}
function clearInvite(){clearTimeout(inviteTimer);inviteCode='';$('invite').replaceChildren();}
function closeInvite(){if(sheet.open)sheet.close();clearInvite();}
async function openInvite(member,title){
  if(inviting||!me)return;inviting=true;const e=epoch; // a second code would cancel the first
  try{
    const code=await makeInvite(member);if(e!==epoch||view!=='settings')return;
    const groups=code.toUpperCase().match(/.{4}/g);inviteCode=groups.join('-');
    $('invite').replaceChildren(...groups.flatMap(g=>[mk('span',null,g),' ']));
    $('invite-title').textContent=title;$('invite-address').textContent=location.host;$('invite-share').hidden=!navigator.share;copyLabel('Copy code');
    clearTimeout(inviteTimer);inviteTimer=setTimeout(()=>{closeInvite();status('That code has expired. Make a new one.');},INVITE_MS);
    sheet.showModal();sheet.scrollTop=0;$('invite-title').focus({preventScroll:true});
  }catch(x){if(e===epoch)status(inviteError(x));}finally{inviting=false;}
}
sheet.addEventListener('cancel',clearInvite); // Escape or the back gesture
sheet.addEventListener('click',e=>{if(e.target===sheet)closeInvite();});
$('invite-close').onclick=closeInvite;
document.querySelectorAll('[data-invite]').forEach(b=>b.onclick=()=>openInvite(b.dataset.invite,'Code for '+displayName(b.dataset.invite)));
$('add-phone').onclick=()=>openInvite(me?.member,'Code for your phone');
$('invite-copy').onclick=async()=>{try{await navigator.clipboard.writeText(inviteCode);copyLabel('Copied');}catch{copyLabel('Hold the code to copy it');}};
$('invite-share').onclick=async()=>{try{await navigator.share({title:'Bunny',text:'Open '+location.origin+' and join our family on Bunny with this code: '+inviteCode+'\nIt works once, for 15 minutes. On iPhone, add the page to the Home Screen first and open Bunny from its icon.'});}catch(x){if(x.name!=='AbortError')copyLabel('Could not share. Copy code');}};
const enrollError=x=>{
  if(!x.status)return 'Cannot reach Bunny. Check your connection and try again.';
  if(x.message==='invalid_invite')return 'That code did not work. It may be mistyped, already used or older than 15 minutes. Ask a parent for a new one.';
  if(x.status===429)return 'Too many tries. Wait a minute and try again.';
  return 'Something went wrong ('+x.message+'). Try again.';
};
let enrolling=false;
const enrollInput=$('code'),enrollState=$('code-state');
const cleanCode=v=>v.replace(/[\s-]+/g,'').toLowerCase();
// A full invitation code (32 hex characters) connects on its own, whether typed, pasted or autofilled.
const checkEnroll=()=>{if(/^[a-f0-9]{32}$/.test(cleanCode(enrollInput.value))&&!enrolling)submit($('enroll-form'));};
enrollInput.addEventListener('input',checkEnroll);enrollInput.addEventListener('change',checkEnroll);
$('enroll-form').onsubmit=async e=>{
  e.preventDefault();if(enrolling)return;const err=$('code-error'),code=cleanCode(enrollInput.value);
  const fail=t=>{enrollInput.value='';err.textContent=t;err.hidden=false;enrollInput.setAttribute('aria-invalid','true');enrollInput.focus();};
  err.hidden=true;enrollInput.removeAttribute('aria-invalid');
  if(!code)return fail('Type the code from the parent who invited you.');
  enrolling=true;enrollInput.disabled=true;enrollState.textContent='Connecting…';enrollState.hidden=false;let failure=null;
  try{await api('enroll',json('POST',{code,kind:'pwa'}));enrollInput.value='';await init();}catch(x){failure=enrollError(x);}
  finally{enrolling=false;enrollInput.disabled=false;enrollState.hidden=true;}
  if(failure)fail(failure);
};
const ios=/iPhone|iPad|iPod/.test(navigator.userAgent)||(navigator.platform==='MacIntel'&&navigator.maxTouchPoints>1);
if(ios&&!(navigator.standalone===true||matchMedia('(display-mode: standalone)').matches)){$('ios-help').hidden=false;$('enroll-form').hidden=true;$('enroll').classList.add('needs-install');}
// Hold to talk: pressing starts, releasing sends, sliding away before releasing cancels.
const rec={down:false,x:0,y:0,id:null};
function endHold(send){
  if(!rec.down)return;rec.down=false;disc.classList.remove('press');const r=recording,cancel=!send||away;away=false;
  if(!r){renderRecorder();return;}
  if(cancel||!r.rec){stopRecord(true);status(cancel?'Cancelled':'Hold the button a little longer to talk.');}else stopRecord(false);
  renderRecorder();
}
$('record').addEventListener('pointerdown',e=>{
  if(rec.down||!me||e.button>0)return;e.preventDefault();rec.down=true;disc.classList.add('press');rec.x=e.clientX;rec.y=e.clientY;rec.id=e.pointerId;away=false;
  try{$('record').setPointerCapture(e.pointerId);}catch{}void startRecording();
});
$('record').addEventListener('pointermove',e=>{
  if(!rec.down||e.pointerId!==rec.id)return;const far=Math.hypot(e.clientX-rec.x,e.clientY-rec.y)>70;
  if(far!==away){away=far;renderRecorder();}
});
$('record').addEventListener('pointerup',e=>{if(e.pointerId===rec.id)endHold(true);});
$('record').addEventListener('pointercancel',e=>{if(e.pointerId===rec.id)endHold(false);});
$('record').addEventListener('lostpointercapture',e=>{if(e.pointerId===rec.id)endHold(false);});
$('record').addEventListener('contextmenu',e=>e.preventDefault());
$('record').addEventListener('keydown',e=>{if((e.key===' '||e.key==='Enter')&&!e.repeat&&!rec.down&&me){e.preventDefault();rec.down=true;disc.classList.add('press');rec.id=null;away=false;void startRecording();}else if(e.key==='Escape'&&rec.down){e.preventDefault();endHold(false);status('Cancelled');}});
$('record').addEventListener('keyup',e=>{if((e.key===' '||e.key==='Enter')&&rec.down&&rec.id===null){e.preventDefault();endHold(true);}});
$('undo').onclick=undoSent;
$('refresh').onclick=sync;
armed($('logout'),async()=>{if(!me||busy)return;const d=me.id;try{
  await api('session',{method:'DELETE'});stopRecord(true);stopPlayer();
  try{const sub=await registration?.pushManager.getSubscription();await sub?.unsubscribe();}catch{}
  await purgeDevice(d);
  signedOut();status('Disconnected');
}catch(e){status('Disconnect failed; retry while online.');}},'Tap again to disconnect');
let resuming=false,resumeAgain=false;
async function resumeSession(){if(resuming){resumeAgain=true;return;}resuming=true;try{if(me&&!me.offline){await sync();void reconcilePush();return;}await init();}catch(e){if(e.status===401)signedOut();else if(e.offline)offlineStart();else{$('enroll').hidden=!!me;status('Could not open Bunny: '+e.message);}}finally{resuming=false;document.body.classList.remove('boot');if(resumeAgain){resumeAgain=false;void resumeSession();}}}
// Safety net only while the app is open and visible: refetch on return, and every 30 s while visible.
const POLL_MS=30000;
function startPolling(){stopPolling();if(document.hidden)return;pollTimer=setInterval(()=>{if(!document.hidden&&me&&!recording)void sync();},POLL_MS);}
function stopPolling(){clearInterval(pollTimer);pollTimer=null;}
const back=()=>{if(!document.hidden){if(me)startPolling();if(view==='chats'&&me){void showChats(true);chatsPoll();}if(view==='facts'&&me)void friendFacts.show();void resumeSession();}};
window.addEventListener('online',back);window.addEventListener('offline',()=>setOffline(true));window.addEventListener('focus',back);window.addEventListener('pageshow',back);
document.addEventListener('visibilitychange',()=>{if(document.hidden){stopPolling();chatsPoll();endHold(false);stopRecord(true);stopPlayer();finalizeSent();}else back();});
function openNote(id){if(/^[a-f0-9-]{36}$/.test(id||'')){pendingTarget=id;if(me){showView('home');void sync();}}}
navigator.serviceWorker?.addEventListener('message',e=>{if(e.data?.type==='bunnytalk-push')void sync();else if(e.data?.type==='bunnytalk-open'){openNote(e.data.id);void sync();}});
{const q=new URLSearchParams(location.search).get('note');if(q){openNote(q);try{history.replaceState(null,'',location.pathname);}catch{}}}
if('serviceWorker'in navigator){navigator.serviceWorker.register('/sw.js').then(()=>navigator.serviceWorker.ready).then(r=>{registration=r;void reconcilePush();}).catch(()=>{});}
void resumeSession();
