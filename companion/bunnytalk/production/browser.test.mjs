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
 try{
   await listen(app.server,18802);await listen(proxy,18801);
   const code=app.invite('parent-a');
   browser=await chromium.launch({channel:'chrome',headless:true,args:['--ignore-certificate-errors','--use-fake-ui-for-media-stream','--use-fake-device-for-media-stream','--autoplay-policy=no-user-gesture-required']});
   const context=await browser.newContext({ignoreHTTPSErrors:true,permissions:['microphone']});
   const page=await context.newPage();await page.goto(origin+'/app/');
   await page.locator('#code').fill(code);await page.locator('#enroll-form button').click();
   await page.locator('#family').waitFor({state:'visible'});
   await page.evaluate(()=>navigator.serviceWorker.ready);
   // Watch pairing: the watch shows a 6-digit code, the parent adds it in Settings.
   const pairing=await call('pair/challenge',{method:'POST'});assert.equal(pairing.status,201);const challenge=JSON.parse(pairing.body.toString());
   await page.locator('#settings').click();
   await page.locator('#pair-code').fill('000000'===challenge.code?'111111':'000000');await page.locator('#pair-form button').click();
   await page.waitForFunction(()=>document.getElementById('status').textContent.includes('not right'));
   await page.locator('#pair-code').fill(challenge.code);await page.locator('#pair-form button').click();
   await page.waitForFunction(()=>document.getElementById('status').textContent.includes('Watch added'));
   const collected=await call('pair/poll',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({id:challenge.id,secret:challenge.secret})});
   assert.equal(collected.status,200);const {token}=JSON.parse(collected.body.toString());assert.match(token,/^[a-f0-9]{64}$/);
   await page.locator('#settings').click();
   await page.locator('#record').click();
   await page.waitForFunction(()=>document.getElementById('duration').textContent.includes('/ 30 sec'));
   await page.waitForTimeout(1200);await page.locator('#record').click();
   await page.locator('#draft').waitFor({state:'visible'});
   await context.setOffline(true);await page.locator('#send').click();
   await page.locator('#queue article').waitFor({state:'visible'});
   assert.equal(await page.evaluate(async()=>{
     const db=await new Promise((resolve,reject)=>{const r=indexedDB.open('bunnytalk-family-v2');r.onsuccess=()=>resolve(r.result);r.onerror=()=>reject(r.error);});
     const items=await new Promise((resolve,reject)=>{const r=db.transaction('outbox').objectStore('outbox').getAll();r.onsuccess=()=>resolve(r.result);r.onerror=()=>reject(r.error);});
     db.close();return items.length===1&&items[0].encrypted instanceof ArrayBuffer&&!('blob'in items[0]);
   }),true);
   await page.reload({waitUntil:'domcontentloaded'});await context.setOffline(false);
   await page.locator('#family').waitFor({state:'visible',timeout:20000});
   await page.locator('#refresh').click();
   await page.waitForFunction(()=>document.getElementById('notes').textContent.includes('You → Watch'));
   const inbox=JSON.parse((await call('messages',{token})).body.toString()).messages;assert.equal(inbox.length,1);
   const sent=await call('messages',{method:'POST',token,headers:{'Content-Type':'audio/wav','X-Client-Id':randomUUID(),'X-Recipients':'parent-a'},body:tone()});assert.equal(sent.status,201);const reply=JSON.parse(sent.body.toString());
   await page.locator('#refresh').click();
   await page.waitForFunction(()=>document.getElementById('notes').textContent.includes('Watch → You'));
   await page.locator('#notes article').filter({hasText:'Watch → You'}).locator('button').first().click();
   const deadline=Date.now()+10000;let listened=false;
   while(Date.now()<deadline){const data=JSON.parse((await call('messages',{token})).body.toString()).messages;listened=!!data.find(x=>x.id===reply.id)?.receipts[0]?.listened;if(listened)break;await new Promise(r=>setTimeout(r,250));}
   assert.ok(listened,'actual playback completion should acknowledge listening');
 }finally{await browser?.close();await close(proxy);await close(app.server);rmSync(dir,{recursive:true,force:true});}
});
