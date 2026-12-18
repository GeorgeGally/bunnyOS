import {test} from 'node:test';
import assert from 'node:assert/strict';
import {randomBytes} from 'node:crypto';
import {mkdtempSync,rmSync,readFileSync} from 'node:fs';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {createFamily} from './family.mjs';
import {parseBattery,cleanLocation} from './find.mjs';

const PORT=18795,origin='https://127.0.0.1:'+PORT,url='http://127.0.0.1:'+PORT;
async function family(){
  const dir=mkdtempSync(join(tmpdir(),'find-')),dbPath=join(dir,'family.sqlite');
  const box={t:Date.now(),pushed:[],key:randomBytes(32),app:null,dir,dbPath};
  const deliver=async(kind,sub,note)=>{box.pushed.push({kind,sub,note});};
  box.start=async()=>{box.app=createFamily({dbPath,key:box.key,origin,normalize:async()=>{throw Error('unused');},deliver,now:()=>box.t,autoWorker:false});await new Promise((r,j)=>{box.app.server.once('error',j);box.app.server.listen(PORT,'127.0.0.1',r);});};
  box.close=()=>new Promise(r=>box.app.server.close(r));
  box.call=(path,auth={},opts={})=>fetch(url+'/api/v1/'+path,{...opts,headers:{Connection:'close',...auth,...opts.headers}});
  box.json=(method,data)=>({method,headers:{'Content-Type':'application/json',Origin:origin},body:JSON.stringify(data)});
  box.enroll=async member=>{const r=await box.call('enroll',{},box.json('POST',{code:box.app.invite(member),kind:'pwa'}));assert.equal(r.status,201);return {id:(await r.json()).id,auth:{Cookie:r.headers.get('set-cookie').split(';')[0],Origin:origin}};};
  box.pair=async parent=>{const c=await(await box.call('pair/challenge',{},{method:'POST'})).json();assert.equal((await box.call('pair/authorize',parent.auth,box.json('POST',{code:c.code}))).status,200);
    const done=await(await box.call('pair/poll',{},box.json('POST',{id:c.id,secret:c.secret}))).json();return {id:done.id,auth:{Authorization:'Bearer '+done.token}};};
  await box.start();return box;
}

test('battery header and location bounds',()=>{
  assert.deepEqual(parseBattery('73'),{battery:73,charging:false});
  assert.deepEqual(parseBattery('100+'),{battery:100,charging:true});
  for(const bad of ['','101','-1','7 3','abc',undefined])assert.equal(parseBattery(bad),null);
  const t=1_800_000_000_000;
  assert.deepEqual(cleanLocation({lat:51.5012345678,lon:-0.1,accuracy:12.4,at:t-1000},t),{lat:51.501235,lon:-0.1,accuracy:12,at:t-1000});
  for(const bad of [{lat:91,lon:0,accuracy:1,at:t},{lat:0,lon:181,accuracy:1,at:t},{lat:0,lon:0,accuracy:-1,at:t},{lat:0,lon:0,accuracy:1,at:t-2*86400000},{lat:0,lon:0,accuracy:1,at:t+3600000},{lat:'1',lon:0,accuracy:1,at:t},null])
    assert.equal(cleanLocation(bad,t),null);
});

test('a parent rings the watch, the watch fetches it, reports, and is found; stop, expiry, limits, privacy',async()=>{
  const f=await family();const {call,json}=f;
  try{
    const a=await f.enroll('parent-a'),b=await f.enroll('parent-b');
    assert.equal((await call('find',a.auth,json('POST',{action:'ring'}))).status,409,'no watch yet');
    const w=await f.pair(a);
    assert.equal((await call('devices/me/push',w.auth,json('PUT',{token:'t'.repeat(80)}))).status,200);
    // Last seen and battery ride on any watch request.
    assert.equal((await call('voice',{...w.auth,'X-Bunny-Battery':'64+'})).status,200);
    let s=(await(await call('find',a.auth)).json()).watches;
    assert.equal(s.length,1);assert.equal(s[0].id,w.id);assert.equal(s[0].battery,64);assert.equal(s[0].charging,true);assert.equal(s[0].lastSeen,f.t);assert.equal(s[0].location,null);
    // Only parents can ring or read; the watch cannot.
    assert.equal((await call('find',w.auth,json('POST',{action:'ring'}))).status,403);
    assert.equal((await call('find',w.auth)).status,403);
    assert.equal((await call('find/pending',a.auth)).status,403);
    assert.equal((await call('find',a.auth,json('POST',{action:'explode'}))).status,400);
    assert.equal((await call('find',{Cookie:a.auth.Cookie},{method:'POST',headers:{'Content-Type':'application/json',Origin:'https://evil.test'},body:'{"action":"ring"}'})).status,403);
    assert.equal((await(await call('find/pending',w.auth)).json()).find,null);
    // Ring: one push to the watch carrying only the id.
    const r=await call('find',a.auth,json('POST',{action:'ring'}));assert.equal(r.status,201);const ring=(await r.json()).find;
    assert.equal(ring.state,'sent');assert.equal(ring.by,'parent-a');
    assert.equal(f.pushed.length,1);assert.equal(f.pushed[0].kind,'fcm');assert.deepEqual(f.pushed[0].note,{find:ring.id});
    // A second press while ringing returns the same ring, no new push.
    const again=await call('find',b.auth,json('POST',{action:'ring'}));assert.equal(again.status,200);assert.equal((await again.json()).find.id,ring.id);
    const pending=(await(await call('find/pending',w.auth)).json()).find;assert.equal(pending.id,ring.id);assert.equal(pending.byLabel,'Dad');
    f.t+=1000;
    let rep=await call('find/'+ring.id+'/report',w.auth,json('POST',{state:'ringing',battery:63}));assert.equal(rep.status,200);assert.deepEqual(await rep.json(),{state:'ringing',ring:true});
    const at=f.t-500,loc={lat:51.501234,lon:-0.141234,accuracy:18,at};
    assert.equal((await call('find/'+ring.id+'/report',w.auth,json('POST',{state:'location',location:{...loc,lat:200}}))).status,400);
    assert.equal((await call('find/'+ring.id+'/report',w.auth,json('POST',{state:'location',location:loc}))).status,200);
    s=(await(await call('find',b.auth)).json()).watches[0];
    assert.equal(s.active.state,'ringing');assert.deepEqual(s.location,loc);assert.equal(s.battery,63);assert.equal(s.charging,false);
    // The watch is found by a tap.
    f.t+=2000;rep=await call('find/'+ring.id+'/report',w.auth,json('POST',{state:'found'}));assert.deepEqual(await rep.json(),{state:'found',ring:false});
    s=(await(await call('find',a.auth)).json()).watches[0];assert.equal(s.active,null);assert.equal(s.recent[0].state,'found');assert.equal(s.recent[0].endedBy,'child');
    // A report for someone else's ring, or a made-up one, is refused.
    assert.equal((await call('find/00000000-0000-4000-8000-000000000000/report',w.auth,json('POST',{state:'found'}))).status,404);
    // Parent stop: ring ends at once, a stop push follows, and the watch is told to stop on its next report.
    const second=(await(await call('find',b.auth,json('POST',{action:'ring'}))).json()).find;
    assert.equal((await call('find/'+second.id+'/report',w.auth,json('POST',{state:'ringing'}))).status,200);
    const stop=await call('find',b.auth,json('POST',{action:'stop'}));assert.equal(stop.status,200);const stopped=(await stop.json()).find;
    assert.equal(stopped.state,'stopped');assert.equal(stopped.endedBy,'parent-b');
    await new Promise(r=>setTimeout(r,20));
    assert.deepEqual(f.pushed.at(-1).note,{find:second.id,stop:true});
    assert.equal((await(await call('find/pending',w.auth)).json()).find,null);
    assert.deepEqual(await(await call('find/'+second.id+'/report',w.auth,json('POST',{state:'ringing'}))).json(),{state:'stopped',ring:false});
    // Never fetched within ten minutes: expired, so a watch switched on later stays quiet.
    const third=(await(await call('find',a.auth,json('POST',{action:'ring'}))).json()).find;
    f.t+=10*60000+1;assert.equal((await(await call('find/pending',w.auth)).json()).find,null);
    assert.equal((await(await call('find',a.auth)).json()).watches[0].recent[0].state,'expired');
    // Ringing without an answer past the cap: timeout.
    const fourth=(await(await call('find',a.auth,json('POST',{action:'ring'}))).json()).find;
    await call('find/'+fourth.id+'/report',w.auth,json('POST',{state:'ringing'}));
    f.t+=3*60000;assert.equal((await(await call('find',a.auth)).json()).watches[0].recent[0].state,'timeout');
    assert.notEqual(third.id,fourth.id);
    // Rate limit per parent: ten rings in ten minutes.
    let limited=0;for(let i=0;i<12;i++){const x=await call('find',a.auth,json('POST',{action:'ring'}));if(x.status===429)limited++;await call('find',a.auth,json('POST',{action:'stop'}));}
    assert.ok(limited>=1,'rate limited');
    // Location is sealed at rest and cleared after seven days; status survives a key rotation.
    await f.close();assert.ok(!readFileSync(f.dbPath).includes('51.501234'));
    const next=randomBytes(32);await f.start();f.app.rotateKey(next);await f.close();f.key=next;await f.start();
    assert.deepEqual((await(await call('find',a.auth)).json()).watches[0].location,loc);
    f.t+=8*86400000;f.app.cleanup();
    s=(await(await call('find',a.auth)).json()).watches[0];assert.equal(s.location,null);
    // Revoking the watch removes its status and rings.
    assert.equal((await call('devices/'+w.id,a.auth,{method:'DELETE'})).status,200);
    assert.deepEqual((await(await call('find',a.auth)).json()).watches,[]);
  }finally{if(f.app?.server.listening)await f.close();rmSync(f.dir,{recursive:true,force:true});}
});
