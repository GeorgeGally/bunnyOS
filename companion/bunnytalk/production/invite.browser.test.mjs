// The invitation sheet and Add a device on an iPhone-size screen: WebKit when it is installed, otherwise Chrome as an iPhone.
import {test} from 'node:test';
import assert from 'node:assert/strict';
import {createServer as httpsServer} from 'node:https';
import {request as httpRequest} from 'node:http';
import {randomBytes} from 'node:crypto';
import {existsSync,mkdtempSync,readFileSync,rmSync} from 'node:fs';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {execFileSync} from 'node:child_process';
import {chromium,webkit,devices} from 'playwright';
import {createFamily} from './family.mjs';

const PUBLIC=18825,INNER=18826,origin='https://localhost:'+PUBLIC,shots=process.env.BUNNY_SHOTS;

test('a parent invitation and a second phone show a readable code that nothing covers',{timeout:90000},async t=>{
  const dir=mkdtempSync(join(tmpdir(),'bunny-invite-')),cert=join(dir,'cert.pem'),key=join(dir,'key.pem');
  execFileSync('openssl',['req','-x509','-newkey','rsa:2048','-nodes','-keyout',key,'-out',cert,'-days','1','-subj','/CN=localhost','-addext','subjectAltName=DNS:localhost'],{stdio:'ignore'});
  const app=createFamily({dbPath:join(dir,'db.sqlite'),key:randomBytes(32),origin,normalize:async b=>({bytes:b,durationMs:2000}),deliver:async()=>{},autoWorker:false,vapidPublic:'test'});
  const proxy=httpsServer({key:readFileSync(key),cert:readFileSync(cert)},(req,res)=>{
    const p=httpRequest({host:'127.0.0.1',port:INNER,path:req.url,method:req.method,headers:req.headers},r=>{res.writeHead(r.statusCode,r.headers);r.pipe(res);});p.on('error',()=>res.destroy());req.pipe(p);
  });
  const listen=(s,p)=>new Promise((resolve,reject)=>{s.once('error',reject);s.listen(p,'127.0.0.1',resolve);});
  const close=s=>new Promise(resolve=>{s.close(resolve);s.closeAllConnections();});
  let browser;
  try{
    await listen(app.server,INNER);await listen(proxy,PUBLIC);
    const safari=existsSync(webkit.executablePath());t.diagnostic(safari?'WebKit':'Chrome as an iPhone');
    browser=safari?await webkit.launch():await chromium.launch({channel:'chrome',headless:true,args:['--ignore-certificate-errors']});
    const iphone=async(share=true,viewport={width:390,height:844},colorScheme='light')=>{
      const context=await browser.newContext({...devices['iPhone 13'],viewport,colorScheme,ignoreHTTPSErrors:true});
      // Opened from the Home Screen icon. Copy and share are recorded instead of reaching the computer.
      await context.addInitScript(share=>{
        window.copied=[];window.shared=[];
        Object.defineProperty(navigator,'standalone',{value:true});
        Object.defineProperty(navigator,'clipboard',{value:{writeText:async x=>{window.copied.push(x);}}});
        Object.defineProperty(navigator,'share',{value:share?async x=>{window.shared.push(x);}:undefined});
      },share);
      const page=await context.newPage();page.setDefaultTimeout(10000);await page.goto(origin+'/app/');return page;
    };
    const join1=async(page,code)=>{await page.locator('#code').fill(code);await page.locator('#family').waitFor({state:'visible'});};
    const settings=async page=>{await page.locator('#settings').tap();await page.locator('#devices .row').first().waitFor();};
    // Every corner and the middle of the element is on screen and is what a finger would touch.
    const uncovered=(page,sel)=>page.evaluate(sel=>{
      const el=document.querySelector(sel),r=el.getBoundingClientRect();
      return r.width>0&&[[.5,.5],[.1,.2],[.9,.2],[.1,.8],[.9,.8]].every(([x,y])=>{const hit=document.elementFromPoint(r.left+r.width*x,r.top+r.height*y);return !!hit&&(el===hit||el.contains(hit));});
    },sel);
    const shown=async page=>(await page.locator('#invite').innerText()).trim().split(/\s+/);

    const dad=await iphone();await join1(dad,app.invite('parent-a'));await settings(dad);
    if(shots)await dad.screenshot({path:join(shots,'settings.png')});
    await dad.locator('[data-invite=parent-b]').tap();await dad.locator('#invite-sheet').waitFor({state:'visible'});
    if(shots)await dad.screenshot({path:join(shots,'sheet.png')});
    const groups=await shown(dad);assert.equal(groups.length,8);for(const g of groups)assert.match(g,/^[A-F0-9]{4}$/);
    for(const sel of ['#invite','#invite-copy','#invite-share'])assert.equal(await uncovered(dad,sel),true,sel+' is covered');
    assert.ok(await dad.evaluate(()=>parseFloat(getComputedStyle(document.querySelector('#invite')).fontSize))>=26,'the code is big');
    assert.equal(await dad.locator('#invite-title').innerText(),'Code for Mum');
    assert.match(await dad.locator('#invite-sheet').innerText(),/Valid for 15 minutes[\s\S]*localhost:18825/);
    await dad.locator('#invite-copy').tap();await dad.locator('#invite-copy').filter({hasText:'Copied'}).waitFor();
    assert.equal(await dad.evaluate(()=>window.copied[0]),groups.join('-'));
    await dad.locator('#invite-share').tap();
    const shared=await dad.evaluate(()=>window.shared[0].text);assert.ok(shared.includes(groups.join('-'))&&shared.includes(origin));
    // A refresh of the page behind it leaves the code alone.
    await dad.evaluate(()=>window.dispatchEvent(new Event('focus')));await dad.waitForTimeout(400);assert.deepEqual(await shown(dad),groups);
    await dad.locator('#invite-close').tap();await dad.locator('#invite-sheet').waitFor({state:'hidden'});
    assert.equal(await dad.locator('#invite').textContent(),'','a closed sheet keeps no code');

    // The code works exactly as it is shown, on a small phone without a share button.
    const mum=await iphone(false,{width:320,height:568},'dark');await join1(mum,groups.join('-'));await settings(mum);
    assert.equal(await mum.locator('#identity').innerText(),'Mum');
    // Add a device is its own section; another phone of the same parent gets a code for that parent.
    await mum.locator('#add-device').getByRole('heading',{name:'Add a device'}).waitFor();
    await mum.locator('#add-phone').tap();await mum.locator('#invite-sheet').waitFor({state:'visible'});
    if(shots)await mum.screenshot({path:join(shots,'sheet-small-dark.png')});
    assert.equal(await uncovered(mum,'#invite'),true);assert.equal(await mum.locator('#invite-share').isHidden(),true);
    assert.equal(await mum.evaluate(()=>document.getElementById('page').scrollWidth<=innerWidth&&document.querySelector('#invite').scrollWidth<=document.querySelector('#invite').clientWidth),true,'nothing runs off the side');
    await mum.locator('#invite-copy').scrollIntoViewIfNeeded();assert.equal(await uncovered(mum,'#invite-copy'),true);
    const second=await iphone();await join1(second,(await shown(mum)).join(' '));await settings(second);
    assert.equal(await second.locator('#identity').innerText(),'Mum');

    // The watch makes its own code, so here the parent types it (browser.test.mjs pairs one).
    await second.locator('#pair-form .todo').filter({hasText:'On the watch'}).waitFor();
    if(shots){await second.locator('#add-device').evaluate(e=>{const b=document.getElementById('page');b.scrollTo(0,e.getBoundingClientRect().top+b.scrollTop-40);});await second.screenshot({path:join(shots,'add-device.png')});}
  }finally{await browser?.close();await close(proxy);await close(app.server);rmSync(dir,{recursive:true,force:true});}
});
