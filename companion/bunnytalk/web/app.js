const $=id=>document.getElementById(id);
let member=null, epoch=0, busy=false, audio=null, audioUrl=null;
const status=t=>$('status').textContent=t;
const api=async(path,opts={})=>{
  const response=await fetch('/pilot/v1/'+path,{credentials:'same-origin',cache:'no-store',...opts});
  if(!response.ok){let code='http_'+response.status;try{code=(await response.json()).error||code;}catch{}throw Object.assign(new Error(code),{status:response.status});}
  return response;
};
const dbp=new Promise((resolve,reject)=>{const q=indexedDB.open('bunnytalk-synthetic-v1',1);q.onupgradeneeded=()=>q.result.createObjectStore('pending',{keyPath:'id'});q.onsuccess=()=>resolve(q.result);q.onerror=()=>reject(q.error);});
async function store(mode,fn){const db=await dbp;return new Promise((resolve,reject)=>{const tx=db.transaction('pending',mode);const req=fn(tx.objectStore('pending'));tx.oncomplete=()=>resolve(req.result);tx.onerror=()=>reject(tx.error);tx.onabort=()=>reject(tx.error);});}
const list=()=>store('readonly',s=>s.getAll());
const put=x=>store('readwrite',s=>s.put(x));
const del=id=>store('readwrite',s=>s.delete(id));
function stopAudio(){if(audio){audio.pause();audio.src='';audio=null;}if(audioUrl){URL.revokeObjectURL(audioUrl);audioUrl=null;}}
function signedOut(){epoch++;member=null;stopAudio();$('notes').replaceChildren();$('inbox').hidden=true;$('login').hidden=false;}
async function enter(){
  const {member:m}=await (await api('me')).json();epoch++;member=m;
  $('identity').textContent=m==='parent-a'?'Parent A':'Parent B';$('login').hidden=true;$('inbox').hidden=false;await reconcile();
}
function showNotes(notes,expected){
  if(expected!==epoch)return;
  const cards=notes.map(n=>{
    const card=document.createElement('article'),title=document.createElement('strong'),meta=document.createElement('p'),button=document.createElement('button');
    title.textContent=n.sender===member?'You → Watch':'Watch → You';meta.textContent=new Date(n.created).toLocaleString()+' · 1 sec synthetic sound';
    const receipt=document.createElement('small');receipt.textContent=n.receipts.map(r=>r.recipient+': '+(r.listened?'Listened':r.received?'Received':'Sent')).join(' · ');
    button.textContent='Play test sound';
    button.addEventListener('click',async()=>{try{
      stopAudio();const response=await api('messages/'+n.id+'/audio');const blob=await response.blob();if(expected!==epoch)return;
      audioUrl=URL.createObjectURL(blob);audio=new Audio(audioUrl);
      audio.addEventListener('ended',async()=>{if(expected!==epoch||n.sender===member)return;try{await api('messages/'+n.id+'/receipt',{method:'PUT',headers:{'Content-Type':'application/json'},body:JSON.stringify({state:'listened'})});await reconcile();}catch(e){status('Receipt not saved: '+e.message);}},{once:true});
      await audio.play();
    }catch(e){status('Playback unavailable: '+e.message);}});
    card.append(title,meta,button,document.createElement('br'),receipt);return card;
  });$('notes').replaceChildren(...cards);
}
async function reconcile(){
  if(!member||busy)return;const who=member,expected=epoch;let rejected=null;busy=true;$('send').disabled=true;$('logout').disabled=true;
  try{
    const pending=(await list()).filter(x=>x.member===who);
    for(const item of pending){
      if(expected!==epoch)return;
      if(Date.now()-item.created>24*3600*1000){await del(item.id);status('Expired unsent test note discarded');continue;}
      try{
        const blob=await(await api('fixture')).blob();if(expected!==epoch)return;
        await api('messages',{method:'POST',headers:{'Content-Type':'audio/wav','X-Client-Id':item.id,'X-Recipients':'child'},body:blob});
        await del(item.id);
      }catch(e){if([400,403,409,410,422].includes(e.status)){rejected=e.message;break;}throw e;}
    }
    const result=await(await api('messages')).json();showNotes(result.messages,expected);
    if(expected===epoch)status(rejected?'Queued test note rejected: '+rejected+'; discard it or reconnect.':'Inbox updated');
  }catch(e){if(expected===epoch){if(e.status===401)signedOut();status(e.status===401?'Session expired. Reconnect.':'Offline or unavailable. Pending notes stay queued. '+e.message);}}
  finally{busy=false;$('send').disabled=false;$('logout').disabled=false;try{if(member)$('pending').textContent=(await list()).filter(x=>x.member===member).length+' queued';}catch{status('Local storage unavailable');}}
}
$('login').querySelector('form').addEventListener('submit',async e=>{e.preventDefault();const token=$('token').value;$('token').value='';try{await api('login',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({token})});await enter();}catch(e){status('Connection failed: '+e.message);}});
$('send').addEventListener('click',async()=>{if(!member||busy)return;try{await put({id:crypto.randomUUID(),member,created:Date.now()});await reconcile();}catch(e){status('Unable to save pending note: '+e.message);}});
$('refresh').addEventListener('click',reconcile);
$('discard').addEventListener('click',async()=>{if(!member||busy)return;const who=member;try{for(const x of await list())if(x.member===who)await del(x.id);status('Queued test notes discarded');await reconcile();}catch(e){status('Discard failed: '+e.message);}});
$('logout').addEventListener('click',async()=>{const who=member;try{await api('logout',{method:'POST'});for(const x of await list())if(x.member===who)await del(x.id);signedOut();status('Disconnected');}catch(e){status('Disconnect failed; retry online. '+e.message);}});
window.addEventListener('online',reconcile);document.addEventListener('visibilitychange',()=>{if(!document.hidden)reconcile();});
if('serviceWorker'in navigator)navigator.serviceWorker.register('/sw.js').catch(()=>status('Offline shell unavailable'));
enter().catch(()=>signedOut());
