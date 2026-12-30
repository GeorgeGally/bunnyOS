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

test('tapping a bubble plays it in place: sync keeps bubbles, scroll and playback stable',{timeout:90000},async()=>{
 const dir=mkdtempSync(join(tmpdir(),'bunny-play-')),origin='https://localhost:18803';
 const cert=join(dir,'cert.pem'),key=join(dir,'key.pem');
 execFileSync('openssl',['req','-x509','-newkey','rsa:2048','-nodes','-keyout',key,'-out',cert,'-days','1','-subj','/CN=localhost','-addext','subjectAltName=DNS:localhost'],{stdio:'ignore'});
 const app=createFamily({dbPath:join(dir,'db.sqlite'),key:randomBytes(32),origin,normalize:async bytes=>({bytes,durationMs:2000}),deliver:async()=>{},autoWorker:false,vapidPublic:'test'});
 const proxy=httpsServer({key:readFileSync(key),cert:readFileSync(cert)},(req,res)=>{
   const p=httpRequest({host:'127.0.0.1',port:18804,path:req.url,method:req.method,headers:req.headers},r=>{res.writeHead(r.statusCode,r.headers);r.pipe(res);});p.on('error',()=>res.destroy());req.pipe(p);
 });
 const listen=(s,p)=>new Promise((resolve,reject)=>{s.once('error',reject);s.listen(p,'127.0.0.1',resolve);});
 const close=s=>new Promise(resolve=>s.close(resolve));
 const call=(path,{method='GET',token,body,headers={}}={})=>new Promise((resolve,reject)=>{
   const req=httpsRequest(origin+'/api/v1/'+path,{hostname:'127.0.0.1',servername:'localhost',rejectUnauthorized:false,method,headers:{Host:'localhost:18803',...(token?{Authorization:'Bearer '+token}:{}),...headers}},res=>{const chunks=[];res.on('data',b=>chunks.push(b));res.on('end',()=>resolve({status:res.statusCode,body:Buffer.concat(chunks)}));});
   req.on('error',reject);req.end(body);
 });
 let browser;
 try{
   await listen(app.server,18804);await listen(proxy,18803);
   const code=app.invite('parent-a');
   browser=await chromium.launch({channel:'chrome',headless:true,args:['--ignore-certificate-errors','--autoplay-policy=no-user-gesture-required']});
   const context=await browser.newContext({ignoreHTTPSErrors:true,viewport:{width:390,height:500}});
   const page=await context.newPage();await page.goto(origin+'/app/');
   await page.locator('#code').fill(code);
   await page.locator('#family').waitFor({state:'visible'});
   const pairing=await call('pair/challenge',{method:'POST'});assert.equal(pairing.status,201);const challenge=JSON.parse(pairing.body.toString());
   await page.locator('#settings').click();await page.locator('#pair-code').fill(challenge.code);
   await page.locator('#pair-state').filter({hasText:'Watch added'}).waitFor();
   const collected=await call('pair/poll',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({id:challenge.id,secret:challenge.secret})});
   assert.equal(collected.status,200);const {token}=JSON.parse(collected.body.toString());
   await page.locator('#tab-talk').click();await page.locator('#setup-skip').click();await page.locator('#talk').waitFor({state:'visible'});
   const ids=[];
   for(let i=0;i<8;i++){const r=await call('messages',{method:'POST',token,headers:{'Content-Type':'audio/wav','X-Client-Id':randomUUID(),'X-Recipients':'parent-a'},body:tone()});assert.equal(r.status,201);ids.push(JSON.parse(r.body.toString()).id);}
   await page.reload({waitUntil:'domcontentloaded'});await page.locator('#family').waitFor({state:'visible'});
   await page.locator('#notes article').nth(7).waitFor();assert.equal(await page.locator('#notes article').count(),8);
   await page.evaluate(()=>{window.__plays=[];const P=HTMLMediaElement.prototype.play;HTMLMediaElement.prototype.play=function(){window.__plays.push(this.src);return P.call(this);};});
   const target=page.locator('#notes article').nth(5);const lenBefore=0;
   await target.scrollIntoViewIfNeeded();
   const targetId=await target.getAttribute('data-note');
   await page.evaluate(()=>{for(const a of document.querySelectorAll('#notes article'))a._kept=true;});
   const y0=await page.evaluate(()=>document.getElementById('page').scrollTop);assert.ok(y0>0,'page should be scrolled');
   await target.locator('.bubble').click();
   const sync=()=>page.evaluate(()=>{document.getElementById('status').textContent='';document.getElementById('refresh').click();}).then(()=>page.locator('#status').filter({hasText:/^Up to date$/}).waitFor({state:'attached'}));
   // A listened receipt for another unread note changes the list mid-playback: the playing bubble must stay put.
   await sync();await sync();
   assert.equal(await page.evaluate(id=>{const a=document.querySelector('#notes article[data-note="'+id+'"]');return !!a._kept&&a.classList.contains('playing');},targetId),true,'playing bubble must survive a sync');
   await page.waitForTimeout(2500);for(let i=0;i<3;i++)await sync();
   await page.evaluate(()=>window.dispatchEvent(new Event('online')));await page.waitForTimeout(500);
   const state=await page.evaluate(id=>({y:document.getElementById('page').scrollTop,plays:window.__plays,others:[...document.querySelectorAll('#notes article')].filter(a=>a.dataset.note!==id).every(a=>a._kept),count:document.querySelectorAll('#notes article').length}),targetId);
   assert.equal(state.count,8);assert.equal(state.others,true,'untouched bubbles must be updated in place');
   assert.ok(Math.abs(state.y-y0)<2,'scroll must not jump (was '+y0+', now '+state.y+')');
   assert.equal(state.plays.length,1);assert.ok(state.plays[0].endsWith('messages/'+targetId+'/audio'),'only the tapped bubble plays');
 }finally{await browser?.close();await close(proxy);await close(app.server);rmSync(dir,{recursive:true,force:true});}
});
