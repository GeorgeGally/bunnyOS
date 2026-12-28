// Browser-level test of location tracking on the parent's page at 390 px. Invented positions, blank map tiles, no device and no
// third-party service. SHOTS=<folder> also writes screenshots.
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

const PUBLIC=18837,INNER=18838,origin='https://localhost:'+PUBLIC;
// Requests as the watch: straight to the loopback server with the public Host, as the TLS proxy would forward them.
function watchCall(path,{method='GET',token,body,headers={}}={}){
  return new Promise((resolve,reject)=>{
    const data=body==null?null:Buffer.from(JSON.stringify(body));
    const r=httpRequest({host:'127.0.0.1',port:INNER,path:'/api/v1/'+path,method,headers:{host:'localhost:'+PUBLIC,...(token?{authorization:'Bearer '+token}:{}),...(data?{'content-type':'application/json','content-length':data.length}:{}),...headers}},res=>{
      const c=[];res.on('data',x=>c.push(x));res.on('end',()=>{const t=Buffer.concat(c).toString();resolve({status:res.statusCode,json:t?JSON.parse(t):null});});});
    r.on('error',reject);if(data)r.write(data);r.end();
  });
}


const MIN=60000;
// An invented walk far out at sea: positions every two minutes, ending [ago] ms ago.
const walk=(end,n,gapAt=-1)=>Array.from({length:n},(_,i)=>({lat:10+i*.0006,lon:-40+Math.sin(i/3)*.002,accuracy:14,at:end-(n-1-i)*2*MIN-(i<gapAt?40*MIN:0)}));

test('tracking: off by default, on, trail, offline banner, day picker, clear; 390 px',{timeout:90000},async()=>{
  const dir=mkdtempSync(join(tmpdir(),'bunny-track-')),cert=join(dir,'cert.pem'),key=join(dir,'key.pem');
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
    const context=await browser.newContext({ignoreHTTPSErrors:true,viewport:{width:390,height:844},deviceScaleFactor:2,hasTouch:true});
    const tiles=[],pixel=Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==','base64');
    await context.route('https://tile.openstreetmap.org/**',r=>{tiles.push({url:r.request().url(),headers:r.request().headers()});return r.fulfill({body:pixel,contentType:'image/png'});});
    context.setDefaultTimeout(8000);const page=await context.newPage(),bad=[];page.on('pageerror',e=>bad.push(e.message));page.on('console',m=>{if(m.type()==='error')bad.push(m.text());});
    const shot=async(name,full=true)=>{if(process.env.SHOTS)await page.screenshot({path:join(process.env.SHOTS,name+'.png'),fullPage:full});};
    const again=async()=>{await page.locator('#tab-talk').click();await page.locator('#tab-find').click();};
    const fits=async what=>{const r=await page.evaluate(()=>({wide:document.getElementById('page').scrollWidth>innerWidth,out:[...document.querySelectorAll('#find-panel *')].filter(e=>!e.closest('.map')).map(e=>[String(e.className),e.getBoundingClientRect()]).filter(([,b])=>b.width&&(b.left<0||b.right>innerWidth)).map(([c])=>c)}));assert.deepEqual(r,{wide:false,out:[]},what);};
    await page.goto(origin+'/app/');await page.locator('#code').fill(app.invite('parent-a'));await page.locator('#family').waitFor({state:'visible'});
    bad.length=0;await page.locator('#tab-find').click();await page.locator('#find .empty-note').waitFor();assert.equal(await page.locator('#track').isVisible(),false,'nothing to switch on without a watch');

    const c=(await watchCall('pair/challenge',{method:'POST'})).json;
    await page.evaluate(code=>fetch('/api/v1/pair/authorize',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({code})}),c.code);
    const token=(await watchCall('pair/poll',{method:'POST',body:{id:c.id,secret:c.secret}})).json.token;
    const send=(points,state='moving')=>watchCall('track/points',{method:'POST',token,body:{state,points},headers:{'x-bunny-battery':'64'}});

    // Off until a parent turns it on, and the page says what it does and what it cannot do.
    await watchCall('track',{token});await again();const on=page.locator('#track-on'),card=page.locator('#find .find-card');await on.waitFor();
    assert.equal(await on.getAttribute('aria-checked'),'false');assert.equal(await page.locator('#track-precise').isVisible(),false);assert.equal(await card.locator('.track-day').count(),0);
    assert.match(await page.locator('#track-about').innerText(),/only updates when the watch is online/);
    await fits('off');await shot('1-off');
    await on.click();await page.locator('#track-precise').waitFor();assert.equal((await watchCall('track',{token})).json.enabled,true);
    await card.locator('.find-note',{hasText:'Waiting for the watch to start'}).waitFor();
    await page.locator('#track-precise').click();await page.waitForFunction(()=>document.querySelector('#track-precise').getAttribute('aria-checked')==='true');
    for(let i=0;i<40&&!(await watchCall('track',{token})).json.precise;i++)await new Promise(r=>setTimeout(r,50));
    assert.equal((await watchCall('track',{token})).json.precise,true);

    // The server only takes what was recorded since the switch, so the switch is made three days old, and a trail arrives.
    const db=await import('node:sqlite').then(m=>new m.DatabaseSync(join(dir,'db.sqlite')));
    const row=JSON.parse(Buffer.from(db.prepare("SELECT v FROM meta WHERE k='track_settings'").get().v).toString());
    db.prepare("UPDATE meta SET v=? WHERE k='track_settings'").run(Buffer.from(JSON.stringify({...row,since:Date.now()-3*86400000})));db.close();
    const noon=new Date();noon.setHours(0,0,0,0);const end=Math.max(noon.getTime()+3*MIN,Date.now()-12*MIN);
    const today=walk(end,24,12).filter(p=>p.at>=noon.getTime());assert.equal((await send(today)).json.stored,today.length);
    const yesterday=walk(noon.getTime()-6*3600000,20);assert.equal((await send(yesterday)).json.stored,20);
    await again();await card.locator('.map-pin').waitFor();
    assert.equal(await card.locator('.find-note').count(),0,'nothing to explain while it is online');
    assert.match(await card.locator('.find-where .sub').innerText(),/^Last seen (\d+ min ago|just now) · Your GPS$/);assert.match(await card.locator('.find-top').innerText(),/64%/);
    if(today.length===24){assert.equal(await card.locator('.map-trail .line').count(),2);assert.equal(await card.locator('.map-trail .gap').count(),1,'the stretch nobody recorded is dotted');}
    assert.ok(await card.locator('.map-circle').isVisible());await fits('with a trail');await shot('2-today');

    // Moving the map keeps it where the parent put it; the target brings the watch back.
    const before=await card.locator('.map-pin').boundingBox(),map=await card.locator('.map').boundingBox();
    await page.mouse.move(map.x+80,map.y+200);await page.mouse.down();await page.mouse.move(map.x+80,map.y+120,{steps:4});await page.mouse.up();
    await page.waitForFunction(y=>Math.abs(document.querySelector('.map-pin').getBoundingClientRect().top-y+80)<3,before.y);
    await card.getByLabel('Zoom out').click();await card.getByLabel('Back to the watch').click();
    await page.waitForFunction(y=>Math.abs(document.querySelector('.map-pin').getBoundingClientRect().top-y)<3,before.y);
    assert.equal(await card.getByLabel('Back to the watch').isVisible(),false);

    // Another day: its own trail, without the pin of now. A tap on the trail says when.
    await card.getByLabel('Day before').click();await card.locator('.track-day-name',{hasText:'Yesterday'}).waitFor();
    await card.locator('.map-trail .line').waitFor({state:'attached'});assert.equal(await card.locator('.map-pin').isVisible(),false);
    const m2=await card.locator('.map').boundingBox(),spot=await card.locator('.map-trail .line').evaluate(e=>e.getAttribute('points').split(' ')[10].split(',').map(Number));
    await page.mouse.click(m2.x+m2.width/2+spot[0],m2.y+m2.height/2+spot[1]);
    const want=await page.evaluate(ms=>new Date(ms).toLocaleTimeString([],{hour:'numeric',minute:'2-digit'}),yesterday[10].at);
    assert.equal(await card.locator('.map-time').innerText(),want);await fits('yesterday');await shot('3-yesterday');
    await card.getByLabel('Day before').click();await card.locator('.track-day-name',{hasText:'No trail'}).waitFor();
    await card.getByLabel('Day after').click();await card.getByLabel('Day after').click();await card.locator('.track-day-name',{hasText:'Today'}).waitFor();assert.ok(await card.getByLabel('Day after').isDisabled());

    // Why there is nothing new, in plain words.
    await send([],'permission');await again();await card.locator('.find-note',{hasText:'tap Allow'}).waitFor();
    await send([],'low_battery');await again();await card.locator('.find-note',{hasText:'under 10%'}).waitFor();
    // Offline: the phone's clock is 40 minutes on, the watch has said nothing since.
    const seen=await page.evaluate(async()=>(await(await fetch('/api/v1/find')).json()).watches[0].lastSeen);
    await page.evaluate(()=>{const real=Date.now.bind(Date);Date.now=()=>real()+40*60000;});await again();
    const note=card.locator('.find-note.offline');await note.waitFor();
    const at=await page.evaluate(ms=>new Date(ms).toLocaleTimeString([],{hour:'numeric',minute:'2-digit'}),seen);
    assert.ok((await note.innerText()).startsWith('Offline since '+at));assert.match(await note.innerText(),/showing the last known place\. The trail uploads when it reconnects\.$/);
    assert.ok(await card.locator('.map-pin').isVisible());await fits('offline');await shot('4-offline');

    // Tiles name squares of the world grid and the site, nothing else.
    assert.ok(tiles.length>0);for(const t of tiles){assert.match(t.url,/^https:\/\/tile\.openstreetmap\.org\/\d{1,2}\/\d+\/\d+\.png$/);assert.equal(t.headers.referer,origin+'/');assert.equal(t.headers.cookie,undefined);}

    // Clear takes two taps and takes the place with it; off stops the watch.
    const clear=page.locator('#track-clear');await clear.click();await clear.filter({hasText:'Tap again to clear'}).waitFor();assert.ok(await card.locator('.map').count());
    await clear.click();await card.locator('.map').waitFor({state:'detached'});
    assert.equal((await watchCall('track/points',{method:'POST',token,body:{state:'moving',points:today}})).json.stored,0);
    await on.click();await page.locator('#track-precise').waitFor({state:'hidden'});
    for(let i=0;i<40&&(await watchCall('track',{token})).json.enabled;i++)await new Promise(r=>setTimeout(r,50));
    assert.equal((await watchCall('track',{token})).json.enabled,false);
    assert.deepEqual(bad,[]);
  }finally{await browser?.close();await close(proxy);await close(app.server);rmSync(dir,{recursive:true,force:true});}
});
