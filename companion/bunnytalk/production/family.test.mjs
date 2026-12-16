import {test} from 'node:test';
import assert from 'node:assert/strict';
import {randomBytes,randomUUID} from 'node:crypto';
import {mkdtempSync,rmSync,readFileSync,writeFileSync} from 'node:fs';
import {execFileSync} from 'node:child_process';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {createFamily,validateSubscription} from './family.mjs';
import {normalize} from './adapters.mjs';
import {tone} from '../server.mjs';
test('real audio normalization, private family exchange, durable push, enrollment, revocation, deletion',async()=>{
 const dir=mkdtempSync(join(tmpdir(),'family-')),dbPath=join(dir,'family.sqlite'),origin='https://127.0.0.1:18788',url='http://127.0.0.1:18788';
 let t=Date.now(),app,key=randomBytes(32);const pushed=[];const deliver=async(kind,sub,note)=>pushed.push({kind,sub,note});
 const start=async()=>{app=createFamily({dbPath,key,origin,normalize,deliver,now:()=>t,autoWorker:false,vapidPublic:'test'});await new Promise((r,j)=>{app.server.once('error',j);app.server.listen(18788,'127.0.0.1',r);});};
 const close=()=>new Promise(r=>app.server.close(r));
 const call=(path,auth={},opts={})=>fetch(url+'/api/v1/'+path,{...opts,headers:{Connection:'close',...auth,...opts.headers}});
 const json=(method,data)=>({method,headers:{'Content-Type':'application/json',Origin:origin},body:JSON.stringify(data)});
 const enroll=async(member,kind)=>{const code=app.invite(member),response=await call('enroll',{},json('POST',{code,kind}));assert.equal(response.status,201);const d=await response.json();
   assert.equal((await call('enroll',{},json('POST',{code,kind}))).status,401);return {id:d.id,auth:kind==='watch'?{Authorization:'Bearer '+d.token}:{Cookie:response.headers.get('set-cookie').split(';')[0],Origin:origin}};};
 const send=(who,recipients,id,bytes=tone())=>call('messages',who.auth,{method:'POST',headers:{'Content-Type':'audio/wav','X-Client-Id':id,'X-Recipients':recipients},body:bytes});
 try{
 await start();const a=await enroll('parent-a','pwa'),b=await enroll('parent-b','pwa'),child=await enroll('child','watch');
 assert.equal((await call('messages')).status,401);
 assert.equal((await call('invites',child.auth,json('POST',{member:'parent-a'}))).status,403);
 assert.equal((await call('devices',child.auth)).status,403);
 assert.equal((await call('invites',{Cookie:a.auth.Cookie},json('POST',{member:'child'}))).status,201);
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
