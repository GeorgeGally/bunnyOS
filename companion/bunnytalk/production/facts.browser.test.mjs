// Browser-level test of the What Friend knows list in Settings. The BunnyVoice gateway is a stub; no microphone is used.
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

const row=(n,text)=>({id:String(n).repeat(8)+'-1111-1111-1111-111111111111',created:n,text});
test('What Friend knows: list, show all, edit, refusal, two-tap delete and forget everything, outage',{timeout:90000},async()=>{
 const dir=mkdtempSync(join(tmpdir(),'bunny-facts-')),origin='https://localhost:18835',shots=process.env.SHOTS;
 const cert=join(dir,'cert.pem'),key=join(dir,'key.pem');
 execFileSync('openssl',['req','-x509','-newkey','rsa:2048','-nodes','-keyout',key,'-out',cert,'-days','1','-subj','/CN=localhost','-addext','subjectAltName=DNS:localhost'],{stdio:'ignore'});
 let facts=[row(8,"Grandma's favourite food is turnips"),row(7,'Has a cat called Button'),row(6,'<img src=x onerror="window.__xss=1">'),row(5,'Loves snails and slugs, and the very long worm that lives under the plum tree'),row(4,'Favourite colour is teal'),row(3,'Birthday is in May'),row(2,'Does not like parsnips')];
 const calls=[];let down=false;
 const friendChats=async(method,path,body)=>{if(down)throw Error('secret-host');if(!path.startsWith('/v1/parent/facts'))return {status:200,body:{conversations:[]}};
   if(method!=='GET')calls.push(method+' '+path);const id=path.split('/')[4];
   if(method==='GET')return {status:200,body:{facts,max:40}};
   if(method==='PUT'){if(/street/i.test(body.text))return {status:400,body:null};facts=facts.map(f=>f.id===id?{...f,text:body.text}:f);}
   else facts=id?facts.filter(f=>f.id!==id):[];
   return {status:200,body:{ok:true}};};
 const app=createFamily({dbPath:join(dir,'db.sqlite'),key:randomBytes(32),origin,normalize:async bytes=>({bytes,durationMs:2000}),deliver:async()=>{},autoWorker:false,vapidPublic:'test',friendChats});
 const proxy=httpsServer({key:readFileSync(key),cert:readFileSync(cert)},(req,res)=>{
   const p=httpRequest({host:'127.0.0.1',port:18836,path:req.url,method:req.method,headers:req.headers},r=>{res.writeHead(r.statusCode,r.headers);r.pipe(res);});p.on('error',()=>res.destroy());req.pipe(p);
 });
 const listen=(s,p)=>new Promise((resolve,reject)=>{s.once('error',reject);s.listen(p,'127.0.0.1',resolve);});
 const close=s=>new Promise(resolve=>s.close(resolve));
 let browser;
 try{
   await listen(app.server,18836);await listen(proxy,18835);
   const code=app.invite('parent-a');
   browser=await chromium.launch({channel:'chrome',headless:true,args:['--ignore-certificate-errors']});
   const context=await browser.newContext({ignoreHTTPSErrors:true,viewport:{width:375,height:812},colorScheme:process.env.SCHEME||'light'});
   const page=await context.newPage();await page.goto(origin+'/app/');
   await page.locator('#code').fill(code);await page.locator('#family').waitFor({state:'visible'});
   await page.locator('#settings').click();await page.locator('#facts-panel').waitFor({state:'visible'});
   const rows=page.locator('#facts .fact');
   assert.equal(await rows.count(),6);await page.getByRole('button',{name:'Show all 7'}).click();assert.equal(await rows.count(),7);
   assert.equal(await page.locator('#facts img').count(),0);assert.equal(await page.evaluate(()=>window.__xss),undefined);
   if(shots){await page.locator('#facts-panel').scrollIntoViewIfNeeded();await page.locator('#facts-panel').screenshot({path:shots+'/facts.png'});await page.screenshot({path:shots+'/settings.png',fullPage:true});}
   // Edit in place; a private detail is refused and the words stay in the box.
   await page.getByRole('button',{name:"Edit: Grandma's favourite food is turnips"}).click();
   const box=page.locator('#facts textarea');await box.fill('Grandma lives on Plum Street');await page.getByRole('button',{name:'Save'}).click();
   await page.locator('#status').filter({hasText:'keep private details'}).waitFor();assert.equal(await box.inputValue(),'Grandma lives on Plum Street');
   if(shots)await page.locator('#facts-panel').screenshot({path:shots+'/edit.png'});
   await box.fill("Grandma's favourite food is radishes");await box.press('Enter');
   await rows.filter({hasText:'radishes'}).waitFor();assert.equal(await page.locator('#facts textarea').count(),0);
   // Delete needs two taps.
   const del=page.getByRole('button',{name:'Delete: Has a cat called Button'});const deletes=()=>calls.filter(c=>c.startsWith('DELETE'));
   await del.click();assert.equal(deletes().length,0);await del.click();await rows.filter({hasText:'Button'}).waitFor({state:'detached'});
   assert.deepEqual(deletes(),['DELETE /v1/parent/facts/'+row(7).id]);
   // So does forgetting everything.
   const forget=page.locator('#facts-forget');await forget.click();assert.match(await forget.innerText(),/Tap again to forget it all/);assert.equal(deletes().length,1);
   if(shots)await forget.screenshot({path:shots+'/forget.png'});
   await forget.click();await page.locator('#facts .empty-note').filter({hasText:'Nothing yet'}).waitFor();
   assert.equal(deletes()[1],'DELETE /v1/parent/facts');assert.equal(await forget.isHidden(),true);
   // No gateway: the section is simply not there.
   down=true;await page.locator('#tab-talk').click();await page.locator('#settings').click();await page.locator('#facts-panel').waitFor({state:'hidden'});
 }finally{await browser?.close();await close(proxy);await close(app.server);rmSync(dir,{recursive:true,force:true});}
});
