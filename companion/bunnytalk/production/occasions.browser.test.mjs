// Browser-level test of Special days in the parent Settings, at phone widths.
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

// Every date here is invented for the test.
const PUBLIC=18845,INNER=18846,origin='https://localhost:'+PUBLIC,SHOTS=process.env.OCCASIONS_SHOTS;
test('Special days in Settings: the switch and a birthday with or without its year, at phone widths',{timeout:90000},async()=>{
  const dir=mkdtempSync(join(tmpdir(),'bunny-occasions-')),cert=join(dir,'cert.pem'),key=join(dir,'key.pem');
  execFileSync('openssl',['req','-x509','-newkey','rsa:2048','-nodes','-keyout',key,'-out',cert,'-days','1','-subj','/CN=localhost','-addext','subjectAltName=DNS:localhost'],{stdio:'ignore'});
  const app=createFamily({dbPath:join(dir,'db.sqlite'),key:randomBytes(32),origin,normalize:async b=>({bytes:b,durationMs:2000}),deliver:async()=>{},autoWorker:false,vapidPublic:'test'});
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
    const saved=()=>page.evaluate(()=>fetch('/api/v1/occasions').then(r=>r.json()));
    const until=async(f,what)=>{const end=Date.now()+8000;while(Date.now()<end){if(await f())return;await new Promise(r=>setTimeout(r,50));}assert.fail(what);};
    const shot=async name=>{if(SHOTS)await page.locator('#occasions').screenshot({path:join(SHOTS,name+'.png')});};
    const open=async()=>{await page.locator('#settings').click();await page.locator('#occasions').waitFor({state:'visible'});};
    const day=page.locator('#birthday-day'),month=page.locator('#birthday-month'),year=page.locator('#birthday-year');
    await open();

    // What a family gets before touching anything: on, and no birthday.
    assert.equal(await page.locator('#occasions-on').getAttribute('aria-checked'),'true');
    assert.deepEqual([await day.inputValue(),await month.inputValue(),await year.inputValue()],['','','']);
    await shot('web-390-empty');

    // A day alone saves nothing; with its month it is a birthday, and the year is optional.
    await day.fill('17');await day.blur();await new Promise(r=>setTimeout(r,300));assert.equal((await saved()).birthday,null);
    await month.selectOption({label:'June'});await until(async()=>JSON.stringify((await saved()).birthday)==='{"day":17,"month":6,"year":null}','birthday without a year');
    await year.fill('2019');await year.blur();await until(async()=>(await saved()).birthday?.year===2019,'birthday with its year');

    // A day that is not in the calendar is marked and not kept.
    await day.fill('31');await day.blur();await until(async()=>await day.getAttribute('aria-invalid')==='true','31 June is marked');
    assert.deepEqual((await saved()).birthday,{day:17,month:6,year:2019});
    await day.fill('17');await day.blur();await until(async()=>await day.getAttribute('aria-invalid')===null,'a good day clears the mark');

    // Nothing sticks out or is too small to tap at phone widths, in light and dark.
    for(const width of [360,390,430])for(const colorScheme of ['light','dark']){
      await page.setViewportSize({width,height:844});await page.emulateMedia({colorScheme});
      const bad=await page.evaluate(()=>{
        const out=[];if(document.getElementById('page').scrollWidth>innerWidth)out.push('page scrolls sideways');
        for(const e of document.querySelectorAll('#occasions *')){const b=e.getBoundingClientRect();if(b.width>1&&(b.left<0||b.right>innerWidth))out.push(e.id||e.className||e.tagName);}
        for(const e of document.querySelectorAll('#occasions button,#occasions input,#occasions select')){const b=e.getBoundingClientRect();if(b.width&&(b.height<46||b.width<38))out.push('small '+e.id);}
        return out;});
      assert.deepEqual(bad,[],width+' '+colorScheme);
      if(width===390)await shot('web-390-'+colorScheme);
    }
    await page.setViewportSize({width:390,height:844});await page.emulateMedia({colorScheme:'light'});

    await page.locator('#occasions-on').click();await until(async()=>(await saved()).enabled===false,'special days off');

    // It is all still there on the next visit, and emptying the three fields takes the birthday away.
    await page.reload();await page.locator('#family').waitFor({state:'visible'});await open();
    assert.equal(await page.locator('#occasions-on').getAttribute('aria-checked'),'false');
    assert.deepEqual([await day.inputValue(),await month.inputValue(),await year.inputValue()],['17','6','2019']);
    await year.fill('');await year.blur();await until(async()=>(await saved()).birthday?.year===null,'year taken away');
    await day.fill('');await day.blur();await month.selectOption('');await until(async()=>(await saved()).birthday===null,'birthday taken away');
  }finally{await browser?.close();await close(proxy);await close(app.server);rmSync(dir,{recursive:true,force:true});}
});
