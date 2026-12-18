// Every date here is invented for the test.
import {test} from 'node:test';
import assert from 'node:assert/strict';
import {randomBytes} from 'node:crypto';
import {mkdtempSync,readFileSync,rmSync} from 'node:fs';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {createFamily} from './family.mjs';
import {cleanBirthday} from './occasions.mjs';

const PORT=18823,origin='https://127.0.0.1:'+PORT,url='http://127.0.0.1:'+PORT;
async function setup(){
  const dir=mkdtempSync(join(tmpdir(),'occasions-')),db=join(dir,'family.sqlite'),pushed=[],clock={t:Date.parse('2026-12-18T12:00:00Z')};
  let key=randomBytes(32);
  const start=async()=>{const app=createFamily({dbPath:db,key,origin,normalize:async b=>({bytes:b,durationMs:2000}),deliver:async(kind,sub,note)=>{pushed.push({kind,note});},autoWorker:false,vapidPublic:'test',now:()=>clock.t});
    await new Promise((r,j)=>{app.server.once('error',j);app.server.listen(PORT,'127.0.0.1',r);});return app;};
  let app=await start();
  const call=(path,auth={},method='GET',data)=>fetch(url+'/api/v1/'+path,{method,headers:{Connection:'close',Origin:origin,...(data!==undefined?{'Content-Type':'application/json'}:{}),...auth},body:data!==undefined?JSON.stringify(data):undefined});
  const parent=async member=>({Cookie:(await call('enroll',{},'POST',{code:app.invite(member),kind:'pwa'})).headers.get('set-cookie').split(';')[0]});
  const watch=async p=>{const c=await(await call('pair/challenge',{},'POST')).json();await call('pair/authorize',p,'POST',{code:c.code});
    return {Authorization:'Bearer '+(await(await call('pair/poll',{},'POST',{id:c.id,secret:c.secret})).json()).token};};
  const stop=()=>new Promise(r=>app.server.close(r));
  return {call,parent,watch,pushed,clock,db,restart:async()=>{await stop();app=await start();},
    rotate:async()=>{const next=randomBytes(32);app.rotateKey(next);await stop();key=next;app=await start();},
    close:async()=>{await stop();rmSync(dir,{recursive:true,force:true});}};
}
const read=async r=>{assert.equal(r.status,200);return r.json();};

test('a birthday is a real day of the year, with a year only when one is given',()=>{
  assert.deepEqual(cleanBirthday({day:17,month:6},2026),{day:17,month:6,year:null});
  assert.deepEqual(cleanBirthday({day:17,month:6,year:2019},2026),{day:17,month:6,year:2019});
  assert.deepEqual(cleanBirthday({day:29,month:2},2026),{day:29,month:2,year:null});
  assert.deepEqual(cleanBirthday({day:29,month:2,year:2020},2026),{day:29,month:2,year:2020});
  assert.equal(cleanBirthday(null,2026),null);
  for(const bad of [{day:29,month:2,year:2019},{day:31,month:4},{day:30,month:2},{day:0,month:1},{day:1,month:13},{day:1.5,month:3},{day:'17',month:6},
    {day:17,month:6,year:2027},{day:17,month:6,year:1899},{day:17,month:6,year:'2019'},{month:6},[],'17-6',7,undefined])
    assert.equal(cleanBirthday(bad,2026),undefined,JSON.stringify(bad));
});

test('special days are on from the start and no birthday is known',async()=>{
  const s=await setup();
  try{
    const a=await s.parent('parent-a'),w=await s.watch(a);
    for(const who of [a,w])assert.deepEqual(await read(await s.call('occasions',who)),{enabled:true,birthday:null});
    assert.equal((await s.call('occasions')).status,401);
  }finally{await s.close();}
});

test('a birthday reaches the other parent and the watch, survives a restart and a new key, and is pushed without saying what it is',async()=>{
  const s=await setup();
  try{
    const a=await s.parent('parent-a'),b=await s.parent('parent-b'),w=await s.watch(a);
    assert.equal((await s.call('devices/me/push',w,'PUT',{token:'f'.repeat(80)})).status,200);
    assert.deepEqual(await read(await s.call('occasions',a,'PUT',{birthday:{day:17,month:6,year:2019}})),{enabled:true,birthday:{day:17,month:6,year:2019}});
    await s.restart();await s.rotate();
    for(const who of [a,b,w])assert.deepEqual(await read(await s.call('occasions',who)),{enabled:true,birthday:{day:17,month:6,year:2019}});
    // without the year no age can be worked out
    assert.deepEqual((await read(await s.call('occasions',b,'PUT',{birthday:{day:29,month:2}}))).birthday,{day:29,month:2,year:null});
    assert.deepEqual(await read(await s.call('occasions',b,'PUT',{enabled:false})),{enabled:false,birthday:{day:29,month:2,year:null}});
    assert.deepEqual(await read(await s.call('occasions',a,'PUT',{birthday:null,enabled:true})),{enabled:true,birthday:null});
    assert.deepEqual(await read(await s.call('occasions',w)),{enabled:true,birthday:null});
    assert.deepEqual(s.pushed,Array(4).fill({kind:'fcm',note:{occasions:true}}));
  }finally{await s.close();}
});

test('the birthday is not readable in the database file',async()=>{
  const s=await setup();
  try{
    const a=await s.parent('parent-a');
    await read(await s.call('occasions',a,'PUT',{birthday:{day:17,month:6,year:2019}}));
    await s.restart();
    for(const f of [s.db,s.db+'-wal'])try{const raw=readFileSync(f).toString('latin1');assert.ok(!raw.includes('"month"')&&!raw.includes('2019'),f);}catch(e){if(e.code!=='ENOENT')throw e;}
  }finally{await s.close();}
});

test('only a parent changes it, and nonsense changes nothing',async()=>{
  const s=await setup();
  try{
    const a=await s.parent('parent-a'),w=await s.watch(a);
    assert.equal((await s.call('occasions',w,'PUT',{enabled:false})).status,403);
    assert.equal((await s.call('occasions',w,'PUT',{birthday:{day:17,month:6}})).status,403);
    assert.equal((await s.call('occasions',{},'PUT',{enabled:false})).status,401);
    assert.equal((await s.call('occasions',a,'DELETE')).status,405);
    assert.equal((await s.call('occasions',{...a,Origin:'https://elsewhere.test'},'PUT',{enabled:false})).status,403);
    for(const [body,code] of [[{},'invalid_occasions'],[[],'invalid_occasions'],[{other:1},'invalid_occasions'],[{enabled:'no'},'invalid_occasions'],
      [{birthday:'17 June'},'invalid_birthday'],[{birthday:{day:31,month:6}},'invalid_birthday'],[{birthday:{day:17,month:6,year:2031}},'invalid_birthday'],
      [{enabled:false,birthday:{day:29,month:2,year:2019}},'invalid_birthday']]){
      const r=await s.call('occasions',a,'PUT',body);assert.equal(r.status,400,JSON.stringify(body));assert.equal((await r.json()).error,code);
    }
    assert.deepEqual(await read(await s.call('occasions',a)),{enabled:true,birthday:null});
    assert.deepEqual(s.pushed,[]);
  }finally{await s.close();}
});
