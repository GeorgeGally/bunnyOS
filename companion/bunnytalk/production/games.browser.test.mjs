// Browser-level test of Games in the parent Settings, at phone width. The watch is played by plain API calls.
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

const PUBLIC=18841,INNER=18842,origin='https://localhost:'+PUBLIC,SHOTS=process.env.GAMES_SHOTS;
test('Games settings: switch, times, school days, holidays and an hour of games, at 390 px',{timeout:90000},async()=>{
  const dir=mkdtempSync(join(tmpdir(),'bunny-games-')),cert=join(dir,'cert.pem'),key=join(dir,'key.pem');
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
    const saved=()=>page.evaluate(()=>fetch('/api/v1/games').then(r=>r.json()));
    const until=async(f,what)=>{const end=Date.now()+8000;while(Date.now()<end){if(await f())return;await new Promise(r=>setTimeout(r,50));}assert.fail(what);};
    const shot=async name=>{if(SHOTS)await page.locator('#games-limits').screenshot({path:join(SHOTS,name+'.png')});};
    await page.locator('#settings').click();await page.locator('#games-limits').waitFor({state:'visible'});

    // What a family gets before touching anything.
    assert.equal(await page.locator('#games-on').getAttribute('aria-checked'),'true');
    const value=id=>page.locator('#games-'+id).inputValue();
    assert.deepEqual([await value('bed-start'),await value('bed-end'),await value('school-start'),await value('school-end')],['19:00','08:00','08:30','14:30']);
    const pressed=()=>page.locator('#games-days button').evaluateAll(b=>b.filter(x=>x.getAttribute('aria-pressed')==='true').map(x=>x.getAttribute('aria-label')));
    assert.deepEqual(await pressed(),['Monday','Tuesday','Wednesday','Thursday','Friday']);
    await shot('web-390-default');

    // Times save when the field is left; a school day ending before it starts is refused and kept off the server.
    await page.locator('#games-bed-start').fill('18:30');await page.locator('#games-bed-end').focus();
    await until(async()=>(await saved()).bedtime.start==='18:30','bedtime saved');
    await page.locator('#games-school-end').fill('07:00');await page.locator('#games-school-end').blur();
    await page.locator('#status').filter({hasText:'School has to end after it starts.'}).waitFor();
    assert.equal(await page.locator('#games-school-end').getAttribute('aria-invalid'),'true');assert.equal((await saved()).school.end,'14:30');
    await page.locator('#games-school-end').fill('15:30');await page.locator('#games-school-end').blur();
    await until(async()=>(await saved()).school.end==='15:30','school end saved');

    // Two quick taps both count.
    await page.getByRole('button',{name:'Saturday'}).click();await page.getByRole('button',{name:'Friday'}).click();
    await until(async()=>(await saved()).school.days.join()==='1,2,3,4,6','school days saved');
    await until(async()=>(await pressed()).join()==='Monday,Tuesday,Wednesday,Thursday,Saturday','school days shown');

    // One tap drops school hours and everything about them; bedtime stays.
    const on=id=>page.locator('#games-'+id).getAttribute('aria-checked');
    await page.getByRole('switch',{name:'No games during school hours'}).click();await page.locator('#games-school').waitFor({state:'hidden'});
    assert.equal((await saved()).schoolOn,false);assert.equal(await page.locator('#games-off-school').isVisible(),false);assert.equal(await page.locator('#games-bed-start').isVisible(),true);
    await shot('web-390-school-off');
    await page.locator('#games-school-on').click();await page.locator('#games-school').waitFor({state:'visible'});
    assert.equal((await saved()).schoolOn,true);assert.equal((await pressed()).length,5);

    // On holiday now, with or without a day back.
    const day=n=>page.evaluate(n=>{const d=new Date();d.setDate(d.getDate()+n);return d.toLocaleDateString('sv');},n);
    assert.equal(await page.locator('#games-back-row').isVisible(),false);
    await page.getByRole('switch',{name:'On school holidays now'}).click();await page.locator('#games-back').waitFor({state:'visible'});
    assert.deepEqual((await saved()).holidayNow,{back:null});
    await page.locator('#games-back').fill(await day(0));await page.locator('#games-back').blur();
    await page.locator('#status').filter({hasText:'Back to school has to be after today.'}).waitFor();assert.deepEqual((await saved()).holidayNow,{back:null});
    const back=await day(17);await page.locator('#games-back').fill(back);await page.locator('#games-back').blur();
    await until(async()=>(await saved()).holidayNow?.back===back,'day back saved');await shot('web-390-holiday-now');
    await page.locator('#games-holiday-on').click();await page.locator('#games-back-row').waitFor({state:'hidden'});assert.equal((await saved()).holidayNow,null);

    // A holiday in the list that covers today is a holiday now; switching it off ends it yesterday.
    await page.locator('#games-holiday-from').fill(await day(-1));await page.locator('#games-holiday-to').fill(await day(5));await page.getByRole('button',{name:'Add holiday'}).click();
    await until(async()=>await on('holiday-on')==='true','a holiday covering today shows');
    await page.locator('#games-holiday-on').click();await until(async()=>await on('holiday-on')==='false','holiday ended');
    assert.deepEqual((await saved()).holidays,[{from:await day(-1),to:await day(-1)}]);
    await page.getByRole('button',{name:/^Remove /}).click();await until(async()=>(await saved()).holidays.length===0,'ended holiday removed');

    // Holidays: one day or a stretch of them.
    const year=new Date().getFullYear()+1;
    await page.locator('#games-holiday-from').fill(year+'-04-03');assert.equal(await value('holiday-to'),year+'-04-03');
    await page.locator('#games-holiday-to').fill(year+'-04-17');await page.locator('#games-holiday-name').fill('Spring holidays');await page.getByRole('button',{name:'Add holiday'}).click();
    await page.locator('#games-holidays li').waitFor();assert.deepEqual((await saved()).holidays,[{from:year+'-04-03',to:year+'-04-17',name:'Spring holidays'}]);
    assert.match(await page.locator('#games-holidays li').innerText(),new RegExp('Spring holidays\\s+3 Apr.*17 Apr '+year));assert.equal(await value('holiday-from'),'');assert.equal(await value('holiday-name'),'');
    await page.locator('#games-holiday-on').click();await page.locator('#games-back').waitFor({state:'visible'});

    // An hour of games, and back.
    await page.locator('#games-allow').click();
    await until(async()=>/^Until /.test(await page.locator('#games-allow-state').innerText()),'says until when');
    const left=(await saved()).allowUntil-Date.now();assert.ok(left>59*60000&&left<=3600000);
    await shot('web-390-allowed');

    // Nothing sticks out or is too small to tap at phone widths, in light and dark.
    for(const width of [360,390,430])for(const colorScheme of ['light','dark']){
      await page.setViewportSize({width,height:844});await page.emulateMedia({colorScheme});
      const bad=await page.evaluate(()=>{
        const out=[];if(document.getElementById('page').scrollWidth>innerWidth)out.push('page scrolls sideways');
        for(const e of document.querySelectorAll('#games-limits *')){const b=e.getBoundingClientRect();if(b.width>1&&(b.left<0||b.right>innerWidth))out.push(e.id||e.className||e.tagName);}
        for(const e of document.querySelectorAll('#games-limits button,#games-limits input')){const b=e.getBoundingClientRect();if(b.width&&(b.height<46||b.width<38))out.push('small '+(e.id||e.getAttribute('aria-label')));}
        return out;});
      assert.deepEqual(bad,[],width+' '+colorScheme);
      if(width===390)await shot('web-390-'+colorScheme);
    }
    await page.setViewportSize({width:390,height:844});

    await page.locator('#games-allow').click();await until(async()=>(await saved()).allowUntil===0,'hour taken back');
    await page.getByRole('button',{name:/^Remove /}).click();await until(async()=>(await saved()).holidays.length===0,'holiday removed');
    await page.locator('#games-on').click();await page.locator('#games-rules').waitFor({state:'hidden'});assert.equal((await saved()).enabled,false);
    await shot('web-390-off');

    // It is all still there on the next visit.
    await page.reload();await page.locator('#family').waitFor({state:'visible'});await page.locator('#settings').click();await page.locator('#games-limits').waitFor({state:'visible'});
    assert.equal(await page.locator('#games-on').getAttribute('aria-checked'),'false');assert.equal(await page.locator('#games-rules').isVisible(),false);
    await page.locator('#games-on').click();await page.locator('#games-rules').waitFor({state:'visible'});assert.equal(await value('bed-start'),'18:30');
  }finally{await browser?.close();await close(proxy);await close(app.server);rmSync(dir,{recursive:true,force:true});}
});
