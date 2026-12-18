import {test} from 'node:test';
import assert from 'node:assert/strict';
import {randomBytes} from 'node:crypto';
import {mkdtempSync} from 'node:fs';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {createFamily} from './family.mjs';
import {normalize} from './adapters.mjs';
import {cleanGoals,DEFAULT_GOALS} from './steps.mjs';
import {readGoals} from './web/steps.js';

const origin='https://127.0.0.1:18793',url='http://127.0.0.1:18793',DEFAULTS={bronze:3000,silver:6000,gold:10000};
async function setup(dbPath=join(mkdtempSync(join(tmpdir(),'steps-')),'family.sqlite'),key=randomBytes(32)){
  const app=createFamily({dbPath,key,origin,normalize,deliver:async()=>{},autoWorker:false,vapidPublic:'test'});
  await new Promise((r,j)=>{app.server.once('error',j);app.server.listen(18793,'127.0.0.1',r);});
  const call=(path,auth={},opts={})=>fetch(url+'/api/v1/'+path,{...opts,headers:{Connection:'close',...auth,...opts.headers}});
  const put=(path,auth,data)=>call(path,auth,{method:'PUT',headers:{'Content-Type':'application/json',Origin:origin},body:typeof data==='string'?data:JSON.stringify(data)});
  const post=(path,auth,data)=>call(path,auth,{method:'POST',headers:{'Content-Type':'application/json',Origin:origin},body:JSON.stringify(data)});
  const parent=async member=>{const r=await post('enroll',{},{code:app.invite(member),kind:'pwa'});return {Cookie:r.headers.get('set-cookie').split(';')[0],Origin:origin};};
  const watch=async p=>{const c=await(await call('pair/challenge',{},{method:'POST'})).json();await post('pair/authorize',p,{code:c.code});
    const d=await(await post('pair/poll',{},{id:c.id,secret:c.secret})).json();return {Authorization:'Bearer '+d.token};};
  return {app,dbPath,key,call,put,parent,watch,close:()=>new Promise(r=>app.server.close(r))};
}

test('the defaults suit a child and need a signed-in device',async()=>{
  assert.deepEqual({...DEFAULT_GOALS},DEFAULTS);
  const s=await setup();
  try{
    const a=await s.parent('parent-a'),w=await s.watch(a);
    assert.deepEqual(await(await s.call('steps',a)).json(),DEFAULTS);
    assert.deepEqual(await(await s.call('steps',w)).json(),DEFAULTS);
    assert.equal((await s.call('steps')).status,401);
  }finally{await s.close();}
});

test('a parent changes the goals; the watch and the other parent read them',async()=>{
  const s=await setup();
  try{
    const a=await s.parent('parent-a'),b=await s.parent('parent-b'),w=await s.watch(a),goals={bronze:2000,silver:4500,gold:8000};
    const set=await s.put('steps',a,goals);assert.equal(set.status,200);assert.deepEqual(await set.json(),goals);
    assert.deepEqual(await(await s.call('steps',w)).json(),goals);
    assert.deepEqual(await(await s.call('steps',b)).json(),goals);
    // extra fields are dropped, never stored
    assert.deepEqual(await(await s.put('steps',b,{bronze:500,silver:501,gold:50000,platinum:9})).json(),{bronze:500,silver:501,gold:50000});
  }finally{await s.close();}
});

test('only parents change them; anything out of range or out of order is refused and nothing changes',async()=>{
  const s=await setup();
  try{
    const a=await s.parent('parent-a'),w=await s.watch(a);
    assert.equal((await s.put('steps',w,{bronze:1000,silver:2000,gold:3000})).status,403);
    for(const bad of [{},{bronze:3000,silver:6000},{bronze:499,silver:6000,gold:10000},{bronze:3000,silver:6000,gold:50001},
      {bronze:3000,silver:3000,gold:10000},{bronze:6000,silver:3000,gold:10000},{bronze:3000,silver:10000,gold:10000},
      {bronze:'3000',silver:6000,gold:10000},{bronze:3000.5,silver:6000,gold:10000},{bronze:null,silver:6000,gold:10000},[3000,6000,10000],'"x"']){
      const r=await s.put('steps',a,bad);assert.equal(r.status,400,JSON.stringify(bad));assert.equal((await r.json()).error,'invalid_goals');
    }
    assert.deepEqual(await(await s.call('steps',w)).json(),DEFAULTS);
    assert.equal((await s.call('steps',a,{method:'DELETE',headers:{Origin:origin}})).status,405);
  }finally{await s.close();}
});

test('the goals survive a restart',async()=>{
  let s=await setup();
  const a=await s.parent('parent-a'),goals={bronze:1500,silver:3000,gold:6000};
  await s.put('steps',a,goals);
  const {dbPath,key}=s;await s.close();s=await setup(dbPath,key);
  try{assert.deepEqual(await(await s.call('steps',a)).json(),goals);}finally{await s.close();}
});

test('cleanGoals keeps only three ascending whole numbers in range',()=>{
  assert.deepEqual(cleanGoals({bronze:500,silver:6000,gold:50000}),{bronze:500,silver:6000,gold:50000});
  for(const bad of [null,undefined,7,'x',[],{bronze:1,silver:2,gold:3},{bronze:3000,silver:6000,gold:Infinity},{bronze:3000,silver:NaN,gold:10000}])assert.equal(cleanGoals(bad),null);
});

test('the settings form reads what a parent typed, or says why not',()=>{
  assert.deepEqual(readGoals(['3000',' 6000 ','10000']),{goals:DEFAULTS});
  assert.equal(readGoals(['3000','6000','']).error,'Use whole numbers from 500 to 50,000.');
  assert.equal(readGoals(['3,000','6000','10000']).error,'Use whole numbers from 500 to 50,000.');
  assert.equal(readGoals(['100','6000','10000']).error,'Use whole numbers from 500 to 50,000.');
  assert.equal(readGoals(['3000','6000','60000']).error,'Use whole numbers from 500 to 50,000.');
  assert.equal(readGoals(['6000','3000','10000']).error,'Each badge needs more steps than the one before.');
  assert.equal(readGoals(['3000','6000','6000']).error,'Each badge needs more steps than the one before.');
});
