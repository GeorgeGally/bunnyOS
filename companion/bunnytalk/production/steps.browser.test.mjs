// Browser-level test of the Step goals tile in Settings on a 390 px wide phone. The watch is played by plain API calls.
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

const PUBLIC=18827,INNER=18828,origin='https://localhost:'+PUBLIC;
function watchCall(path,{method='GET',token,body}={}){
  return new Promise((resolve,reject)=>{
    const data=body==null?null:Buffer.from(JSON.stringify(body));
    const r=httpRequest({host:'127.0.0.1',port:INNER,path:'/api/v1/'+path,method,headers:{host:'localhost:'+PUBLIC,...(token?{authorization:'Bearer '+token}:{}),...(data?{'content-type':'application/json','content-length':data.length}:{})}},res=>{
      const c=[];res.on('data',x=>c.push(x));res.on('end',()=>{const t=Buffer.concat(c).toString();resolve({status:res.statusCode,json:t?JSON.parse(t):null});});});
    r.on('error',reject);if(data)r.write(data);r.end();
  });
}

test('Step goals at 390 px: defaults, a change reaches the watch, a wrong order is explained and not saved',{timeout:90000},async()=>{
  const dir=mkdtempSync(join(tmpdir(),'bunny-steps-')),cert=join(dir,'cert.pem'),key=join(dir,'key.pem');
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
    const context=await browser.newContext({ignoreHTTPSErrors:true,viewport:{width:390,height:844},deviceScaleFactor:2,isMobile:true,hasTouch:true});
    const page=await context.newPage();const blocked=[];page.on('console',m=>{if(/Content Security Policy/.test(m.text()))blocked.push(m.text());});await page.goto(origin+'/app/');
    await page.locator('#code').fill(app.invite('parent-a'));await page.locator('#family').waitFor({state:'visible'});
    // a watch paired the way the watch does it
    const c=(await watchCall('pair/challenge',{method:'POST'})).json;
    assert.equal(await page.evaluate(code=>fetch('/api/v1/pair/authorize',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({code})}).then(r=>r.status),c.code),200);
    const token=(await watchCall('pair/poll',{method:'POST',body:{id:c.id,secret:c.secret}})).json.token;
    assert.deepEqual((await watchCall('steps',{token})).json,{bronze:3000,silver:6000,gold:10000});

    await page.locator('#settings').click();await page.locator('#settings-panel').waitFor({state:'visible'});
    const tile=page.locator('#step-goals');await tile.waitFor({state:'visible'});await tile.scrollIntoViewIfNeeded();
    const bronze=page.locator('#goal-bronze'),silver=page.locator('#goal-silver'),gold=page.locator('#goal-gold');
    await assert.doesNotReject(page.waitForFunction(()=>document.getElementById('goal-gold').value==='10000'));
    assert.equal(await bronze.inputValue(),'3000');assert.equal(await silver.inputValue(),'6000');
    assert.equal(await page.locator('#steps-title').innerText(),'Step goals');assert.equal(await tile.locator('#goals-title').innerText(),'Steps for each badge');
    assert.deepEqual(await tile.locator('.goal .grow').allInnerTexts(),['Bronze','Silver','Gold']);

    // the layout holds at 390 px: nothing wider than the screen, every field a comfortable target, labels not squeezed
    assert.equal(await page.evaluate(()=>document.getElementById('page').scrollWidth),390);
    const box=await tile.boundingBox();assert.ok(box.x>=0&&box.x+box.width<=390,'tile inside the screen');
    for(const f of [bronze,silver,gold]){
      const b=await f.boundingBox();assert.ok(b.height>=44&&b.width>=100,'field is a touch target');assert.ok(b.x>box.x&&b.x+b.width<box.x+box.width,'field inside the tile');
      assert.equal(await f.evaluate(e=>e.scrollWidth<=e.clientWidth),true,'five digits fit');
    }
    for(const row of await tile.locator('.goal').all()){
      const r=await row.boundingBox(),label=await row.locator('.grow').boundingBox(),medal=await row.locator('.medal').boundingBox(),field=await row.locator('input').boundingBox();
      assert.ok(r.height>=56);assert.ok(medal.x+medal.width<=label.x&&label.x+label.width<=field.x,'medal, name, field in a row without overlap');
    }
    if(process.env.SHOT_DIR)await page.locator('#steps-goals').screenshot({path:join(process.env.SHOT_DIR,'web-step-goals-390.png')});

    // a parent lowers bronze: saved, echoed, and the watch reads it
    await bronze.fill('2000');await bronze.blur();
    await page.locator('#status.show').filter({hasText:'Step goals saved'}).waitFor();
    assert.deepEqual((await watchCall('steps',{token})).json,{bronze:2000,silver:6000,gold:10000});
    assert.equal(await page.locator('#goals-state').isHidden(),true);

    // gold below silver: explained beside the fields, marked, and not saved
    await gold.fill('5000');await gold.blur();
    const note=page.locator('#goals-state');await note.waitFor({state:'visible'});
    assert.equal(await note.innerText(),'Each badge needs more steps than the one before.');
    assert.equal(await gold.getAttribute('aria-invalid'),'true');
    const nb=await note.boundingBox();assert.ok(nb.x>=box.x&&nb.x+nb.width<=box.x+box.width,'the reason fits the tile');
    if(process.env.SHOT_DIR)await page.locator('#steps-goals').screenshot({path:join(process.env.SHOT_DIR,'web-step-goals-390-error.png')});
    assert.deepEqual((await watchCall('steps',{token})).json,{bronze:2000,silver:6000,gold:10000});
    await gold.fill('abc');await gold.blur();
    await page.waitForFunction(()=>document.getElementById('goals-state').textContent==='Use whole numbers from 500 to 50,000.');

    // put right again: the note goes and the new goals reach the watch; they are still there after a reload
    await gold.fill('12000');await gold.blur();
    await page.waitForFunction(()=>document.getElementById('goals-state').hidden);
    assert.equal(await gold.getAttribute('aria-invalid'),'false');
    await assert.doesNotReject(async()=>{for(let i=0;i<50;i++){if((await watchCall('steps',{token})).json.gold===12000)return;await new Promise(r=>setTimeout(r,100));}throw Error('not saved');});
    await page.reload();await page.locator('#family').waitFor({state:'visible'});await page.locator('#settings').click();
    await page.waitForFunction(()=>document.getElementById('goal-gold').value==='12000'&&document.getElementById('goal-bronze').value==='2000');
    assert.deepEqual(blocked,[],'nothing blocked by the content security policy');
  }finally{
    if(browser)await browser.close();await close(proxy);await close(app.server);rmSync(dir,{recursive:true,force:true});
  }
});
