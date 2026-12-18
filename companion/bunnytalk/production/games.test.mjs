import {test} from 'node:test';
import assert from 'node:assert/strict';
import {randomBytes} from 'node:crypto';
import {mkdtempSync,rmSync} from 'node:fs';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {createFamily} from './family.mjs';
import {ALLOW_MS,DEFAULTS,cleanBedtime,cleanHolidays,cleanSchool} from './games.mjs';

const PORT=18819,origin='https://127.0.0.1:'+PORT,url='http://127.0.0.1:'+PORT;
async function setup(){
  const dir=mkdtempSync(join(tmpdir(),'games-')),key=randomBytes(32),pushed=[],clock={t:Date.parse('2026-12-18T12:00:00Z')};
  const start=async()=>{const app=createFamily({dbPath:join(dir,'family.sqlite'),key,origin,normalize:async b=>({bytes:b,durationMs:2000}),deliver:async(kind,sub,note)=>{pushed.push({kind,note});},autoWorker:false,vapidPublic:'test',now:()=>clock.t});
    await new Promise((r,j)=>{app.server.once('error',j);app.server.listen(PORT,'127.0.0.1',r);});return app;};
  let app=await start();
  const call=(path,auth={},method='GET',data)=>fetch(url+'/api/v1/'+path,{method,headers:{Connection:'close',Origin:origin,...(data?{'Content-Type':'application/json'}:{}),...auth},body:data&&JSON.stringify(data)});
  const parent=async member=>({Cookie:(await call('enroll',{},'POST',{code:app.invite(member),kind:'pwa'})).headers.get('set-cookie').split(';')[0]});
  const watch=async p=>{const c=await(await call('pair/challenge',{},'POST')).json();await call('pair/authorize',p,'POST',{code:c.code});
    return {Authorization:'Bearer '+(await(await call('pair/poll',{},'POST',{id:c.id,secret:c.secret})).json()).token};};
  const stop=()=>new Promise(r=>app.server.close(r));
  return {call,parent,watch,pushed,clock,restart:async()=>{await stop();app=await start();},close:async()=>{await stop();rmSync(dir,{recursive:true,force:true});}};
}
const read=async r=>{assert.equal(r.status,200);return r.json();};

test('games are limited from the start: 19:00 to 08:00, and school Monday to Friday 08:30 to 15:00',async()=>{
  const s=await setup();
  try{
    const a=await s.parent('parent-a'),w=await s.watch(a),first={enabled:true,bedtime:{start:'19:00',end:'08:00'},school:{days:[1,2,3,4,5],start:'08:30',end:'15:00'},holidays:[],allowUntil:0};
    assert.deepEqual(await read(await s.call('games',a)),first);
    assert.deepEqual(await read(await s.call('games',w)),first);
    assert.equal((await s.call('games')).status,401);
  }finally{await s.close();}
});

test('a change reaches the other parent and the watch, survives a restart, and is pushed to the watch',async()=>{
  const s=await setup();
  try{
    const a=await s.parent('parent-a'),b=await s.parent('parent-b'),w=await s.watch(a);
    assert.equal((await s.call('devices/me/push',w,'PUT',{token:'f'.repeat(80)})).status,200);
    await read(await s.call('games',a,'PUT',{bedtime:{start:'18:30',end:'07:15'}}));
    await read(await s.call('games',b,'PUT',{school:{days:[5,1,1],start:'09:00',end:'14:30'}}));
    await read(await s.call('games',a,'PUT',{holidays:[{from:'2026-12-25',to:'2026-12-25'},{from:'2026-12-21',to:'2027-01-01'},{from:'2026-12-25',to:'2026-12-25'},{from:'2026-10-01',to:'2026-10-05'}]}));
    const want={enabled:true,bedtime:{start:'18:30',end:'07:15'},school:{days:[1,5],start:'09:00',end:'14:30'},holidays:[{from:'2026-12-21',to:'2027-01-01'},{from:'2026-12-25',to:'2026-12-25'}],allowUntil:0};
    await s.restart();
    for(const who of [a,b,w])assert.deepEqual(await read(await s.call('games',who)),want);
    assert.equal((await read(await s.call('games',a,'PUT',{enabled:false}))).enabled,false);
    assert.equal((await read(await s.call('games',w))).enabled,false);
    assert.deepEqual(s.pushed,Array(4).fill({kind:'fcm',note:{games:true}}));
  }finally{await s.close();}
});

test('allow now lasts an hour and can be taken back',async()=>{
  const s=await setup();
  try{
    const a=await s.parent('parent-a'),w=await s.watch(a),until=s.clock.t+ALLOW_MS;
    assert.equal(ALLOW_MS,3600000);
    assert.equal((await read(await s.call('games',a,'PUT',{allowNow:true}))).allowUntil,until);
    s.clock.t=until-1;assert.equal((await read(await s.call('games',w))).allowUntil,until);
    s.clock.t=until;assert.equal((await read(await s.call('games',w))).allowUntil,0);
    await read(await s.call('games',a,'PUT',{allowNow:true}));
    assert.equal((await read(await s.call('games',a,'PUT',{allowNow:false}))).allowUntil,0);
    assert.equal((await read(await s.call('games',w))).allowUntil,0);
  }finally{await s.close();}
});

test('only a parent changes it, and nonsense changes nothing',async()=>{
  const s=await setup();
  try{
    const a=await s.parent('parent-a'),w=await s.watch(a);
    assert.equal((await s.call('games',w,'PUT',{enabled:false})).status,403);
    assert.equal((await s.call('games',w,'PUT',{allowNow:true})).status,403);
    assert.equal((await s.call('games',{},'PUT',{enabled:false})).status,401);
    assert.equal((await s.call('games',a,'DELETE')).status,405);
    assert.equal((await s.call('games',{...a,Origin:'https://elsewhere.test'},'PUT',{enabled:false})).status,403);
    for(const [body,code] of [[{},'invalid_games'],[[],'invalid_games'],[{other:1},'invalid_games'],[{enabled:'no'},'invalid_games'],[{allowNow:1},'invalid_games'],
      [{enabled:false,bedtime:{start:'19:00',end:'19:00'}},'invalid_bedtime'],[{school:{days:[8],start:'08:30',end:'15:00'}},'invalid_school'],[{holidays:'none'},'invalid_holidays']]){
      const r=await s.call('games',a,'PUT',body);assert.equal(r.status,400,JSON.stringify(body));assert.equal((await r.json()).error,code);
    }
    assert.deepEqual(await read(await s.call('games',w)),DEFAULTS);
  }finally{await s.close();}
});

test('times, days and dates are checked',()=>{
  assert.deepEqual(cleanBedtime({start:'19:00',end:'08:00',x:1}),{start:'19:00',end:'08:00'});
  for(const b of [null,{},{start:'24:00',end:'08:00'},{start:'7:00',end:'08:00'},{start:'19:60',end:'08:00'}])assert.equal(cleanBedtime(b),null);
  assert.deepEqual(cleanSchool({days:[],start:'08:30',end:'15:00'}),{days:[],start:'08:30',end:'15:00'});
  for(const x of [{days:[1],start:'15:00',end:'08:30'},{days:[1],start:'09:00',end:'09:00'},{days:[0],start:'08:30',end:'15:00'},{days:['1'],start:'08:30',end:'15:00'},{start:'08:30',end:'15:00'}])assert.equal(cleanSchool(x),null);
  assert.deepEqual(cleanHolidays([{from:'2028-02-29',to:'2028-02-29'}]),[{from:'2028-02-29',to:'2028-02-29'}]);
  for(const h of [[{from:'2026-02-29',to:'2026-03-01'}],[{from:'2026-12-25',to:'2026-12-24'}],[{from:'2026-01-01',to:'2026-12-31'}],['2026-12-25'],Array(41).fill({from:'2026-12-25',to:'2026-12-25'})])assert.equal(cleanHolidays(h),null);
});
