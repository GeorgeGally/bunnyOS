// Browser-level test of the parent Find tab. The watch is played by plain API calls and map tiles by a blank picture; no device, no third-party service.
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

const PUBLIC=18817,INNER=18818,origin='https://localhost:'+PUBLIC;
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
    const tiles=[],pixel=Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==','base64');
    await context.route('https://tile.openstreetmap.org/**',r=>{tiles.push({url:r.request().url(),referer:r.request().headers().referer});return r.fulfill({body:pixel,contentType:'image/png'});});
    const page=await context.newPage();const blocked=[];page.on('console',m=>{if(/Content Security Policy/.test(m.text()))blocked.push(m.text());});await page.goto(origin+'/app/');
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
    assert.equal(await card.locator('.map').count(),0);assert.equal(await card.locator('a.pill').count(),0,'no link without a fix');
    assert.equal(await card.locator('.find-none').innerText(),'No location yet. Tap Locate.');assert.equal(tiles.length,0,'no tile before there is a place to show');

    // Nothing is cut off at phone widths, with the map or without, and the bottom bar never covers the end of the page.
    const fits=async what=>{
      for(const width of [360,390,430]){
        await page.setViewportSize({width,height:640});
        const r=await page.evaluate(()=>{
          const out=[...document.querySelectorAll('#find *,nav *')].filter(e=>!e.closest('.map-mid')).map(e=>[e.className,e.getBoundingClientRect()]).filter(([,b])=>b.width&&(b.left<0||b.right>innerWidth)).map(([c])=>String(c));
          const box=document.getElementById('page'),top=document.querySelector('nav').getBoundingClientRect().top;box.scrollTo(0,0);
          const buttons=[...document.querySelectorAll('.find-btn')].map(b=>b.getBoundingClientRect());
          const above=buttons[0].top-document.querySelector('.find-top').getBoundingClientRect().bottom,seen=buttons.every(b=>b.bottom<=top),tall=Math.min(...buttons.map(b=>b.height));
          box.scrollTo(0,1e6);const gap=top-document.querySelector('.find-card').getBoundingClientRect().bottom;box.scrollTo(0,0);
          return {out,wide:document.getElementById('page').scrollWidth>innerWidth,above,seen,tall,gap};
        });
        assert.deepEqual(r.out,[],what+' at '+width);assert.equal(r.wide,false,what+' at '+width);
        assert.ok(r.seen,'both buttons show without scrolling');assert.ok(r.tall>=64);assert.ok(r.above>=24,'space above the buttons');assert.ok(r.gap>=16,'clear of the bottom bar');
      }
    };
    await fits('no location yet');
    const locate=card.locator('button.find-btn.primary'),ringBtn=card.locator('button.find-btn.secondary');

    // Locate: a quiet request; the watch sends one fix and the open page draws it by itself.
    await locate.click();await card.locator('button.find-btn',{hasText:'Locating…'}).waitFor();
    assert.ok(pushed.at(-1).find);
    const open=(await watchCall('find/pending',{token})).json;assert.equal(open.find,null);
    await watchCall('find/'+open.locate.id+'/report',{method:'POST',token,body:{state:'locating',battery:41}});
    await watchCall('find/'+open.locate.id+'/report',{method:'POST',token,body:{state:'location',location:{lat:51.5012,lon:-0.1246,accuracy:15,at:Date.now()-125000}}});
    await card.locator('.map-pin').waitFor({timeout:8000});await card.locator('.map-me').waitFor();
    await card.locator('button.find-btn',{hasText:/^Locate$/}).waitFor();
    assert.match(await card.locator('.find-where .sub').innerText(),/^Last seen 2 min ago · Your GPS$/);
    assert.match(await card.locator('.find-near').innerText(),/^About (95|100) m north of you$/);
    assert.match(await card.locator('.find-top').innerText(),/41%/);
    assert.ok(!(await card.innerText()).includes('51.5'),'no raw coordinates on the card');
    assert.match(await card.locator('.map-credit').innerText(),/OpenStreetMap/);
    assert.equal(await card.locator('a.pill').getAttribute('href'),'https://www.google.com/maps/search/?api=1&query=51.5012%2C-0.1246','the watch, not the parent at 51.5003');
    assert.equal(await page.evaluate(async()=>(await import('/find.js')).mapLink({lat:51.5012,lon:-0.1246},true)),'intent:51.5012,-0.1246?q=51.5012,-0.1246(Bunny)#Intent;scheme=geo;S.browser_fallback_url=https%3A%2F%2Fwww.google.com%2Fmaps%2Fsearch%2F%3Fapi%3D1%26query%3D51.5012%252C-0.1246;end');
    assert.match(await card.locator('.find-log li').innerText(),/Dad · Locate · [\s\S]*Located/);
    // Tiles load past the page's security policy, and say which site asks (the tile servers refuse requests that do not).
    assert.ok(tiles.length>0);assert.deepEqual(blocked,[]);assert.ok(tiles.every(t=>t.referer===origin+'/'));
    assert.ok(await card.locator('.map-tiles img').evaluateAll(l=>l.every(i=>i.naturalWidth>0)),'tiles drawn');
    const circle=await card.locator('.map-circle').evaluate(e=>{const a=e.getBoundingClientRect(),b=e.closest('.map').getBoundingClientRect();return {w:a.width,inside:a.left>b.left&&a.right<b.right&&a.top>b.top&&a.bottom<b.bottom};});
    assert.ok(circle.w>=20&&circle.inside);
    await fits('with the map');

    // Ring: the button turns into Stop and the card waits for the watch.
    await ringBtn.click();
    await card.locator('button.find-btn',{hasText:'Stop'}).waitFor();
    assert.equal(await card.locator('.find-state').innerText(),'Waiting for the watch');
    const ring=(await watchCall('find/pending',{token})).json.find;assert.ok(ring);assert.equal(pushed.at(-1).find,ring.id);
    const drawn=tiles.length;
    await watchCall('find/'+ring.id+'/report',{method:'POST',token,body:{state:'ringing',battery:40}});
    await card.locator('.find-state',{hasText:'Ringing'}).waitFor({timeout:8000});
    assert.equal(tiles.length,drawn,'a refresh does not load the map again');

    // Stop from the phone: the watch is told to stop, the card says who stopped it.
    await card.locator('button.find-btn',{hasText:'Stop'}).click();
    await card.locator('button.find-btn',{hasText:'Ring'}).waitFor();
    assert.match(await card.locator('.find-state').innerText(),/^Stopped by Dad · /);
    assert.deepEqual((await watchCall('find/'+ring.id+'/report',{method:'POST',token,body:{state:'ringing'}})).json,{state:'stopped',ring:false});
    assert.equal(await card.locator('.find-log li').count(),2);
    assert.match(await card.locator('.find-log li').first().innerText(),/Dad · Ring · [\s\S]*Stopped/);

    // A second ring is found on the watch.
    await ringBtn.click();await card.locator('button.find-btn',{hasText:'Stop'}).waitFor();
    const second=(await watchCall('find/pending',{token})).json.find;
    await watchCall('find/'+second.id+'/report',{method:'POST',token,body:{state:'found'}});
    await card.locator('.find-state',{hasText:'Found'}).waitFor({timeout:8000});
    assert.equal(await card.locator('.find-log li').count(),3);

    // A locate the watch cannot answer says why, and keeps the last map.
    await locate.click();const off=(await (async()=>{for(;;){const l=(await watchCall('find/pending',{token})).json.locate;if(l)return l;await new Promise(r=>setTimeout(r,50));}})());
    await watchCall('find/'+off.id+'/report',{method:'POST',token,body:{state:'failed',reason:'off'}});
    await card.locator('.find-state',{hasText:'Location is off on the watch'}).waitFor({timeout:8000});
    assert.equal(await card.locator('.map-pin').count(),1);
    // Nothing on the page loads from anywhere but the family server and the map tiles.
    const external=await page.evaluate(()=>performance.getEntriesByType('resource').map(r=>new URL(r.name).origin).filter(o=>o!==location.origin));
    assert.deepEqual([...new Set(external)].filter(o=>o!=='https://tile.openstreetmap.org'),[]);
  }finally{await browser?.close();await close(proxy);await close(app.server);rmSync(dir,{recursive:true,force:true});}
});
