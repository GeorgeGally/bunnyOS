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

const A='11111111-1111-1111-1111-111111111111',B='22222222-2222-2222-2222-222222222222';
test('Friend chats page: list, flagged filter, escaping, two-tap delete, empty and outage states',{timeout:90000},async()=>{
 const dir=mkdtempSync(join(tmpdir(),'bunny-chats-')),origin='https://localhost:18805';
 const cert=join(dir,'cert.pem'),key=join(dir,'key.pem');
 execFileSync('openssl',['req','-x509','-newkey','rsa:2048','-nodes','-keyout',key,'-out',cert,'-days','1','-subj','/CN=localhost','-addext','subjectAltName=DNS:localhost'],{stdio:'ignore'});
 let rows=[{id:A,created:Date.now()-60000,friend:'sprout',child:'<img src=x onerror="window.__xss=1"> hello',reply:'Hi there!',mood:'happy',flagged:false,replaced:false,fallback:false},
           {id:B,created:Date.now()-30000,friend:'sprout',child:'something odd',reply:'Let us ask a grown-up.',mood:'calm',flagged:true,replaced:true,fallback:false}];
 const calls=[];let down=false;
 const friendChats=async(method,path)=>{calls.push(method+' '+path);if(down)throw Error('connect ECONNREFUSED secret-host');
   if(method==='DELETE'){const id=path.split('/').pop();const n=rows.length;rows=rows.filter(r=>r.id!==id);return {status:n===rows.length?404:200,body:null};}
   return {status:200,body:{retentionDays:90,conversations:path.includes('flagged')?rows.filter(r=>r.flagged):rows}};};
 const mk=(fc,port)=>createFamily({dbPath:join(dir,'db'+port+'.sqlite'),key:randomBytes(32),origin,normalize:async bytes=>({bytes,durationMs:2000}),deliver:async()=>{},autoWorker:false,vapidPublic:'test',friendChats:fc});
 const app=mk(friendChats,18806);
 const proxy=httpsServer({key:readFileSync(key),cert:readFileSync(cert)},(req,res)=>{
   const p=httpRequest({host:'127.0.0.1',port:18806,path:req.url,method:req.method,headers:req.headers},r=>{res.writeHead(r.statusCode,r.headers);r.pipe(res);});p.on('error',()=>res.destroy());req.pipe(p);
 });
 const listen=(s,p)=>new Promise((resolve,reject)=>{s.once('error',reject);s.listen(p,'127.0.0.1',resolve);});
 const close=s=>new Promise(resolve=>s.close(resolve));
 let browser;
 try{
   await listen(app.server,18806);await listen(proxy,18805);
   const code=app.invite('parent-a');
   browser=await chromium.launch({channel:'chrome',headless:true,args:['--ignore-certificate-errors']});
   const context=await browser.newContext({ignoreHTTPSErrors:true});
   const page=await context.newPage();await page.goto(origin+'/app/');
   await page.locator('#code').fill(code);await page.locator('#family').waitFor({state:'visible'});
   // The tab opens its own screen and hides the others.
   assert.equal(await page.locator('#chats-panel').isHidden(),true);
   await page.locator('#tab-chats').click();await page.locator('#chats-panel').waitFor({state:'visible'});
   assert.equal(await page.locator('#family').isHidden(),true);
   assert.equal(await page.locator('#tab-chats').getAttribute('aria-current'),'page');
   await page.locator('#chats article.chat').nth(1).waitFor();
   assert.equal(await page.locator('#chats article.chat').count(),2);
   // Child and Friend lines are shown; chat text is inserted as text, never as markup.
   const first=page.locator('#chats article.chat').nth(1); // newest first: the flagged chat is row 0
   assert.match(await first.innerText(),/Child.*onerror=.*hello/s);assert.match(await first.innerText(),/Friend\s*Hi there!/);
   assert.equal(await page.locator('#chats img').count(),0);assert.equal(await page.evaluate(()=>window.__xss),undefined);
   // Only the flagged chat carries the Flagged badge.
   assert.equal(await page.locator('#chats .chat-flag').count(),1);
   assert.equal(await page.locator('#chats article.chat.flagged .chat-flag').innerText(),'Flagged');
   // Flagged filter asks the gateway for flagged chats only and All restores the full list.
   await page.locator('#chats-flagged').click();await page.locator('#chats article.chat').nth(0).waitFor();
   await page.locator('#chats article.chat:not(.flagged)').waitFor({state:'detached'});
   assert.equal(await page.locator('#chats article.chat').count(),1);
   assert.equal(await page.locator('#chats-flagged').getAttribute('aria-pressed'),'true');assert.equal(await page.locator('#chats-all').getAttribute('aria-pressed'),'false');
   assert.ok(calls.some(c=>c.startsWith('GET /v1/parent/flagged')),'flagged filter uses the flagged endpoint');
   await page.locator('#chats-all').click();await page.locator('#chats article.chat').nth(1).waitFor();
   // Delete needs two taps; the first only arms the button and removes nothing.
   const del=page.locator('#chats article.chat').nth(1).locator('button.del');
   assert.equal(await del.getAttribute('aria-label'),'Delete this chat');
   await del.click();assert.equal(await del.getAttribute('aria-pressed'),'true');assert.equal(calls.filter(c=>c.startsWith('DELETE')).length,0);
   await del.click();await page.locator('#chats article.chat').nth(1).waitFor({state:'detached'});
   assert.deepEqual(calls.filter(c=>c.startsWith('DELETE')),['DELETE /v1/parent/conversations/'+A]);
   assert.equal(await page.locator('#chats article.chat').count(),1);
   // Empty states, with and without the filter.
   rows=[];await page.locator('#tab-talk').click();await page.locator('#tab-chats').click();
   await page.locator('#chats .empty-note').filter({hasText:'No chats yet'}).waitFor();
   await page.locator('#chats-flagged').click();await page.locator('#chats .empty-note').filter({hasText:'Nothing flagged'}).waitFor();
   // A gateway outage (502 friend_chats_unavailable) shows a plain not-connected note, with no internal detail.
   down=true;await page.locator('#chats-all').click();
   await page.locator('#chats .empty-note').filter({hasText:'Friend chats are not connected'}).waitFor();
   assert.ok(!(await page.locator('#chats').innerText()).includes('secret-host'));
 }finally{await browser?.close();await close(proxy);await close(app.server);rmSync(dir,{recursive:true,force:true});}
});
