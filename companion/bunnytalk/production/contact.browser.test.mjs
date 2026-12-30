// Browser-level test of the Emergency contact form in the parent Settings, at phone widths.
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

// The gateway is a stub; the name and number are invented.
const PUBLIC=18855,INNER=18856,origin='https://localhost:'+PUBLIC,SHOTS=process.env.CONTACT_SHOTS;
test('Emergency contact in Settings: set, refused, kept, removed, and hidden without a gateway',{timeout:90000},async()=>{
  const dir=mkdtempSync(join(tmpdir(),'bunny-contact-')),cert=join(dir,'cert.pem'),key=join(dir,'key.pem');
  execFileSync('openssl',['req','-x509','-newkey','rsa:2048','-nodes','-keyout',key,'-out',cert,'-days','1','-subj','/CN=localhost','-addext','subjectAltName=DNS:localhost'],{stdio:'ignore'});
  let contact=null,down=false;
  const friendChats=async(method,path,body)=>{if(down||path!=='/v1/parent/contact')throw Error('down');if(method==='PUT'){if(body.number.length<6)return {status:400,body:null};contact=body;}if(method==='DELETE')contact=null;return {status:200,body:{contact}};};
  const app=createFamily({friendChats,dbPath:join(dir,'db.sqlite'),key:randomBytes(32),origin,normalize:async b=>({bytes:b,durationMs:2000}),deliver:async()=>{},autoWorker:false,vapidPublic:'test'});
  const proxy=httpsServer({key:readFileSync(key),cert:readFileSync(cert)},(req,res)=>{
    const p=httpRequest({host:'127.0.0.1',port:INNER,path:req.url,method:req.method,headers:req.headers},r=>{res.writeHead(r.statusCode,r.headers);r.pipe(res);});p.on('error',()=>res.destroy());req.pipe(p);
  });
  const listen=(s,p)=>new Promise((resolve,reject)=>{s.once('error',reject);s.listen(p,'127.0.0.1',resolve);});
  const close=s=>new Promise(resolve=>s.close(resolve));
  let browser;
  try{
    await listen(app.server,INNER);await listen(proxy,PUBLIC);
    browser=await chromium.launch({channel:'chrome',headless:true,args:['--ignore-certificate-errors']});
    const context=await browser.newContext({ignoreHTTPSErrors:true,viewport:{width:390,height:844},deviceScaleFactor:2,locale:'en-GB'});
    const page=await context.newPage();await page.goto(origin+'/app/');
    await page.locator('#code').fill(app.invite('parent-a'));await page.locator('#family').waitFor({state:'visible'});
    const form=page.locator('#contact'),name=page.locator('#contact-name'),number=page.locator('#contact-number'),remove=page.locator('#contact-remove');
    const said=text=>page.locator('#status').filter({hasText:text}).waitFor();
    const shot=async n=>{if(SHOTS)await form.screenshot({path:join(SHOTS,n+'.png')});};
    await page.locator('#settings').click();await form.waitFor({state:'visible'});
    assert.equal(await remove.isHidden(),true);await shot('contact-empty');

    // Too short is marked and not kept.
    await name.fill('Mommy');await number.fill('555');await form.getByRole('button',{name:'Save'}).click();await said('full phone number');
    assert.equal(await number.getAttribute('aria-invalid'),'true');assert.equal(contact,null);
    await number.fill('555-0100');await number.press('Enter');await said('Saved');
    assert.deepEqual(contact,{name:'Mommy',number:'555-0100'});assert.equal(await number.getAttribute('aria-invalid'),null);await shot('contact-saved');
    for(const width of [320,360,390]){await page.setViewportSize({width,height:844});assert.ok(await page.evaluate(()=>document.getElementById('page').scrollWidth<=innerWidth),'no sideways scroll at '+width);}

    // It is there on the next visit, and removing it takes two taps.
    const again=async()=>{await page.locator('#tab-facts').click();await page.locator('#settings').click();};
    await again();await form.waitFor({state:'visible'});assert.equal(await number.inputValue(),'555-0100');
    await remove.click();assert.ok(contact);await remove.click();await said('Removed');assert.equal(contact,null);assert.equal(await number.inputValue(),'');

    down=true;await again();await page.waitForTimeout(400);assert.equal(await form.isHidden(),true);
  }finally{await browser?.close();await close(proxy);await close(app.server);rmSync(dir,{recursive:true,force:true});}
});
