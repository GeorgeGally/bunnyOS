// Browser-level test of the parent Find tab. The watch is played by plain API calls; no device, no third-party service.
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

const PUBLIC=18815,INNER=18816,origin='https://localhost:'+PUBLIC;
// Requests as the watch: straight to the loopback server with the public Host, as the TLS proxy would forward them.
function watchCall(path,{method='GET',token,body,headers={}}={}){
  return new Promise((resolve,reject)=>{
    const data=body==null?null:Buffer.from(JSON.stringify(body));
    const r=httpRequest({host:'127.0.0.1',port:INNER,path:'/api/v1/'+path,method,headers:{host:'localhost:'+PUBLIC,...(token?{authorization:'Bearer '+token}:{}),...(data?{'content-type':'application/json','content-length':data.length}:{}),...headers}},res=>{
      const c=[];res.on('data',x=>c.push(x));res.on('end',()=>{const t=Buffer.concat(c).toString();resolve({status:res.statusCode,json:t?JSON.parse(t):null});});});
    r.on('error',reject);if(data)r.write(data);r.end();
  });
}

test('Find tab: watch status, ring, live state, location with distance, stop, history',{timeout:90000},async()=>{
  const dir=mkdtempSync(join(tmpdir(),'bunny-find-')),cert=join(dir,'cert.pem'),key=join(dir,'key.pem');
  execFileSync('openssl',['req','-x509','-newkey','rsa:2048','-nodes','-keyout',key,'-out',cert,'-days','1','-subj','/CN=localhost','-addext','subjectAltName=DNS:localhost'],{stdio:'ignore'});
  const pushed=[];
  const app=createFamily({dbPath:join(dir,'db.sqlite'),key:randomBytes(32),origin,normalize:async b=>({bytes:b,durationMs:2000}),deliver:async(kind,sub,note)=>{pushed.push(note);},autoWorker:false,vapidPublic:'test'});
  const proxy=httpsServer({key:readFileSync(key),cert:readFileSync(cert)},(req,res)=>{
    const p=httpRequest({host:'127.0.0.1',port:INNER,path:req.url,method:req.method,headers:req.headers},r=>{res.writeHead(r.statusCode,r.headers);r.pipe(res);});p.on('error',()=>res.destroy());req.pipe(p);
  });
  const listen=(s,p)=>new Promise((resolve,reject)=>{s.once('error',reject);s.listen(p,'127.0.0.1',resolve);});
  const close=s=>new Promise(resolve=>s.close(resolve));
  let browser;
  try{
    await listen(app.server,INNER);await listen(proxy,PUBLIC);
    browser=await chromium.launch({channel:'chrome',headless:true,args:['--ignore-certificate-errors']});
    // The parent stands about 100 m south of where the watch is.
    const context=await browser.newContext({ignoreHTTPSErrors:true,permissions:['geolocation'],geolocation:{latitude:51.5003,longitude:-0.1246}});
    const page=await context.newPage();await page.goto(origin+'/app/');
    await page.locator('#code').fill(app.invite('parent-a'));await page.locator('#family').waitFor({state:'visible'});
    await page.locator('#tab-find').click();await page.locator('#find-panel').waitFor({state:'visible'});
    assert.equal(await page.locator('#tab-find').getAttribute('aria-current'),'page');
    await page.locator('#find .empty-note').filter({hasText:'No watch paired yet'}).waitFor();

    // Pair a watch the way the watch does it, and let it check in with its battery.
    const c=(await watchCall('pair/challenge',{method:'POST'})).json;
    assert.equal((await page.evaluate(code=>fetch('/api/v1/pair/authorize',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({code})}).then(r=>r.status),c.code)),200);
    const token=(await watchCall('pair/poll',{method:'POST',body:{id:c.id,secret:c.secret}})).json.token;
    assert.equal((await watchCall('devices/me/push',{method:'PUT',token,body:{token:'f'.repeat(80)}})).status,200);
    assert.equal((await watchCall('find/pending',{token,headers:{'x-bunny-battery':'42'}})).status,200);

    await page.locator('#tab-talk').click();await page.locator('#tab-find').click();
    const card=page.locator('#find .find-card');await card.waitFor();
    assert.match(await card.locator('.find-top').innerText(),/Watch[\s\S]*Online just now · 42%/);
    assert.match(await card.innerText(),/Ring the watch to see where it is/);

    // Ring: the button turns into Stop and the card waits for the watch.
    await card.locator('button.find-btn').click();
    await card.locator('button.find-btn',{hasText:'Stop'}).waitFor();
    assert.equal(await card.locator('.find-state').innerText(),'Waiting for the watch');
    assert.ok(pushed.some(n=>n.find&&!n.stop),'a ring push went to the watch');
    const ring=(await watchCall('find/pending',{token})).json.find;assert.ok(ring);

    // The watch rings and reports where it is; the open page picks it up by itself.
    await watchCall('find/'+ring.id+'/report',{method:'POST',token,body:{state:'ringing',battery:41}});
    await watchCall('find/'+ring.id+'/report',{method:'POST',token,body:{state:'location',location:{lat:51.5012,lon:-0.1246,accuracy:15,at:Date.now()-2000}}});
    await card.locator('.find-state',{hasText:'Ringing'}).waitFor({timeout:8000});
    await card.locator('.coords').waitFor({timeout:8000});
    assert.equal(await card.locator('.coords').innerText(),'51.50120, -0.12460');
    assert.match(await card.locator('.find-loc .sub').innerText(),/^Within 15 m · /);
    assert.match(await card.locator('.find-top').innerText(),/41%/);
    const maps=await card.locator('a.pill').getAttribute('href');assert.equal(maps,'geo:51.5012,-0.1246?q=51.5012,-0.1246');

    // Distance is worked out on the phone: about 100 m north.
    await card.locator('button.pill',{hasText:'Distance from me'}).click();
    await card.locator('.find-near',{hasText:'north of you'}).waitFor();
    assert.match(await card.locator('.find-near').innerText(),/^About (95|100) m north of you$/);

    // Stop from the phone: the watch is told to stop, the card says who stopped it.
    await card.locator('button.find-btn',{hasText:'Stop'}).click();
    await card.locator('button.find-btn',{hasText:'Ring'}).waitFor();
    assert.match(await card.locator('.find-state').innerText(),/^Stopped by Dad · /);
    assert.deepEqual((await watchCall('find/'+ring.id+'/report',{method:'POST',token,body:{state:'ringing'}})).json,{state:'stopped',ring:false});
    assert.equal(await card.locator('.find-log li').count(),1);
    assert.match(await card.locator('.find-log li').innerText(),/Dad · [\s\S]*Stopped/);

    // A second ring is found on the watch.
    await card.locator('button.find-btn').click();await card.locator('button.find-btn',{hasText:'Stop'}).waitFor();
    const second=(await watchCall('find/pending',{token})).json.find;
    await watchCall('find/'+second.id+'/report',{method:'POST',token,body:{state:'found'}});
    await card.locator('.find-state',{hasText:'Found'}).waitFor({timeout:8000});
    assert.equal(await card.locator('.find-log li').count(),2);
    // Nothing on the page loads from anywhere but the family server.
    const external=await page.evaluate(()=>performance.getEntriesByType('resource').map(r=>new URL(r.name).origin).filter(o=>o!==location.origin));
    assert.deepEqual(external,[]);
  }finally{await browser?.close();await close(proxy);await close(app.server);rmSync(dir,{recursive:true,force:true});}
});
