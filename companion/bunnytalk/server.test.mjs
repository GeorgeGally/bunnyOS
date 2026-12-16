import { test } from 'node:test';
import assert from 'node:assert/strict';
import { randomBytes,randomUUID } from 'node:crypto';
import { mkdtempSync,rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { createPilot,tone } from './server.mjs';
test('durable encrypted synthetic exchange, receipt isolation, replay, expiry and origin checks',async()=>{
  const folder=mkdtempSync(join(tmpdir(),'bunny-pilot-')), dbPath=join(folder,'db.sqlite');
  const tokens=Object.fromEntries(['child','parent-a','parent-b'].map(x=>[x,randomBytes(32).toString('hex')]));
  const key=randomBytes(32),origin='http://127.0.0.1:18787';let now=Date.now();
  let s;async function start(){s=createPilot({dbPath,key,tokens,origin,clock:()=>now});await new Promise((r,j)=>{s.once('error',j);s.listen(18787,'127.0.0.1',r);});}
  const close=()=>new Promise(r=>s.close(r));
  const call=(who,path,options={})=>fetch(origin+'/pilot/v1/'+path,{...options,headers:{Connection:'close',...(who?{Authorization:'Bearer '+tokens[who]}:{}),...options.headers}});
  const id=randomUUID();const send=(who,recipients,clientId=id,bytes=tone())=>call(who,'messages',{method:'POST',headers:{'Content-Type':'audio/wav','X-Client-Id':clientId,'X-Recipients':recipients},body:bytes});
  try{
    await start();
    assert.equal((await call(null,'messages')).status,401);
    const first=await send('child','parent-a');assert.equal(first.status,201);const note=await first.json();
    assert.equal((await send('child','parent-a')).status,200);
    assert.equal((await send('child','parent-b')).status,409);
    assert.equal((await send('parent-a','parent-b',randomUUID())).status,403);
    assert.equal((await send('child','parent-a',randomUUID(),Buffer.from('real audio'))).status,422);
    assert.equal((await call('parent-b','messages/'+note.id+'/audio')).status,404);
    assert.equal((await(await call('parent-b','messages')).json()).messages.length,0);
    assert.deepEqual(Buffer.from(await(await call('parent-a','messages/'+note.id+'/audio')).arrayBuffer()),tone());
    const receipt=(who,state)=>call(who,'messages/'+note.id+'/receipt',{method:'PUT',headers:{'Content-Type':'application/json'},body:JSON.stringify({state})});
    assert.equal((await receipt('child','listened')).status,403);
    assert.equal((await receipt('parent-a','listened')).status,200);
    await receipt('parent-a','received');
    assert.ok((await(await call('child','messages')).json()).messages[0].receipts[0].listened);
    const both=await send('child','parent-b,parent-a',randomUUID());assert.equal(both.status,201);
    assert.equal((await send('parent-a','child',randomUUID())).status,201);
    const cross=await call(null,'login',{method:'POST',headers:{'Content-Type':'application/json',Origin:'https://wrong.example'},body:JSON.stringify({token:tokens['parent-a']})});assert.equal(cross.status,403);
    const login=await call(null,'login',{method:'POST',headers:{'Content-Type':'application/json',Origin:origin},body:JSON.stringify({token:tokens['parent-a']})});assert.equal(login.status,200);
    const cookie=login.headers.get('set-cookie').split(';')[0];
    assert.equal((await call(null,'me',{headers:{Cookie:cookie}})).status,200);
    assert.equal((await call(null,'logout',{method:'POST',headers:{Cookie:cookie}})).status,403);
    assert.equal((await call(null,'logout',{method:'POST',headers:{Cookie:cookie,Origin:origin}})).status,200);
    assert.equal((await call(null,'me',{headers:{Cookie:cookie}})).status,401);
    await close();await start();
    assert.deepEqual(Buffer.from(await(await call('parent-a','messages/'+note.id+'/audio')).arrayBuffer()),tone());
    assert.equal((await send('child','parent-a')).status,200);
    now+=25*3600*1000;
    assert.equal((await call('parent-a','messages/'+note.id+'/audio')).status,404);
    assert.equal((await send('child','parent-a')).status,410);
  }finally{if(s?.listening)await close();rmSync(folder,{recursive:true,force:true});}
});
