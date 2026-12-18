// Browser-level test of the parent app with no connection: the server is really unreachable, not only emulated offline.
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
import {tone} from '../server.mjs';

test('no connection: never blank, never the code screen, last notes stay, reconnects by itself; a real 401 still signs out',{timeout:90000},async()=>{
 const dir=mkdtempSync(join(tmpdir(),'bunny-offline-')),origin='https://localhost:18807';
 const cert=join(dir,'cert.pem'),key=join(dir,'key.pem');
 execFileSync('openssl',['req','-x509','-newkey','rsa:2048','-nodes','-keyout',key,'-out',cert,'-days','1','-subj','/CN=localhost','-addext','subjectAltName=DNS:localhost'],{stdio:'ignore'});
 const app=createFamily({dbPath:join(dir,'db.sqlite'),key:randomBytes(32),origin,normalize:async bytes=>({bytes,durationMs:2000}),deliver:async()=>{},autoWorker:false,vapidPublic:'test'});
 const proxy=httpsServer({key:readFileSync(key),cert:readFileSync(cert)},(req,res)=>{
   const p=httpRequest({host:'127.0.0.1',port:18808,path:req.url,method:req.method,headers:req.headers},r=>{res.writeHead(r.statusCode,r.headers);r.pipe(res);});p.on('error',()=>res.destroy());req.pipe(p);
 });
 const listen=(s,p)=>new Promise((resolve,reject)=>{s.once('error',reject);s.listen(p,'127.0.0.1',resolve);});
 const close=s=>new Promise(resolve=>{s.close(()=>resolve());s.closeAllConnections?.();});
 const call=(path,{method='GET',token,body,headers={}}={})=>new Promise((resolve,reject)=>{
   const req=httpsRequest(origin+'/api/v1/'+path,{hostname:'127.0.0.1',servername:'localhost',rejectUnauthorized:false,method,headers:{Host:'localhost:18807',...(token?{Authorization:'Bearer '+token}:{}),...headers}},res=>{const chunks=[];res.on('data',b=>chunks.push(b));res.on('end',()=>resolve({status:res.statusCode,body:Buffer.concat(chunks)}));});
   req.on('error',reject);req.end(body);
 });
 let browser;
 try{
   await listen(app.server,18808);await listen(proxy,18807);
   const code=app.invite('parent-a');
   browser=await chromium.launch({channel:'chrome',headless:true,args:['--ignore-certificate-errors']});
   const context=await browser.newContext({ignoreHTTPSErrors:true,permissions:['notifications']});
   // Notifications already on, so the setup card reaches the step that offers the watch.
   await context.addInitScript(()=>{if(self.PushManager)PushManager.prototype.getSubscription=async()=>({toJSON:()=>({}),unsubscribe:async()=>true});});
   const page=await context.newPage();
   await page.route('**/api/v1/devices/me/push',r=>r.request().method()==='PUT'?r.fulfill({status:200,contentType:'application/json',body:'{"ok":true}'}):r.continue());
   await page.goto(origin+'/app/');
   await page.locator('#code').fill(code);await page.locator('#family').waitFor({state:'visible'});
   await page.evaluate(()=>navigator.serviceWorker.ready);
   // No watch yet: the setup card offers pairing.
   await page.locator('#setup-secondary').filter({hasText:'Pair the watch'}).waitFor();
   assert.equal(await page.locator('#setup-watch').isHidden(),true);
   const pairing=JSON.parse((await call('pair/challenge',{method:'POST'})).body.toString());
   await page.locator('#settings').click();await page.locator('#pair-code').fill(pairing.code);
   await page.locator('#pair-state').filter({hasText:'Watch added'}).waitFor();
   await page.locator('#pair-title').filter({hasText:'Add another watch'}).waitFor();
   const {token}=JSON.parse((await call('pair/poll',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({id:pairing.id,secret:pairing.secret})})).body.toString());
   // A paired watch: the card says so and no longer offers to pair again, also after a reload.
   await page.locator('#tab-talk').click();await page.locator('#setup-watch').filter({hasText:'Watch connected'}).waitFor();
   assert.equal(await page.locator('#setup-secondary').isHidden(),true);
   await page.reload();await page.locator('#setup-watch').waitFor();assert.equal(await page.locator('#setup-secondary').isHidden(),true);
   // Layout at phone width: "Not now" sits inside the notification card right under its primary button, the watch card is a separate card below with a visible gap.
   await page.setViewportSize({width:360,height:740});
   const box=async sel=>page.locator(sel).boundingBox();
   const [card,watchCard,primary,skip,watch]=await Promise.all(['#setup-notify','#setup-watchcard','#setup-primary','#setup-skip','#setup-watch'].map(box));
   assert.ok(skip.y>=primary.y+primary.height+8&&skip.y+skip.height<=card.y+card.height,'Not now is inside the notification card, beneath its primary button');
   assert.ok(watchCard.y>=card.y+card.height+16,'watch card is a separate card below with a gap');
   assert.ok(watch.y>=watchCard.y&&watch.y+watch.height<=watchCard.y+watchCard.height,'Watch connected is inside the watch card');
   assert.equal(await page.locator('#setup-notify button').filter({hasText:'Send test notification'}).count(),0);
   if(process.env.BUNNY_SHOT)await page.screenshot({path:process.env.BUNNY_SHOT});
   await page.locator('#setup-skip').click();await page.locator('#talk').waitFor({state:'visible'});
   // The choice is remembered across a reload.
   await page.reload();await page.locator('#talk').waitFor({state:'visible'});assert.equal(await page.locator('#setup').isHidden(),true);
   const sent=await call('messages',{method:'POST',token,headers:{'Content-Type':'audio/wav','X-Client-Id':randomUUID(),'X-Recipients':'parent-a'},body:tone()});assert.equal(sent.status,201);
   await page.locator('#refresh').click();await page.locator('#notes article.in').waitFor();
   assert.equal(await page.evaluate(()=>!!navigator.serviceWorker.controller),true,'the worker controls the page');
   // The server goes away and the connection drops. Reopening shows the family screen with the last notes, not the code screen.
   await close(proxy);await context.setOffline(true);
   await page.reload({waitUntil:'domcontentloaded'});
   await page.locator('#offline').filter({hasText:'No connection. Your notes will be back when you are online.'}).waitFor();
   await page.locator('#family').waitFor({state:'visible'});
   assert.equal(await page.locator('#enroll').isHidden(),true);
   assert.equal(await page.locator('#notes article.in').count(),1);
   // A second window, as the installed app opens, starts offline too.
   const p2=await context.newPage();await p2.goto(origin+'/app/');
   await p2.locator('#offline').waitFor();await p2.locator('#notes article.in').waitFor();assert.equal(await p2.locator('#enroll').isHidden(),true);await p2.close();
   // The cache holds the shell only: no API response and no token.
   const cached=await page.evaluate(async()=>{const out=[];for(const k of await caches.keys())for(const r of await (await caches.open(k)).keys())out.push(k+' '+new URL(r.url).pathname);return out;});
   assert.ok(cached.every(x=>x.startsWith('bunnytalk-family-shell-v15 ')),cached.join());
   assert.ok(!cached.some(x=>x.includes('/api/')),cached.join());
   // Back online: it reconnects by itself, with no reload.
   await listen(proxy,18807);await context.setOffline(false);
   await page.evaluate(()=>window.dispatchEvent(new Event('online')));
   await page.locator('#offline').waitFor({state:'hidden'});
   await page.locator('#status').filter({hasText:/^Up to date$/}).waitFor({state:'attached'});
   assert.equal(await page.locator('#family').isVisible(),true);
   // A real 401 (session gone) still shows the code screen and forgets the kept notes.
   await context.clearCookies();await page.reload();
   await page.locator('#enroll').waitFor({state:'visible'});
   assert.equal(await page.locator('#offline').isHidden(),true);
   assert.equal(await page.evaluate(()=>Object.keys(localStorage).filter(k=>k.startsWith('bunnytalk-session')||k.startsWith('bunnytalk-notes')).length),0);
 }finally{await browser?.close();await close(proxy);await close(app.server);rmSync(dir,{recursive:true,force:true});}
});
