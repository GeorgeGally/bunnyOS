// Browser-level test of the Music tab on a 390 px wide phone: every upload ends, and a failed one says why and can be tried again.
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

const PUBLIC=18851,INNER=18852,origin='https://localhost:'+PUBLIC,MB=1024*1024;

test('Music tab at 390 px: full library, wrong files, lost session and lost connection all end with a reason and Try again',{timeout:90000},async()=>{
  const dir=mkdtempSync(join(tmpdir(),'bunny-music-')),cert=join(dir,'cert.pem'),key=join(dir,'key.pem');
  execFileSync('openssl',['req','-x509','-newkey','rsa:2048','-nodes','-keyout',key,'-out',cert,'-days','1','-subj','/CN=localhost','-addext','subjectAltName=DNS:localhost'],{stdio:'ignore'});
  // A stand-in decoder: no real audio, a size the test picks.
  let size=1000;const song=async()=>({bytes:randomBytes(size),durationMs:61000,title:'',artist:''});
  const app=createFamily({dbPath:join(dir,'db.sqlite'),key:randomBytes(32),origin,normalize:async b=>({bytes:b,durationMs:2000}),song,songLimits:{songs:3,bytes:25*MB},deliver:async()=>{},autoWorker:false,vapidPublic:'test'});
  const proxy=httpsServer({key:readFileSync(key),cert:readFileSync(cert)},(req,res)=>{
    const p=httpRequest({host:'127.0.0.1',port:INNER,path:req.url,method:req.method,headers:req.headers},r=>{res.writeHead(r.statusCode,r.headers);r.pipe(res);});p.on('error',()=>res.destroy());req.pipe(p);
  });
  const listen=(s,p)=>new Promise((resolve,reject)=>{s.once('error',reject);s.listen(p,'127.0.0.1',resolve);});
  const close=s=>new Promise(resolve=>s.close(resolve));
  let browser;
  try{
    await listen(app.server,INNER);await listen(proxy,PUBLIC);
    browser=await chromium.launch({channel:'chrome',headless:true,args:['--ignore-certificate-errors']});
    const context=await browser.newContext({ignoreHTTPSErrors:true,viewport:{width:390,height:844},deviceScaleFactor:2,isMobile:true,hasTouch:true,serviceWorkers:'block'});
    const page=await context.newPage();page.setDefaultTimeout(10000);await page.clock.install();await page.goto(origin+'/app/');
    const shot=async name=>{if(process.env.SHOT_DIR)await page.screenshot({path:join(process.env.SHOT_DIR,'web-music-'+name+'.png'),fullPage:true});};
    await page.locator('#code').fill(app.invite('parent-a'));await page.locator('#family').waitFor({state:'visible'});

    const isMusic=u=>u.pathname==='/api/v1/music';
    // The next upload is answered by the test; the rest reach the real server. The list is cut off while `cut` is set.
    let reply=null,cut=null;const answer=how=>{reply=how;};
    await page.route(isMusic,async r=>{
      if(r.request().method()==='POST'&&reply){const how=reply;reply=null;return how(r);}
      if(r.request().method()==='GET'&&cut){await cut;return r.abort();}
      return r.continue();
    });
    const says=code=>r=>r.fulfill({status:code[0],contentType:'application/json',body:JSON.stringify({error:code[1]})});

    // The list cannot load: said so, with a way back.
    let free;cut=new Promise(r=>{free=r;});
    await page.locator('#tab-music').click();
    await page.getByText('Loading…').waitFor();free();
    await page.locator('#music').getByText('No connection').waitFor();await shot('no-list');cut=null;
    await page.locator('#music').getByRole('button',{name:'Try again'}).click();
    await page.getByText('0 of 3 songs · 0 MB of 25 MB').waitFor();

    const pick=(name='Moon Song.mp3',bytes=2000,mimeType='audio/mpeg')=>page.locator('#music-file').setInputFiles({name,mimeType,buffer:Buffer.alloc(bytes)});
    const failed=page.locator('.song.failed'),reason=failed.locator('.sub'),again=failed.getByRole('button',{name:/^Try again/});
    const spinning=page.locator('.song.adding:not(.failed)');
    const fails=async(want,label)=>{await failed.waitFor();assert.equal(await reason.innerText(),want,label);assert.equal(await spinning.count(),0,label);
      const b=await again.boundingBox();assert.ok(b.height>=44&&b.x+b.width<=390);assert.equal(await page.evaluate(()=>document.getElementById('page').scrollWidth),390);};
    const cancel=async()=>{await failed.getByRole('button',{name:/^Cancel/}).click();await failed.waitFor({state:'detached'});};

    // Wrong file, seen on the phone before anything is sent; Try again picks another file in its place.
    await pick('notes.txt',10,'text/plain');await fails('This kind of file does not work. Use mp3, m4a, aac, wav or ogg.','unsupported');await shot('unsupported');
    const chooser=page.waitForEvent('filechooser');await again.click();
    await (await chooser).setFiles({name:'One.mp3',mimeType:'audio/mpeg',buffer:Buffer.alloc(100)});
    await page.getByText('1 of 3 songs').waitFor();assert.equal(await failed.count(),0);
    await pick('Long.mp3',26*MB);await fails('This file is too big (26 MB). A song can be up to 25 MB.','too big');await cancel();

    // The same from the server or the proxy in front of it, with or without a reason in the answer.
    for(const [code,want] of [[[413,'song_too_large'],/^This file is too big/],[[415,'unsupported_audio'],/^This kind of file does not work/],[[422,'invalid_audio'],/^This file is not a song/],[[422,'song_unreadable'],/^This file is damaged/],[[422,'song_too_long'],/^This file is too long/],[[500,'internal_error'],/^Could not add this song\.$/]]){
      answer(says(code));await pick();await failed.waitFor();assert.match(await reason.innerText(),want);assert.equal(await spinning.count(),0);await cancel();
    }
    answer(r=>r.fulfill({status:413,body:''}));await pick();await failed.waitFor();assert.match(await reason.innerText(),/^This file is too big/);await cancel();
    answer(says([401,'unauthorized']));await pick();await fails('This phone is signed out. Connect it again with an invitation.','401');await cancel();

    // No connection: the reason stays until answered, and Try again sends the same song.
    answer(r=>r.abort());await pick('Two.mp3');await fails('No connection. Check the internet, then try again.','network');
    await page.clock.runFor(20000);assert.equal(await failed.count(),1);await shot('offline');
    await again.click();await page.getByText('2 of 3 songs').waitFor();assert.equal(await failed.count(),0);
    // An answer that never comes ends too.
    answer(()=>{});await pick('Never.mp3');await spinning.waitFor();await page.waitForTimeout(500);
    await page.clock.runFor(301000);await fails('No connection. Check the internet, then try again.','hung');await cancel();

    // Not enough space, then all the songs there can be: from the real server.
    size=25*MB-1000;await pick('Big.mp3');await failed.waitFor();
    assert.equal(await reason.innerText(),'Not enough room for this song: 2 of 3 songs and 2 KB of 25 MB used. Delete a song, then try again.');await cancel();
    size=1000;await pick('Three.mp3');await page.getByText('3 of 3 songs').waitFor();
    await pick('Four.mp3');await fails('The music library is full: 3 of 3 songs and 3 KB of 25 MB used. Delete a song, then try again.','full');await shot('full');

    // A delete that fails says so and keeps the song; one that works makes room, and Try again then adds the song.
    const del=page.getByRole('button',{name:'Delete One'}),one=u=>/^\/api\/v1\/music\/[0-9a-f-]{36}$/.test(u.pathname);
    await page.route(one,r=>r.abort());await del.click();await del.click();
    await page.locator('#status.show').filter({hasText:'No connection'}).waitFor();assert.equal(await page.locator('.song-name').count(),3);
    await page.unroute(one);await del.click();await del.click();await page.getByText('2 of 3 songs').waitFor();
    assert.equal(await reason.innerText(),'There is room for this song now.');
    await again.click();await page.getByText('3 of 3 songs').waitFor();
    assert.equal(await failed.count(),0);assert.equal(await page.getByRole('button',{name:'Rename Four'}).count(),1);

    // The other phone filled the last place: this one still thinks there is room, and the server's 507 is explained.
    const last=page.getByRole('button',{name:'Delete Two'});await last.click();await last.click();await page.getByText('2 of 3 songs').waitFor();
    await page.evaluate(()=>fetch('/api/v1/music',{method:'POST',headers:{'Content-Type':'audio/mpeg','X-File-Name':'Five.mp3'},body:'x'}));
    await pick('Six.mp3');await page.getByText('The music library is full: 3 of 3 songs').waitFor();assert.equal(await spinning.count(),0);
  }finally{await browser?.close();if(proxy.listening){proxy.closeAllConnections();await close(proxy);}if(app.server.listening){app.server.closeAllConnections();await close(app.server);}rmSync(dir,{recursive:true,force:true});}
});
