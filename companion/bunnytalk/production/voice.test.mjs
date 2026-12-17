import {test} from 'node:test';
import assert from 'node:assert/strict';
import {randomBytes} from 'node:crypto';
import {mkdtempSync} from 'node:fs';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {createFamily} from './family.mjs';
import {normalize} from './adapters.mjs';

const origin='https://127.0.0.1:18791',url='http://127.0.0.1:18791',TOKEN='t'.repeat(40),GATEWAY='https://bunnyvoice.example.test';
async function setup(voice){
  const dbPath=join(mkdtempSync(join(tmpdir(),'voice-')),'family.sqlite'),key=randomBytes(32);
  const app=createFamily({dbPath,key,origin,normalize,deliver:async()=>{},autoWorker:false,vapidPublic:'test',voice});
  await new Promise((r,j)=>{app.server.once('error',j);app.server.listen(18791,'127.0.0.1',r);});
  const call=(path,auth={},opts={})=>fetch(url+'/api/v1/'+path,{...opts,headers:{Connection:'close',...auth,...opts.headers}});
  const put=(path,auth,data)=>call(path,auth,{method:'PUT',headers:{'Content-Type':'application/json',Origin:origin},body:JSON.stringify(data)});
  const post=(path,auth,data)=>call(path,auth,{method:'POST',headers:{'Content-Type':'application/json',Origin:origin},body:JSON.stringify(data)});
  const parent=async member=>{const r=await post('enroll',{},{code:app.invite(member),kind:'pwa'});return {Cookie:r.headers.get('set-cookie').split(';')[0],Origin:origin};};
  const watch=async p=>{const c=await(await call('pair/challenge',{},{method:'POST'})).json();await post('pair/authorize',p,{code:c.code});
    const d=await(await post('pair/poll',{},{id:c.id,secret:c.secret})).json();return {Authorization:'Bearer '+d.token};};
  return {app,call,put,parent,watch,close:()=>new Promise(r=>app.server.close(r))};
}

test('friend voice is off by default and the watch gets no token',async()=>{
  const s=await setup({token:TOKEN,url:GATEWAY});
  try{
    const a=await s.parent('parent-a'),w=await s.watch(a);
    assert.deepEqual(await(await s.call('voice',w)).json(),{enabled:false});
    assert.deepEqual(await(await s.call('voice',a)).json(),{enabled:false,configured:true,names:[]});
    assert.equal((await s.call('voice')).status,401);
  }finally{await s.close();}
});

test('parent switches it on, watch then receives url and token, parent never does',async()=>{
  const s=await setup({token:TOKEN,url:GATEWAY});
  try{
    const a=await s.parent('parent-a'),b=await s.parent('parent-b'),w=await s.watch(a);
    const on=await s.put('voice',a,{enabled:true});assert.equal(on.status,200);
    const parentView=await on.text();assert.ok(!parentView.includes(TOKEN));assert.deepEqual(JSON.parse(parentView),{enabled:true,configured:true,names:[]});
    assert.deepEqual(await(await s.call('voice',w)).json(),{enabled:true,gatewayUrl:GATEWAY,gatewayToken:TOKEN,names:[]});
    assert.ok(!(await(await s.call('voice',b)).text()).includes(TOKEN));
    assert.equal((await s.put('voice',a,{enabled:false})).status,200);
    assert.deepEqual(await(await s.call('voice',w)).json(),{enabled:false});
  }finally{await s.close();}
});

test('only parents change it; bad input and missing server config are refused',async()=>{
  const s=await setup({token:TOKEN,url:GATEWAY});
  try{
    const a=await s.parent('parent-a'),w=await s.watch(a);
    assert.equal((await s.put('voice',w,{enabled:true})).status,403);
    assert.equal((await s.put('voice',a,{enabled:'yes'})).status,400);
    assert.equal((await s.put('voice',a,{})).status,400);
    assert.deepEqual(await(await s.call('voice',w)).json(),{enabled:false});
    assert.equal((await s.call('voice',a,{method:'DELETE',headers:{Origin:origin}})).status,405);
  }finally{await s.close();}
  const bare=await setup(null);
  try{
    const a=await bare.parent('parent-a'),w=await bare.watch(a);
    assert.equal((await bare.put('voice',a,{enabled:true})).status,503);
    assert.deepEqual(await(await bare.call('voice',a)).json(),{enabled:false,configured:false,names:[]});
    assert.deepEqual(await(await bare.call('voice',w)).json(),{enabled:false});
  }finally{await bare.close();}
});

test('the switch survives a restart',async()=>{
  const dbPath=join(mkdtempSync(join(tmpdir(),'voice-')),'family.sqlite'),key=randomBytes(32);
  const open=async()=>{const app=createFamily({dbPath,key,origin,normalize,deliver:async()=>{},autoWorker:false,vapidPublic:'test',voice:{token:TOKEN,url:GATEWAY}});await new Promise(r=>app.server.listen(18791,'127.0.0.1',r));return app;};
  const shut=app=>new Promise(r=>app.server.close(r));
  const call=(path,auth,opts={})=>fetch(url+'/api/v1/'+path,{...opts,headers:{Connection:'close',...auth,...opts.headers}});
  let app=await open();
  const r=await fetch(url+'/api/v1/enroll',{method:'POST',headers:{Connection:'close','Content-Type':'application/json',Origin:origin},body:JSON.stringify({code:app.invite('parent-a'),kind:'pwa'})});
  const a={Cookie:r.headers.get('set-cookie').split(';')[0],Origin:origin};
  await call('voice',a,{method:'PUT',headers:{'Content-Type':'application/json',Origin:origin},body:'{"enabled":true}'});
  await shut(app);app=await open();
  try{assert.deepEqual(await(await call('voice',a)).json(),{enabled:true,configured:true,names:[]});}finally{await shut(app);}
});

test('parent sets the names the Friend greets with; the watch gets them only while voice is on',async()=>{
  const s=await setup({token:TOKEN,url:GATEWAY});
  try{
    const a=await s.parent('parent-a'),w=await s.watch(a);
    assert.deepEqual(await(await s.call('voice',a)).json(),{enabled:false,configured:true,names:[]});
    const set=await s.put('voice',a,{names:['  Test   Child ','Nicky','test child']});assert.equal(set.status,200);
    assert.deepEqual(await set.json(),{enabled:false,configured:true,names:['Test Child','Nicky']});
    assert.deepEqual(await(await s.call('voice',w)).json(),{enabled:false});
    await s.put('voice',a,{enabled:true});
    assert.deepEqual(await(await s.call('voice',w)).json(),{enabled:true,gatewayUrl:GATEWAY,gatewayToken:TOKEN,names:['Test Child','Nicky']});
    await s.put('voice',a,{names:[]});
    assert.deepEqual((await(await s.call('voice',w)).json()).names,[]);
  }finally{await s.close();}
});

test('names are refused when there are too many, too long or odd; parents only',async()=>{
  const s=await setup({token:TOKEN,url:GATEWAY});
  try{
    const a=await s.parent('parent-a'),w=await s.watch(a);
    for(const bad of [['a','b','c','d'],['x'.repeat(40)],['<b>'],[7],'Nicky',['Nicky\nTest']])
      assert.equal((await s.put('voice',a,{names:bad})).status,400,JSON.stringify(bad));
    assert.equal((await s.put('voice',w,{names:['Nicky']})).status,403);
    assert.deepEqual((await(await s.call('voice',a)).json()).names,[]);
  }finally{await s.close();}
});

test('the names survive a restart',async()=>{
  const dbPath=join(mkdtempSync(join(tmpdir(),'voice-')),'family.sqlite'),key=randomBytes(32);
  const open=async()=>{const app=createFamily({dbPath,key,origin,normalize,deliver:async()=>{},autoWorker:false,vapidPublic:'test',voice:{token:TOKEN,url:GATEWAY}});await new Promise(r=>app.server.listen(18791,'127.0.0.1',r));return app;};
  const shut=app=>new Promise(r=>app.server.close(r));
  let app=await open();
  const r=await fetch(url+'/api/v1/enroll',{method:'POST',headers:{Connection:'close','Content-Type':'application/json',Origin:origin},body:JSON.stringify({code:app.invite('parent-a'),kind:'pwa'})});
  const a={Cookie:r.headers.get('set-cookie').split(';')[0],Origin:origin};
  await fetch(url+'/api/v1/voice',{method:'PUT',headers:{Connection:'close',...a,'Content-Type':'application/json'},body:'{"names":["Nicky"]}'});
  await shut(app);app=await open();
  try{assert.deepEqual((await(await fetch(url+'/api/v1/voice',{headers:{Connection:'close',...a}})).json()).names,['Nicky']);}finally{await shut(app);}
});
