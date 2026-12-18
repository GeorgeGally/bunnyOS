// Location tracking on the family server. Every position here is invented: open sea, nowhere near anyone.
import {test} from 'node:test';
import assert from 'node:assert/strict';
import {randomBytes} from 'node:crypto';
import {mkdtempSync,rmSync,readFileSync,readdirSync} from 'node:fs';
import {DatabaseSync} from 'node:sqlite';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {createFamily} from './family.mjs';
import {cleanPoint,BATCH,KEEP_MS,QUEUE_MS} from './track.mjs';

const PORT=18797,origin='https://127.0.0.1:'+PORT,url='http://127.0.0.1:'+PORT,MIN=60000,DAY=86400000;
async function family(){
  const dir=mkdtempSync(join(tmpdir(),'track-')),dbPath=join(dir,'family.sqlite');
  const f={t:Date.now(),pushed:[],key:randomBytes(32),app:null,dir,dbPath};
  f.start=async()=>{f.app=createFamily({dbPath,key:f.key,origin,normalize:async()=>{throw Error('unused');},deliver:async(kind,sub,note)=>{f.pushed.push(note);},now:()=>f.t,autoWorker:false});await new Promise((r,j)=>{f.app.server.once('error',j);f.app.server.listen(PORT,'127.0.0.1',r);});};
  f.close=()=>new Promise(r=>f.app.server.close(r));
  f.call=(path,auth={},opts={})=>fetch(url+'/api/v1/'+path,{...opts,headers:{Connection:'close',...auth,...opts.headers}});
  f.json=(method,data)=>({method,headers:{'Content-Type':'application/json',Origin:origin},body:JSON.stringify(data)});
  f.enroll=async member=>{const r=await f.call('enroll',{},f.json('POST',{code:f.app.invite(member),kind:'pwa'}));assert.equal(r.status,201);return {Cookie:r.headers.get('set-cookie').split(';')[0],Origin:origin};};
  f.pair=async parent=>{const c=await(await f.call('pair/challenge',{},{method:'POST'})).json();assert.equal((await f.call('pair/authorize',parent,f.json('POST',{code:c.code}))).status,200);
    const done=await(await f.call('pair/poll',{},f.json('POST',{id:c.id,secret:c.secret}))).json();return {id:done.id,auth:{Authorization:'Bearer '+done.token}};};
  f.put=(auth,data)=>f.call('track',auth,f.json('PUT',data));
  f.send=async(w,points,state='moving')=>f.call('track/points',w.auth,f.json('POST',{state,points}));
  f.trail=async(auth,from=f.t-DAY,to=f.t+1)=>(await(await f.call(`track/trail?from=${from}&to=${to}`,auth)).json()).points;
  f.end=async()=>{await f.close();rmSync(dir,{recursive:true,force:true});};
  await f.start();return f;
}
const point=(at,i=0)=>({lat:10+i/1000,lon:-40,accuracy:12,at});

test('what counts as a position',()=>{
  const t=1_800_000_000_000;
  assert.deepEqual(cleanPoint({lat:10.12345678,lon:-40,accuracy:12.4,at:t-5},t),{lat:10.123457,lon:-40,accuracy:12,at:t-5});
  assert.ok(cleanPoint(point(t-QUEUE_MS),t),'as old as the watch keeps them');
  for(const bad of [null,[],{...point(t),lat:91},{...point(t),lon:181},{...point(t),accuracy:-1},{...point(t),lat:'10'},point(t-QUEUE_MS-2*3600000),point(t+3600000)])assert.equal(cleanPoint(bad,t),null);
});

test('off until a parent switches it on; only parents read and change it; off stores nothing',async()=>{
  const f=await family();
  try{
    const a=await f.enroll('parent-a'),b=await f.enroll('parent-b'),w=await f.pair(a);
    await f.call('devices/me/push',w.auth,f.json('PUT',{token:'t'.repeat(80)}));
    let s=await(await f.call('track',a)).json();
    assert.equal(s.enabled,false);assert.equal(s.precise,false);
    assert.deepEqual(await(await f.call('track',w.auth)).json(),{enabled:false,precise:false,since:null});
    let r=await(await f.send(w,[point(f.t)])).json();
    assert.equal(r.stored,0);assert.equal(r.enabled,false);assert.deepEqual(await f.trail(a),[]);

    // No session, the wrong role, the wrong origin.
    for(const path of ['track','track/trail?from=1&to=2'])assert.equal((await f.call(path)).status,401);
    assert.equal((await f.call('track/points',{},f.json('POST',{state:'moving',points:[]}))).status,401);
    assert.equal((await f.put(w.auth,{enabled:true})).status,403,'the watch cannot switch it');
    assert.equal((await f.call('track',w.auth,{method:'DELETE',headers:{Origin:origin}})).status,403);
    assert.notEqual((await f.call(`track/trail?from=${f.t-DAY}&to=${f.t}`,w.auth)).status,200,'the watch cannot read the trail');
    assert.notEqual((await f.call('track/points',a,f.json('POST',{state:'moving',points:[]}))).status,200,'a parent cannot add positions');
    assert.equal((await f.call('track',{Cookie:a.Cookie},{method:'PUT',headers:{'Content-Type':'application/json',Origin:'https://evil.test'},body:'{"enabled":true}'})).status,403);
    for(const bad of [{},{enabled:'yes'},{precise:1},[],null])assert.equal((await f.put(a,bad)).status,400);

    // On: the watch is told to ask again, by a push that says nothing else.
    s=await(await f.put(b,{enabled:true})).json();assert.equal(s.enabled,true);assert.equal(s.byLabel,'Mum');assert.equal(s.since,f.t);
    assert.deepEqual(f.pushed.at(-1),{track:true});
    assert.deepEqual(await(await f.put(a,{precise:true})).json().then(x=>[x.enabled,x.precise]),[true,true]);
    assert.deepEqual(await(await f.call('track',w.auth)).json(),{enabled:true,precise:true,since:f.t});
    f.t+=MIN;assert.equal((await(await f.send(w,[point(f.t)])).json()).stored,1);

    // Off again: what still arrives is refused, also after switching on again (recorded while it was off).
    f.t+=MIN;await f.put(a,{enabled:false});
    const meanwhile=f.t+5*MIN;f.t+=10*MIN;
    r=await(await f.send(w,[point(meanwhile)])).json();assert.deepEqual([r.stored,r.enabled],[0,false]);
    await f.put(a,{enabled:true});assert.equal((await(await f.send(w,[point(meanwhile)])).json()).stored,0);
    assert.equal((await f.trail(a)).length,1);
  }finally{await f.end();}
});

test('batches: late, repeated and nonsense positions; the newest is the one on the map',async()=>{
  const f=await family();
  try{
    const a=await f.enroll('parent-a'),w=await f.pair(a);await f.put(a,{enabled:true});
    const start=f.t;f.t+=2*DAY;
    const late=Array.from({length:BATCH},(_,i)=>point(start+(i+1)*2*MIN,i));
    assert.equal((await(await f.send(w,late)).json()).stored,BATCH);
    // The answer was lost: the watch sends the same again, and nothing is doubled.
    assert.equal((await f.send(w,late)).status,200);
    assert.equal((await f.trail(a,start,start+DAY)).length,BATCH);
    assert.equal((await f.send(w,[...late,point(f.t)])).status,400,'more than a batch');
    assert.equal((await f.send(w,[],'elsewhere')).status,400);
    const r=await(await f.send(w,[{...point(f.t),lat:400},point(f.t-MIN,7)],'still')).json();assert.equal(r.stored,1);
    // The newest position wins on the Find page, whatever order batches come in.
    await f.send(w,[point(start+MIN,3)],'still');
    const find=(await(await f.call('find',a)).json()).watches[0];
    assert.equal(find.location.at,f.t-MIN);assert.equal(find.location.lat,10.007);
    const s=await(await f.call('track',a)).json();assert.equal(s.watches[0].state,'still');assert.equal(s.watches[0].stateAt,f.t);
    // In order of time, one day at most per request.
    const day=await f.trail(a,start,start+DAY);assert.deepEqual(day.map(p=>p.at),[...day.map(p=>p.at)].sort((x,y)=>x-y));
    for(const bad of ['','?from=1','?from=5&to=4',`?from=0&to=${2*DAY}`,'?from=1&to=2&device=x'])assert.equal((await f.call('track/trail'+bad,a)).status,400);
  }finally{await f.end();}
});

test('sealed at rest, rekeyed, gone after 14 days, on clear, revoke and reset, never logged',async()=>{
  const f=await family();const said=[],out=['log','info','warn','error'].map(k=>[k,console[k]]);for(const [k] of out)console[k]=(...x)=>said.push(x.join(' '));
  try{
    const a=await f.enroll('parent-a'),w=await f.pair(a);await f.put(a,{enabled:true});
    f.t+=MIN;const first=f.t;await f.send(w,[{lat:10.424242,lon:-40.313131,accuracy:9,at:f.t}]);
    const raw=()=>Buffer.concat(readdirSync(f.dir).map(n=>readFileSync(join(f.dir,n)))).toString('latin1');
    assert.ok(!raw().includes('10.424242')&&!raw().includes('40.313131'));
    const rows=()=>{const db=new DatabaseSync(f.dbPath);try{return db.prepare('SELECT COUNT(*) n FROM trail').get().n;}finally{db.close();}};
    f.key=randomBytes(32);f.app.rotateKey(f.key);await f.close();await f.start();
    assert.equal((await f.trail(a))[0].lat,10.424242);
    // Fourteen days, then it is not shown, and the next cleanup deletes it.
    f.t=first+KEEP_MS-MIN;f.app.cleanup();assert.equal(rows(),1);
    f.t=first+KEEP_MS+MIN;assert.deepEqual(await f.trail(a,first-MIN,first+MIN),[]);f.app.cleanup();assert.equal(rows(),0);
    // Clear: the trail and the last known place go, and what the watch still holds from before does not bring them back.
    const held=point(f.t);await f.send(w,[held]);f.t+=MIN;
    assert.equal((await f.call('track',a,{method:'DELETE'})).status,200);assert.equal(rows(),0);
    assert.equal((await(await f.call('find',a)).json()).watches[0].location,null);
    assert.equal((await(await f.send(w,[held])).json()).stored,0);
    assert.equal((await(await f.call('track',a)).json()).enabled,true,'clearing does not switch it off');
    f.t+=MIN;await f.send(w,[point(f.t)]);assert.equal(rows(),1);
    await f.call('devices/'+w.id,a,{method:'DELETE'});assert.equal(rows(),0,'a revoked watch leaves nothing behind');
    assert.equal((await f.send(w,[point(f.t)])).status,401);
    const w2=await f.pair(a);f.t+=MIN;await f.send(w2,[point(f.t)]);assert.equal(rows(),1);f.app.reset();assert.equal(rows(),0);
    const b=await f.enroll('parent-a');assert.equal((await(await f.call('track',b)).json()).enabled,false,'a new family starts with it off');
    assert.deepEqual(said,[]);
  }finally{for(const [k,fn] of out)console[k]=fn;await f.end();}
});

test('rate limits',async()=>{
  const f=await family();
  try{
    const a=await f.enroll('parent-a'),w=await f.pair(a);await f.put(a,{enabled:true});
    let last;for(let i=0;i<241;i++)last=await f.send(w,[]);assert.equal(last.status,429);
    for(let i=0;i<11;i++)last=await f.call('track',a,{method:'DELETE'});assert.equal(last.status,429);
    f.t+=10*MIN;assert.equal((await f.send(w,[])).status,200);
  }finally{await f.end();}
});
