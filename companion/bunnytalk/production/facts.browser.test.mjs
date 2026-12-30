// Browser-level test of the What Friend knows page. The BunnyVoice gateway is a stub; no microphone is used.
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

const row=(n,text,category,about='child')=>({id:String(n).padStart(8,'0')+'-1111-1111-1111-111111111111',created:n,text,category,about});
test('What Friend knows: own page, groups, people, search, edit, refusal, delete, learn from past chats, forget everything, outage',{timeout:90000},async()=>{
 const dir=mkdtempSync(join(tmpdir(),'bunny-facts-')),origin='https://localhost:18835',shots=process.env.SHOTS;
 const cert=join(dir,'cert.pem'),key=join(dir,'key.pem');
 execFileSync('openssl',['req','-x509','-newkey','rsa:2048','-nodes','-keyout',key,'-out',cert,'-days','1','-subj','/CN=localhost','-addext','subjectAltName=DNS:localhost'],{stdio:'ignore'});
 let facts=[row(20,"Grandma's favourite food is turnips",'food','grandma'),row(19,'Has a cat called Button','pets'),row(18,'<img src=x onerror="window.__xss=1">','other'),
  row(17,'Loves snails and slugs, and the very long worm that lives under the plum tree','pets'),row(16,'Favourite colour is teal','other'),row(15,'Birthday is in May','birthdays'),row(14,'Does not like parsnips','food'),
  row(13,'Papa loves noodles','food','dad'),row(12,'Papa is scared of geese','feelings','dad'),row(11,'Mama plays the trumpet','hobbies','mum'),row(10,'Went to New Zealand','places'),row(9,'Loves painting at school','school')];
 const calls=[];let down=false,learning={running:false,done:0,total:0,found:0,failed:false};
 const friendChats=async(method,path,body)=>{if(down)throw Error('secret-host');if(!path.startsWith('/v1/parent/facts'))return {status:200,body:{conversations:[]}};
   if(method!=='GET')calls.push(method+' '+path);const id=path.split('/')[4];
   if(method==='GET')return {status:200,body:{facts,max:200,learning}};
   if(method==='POST'){learning={running:true,done:20,total:80,found:1,failed:false};return {status:200,body:{learning}};}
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
   const context=await browser.newContext({ignoreHTTPSErrors:true,viewport:{width:390,height:844},colorScheme:process.env.SCHEME||'light'});
   const page=await context.newPage();await page.goto(origin+'/app/');
   await page.locator('#code').fill(code);await page.locator('#family').waitFor({state:'visible'});
   // Its own page in the main bar, and no longer in Settings.
   await page.locator('#settings').click();assert.equal(await page.locator('#settings-panel').getByText('What Friend knows').count(),0);
   await page.locator('#tab-facts').click();await page.locator('#facts-body').waitFor({state:'visible'});
   assert.equal(await page.locator('#tab-facts').getAttribute('aria-current'),'page');assert.equal(await page.locator('#settings-panel').isHidden(),true);
   const wide=()=>page.evaluate(()=>document.getElementById('page').scrollWidth-innerWidth);
   for(const width of [320,360,390]){await page.setViewportSize({width,height:844});assert.ok(await wide()<=0,'no sideways scroll at '+width);const n=await page.locator('#nav').boundingBox();assert.ok(n.x>=0&&n.x+n.width<=width,'bar fits '+width);}
   const rows=page.locator('#facts .fact'),heads=()=>page.locator('#facts h3').allInnerTexts().then(a=>a.map(t=>t.replace(/\s+/g,' '))),pill=name=>page.locator('#facts-people button').filter({hasText:name});
   assert.equal(await rows.count(),12);
   assert.deepEqual(await heads(),['Pets 2','Food 3','Hobbies 1','Places 1','Birthdays 1','School 1','Feelings 1','Everything else 2']);
   assert.deepEqual((await page.locator('#facts-people button').allInnerTexts()).map(t=>t.replace(/\s+/g,' ')),['All 12','Child 8','Dad 2','Grandma 1','Mum 1']);
   assert.equal(await page.locator('#facts img').count(),0);assert.equal(await page.evaluate(()=>window.__xss),undefined);
   // The page scrolls in its own box: the window, and so the bottom bar, never move with it.
   const bar=await page.locator('#nav').boundingBox();await page.mouse.move(195,400);await page.mouse.wheel(0,3000);await page.waitForTimeout(300);
   assert.ok(await page.evaluate(()=>document.getElementById('page').scrollTop)>0,'the list scrolls');assert.equal(await page.evaluate(()=>scrollY),0);assert.deepEqual(await page.locator('#nav').boundingBox(),bar);
   // Each bar item is its own page, and one tap on the mic is home, however many pages were opened.
   const panels=()=>page.evaluate(()=>[...document.querySelectorAll('main > section')].filter(e=>!e.hidden).map(e=>e.id));
   const depth=await page.evaluate(()=>history.length);
   for(const [tab,id] of [['#tab-find','find-panel'],['#tab-music','music-panel'],['#tab-chats','chats-panel'],['#settings','settings-panel'],['#tab-facts','facts-panel']]){await page.locator(tab).click();assert.deepEqual(await panels(),[id]);assert.equal(await page.evaluate(()=>history.length),depth,'page to page adds no step');}
   await page.locator('#tab-talk').click();await page.locator('#family').waitFor({state:'visible'});assert.deepEqual(await panels(),['family']);assert.equal(await page.locator('#tab-talk').getAttribute('aria-current'),'page');
   assert.equal(await page.evaluate(()=>history.state),null,'back at the first entry: Back has no page to go to');
   await page.locator('#tab-facts').click();await page.locator('#facts-body').waitFor({state:'visible'});await page.locator('#facts .fact').nth(11).waitFor();
   if(shots){await page.screenshot({path:shots+'/facts-390.png'});await page.screenshot({path:shots+'/facts-390-full.png',fullPage:true});await page.setViewportSize({width:1280,height:900});await page.screenshot({path:shots+'/facts-1280.png',fullPage:true});await page.setViewportSize({width:390,height:844});}
   // By person, and by any word in the fact, the person or the group.
   await pill('Dad').click();assert.equal(await rows.count(),2);assert.equal(await pill('Dad').getAttribute('aria-pressed'),'true');await pill('All').click();
   const search=page.locator('#facts-search');await search.fill('dad noo');assert.deepEqual(await rows.allInnerTexts(),['Papa loves noodles']);assert.equal(await search.evaluate(e=>e===document.activeElement),true);
   await search.fill('zzz');await page.getByText('No matches').waitFor();await search.fill('');assert.equal(await rows.count(),12);
   // Edit in place; a private detail is refused and the words stay in the box.
   await page.getByRole('button',{name:"Edit: Grandma's favourite food is turnips"}).click();
   const box=page.locator('#facts textarea');await box.fill('Grandma lives on Plum Street');await page.getByRole('button',{name:'Save'}).click();
   await page.locator('#status').filter({hasText:'keep private details'}).waitFor();assert.equal(await box.inputValue(),'Grandma lives on Plum Street');
   if(shots)await page.screenshot({path:shots+'/edit.png'});
   // Coming back to the app refreshes the list but not the words being typed.
   await page.evaluate(()=>window.dispatchEvent(new Event('focus')));await page.waitForTimeout(400);assert.equal(await box.inputValue(),'Grandma lives on Plum Street');
   await box.fill("Grandma's favourite food is radishes");await box.press('Enter');
   await rows.filter({hasText:'radishes'}).waitFor();assert.equal(await box.count(),0);
   // Delete needs two taps.
   const del=page.getByRole('button',{name:'Delete: Has a cat called Button'}),deletes=()=>calls.filter(c=>c.startsWith('DELETE'));
   await del.click();assert.equal(deletes().length,0);await del.click();await rows.filter({hasText:'Button'}).waitFor({state:'detached'});
   assert.deepEqual(deletes(),['DELETE /v1/parent/facts/'+row(19).id]);
   // Learn from past chats: progress while it runs, new facts as they come, then how many.
   const learn=page.locator('#facts-learn');await learn.click();await learn.filter({hasText:'25%'}).waitFor();assert.equal(await learn.isDisabled(),true);
   if(shots)await page.screenshot({path:shots+'/learning.png'});
   facts=[row(21,'Has a sister called Zed','family'),...facts];learning={running:false,done:80,total:80,found:1,failed:false};
   await page.locator('#status').filter({hasText:'Friend learned 1 new thing'}).waitFor();assert.equal((await heads())[0],'Family and friends 1');
   assert.match(await learn.innerText(),/Learn from past chats/);assert.equal(await learn.isDisabled(),false);assert.deepEqual(calls.filter(c=>c.startsWith('POST')),['POST /v1/parent/facts/learn']);
   // Forgetting everything asks first.
   const forget=page.locator('#facts-forget'),sheet=page.locator('#forget-sheet');await forget.click();await sheet.getByText('Forget all 12 things?').waitFor();
   if(shots)await page.screenshot({path:shots+'/forget.png'});
   await sheet.getByRole('button',{name:'Cancel'}).click();assert.equal(deletes().length,1);assert.equal(await rows.count(),12);
   await forget.click();await sheet.getByRole('button',{name:'Forget everything'}).click();await page.locator('#facts .empty-note').filter({hasText:'Nothing yet'}).waitFor();
   assert.equal(deletes()[1],'DELETE /v1/parent/facts');assert.equal(await forget.isHidden(),true);assert.equal(await learn.isVisible(),true);
   if(shots)await page.screenshot({path:shots+'/empty.png'});
   // Back leaves the page; with no gateway it says so and shows no old list.
   await page.goBack();await page.locator('#facts-panel').waitFor({state:'hidden'});
   down=true;await page.locator('#tab-facts').click();await page.getByText('Your Friend is not connected').waitFor();assert.equal(await page.locator('#facts-body').isHidden(),true);
 }finally{await browser?.close();await close(proxy);await close(app.server);rmSync(dir,{recursive:true,force:true});}
});
