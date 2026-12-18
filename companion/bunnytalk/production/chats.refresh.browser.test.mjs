// Browser-level test of the parent Friend chats page. The BunnyVoice gateway is a stub; no microphone is used.
import {test} from 'node:test';
import assert from 'node:assert/strict';
import {createServer as httpsServer} from 'node:https';
import {request as httpRequest} from 'node:http';
import {randomBytes} from 'node:crypto';
import {mkdtempSync,readFileSync,rmSync} from 'node:fs';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {execFileSync} from 'node:child_process';
import {chromium} from 'playwright';
import {createFamily} from './family.mjs';

const N1='33333333-3333-3333-3333-333333333333',N2='44444444-4444-4444-4444-444444444444',N3='55555555-5555-5555-5555-555555555555',N4='66666666-6666-6666-6666-666666666666';
test('Friend chats refresh: new chat while open, back in the foreground, local day, kept list on failure',{timeout:90000},async()=>{
 const dir=mkdtempSync(join(tmpdir(),'bunny-chats-')),origin='https://localhost:18815';
 const cert=join(dir,'cert.pem'),key=join(dir,'key.pem');
 execFileSync('openssl',['req','-x509','-newkey','rsa:2048','-nodes','-keyout',key,'-out',cert,'-days','1','-subj','/CN=localhost','-addext','subjectAltName=DNS:localhost'],{stdio:'ignore'});
 // Viewer is in Singapore (UTC+8) at 2026-12-18 10:40 local. 17:00 UTC on the 17th is 01:00 on the 18th there: Today, not Yesterday.
 const row=(id,iso,child)=>({id,created:Date.parse(iso),friend:'sprout',child,reply:'Reply '+child,mood:'happy',flagged:false,replaced:false,fallback:false});
 let rows=[row(N1,'2026-12-17T17:00:00Z','after midnight in Singapore'),row(N2,'2026-12-16T04:00:00Z','two days ago')];
 let down=false,gets=0;
 const friendChats=async(method,path)=>{if(down)throw Error('connect ECONNREFUSED');if(method==='GET')gets++;return {status:200,body:{retentionDays:90,conversations:rows}};};
 const app=createFamily({dbPath:join(dir,'db.sqlite'),key:randomBytes(32),origin,normalize:async bytes=>({bytes,durationMs:2000}),deliver:async()=>{},autoWorker:false,vapidPublic:'test',friendChats});
 const proxy=httpsServer({key:readFileSync(key),cert:readFileSync(cert)},(req,res)=>{
   const p=httpRequest({host:'127.0.0.1',port:18816,path:req.url,method:req.method,headers:req.headers},r=>{res.writeHead(r.statusCode,r.headers);r.pipe(res);});p.on('error',()=>res.destroy());req.pipe(p);
 });
 const listen=(s,p)=>new Promise((resolve,reject)=>{s.once('error',reject);s.listen(p,'127.0.0.1',resolve);});
 const close=s=>new Promise(resolve=>s.close(resolve));
 let browser;
 try{
   await listen(app.server,18816);await listen(proxy,18815);
   const code=app.invite('parent-a');
   browser=await chromium.launch({channel:'chrome',headless:true,args:['--ignore-certificate-errors']});
   const context=await browser.newContext({ignoreHTTPSErrors:true,timezoneId:'Asia/Singapore',locale:'en-GB'});
   const page=await context.newPage();
   await page.clock.install({time:new Date('2026-12-18T02:40:00Z')});
   await page.goto(origin+'/app/');
   await page.locator('#code').fill(code);await page.locator('#family').waitFor({state:'visible'});
   await page.locator('#tab-chats').click();await page.locator('#chats article.chat').nth(1).waitFor();
   const days=()=>page.locator('#chats h3.day').allInnerTexts();
   assert.deepEqual((await days()).map(d=>d.split(' ')[0]),['Today','Wednesday']);
   // Pick the older day, then a new chat arrives while the screen is open: the 20 s refresh shows it and drops the stale filter.
   await page.locator('#chats-days button').nth(2).click();
   assert.equal(await page.locator('#chats article.chat').count(),1);
   rows=[row(N3,'2026-12-18T02:34:00Z','what day is it today?'),...rows];
   await page.clock.runFor(21000);
   await page.locator('#chats article.chat').filter({hasText:'what day is it today?'}).waitFor();
   assert.equal(await page.locator('#chats-days button[aria-pressed=true]').innerText(),'Any day');
   assert.equal(await page.locator('#chats article.chat').count(),3);
   assert.equal(await page.locator('#chats-updated').innerText(),'Updated just now');
   // While the page is hidden nothing is fetched; coming back to the foreground fetches at once.
   const hide=h=>page.evaluate(h=>{Object.defineProperty(document,'hidden',{configurable:true,get:()=>h});document.dispatchEvent(new Event('visibilitychange'));},h);
   await hide(true);rows=[row(N4,'2026-12-18T02:50:00Z','and tomorrow?'),...rows];
   const before=gets;await page.clock.runFor(70000);assert.equal(gets,before,'no polling while hidden');
   assert.equal(await page.locator('#chats article.chat').filter({hasText:'and tomorrow?'}).count(),0);
   await hide(false);
   await page.locator('#chats article.chat').filter({hasText:'and tomorrow?'}).waitFor();
   // A failed refresh keeps the list and says so; the next good one clears the note.
   down=true;await page.locator('#chats-refresh').click();
   await page.locator('#chats-updated').filter({hasText:'Could not refresh'}).waitFor();
   assert.equal(await page.locator('#chats article.chat').count(),4);
   down=false;await page.locator('#chats-refresh').click();
   await page.locator('#chats-updated').filter({hasText:'Updated just now'}).waitFor();
   // Off the chats screen there is no polling.
   await page.locator('#tab-talk').click();const off=gets;await page.clock.runFor(70000);assert.equal(gets,off);
 }finally{await browser?.close();await close(proxy);await close(app.server);rmSync(dir,{recursive:true,force:true});}
});
