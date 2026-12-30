import {test} from 'node:test';
import assert from 'node:assert/strict';
import {randomBytes,randomUUID} from 'node:crypto';
import {mkdtempSync,rmSync,readFileSync,writeFileSync,readdirSync} from 'node:fs';
import {execFileSync,spawnSync} from 'node:child_process';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {createFamily,validateSubscription} from './family.mjs';
import {normalize,gainDb} from './adapters.mjs';
import {tone} from '../server.mjs';
import {icon,iconSvg,ICON_SIZES} from './icons.mjs';
test('real audio normalization, private family exchange, durable push, enrollment, revocation, deletion',async()=>{
 const dir=mkdtempSync(join(tmpdir(),'family-')),dbPath=join(dir,'family.sqlite'),origin='https://127.0.0.1:18788',url='http://127.0.0.1:18788';
 let t=Date.now(),app,key=randomBytes(32);const pushed=[];const deliver=async(kind,sub,note)=>pushed.push({kind,sub,note});
 const start=async()=>{app=createFamily({dbPath,key,origin,normalize,deliver,now:()=>t,autoWorker:false,vapidPublic:'test'});await new Promise((r,j)=>{app.server.once('error',j);app.server.listen(18788,'127.0.0.1',r);});};
 const close=()=>new Promise(r=>app.server.close(r));
 const call=(path,auth={},opts={})=>fetch(url+'/api/v1/'+path,{...opts,headers:{Connection:'close',...auth,...opts.headers}});
 const json=(method,data)=>({method,headers:{'Content-Type':'application/json',Origin:origin},body:JSON.stringify(data)});
 const enroll=async(member)=>{const code=app.invite(member),response=await call('enroll',{},json('POST',{code,kind:'pwa'}));assert.equal(response.status,201);const d=await response.json();
   assert.equal((await call('enroll',{},json('POST',{code,kind:'pwa'}))).status,401);return {id:d.id,auth:{Cookie:response.headers.get('set-cookie').split(';')[0],Origin:origin}};};
 const challenge=async()=>{const r=await call('pair/challenge',{},{method:'POST'});assert.equal(r.status,201);return r.json();};
 const poll=async c=>{const r=await call('pair/poll',{},json('POST',{id:c.id,secret:c.secret}));return {http:r.status,...await r.json()};};
 const pairWatch=async parent=>{const c=await challenge();assert.match(c.code,/^[0-9]{6}$/);assert.equal(c.ttlMs,300000);assert.equal((await poll(c)).status,'pending');
   assert.equal((await call('pair/authorize',parent.auth,json('POST',{code:c.code}))).status,200);
   const done=await poll(c);assert.equal(done.status,'paired');assert.equal(done.member,'child');assert.equal((await poll(c)).error,'pair_expired');
   return {id:done.id,auth:{Authorization:'Bearer '+done.token}};};
 const send=(who,recipients,id,bytes=tone())=>call('messages',who.auth,{method:'POST',headers:{'Content-Type':'audio/wav','X-Client-Id':id,'X-Recipients':recipients},body:bytes});
 try{
 await start();const a=await enroll('parent-a'),b=await enroll('parent-b'),child=await pairWatch(a);
 assert.equal((await call('messages')).status,401);
 assert.equal((await call('invites',child.auth,json('POST',{member:'parent-a'}))).status,403);
 assert.equal((await call('devices',child.auth)).status,403);
 assert.equal((await call('invites',a.auth,json('POST',{member:'parent-b'}))).status,201);
 assert.equal((await call('invites',a.auth,json('POST',{member:'child'}))).status,400);
 assert.throws(()=>app.invite('child'));
 assert.equal((await call('enroll',{},json('POST',{code:app.invite('parent-a'),kind:'watch'}))).status,401);
 assert.equal((await call('invites',{Cookie:a.auth.Cookie},{method:'POST',headers:{Origin:'https://evil.test','Content-Type':'application/json'},body:'{"member":"child"}'})).status,403);
 const sub={endpoint:'https://web.push.apple.com/abc123',keys:{p256dh:randomBytes(65).toString('base64url'),auth:randomBytes(16).toString('base64url')}};
 assert.throws(()=>validateSubscription({...sub,endpoint:'https://127.0.0.1/x'}));
 assert.throws(()=>validateSubscription({...sub,endpoint:'https://web.push.apple.com.evil.test/x'}));
 assert.equal((await call('devices/me/push',a.auth,json('PUT',sub))).status,200);
 assert.equal((await call('devices/me/push',child.auth,json('PUT',{token:'a'.repeat(80)}))).status,200);
 const id=randomUUID(),first=await send(child,'parent-a',id);assert.equal(first.status,201);const n=await first.json();assert.ok(n.durationMs>=900&&n.durationMs<=1300);
 assert.equal((await send(child,'parent-a',id)).status,200);
 assert.equal((await send(child,'parent-b',id)).status,409);
 assert.equal((await send(child,'parent-a',randomUUID(),Buffer.from('not audio'))).status,422);
 assert.equal((await call('messages/'+n.id+'/audio',b.auth)).status,404);
 assert.equal((await(await call('messages',b.auth)).json()).messages.length,0);
 const audio=await call('messages/'+n.id+'/audio',a.auth);assert.equal(audio.status,200);const canonical=Buffer.from(await audio.arrayBuffer());assert.equal(canonical.subarray(4,8).toString(),'ftyp');
 const range=await call('messages/'+n.id+'/audio',a.auth,{headers:{Range:'bytes=0-15'}});assert.equal(range.status,206);assert.equal((await range.arrayBuffer()).byteLength,16);
 assert.equal((await call('messages/'+n.id+'/receipt',child.auth,json('PUT',{state:'listened'}))).status,403);
 assert.equal((await call('messages/'+n.id+'/receipt',a.auth,json('PUT',{state:'listened'}))).status,200);
 await call('messages/'+n.id+'/receipt',a.auth,json('PUT',{state:'received'}));
 assert.ok((await(await call('messages',child.auth)).json()).messages[0].receipts[0].listened);
 assert.equal((await send(a,'child',randomUUID())).status,201);
 assert.equal((await send(child,'parent-a,parent-b',randomUUID())).status,201);
 // Push jobs and notes survive restart; credentials still work.
 await close();await start();await app.drain();assert.equal(pushed.length,3);
 assert.equal(pushed.filter(p=>p.kind==='fcm').length,1);
 assert.equal(pushed.filter(p=>p.kind==='web').length,2);
 assert.deepEqual(Buffer.from(await(await call('messages/'+n.id+'/audio',a.auth)).arrayBuffer()),canonical);
 assert.equal((await call('messages/'+n.id,a.auth,{method:'DELETE'})).status,403);
 assert.equal((await call('messages/'+n.id,child.auth,{method:'DELETE'})).status,200);
 assert.equal((await call('messages/'+n.id+'/audio',a.auth)).status,404);
 assert.equal((await send(child,'parent-a',id)).status,410);
 const backup=join(dir,'backup.sqlite');app.backupTo(backup);assert.ok(readFileSync(backup).length>0);assert.ok(!readFileSync(backup).includes(canonical));
 const next=randomBytes(32);app.rotateKey(next);await close();key=next;await start();
 assert.equal((await call('messages',child.auth)).status,200);
 assert.equal((await call('devices/'+child.id,a.auth,{method:'DELETE'})).status,200);
 assert.equal((await call('messages',child.auth)).status,401);
 t+=31*86400000;app.cleanup();
 assert.equal((await(await call('messages',a.auth)).json()).messages.length,0);
 await close();assert.ok(!readFileSync(dbPath).includes(canonical));
 }finally{if(app?.server.listening)await close();rmSync(dir,{recursive:true,force:true});}
});

test('parent browser session: renews on use, one year at most, survives restart, revoked at once; watch token untouched',async()=>{
 const DAY=86400000,dir=mkdtempSync(join(tmpdir(),'session-')),origin='https://127.0.0.1:18871',url='http://127.0.0.1:18871/api/v1/',key=randomBytes(32),t0=Date.now();let t=t0,app;
 const start=async()=>{app=createFamily({dbPath:join(dir,'family.sqlite'),key,origin,normalize,deliver:async()=>{},now:()=>t,autoWorker:false});await new Promise((r,j)=>{app.server.once('error',j);app.server.listen(18871,'127.0.0.1',r);});};
 const close=()=>new Promise(r=>app.server.close(r));
 const call=(path,auth,method='GET',data)=>fetch(url+path,{method,headers:{Connection:'close',Origin:origin,'Content-Type':'application/json',...auth},body:data&&JSON.stringify(data)});
 const set=r=>r.headers.get('set-cookie'),maxAge=r=>Number(/Max-Age=(\d+)/.exec(set(r))[1])*1000;
 const enroll=async m=>{const r=await call('enroll',{},'POST',{code:app.invite(m),kind:'pwa'});assert.equal(r.status,201);assert.equal(maxAge(r),90*DAY);return {id:(await r.json()).id,auth:{Cookie:set(r).split(';')[0]}};};
 try{
  await start();const a=await enroll('parent-a'),idle=await enroll('parent-b');
  const c=await(await call('pair/challenge',{},'POST')).json();assert.equal((await call('pair/authorize',a.auth,'POST',{code:c.code})).status,200);
  const watch={Authorization:'Bearer '+(await(await call('pair/poll',{},'POST',{id:c.id,secret:c.secret})).json()).token};
  // Within a day of the last renewal nothing is rewritten.
  t=t0+DAY-1;assert.equal(set(await call('me',a.auth)),null);
  // After that a use moves the end on, in the database and in the cookie, with the same token and flags.
  t=t0+60*DAY;let r=await call('me',a.auth);assert.equal(r.status,200);assert.equal((await r.json()).expires,t+90*DAY);assert.equal(maxAge(r),90*DAY);
  assert.equal(set(r).split(';')[0],a.auth.Cookie);for(const f of ['Path=/','Secure','HttpOnly','SameSite=Strict'])assert.ok(set(r).split('; ').includes(f));
  assert.equal(set(await call('me',a.auth)),null);
  r=await call('me',watch);assert.equal(set(r),null);assert.equal((await r.json()).expires,t0+90*DAY);
  // Past the first 90 days, after a restart: the used session lives, the unused one and the watch token have ended.
  await close();t=t0+91*DAY;await start();
  assert.equal((await call('me',a.auth)).status,200);assert.equal((await call('me',idle.auth)).status,401);assert.equal((await call('me',watch)).status,401);
  // Used every month it still ends a year after sign-in, and the cookie never outlives the session.
  for(let d=120;d<=360;d+=30){t=t0+d*DAY;r=await call('me',a.auth);assert.equal(r.status,200);const end=(await r.json()).expires;assert.equal(end,Math.min(t+90*DAY,t0+365*DAY));if(set(r))assert.equal(t+maxAge(r),end);}
  t=t0+365*DAY-1;assert.equal((await call('me',a.auth)).status,200);t++;assert.equal((await call('me',a.auth)).status,401);
  // Sign-out when a renewal is due clears the cookie and ends the session; another parent device can be ended too.
  const x=await enroll('parent-a'),y=await enroll('parent-b');t+=30*DAY;
  assert.equal((await call('devices/'+y.id,x.auth,'DELETE')).status,200);r=await call('me',y.auth);assert.equal(r.status,401);assert.equal(set(r),null);
  t+=30*DAY;r=await call('session',x.auth,'DELETE');assert.equal(r.status,200);assert.equal(maxAge(r),0);assert.equal(set(r).split(';')[0],'__Host-bunny=');assert.equal((await call('me',x.auth)).status,401);
 }finally{if(app?.server.listening)await close();rmSync(dir,{recursive:true,force:true});}
});

test('normalizes the actual browser and watch containers; rejects overlong audio',async()=>{
 const dir=mkdtempSync(join(tmpdir(),'codec-'));
 try{
   const source=join(dir,'tone.wav');writeFileSync(source,tone());
   for(const [ext,type,args] of [['m4a','audio/mp4',['-c:a','aac']],['webm','audio/webm',['-c:a','libopus']]]){
     const out=join(dir,'tone.'+ext);
     execFileSync('ffmpeg',['-nostdin','-v','error','-i',source,...args,'-y',out]);
     const result=await normalize(readFileSync(out),type);
     assert.equal(result.bytes.subarray(4,8).toString(),'ftyp');
     assert.ok(result.durationMs>=900&&result.durationMs<=1300);
   }
   const long=join(dir,'long.wav');execFileSync('ffmpeg',['-nostdin','-v','error','-f','lavfi','-i','sine=frequency=440:sample_rate=16000','-t','40','-y',long]);
   await assert.rejects(normalize(readFileSync(long),'audio/wav'),e=>e.status===422);
 }finally{rmSync(dir,{recursive:true,force:true});}
});

test('watch pairing: short code, parent authorisation, single use, expiry, lockout and rate limits',async()=>{
 const dir=mkdtempSync(join(tmpdir(),'pairing-')),origin='https://127.0.0.1:18789',url='http://127.0.0.1:18789';
 let t=Date.now();const app=createFamily({dbPath:join(dir,'family.sqlite'),key:randomBytes(32),origin,normalize,deliver:async()=>{},now:()=>t,autoWorker:false});
 await new Promise((r,j)=>{app.server.once('error',j);app.server.listen(18789,'127.0.0.1',r);});
 const call=(path,auth={},opts={})=>fetch(url+'/api/v1/'+path,{...opts,headers:{Connection:'close',...auth,...opts.headers}});
 const json=(method,data)=>({method,headers:{'Content-Type':'application/json',Origin:origin},body:JSON.stringify(data)});
 const parent=async m=>{const r=await call('enroll',{},json('POST',{code:app.invite(m),kind:'pwa'}));assert.equal(r.status,201);return {Cookie:r.headers.get('set-cookie').split(';')[0],Origin:origin};};
 const challenge=async(ip='10.0.0.1')=>{const r=await call('pair/challenge',{'X-Forwarded-For':ip},{method:'POST'});return {http:r.status,...await r.json()};};
 const poll=async(c,secret=c.secret)=>{const r=await call('pair/poll',{},json('POST',{id:c.id,secret}));return {http:r.status,...await r.json()};};
 const authorize=async(who,code)=>{const r=await call('pair/authorize',who,json('POST',{code}));return {http:r.status,...await r.json()};};
 try{
  const a=await parent('parent-a'),b=await parent('parent-b');
  let c=await challenge();assert.equal(c.http,201);assert.match(c.code,/^[0-9]{6}$/);assert.match(c.secret,/^[a-f0-9]{64}$/);assert.equal(c.ttlMs,300000);
  assert.equal((await call('pair/authorize',{},json('POST',{code:c.code}))).status,401);
  // A wrong secret learns nothing and does not consume the challenge.
  assert.equal((await poll(c,'0'.repeat(64))).http,404);assert.equal((await poll(c)).status,'pending');
  // A new challenge replaces the open one: only one is open at a time.
  const second=await challenge('10.0.0.2');assert.equal((await poll(c)).http,404);assert.equal((await poll(second)).status,'pending');
  // Malformed and wrong codes are refused; the right one pairs once and the token works as the watch.
  assert.equal((await authorize(a,'abc')).http,400);
  const wrong=second.code==='000000'?'111111':'000000';assert.equal((await authorize(a,wrong)).error,'invalid_code');
  assert.equal((await authorize(b,second.code)).http,200);
  const paired=await poll(second);assert.equal(paired.status,'paired');assert.equal(paired.member,'child');assert.match(paired.token,/^[a-f0-9]{64}$/);
  assert.equal((await call('me',{Authorization:'Bearer '+paired.token})).status,200);
  assert.equal((await poll(second)).http,404);
  assert.equal((await authorize(a,second.code)).error,'no_pairing');
  // A watch cannot authorise another watch.
  const third=await challenge('10.0.0.5');assert.equal((await call('pair/authorize',{Authorization:'Bearer '+paired.token},json('POST',{code:third.code}))).status,403);
  // Expiry after five minutes; an authorised but uncollected watch is revoked with it.
  const stale=await challenge('10.0.0.3');assert.equal((await authorize(a,stale.code)).http,200);
  t+=5*60000+1;app.cleanup();assert.equal((await poll(stale)).http,404);
  const children=(await(await call('devices',a)).json()).devices.filter(d=>d.member==='child');assert.equal(children.length,2);assert.equal(children.filter(d=>!d.revoked).length,1);
  // Five wrong tries lock the challenge, even for the right code.
  const locked=await challenge('10.0.0.4');const bad=locked.code==='123456'?'654321':'123456';
  for(let i=0;i<4;i++)assert.equal((await authorize(a,bad)).error,'invalid_code');
  assert.equal((await authorize(a,bad)).error,'pairing_locked');assert.equal((await authorize(a,locked.code)).error,'pairing_locked');
  assert.equal((await poll(locked)).status,'locked');
  // Challenge creation is limited per address and overall.
  for(let i=0;i<5;i++)assert.equal((await challenge('10.0.1.1')).http,201);
  assert.equal((await challenge('10.0.1.1')).http,429);
  for(let i=0;i<20;i++)if((await challenge('10.0.2.'+i)).http===429)break;
  assert.equal((await challenge('10.0.3.1')).http,429);
 }finally{await new Promise(r=>app.server.close(r));rmSync(dir,{recursive:true,force:true});}
});

function loudness(bytes){
 const dir=mkdtempSync(join(tmpdir(),'loud-'));
 try{
   const f=join(dir,'n.m4a');writeFileSync(f,bytes);
   const r=spawnSync('ffmpeg',['-nostdin','-nostats','-hide_banner','-i',f,'-af','ebur128=peak=true','-f','null','-'],{encoding:'utf8'});
   const sum=r.stderr.slice(r.stderr.lastIndexOf('Summary:'));
   return {lufs:Number(/I:\s+(-?[\d.]+) LUFS/.exec(sum)[1]),peak:Number(/Peak:\s+(-?[\d.]+) dBFS/.exec(sum)[1])};
 }finally{rmSync(dir,{recursive:true,force:true});}
}
function synth(dir,name,gainDb,codec){
 // speech-like: syllable-modulated harmonics over a pink noise floor
 const wav=join(dir,name+'.wav'),out=join(dir,name+'.'+codec.ext);
 execFileSync('ffmpeg',['-nostdin','-v','error','-y','-f','lavfi','-i',"aevalsrc='(0.6*sin(2*PI*140*t)+0.4*sin(2*PI*280*t)+0.3*sin(2*PI*560*t)+0.2*sin(2*PI*1120*t)+0.1*sin(2*PI*2400*t))*pow(max(0,sin(2*PI*3.5*t)),2)':s=44100:d=5",'-f','lavfi','-i','anoisesrc=a=0.01:c=pink:s=44100:d=5','-filter_complex','[0][1]amix=inputs=2:normalize=0,volume='+gainDb+'dB,aformat=channel_layouts=mono','-c:a','pcm_s16le',wav]);
 execFileSync('ffmpeg',['-nostdin','-v','error','-y','-i',wav,...codec.args,out]);
 return readFileSync(out);
}
test('voice notes come out unclipped with AAC headroom and in the watch format whatever the input level',async()=>{
 const dir=mkdtempSync(join(tmpdir(),'level-'));
 const codecs=[{ext:'m4a',type:'audio/mp4',args:['-c:a','aac','-b:a','48k','-ar','24000']},{ext:'webm',type:'audio/webm',args:['-c:a','libopus','-b:a','48k']}];
 try{
   for(const c of codecs)for(const [name,gain] of [['quiet',-30],['normal',-12],['hot',6]]){
     const out=await normalize(synth(dir,name+c.ext,gain,c),c.type);
     const {lufs,peak}=loudness(out.bytes);
     const probe=JSON.parse(execFileSync('ffprobe',['-v','error','-select_streams','a:0','-show_entries','stream=codec_name,profile,sample_rate,channels,bit_rate','-of','json','-f','mov','-i','pipe:0'],{input:out.bytes}).toString()).streams[0];
     const label=name+' '+c.ext;
     // The -3 dBFS limiter trims loud notes a little; boost is capped at +18 dB, so very quiet notes stay quieter than the target instead of amplifying noise.
     if(name==='quiet')assert.ok(lufs<=-20&&lufs>=-28,label+' loudness '+lufs);else assert.ok(lufs<=-15&&lufs>=-19.5,label+' loudness '+lufs);
     assert.ok(peak<=-1.2,label+' true peak '+peak);
     assert.equal(probe.codec_name,'aac');assert.equal(probe.profile,'LC');assert.equal(probe.channels,1);assert.equal(probe.sample_rate,'48000');
     assert.ok(Number(probe.bit_rate)>=64000&&Number(probe.bit_rate)<=100000,label+' bitrate '+probe.bit_rate);
     assert.equal(out.bytes.subarray(4,8).toString(),'ftyp');
   }
 }finally{rmSync(dir,{recursive:true,force:true});}
});

test('gain math: targets -16 LUFS, caps boost at +18 dB, leaves silence alone',()=>{
 const rep=i=>'Summary:\n  Integrated loudness:\n    I:         '+i+' LUFS\n';
 assert.equal(gainDb(rep('-30.0')),14);
 assert.equal(gainDb(rep('-40.0')),18);
 assert.equal(gainDb(rep('-8.0')),-8);
 assert.equal(gainDb(rep('-62.0')),18);
 assert.equal(gainDb(rep('-70.0')),0);
 assert.equal(gainDb(rep('-inf')),0);
 assert.equal(gainDb(''),0);
});

test('friend chats: parent-only server-to-server proxy to the BunnyVoice gateway',async()=>{
 const dir=mkdtempSync(join(tmpdir(),'chats-')),origin='https://127.0.0.1:18790',url='http://127.0.0.1:18790';
 const calls=[];let mode='ok';
 const friendChats=async(method,path)=>{calls.push([method,path]);if(mode==='down')throw Error('connect ECONNREFUSED secret-host');if(method==='DELETE')return {status:path.endsWith('11111111-1111-1111-1111-111111111111')?200:404,body:null};
  return {status:200,body:{retentionDays:90,conversations:[{id:'11111111-1111-1111-1111-111111111111',created:5,friend:'sprout',child:'hello there',reply:'Hi!',mood:'happy',flagged:true,replaced:true,fallback:false,extra:'dropped'}]}};};
 const mkApp=fc=>createFamily({dbPath:join(dir,'f'+Math.random()+'.sqlite'),key:randomBytes(32),origin,normalize,deliver:async()=>{},autoWorker:false,friendChats:fc});
 let app=mkApp(friendChats);
 await new Promise((r,j)=>{app.server.once('error',j);app.server.listen(18790,'127.0.0.1',r);});
 const call=(path,auth={},opts={})=>fetch(url+'/api/v1/'+path,{...opts,headers:{Connection:'close',...auth,...opts.headers}});
 const json=(method,data)=>({method,headers:{'Content-Type':'application/json',Origin:origin},body:JSON.stringify(data)});
 const r0=await call('enroll',{},json('POST',{code:app.invite('parent-a'),kind:'pwa'}));const auth={Cookie:r0.headers.get('set-cookie').split(';')[0],Origin:origin};
 assert.equal((await call('friend-chats')).status,401);
 const list=await call('friend-chats',auth);assert.equal(list.status,200);
 const j=await list.json();assert.equal(j.conversations[0].child,'hello there');assert.equal(j.conversations[0].flagged,true);assert.equal(j.conversations[0].extra,undefined);
 await call('friend-chats?flagged=1',auth);
 assert.deepEqual(calls.map(c=>c.join(' ')),['GET /v1/parent/conversations?limit=100','GET /v1/parent/flagged?limit=100']);
 assert.equal((await call('friend-chats/11111111-1111-1111-1111-111111111111',auth,{method:'DELETE'})).status,200);
 assert.equal((await call('friend-chats/22222222-2222-2222-2222-222222222222',auth,{method:'DELETE'})).status,404);
 assert.equal((await call('friend-chats/not-an-id',auth,{method:'DELETE'})).status,404);
 assert.equal((await call('friend-chats',auth,{method:'POST'})).status,404);
 mode='down';const bad=await call('friend-chats',auth);assert.equal(bad.status,502);assert.ok(!(await bad.text()).includes('secret-host'));
 await new Promise(r=>app.server.close(r));
 app=mkApp(null);await new Promise(r=>app.server.listen(18790,'127.0.0.1',r));
 const r1=await call('enroll',{},json('POST',{code:app.invite('parent-b'),kind:'pwa'}));
 assert.equal((await call('friend-chats',{Cookie:r1.headers.get('set-cookie').split(';')[0],Origin:origin})).status,503);
 await new Promise(r=>app.server.close(r));rmSync(dir,{recursive:true});
});

test('friend facts: parents list, edit, delete and forget all through the gateway; the watch cannot',async()=>{
 const dir=mkdtempSync(join(tmpdir(),'facts-')),origin='https://127.0.0.1:18797',url='http://127.0.0.1:18797',ID='11111111-1111-1111-1111-111111111111',GONE='22222222-2222-2222-2222-222222222222';
 const calls=[];let mode='ok';
 const friendChats=async(method,path,body)=>{calls.push([method,path,...(body?[JSON.stringify(body)]:[])].join(' '));if(mode==='down')throw Error('secret-host');
  if(path.endsWith(GONE))return {status:404,body:null};if(method==='PUT')return {status:/street/i.test(body.text)?400:200,body:null};
  return {status:200,body:{max:200,learning:{running:true,done:20,total:60,found:4,failed:false,extra:'dropped'},facts:[{id:ID,created:5,updated:6,text:'Loves snails',category:'pets',about:'mum',key:'dropped'}]}};};
 const app=createFamily({dbPath:join(dir,'f.sqlite'),key:randomBytes(32),origin,normalize,deliver:async()=>{},autoWorker:false,friendChats,voice:{token:'t',url:'https://gateway.test'}});
 await new Promise((r,j)=>{app.server.once('error',j);app.server.listen(18797,'127.0.0.1',r);});
 const call=(path,auth={},opts={})=>fetch(url+'/api/v1/'+path,{...opts,headers:{Connection:'close',...auth,...opts.headers}});
 const json=(method,data)=>({method,headers:{'Content-Type':'application/json',Origin:origin},body:JSON.stringify(data)});
 try{
  const r0=await call('enroll',{},json('POST',{code:app.invite('parent-a'),kind:'pwa'})),auth={Cookie:r0.headers.get('set-cookie').split(';')[0],Origin:origin};
  const c=await(await call('pair/challenge',{},{method:'POST'})).json();await call('pair/authorize',auth,json('POST',{code:c.code}));
  const watch={Authorization:'Bearer '+(await(await call('pair/poll',{},json('POST',{id:c.id,secret:c.secret}))).json()).token};
  assert.equal((await call('friend-facts')).status,401);
  for(const o of [{},{method:'DELETE'}])assert.equal((await call('friend-facts',watch,o)).status,403);
  assert.equal((await call('friend-facts/learn',watch,{method:'POST'})).status,403);
  assert.deepEqual(calls,[]);
  assert.deepEqual(await(await call('friend-facts',auth)).json(),{facts:[{id:ID,created:5,text:'Loves snails',category:'pets',about:'mum'}],learning:{running:true,done:20,total:60,found:4,failed:false}});
  assert.equal((await call('friend-facts/'+ID,auth,json('PUT',{text:'Loves slugs',extra:1}))).status,200);
  const bad=await call('friend-facts/'+ID,auth,json('PUT',{text:'4 Plum Street'}));assert.equal(bad.status,400);assert.equal((await bad.json()).error,'private_fact');
  assert.equal((await call('friend-facts/'+ID,auth,json('PUT',{}))).status,400);
  assert.equal((await call('friend-facts/'+ID,auth,{method:'DELETE'})).status,200);
  assert.equal((await call('friend-facts/'+GONE,auth,{method:'DELETE'})).status,404);
  assert.equal((await call('friend-facts',auth,{method:'DELETE'})).status,200);
  assert.deepEqual(calls.slice(1),['PUT /v1/parent/facts/'+ID+' {"text":"Loves slugs"}','PUT /v1/parent/facts/'+ID+' {"text":"4 Plum Street"}','DELETE /v1/parent/facts/'+ID,'DELETE /v1/parent/facts/'+GONE,'DELETE /v1/parent/facts']);
  // learning from past chats carries the names the parent set, whatever the page sends, so the gateway can leave them out
  await call('voice',auth,json('PUT',{names:['Zubi']}));
  assert.deepEqual(await(await call('friend-facts/learn',auth,json('POST',{names:['x']}))).json(),{learning:{running:true,done:20,total:60,found:4,failed:false}});
  assert.equal(calls.at(-1),'POST /v1/parent/facts/learn {"names":["Zubi"]}');
  assert.equal((await call('friend-facts/learn',auth)).status,404);
  const n=calls.length;for(const [x,o] of [['friend-facts/nope',{method:'DELETE'}],['friend-facts/',{method:'DELETE'}],['friend-facts',json('PUT',{text:'x'})],['friend-facts/'+ID,{}]])assert.equal((await call(x,auth,o)).status,404,x);
  assert.equal(calls.length,n);
  mode='down';const down=await call('friend-facts',auth);assert.equal(down.status,502);assert.ok(!(await down.text()).includes('secret-host'));
 }finally{await new Promise(r=>app.server.close(r));rmSync(dir,{recursive:true});}
});

test('emergency contact: parents read, set and remove it through the gateway; the watch cannot, and nothing is kept here',async()=>{
 const dir=mkdtempSync(join(tmpdir(),'contact-')),origin='https://127.0.0.1:18797',url='http://127.0.0.1:18797',C={name:'Mommy',number:'555-0100'};
 const calls=[];let down=false,contact=null;
 const friendChats=async(method,path,body)=>{if(down)throw Error('secret-host');calls.push(method+' '+path);
  if(method==='PUT'){if(body.number.length<6)return {status:400,body:null};contact=body;}if(method==='DELETE')contact=null;return {status:200,body:{contact}};};
 const app=createFamily({dbPath:join(dir,'f.sqlite'),key:randomBytes(32),origin,normalize,deliver:async()=>{},autoWorker:false,friendChats});
 await new Promise((r,j)=>{app.server.once('error',j);app.server.listen(18797,'127.0.0.1',r);});
 const call=(path,auth={},opts={})=>fetch(url+'/api/v1/'+path,{...opts,headers:{Connection:'close',...auth,...opts.headers}});
 const json=(method,data)=>({method,headers:{'Content-Type':'application/json',Origin:origin},body:JSON.stringify(data)});
 try{
  const r0=await call('enroll',{},json('POST',{code:app.invite('parent-a'),kind:'pwa'})),auth={Cookie:r0.headers.get('set-cookie').split(';')[0],Origin:origin};
  const c=await(await call('pair/challenge',{},{method:'POST'})).json();await call('pair/authorize',auth,json('POST',{code:c.code}));
  const watch={Authorization:'Bearer '+(await(await call('pair/poll',{},json('POST',{id:c.id,secret:c.secret}))).json()).token};
  assert.equal((await call('friend-contact')).status,401);
  for(const o of [{},json('PUT',C),{method:'DELETE'}])assert.equal((await call('friend-contact',watch,o)).status,403);
  assert.deepEqual(calls,[]);
  assert.deepEqual(await(await call('friend-contact',auth)).json(),{contact:null});
  assert.deepEqual(await(await call('friend-contact',auth,json('PUT',{...C,extra:1}))).json(),{contact:C});
  for(const bad of [{},{name:'Mommy'},{name:'Mommy',number:'555'}]){const r=await call('friend-contact',auth,json('PUT',bad));assert.equal(r.status,400);assert.equal((await r.json()).error,'invalid_contact');}
  assert.deepEqual(await(await call('friend-contact',auth)).json(),{contact:C});
  assert.ok(!Buffer.concat(readdirSync(dir).map(f=>readFileSync(join(dir,f)))).includes('555-0100'));
  assert.deepEqual(await(await call('friend-contact',auth,{method:'DELETE'})).json(),{contact:null});
  down=true;const r=await call('friend-contact',auth);assert.equal(r.status,502);assert.ok(!(await r.text()).includes('secret-host'));
 }finally{await new Promise(r=>app.server.close(r));rmSync(dir,{recursive:true});}
});

test('installed app is named Bunny, with bunny icons, maskable entries and a fresh shell cache',()=>{
 const web=new URL('./web/',import.meta.url),read=f=>readFileSync(new URL(f,web),'utf8'),m=JSON.parse(read('manifest.webmanifest'));
 assert.equal(m.name,'Bunny');assert.equal(m.short_name,'Bunny');
 for(const size of [192,512])for(const purpose of ['any','maskable'])assert.ok(m.icons.some(i=>i.sizes===size+'x'+size&&i.purpose===purpose&&i.src==='/icon-'+size+'.png'));
 const html=read('index.html');assert.match(html,/<title>Bunny<\/title>/);assert.match(html,/apple-mobile-web-app-title" content="Bunny"/);assert.match(html,/apple-touch-icon" sizes="180x180" href="\/apple-touch-icon.png"/);
 const sw=read('sw.js');assert.match(sw,/bunnytalk-family-shell-v20/);for(const p of ['/icon-192.png','/icon-512.png','/apple-touch-icon.png','/favicon-32.png'])assert.ok(sw.includes("'"+p+"'"));
 for(const [path,size] of Object.entries(ICON_SIZES)){const png=icon(size);assert.equal(png.readUInt32BE(16),size);assert.equal(png.readUInt32BE(20),size);}
 assert.match(iconSvg(),/^<svg /);
});

test('a note a parent deletes leaves the watch list, and the watch is told at once; the watch deleting its own tells nobody',async()=>{
 const dir=mkdtempSync(join(tmpdir(),'family-')),origin='https://127.0.0.1:18795',url='http://127.0.0.1:18795';
 const pushed=[];const fake=async()=>({bytes:Buffer.from('note'),durationMs:1000});
 const app=createFamily({dbPath:join(dir,'family.sqlite'),key:randomBytes(32),origin,normalize:fake,deliver:async(kind,sub,note)=>pushed.push({kind,note}),autoWorker:false,vapidPublic:'test'});
 await new Promise((r,j)=>{app.server.once('error',j);app.server.listen(18795,'127.0.0.1',r);});
 const call=(path,auth={},opts={})=>fetch(url+'/api/v1/'+path,{...opts,headers:{Connection:'close',...auth,...opts.headers}});
 const json=(method,data)=>({method,headers:{'Content-Type':'application/json',Origin:origin},body:JSON.stringify(data)});
 const send=(who,recipients)=>call('messages',who.auth,{method:'POST',headers:{'Content-Type':'audio/wav','X-Client-Id':randomUUID(),'X-Recipients':recipients},body:Buffer.from('RIFF')});
 const listed=async(who,id)=>(await(await call('messages',who.auth)).json()).messages.some(m=>m.id===id);
 const settle=()=>new Promise(r=>setTimeout(r,50));
 try{
  const r=await call('enroll',{},json('POST',{code:app.invite('parent-a'),kind:'pwa'}));
  const dad={auth:{Cookie:r.headers.get('set-cookie').split(';')[0],Origin:origin}};
  const c=await(await call('pair/challenge',{},{method:'POST'})).json();
  assert.equal((await call('pair/authorize',dad.auth,json('POST',{code:c.code}))).status,200);
  const done=await(await call('pair/poll',{},json('POST',{id:c.id,secret:c.secret}))).json();
  const watch={auth:{Authorization:'Bearer '+done.token}};
  assert.equal((await call('devices/me/push',watch.auth,json('PUT',{token:'a'.repeat(80)}))).status,200);

  const note=await(await send(dad,'child')).json();
  assert.ok(await listed(watch,note.id));
  await app.drain();await settle();const before=pushed.length;
  assert.equal((await call('messages/'+note.id,dad.auth,{method:'DELETE'})).status,200);
  await settle();
  assert.deepEqual(pushed.slice(before),[{kind:'fcm',note:{notes:true}}]);
  assert.equal(await listed(watch,note.id),false);

  const own=await(await send(watch,'parent-a')).json();
  await app.drain();await settle();const later=pushed.length;
  assert.equal((await call('messages/'+own.id,watch.auth,{method:'DELETE'})).status,200);
  await settle();
  assert.equal(pushed.length,later);
  assert.equal(await listed(watch,own.id),false);
 }finally{await new Promise(r=>app.server.close(r));app.close?.();rmSync(dir,{recursive:true,force:true});}
});
