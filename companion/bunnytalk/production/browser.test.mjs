// Browser-level synthetic test, never capture a real microphone.
import {test} from 'node:test';
import assert from 'node:assert/strict';
import {createServer as httpsServer,request as httpsRequest} from 'node:https';
import {request as httpRequest} from 'node:http';
import {randomBytes,randomUUID} from 'node:crypto';
import {mkdtempSync,readFileSync,rmSync} from 'node:fs';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {execFileSync} from 'node:child_process';
import {chromium} from 'playwright';
import {createFamily} from './family.mjs';
import {normalize} from './adapters.mjs';
import {tone} from '../server.mjs';

test('installed PWA shell, real browser recorder, encrypted offline queue, session recovery and reply', {timeout:90000},async()=>{
 const dir=mkdtempSync(join(tmpdir(),'bunny-browser-')),origin='https://localhost:18801';
 const cert=join(dir,'cert.pem'),key=join(dir,'key.pem');
 execFileSync('openssl',['req','-x509','-newkey','rsa:2048','-nodes','-keyout',key,'-out',cert,'-days','1','-subj','/CN=localhost','-addext','subjectAltName=DNS:localhost'],{stdio:'ignore'});
 const app=createFamily({dbPath:join(dir,'db.sqlite'),key:randomBytes(32),origin,normalize,deliver:async()=>{},autoWorker:false,vapidPublic:'test'});
 const proxy=httpsServer({key:readFileSync(key),cert:readFileSync(cert)},(req,res)=>{
   const p=httpRequest({host:'127.0.0.1',port:18802,path:req.url,method:req.method,headers:req.headers},r=>{res.writeHead(r.statusCode,r.headers);r.pipe(res);});p.on('error',()=>res.destroy());req.pipe(p);
 });
 const listen=(s,p)=>new Promise((resolve,reject)=>{s.once('error',reject);s.listen(p,'127.0.0.1',resolve);});
 const close=s=>new Promise(resolve=>s.close(resolve));
 const call=(path,{method='GET',token,body,headers={}}={})=>new Promise((resolve,reject)=>{
   const req=httpsRequest(origin+'/api/v1/'+path,{hostname:'127.0.0.1',servername:'localhost',rejectUnauthorized:false,method,headers:{Host:'localhost:18801',...(token?{Authorization:'Bearer '+token}:{}),...headers}},res=>{const chunks=[];res.on('data',b=>chunks.push(b));res.on('end',()=>resolve({status:res.statusCode,body:Buffer.concat(chunks)}));});
   req.on('error',reject);req.end(body);
 });
 let browser;
 const until=async f=>{const end=Date.now()+10000;while(Date.now()<end){if(await f())return;await new Promise(r=>setTimeout(r,100));}assert.fail('condition not met');};
 try{
   await listen(app.server,18802);await listen(proxy,18801);
   const code=app.invite('parent-a');
   browser=await chromium.launch({channel:'chrome',headless:true,args:['--ignore-certificate-errors','--use-fake-ui-for-media-stream','--use-fake-device-for-media-stream','--autoplay-policy=no-user-gesture-required']});
   const context=await browser.newContext({ignoreHTTPSErrors:true,permissions:['microphone']});
   const page=await context.newPage();await page.goto(origin+'/app/');
   await page.locator('#code').fill(code); // a full code connects on its own, no button
   await page.locator('#family').waitFor({state:'visible'});
   await page.evaluate(()=>navigator.serviceWorker.ready);
   // Watch pairing: the watch shows a 6-digit code, the parent adds it in Settings.
   const pairing=await call('pair/challenge',{method:'POST'});assert.equal(pairing.status,201);const challenge=JSON.parse(pairing.body.toString());
   // First run shows the setup screen instead of the talk screen, with the bottom bar available.
   await page.locator('#setup').waitFor({state:'visible'});assert.equal(await page.locator('#talk').isHidden(),true);
   await page.locator('#settings').click();
   // Settings is its own screen: the messages screen is hidden, its tab is current and the Talk tab returns.
   await page.locator('#settings-panel').waitFor({state:'visible'});
   assert.equal(await page.locator('#family').isHidden(),true);
   assert.equal(await page.locator('#settings').getAttribute('aria-current'),'page');
   await page.locator('#tab-talk').click();await page.locator('#family').waitFor({state:'visible'});
   assert.equal(await page.locator('#settings-panel').isHidden(),true);
   await page.locator('#settings').click();
   // The 6th digit submits by itself. A wrong code clears and refocuses the field.
   await page.locator('#pair-code').fill('000000'===challenge.code?'111111':'000000');
   await page.locator('#pair-state').filter({hasText:'not right'}).waitFor();
   assert.equal(await page.locator('#pair-code').inputValue(),'');
   assert.equal(await page.evaluate(()=>document.activeElement.id),'pair-code');
   await page.locator('#pair-code').fill(challenge.code);
   await page.locator('#pair-state').filter({hasText:'Watch added'}).waitFor();
   const collected=await call('pair/poll',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({id:challenge.id,secret:challenge.secret})});
   assert.equal(collected.status,200);const {token}=JSON.parse(collected.body.toString());assert.match(token,/^[a-f0-9]{64}$/);
   await page.locator('#tab-talk').click();await page.locator('#setup-skip').click();await page.locator('#talk').waitFor({state:'visible'});
   let cx=0,cy=0;
   const hold=async(ms,then)=>{await page.locator('#record').scrollIntoViewIfNeeded();const box=await page.locator('#record').boundingBox();cx=box.x+box.width/2;cy=box.y+box.height/2;await page.mouse.move(cx,cy);await page.mouse.down();await page.locator('#record-label').filter({hasText:'Release to send'}).waitFor({timeout:5000}).catch(async e=>{console.log('DBG',await page.locator('#status').textContent(),await page.locator('#record-label').textContent(),await page.locator('#record').getAttribute('class'),await page.locator('#family').isVisible());throw e;});await page.waitForTimeout(ms);await then();};
   // Slide away before releasing cancels: nothing is sent or stored.
   await hold(700,async()=>{await page.mouse.move(cx,Math.max(2,cy-160),{steps:4});await page.locator('#record-label').filter({hasText:'Release to cancel'}).waitFor();await page.mouse.up();});
   await page.locator('#status').filter({hasText:'Cancelled'}).waitFor();
   assert.equal(await page.locator('#sent').isHidden(),true);
   // Release sends with no Send button; Undo inside the window stops it.
   await hold(1200,()=>page.mouse.up());
   await page.locator('#sent').waitFor({state:'visible'});await page.locator('#undo').click();
   await page.locator('#status').filter({hasText:'Nothing was sent'}).waitFor();
   await page.waitForTimeout(500);assert.equal(JSON.parse((await call('messages',{token})).body.toString()).messages.length,0);
   // Offline: release saves it encrypted, and it uploads after the undo window.
   await context.setOffline(true);
   await hold(1200,()=>page.mouse.up());
   await page.locator('#sent').waitFor({state:'visible'});assert.equal(await page.locator('#queue article').count(),0);
   await page.locator('#queue article').waitFor({state:'visible'});
   assert.equal(await page.evaluate(async()=>{
     const db=await new Promise((resolve,reject)=>{const r=indexedDB.open('bunnytalk-family-v2');r.onsuccess=()=>resolve(r.result);r.onerror=()=>reject(r.error);});
     const items=await new Promise((resolve,reject)=>{const r=db.transaction('outbox').objectStore('outbox').getAll();r.onsuccess=()=>resolve(r.result);r.onerror=()=>reject(r.error);});
     db.close();return items.length===1&&items[0].encrypted instanceof ArrayBuffer&&!('blob'in items[0]);
   }),true);
   await page.reload({waitUntil:'domcontentloaded'});await context.setOffline(false);
   await page.evaluate(()=>window.dispatchEvent(new Event('online'))); // newer Chrome does not emit 'online' to a page that reloaded while emulated-offline
   await page.locator('#family').waitFor({state:'visible',timeout:20000});
   await page.locator('#refresh').click();
   await page.locator('#notes article.own').waitFor();
   const inbox=JSON.parse((await call('messages',{token})).body.toString()).messages;assert.equal(inbox.length,1);
   const sent=await call('messages',{method:'POST',token,headers:{'Content-Type':'audio/wav','X-Client-Id':randomUUID(),'X-Recipients':'parent-a'},body:tone()});assert.equal(sent.status,201);const reply=JSON.parse(sent.body.toString());
   // A push while the app is open refetches at once, with no manual refresh. The new note is marked and counted.
   await page.evaluate(()=>navigator.serviceWorker.dispatchEvent(new MessageEvent('message',{data:{type:'bunnytalk-push'}})));
   await page.locator('#notes article.in').waitFor();
   assert.equal(await page.locator('#notes article.unread .new').count(),1);
   assert.equal(await page.locator('#unread').textContent(),'1 new');
   assert.match(await page.title(),/^\(1\)/);
   // Tapping the notification while Settings is open returns to the messages and lands on that note.
   await page.locator('#settings').click();await page.locator('#settings-panel').waitFor({state:'visible'});
   await page.evaluate(id=>navigator.serviceWorker.dispatchEvent(new MessageEvent('message',{data:{type:'bunnytalk-open',id}})),reply.id);
   await page.locator('#family').waitFor({state:'visible'});await page.locator('#notes article.target').waitFor({timeout:6000}).catch(async e=>{console.log('DBG',await page.locator('#status').textContent(),await page.locator('#notes article').evaluateAll(a=>a.map(x=>x.dataset.note+':'+x.className)),reply.id);throw e;});
   // Coming back to the app refetches (visibilitychange, focus, pageshow, online).
   for(const ev of ['visibilitychange','focus','pageshow','online']){
     const extra=await call('messages',{method:'POST',token,headers:{'Content-Type':'audio/wav','X-Client-Id':randomUUID(),'X-Recipients':'parent-a'},body:tone()});assert.equal(extra.status,201);
     const before=await page.locator('#notes article').count();
     await page.evaluate(ev=>{if(ev==='visibilitychange'){Object.defineProperty(document,'hidden',{configurable:true,get:()=>false});document.dispatchEvent(new Event(ev));}else window.dispatchEvent(new Event(ev));},ev);
     await until(async()=>(await page.locator('#notes article').count())>before);
   }
   await page.locator('#notes article.in .bubble').first().click();
   const deadline=Date.now()+10000;let listened=false;
   while(Date.now()<deadline){const data=JSON.parse((await call('messages',{token})).body.toString()).messages;listened=data.some(x=>x.sender==='child'&&x.receipts[0]?.listened);if(listened)break;await new Promise(r=>setTimeout(r,250));}
   assert.ok(listened,'actual playback completion should acknowledge listening');
 {
   // Fallback refresh every 30 s while visible, so a missed push never leaves the list stale.
   const p2=await context.newPage();await p2.clock.install();await p2.goto(origin+'/app/');await p2.locator('#family').waitFor({state:'visible'});
   await p2.locator('#status').filter({hasText:/^Up to date$/}).waitFor({state:'attached'});
   const n0=await p2.locator('#notes article').count();
   const late=await call('messages',{method:'POST',token,headers:{'Content-Type':'audio/wav','X-Client-Id':randomUUID(),'X-Recipients':'parent-a'},body:tone()});assert.equal(late.status,201);
   await p2.clock.runFor(31000);
   await until(async()=>(await p2.locator('#notes article').count())>n0);
   await p2.close();
 }
 }finally{await browser?.close();await close(proxy);await close(app.server);rmSync(dir,{recursive:true,force:true});}
});
