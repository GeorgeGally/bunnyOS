import {test} from 'node:test';
import assert from 'node:assert/strict';
import {randomBytes,createHash} from 'node:crypto';
import {mkdtempSync,rmSync,readFileSync} from 'node:fs';
import {execFileSync} from 'node:child_process';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {request} from 'node:http';
import {createFamily} from './family.mjs';
import {normalize,song} from './adapters.mjs';
import {cleanText,namesFromFile,SONG_MAX} from './music.mjs';

const sha=b=>createHash('sha256').update(b).digest('hex');
// Synthetic tones only, made with ffmpeg; never real music.
function tone(dir,name,args){const out=join(dir,name);execFileSync('ffmpeg',['-nostdin','-v','error','-f','lavfi','-i','sine=frequency=330:sample_rate=44100','-t','3',...args,'-y',out]);return readFileSync(out);}

test('names and text are cleaned',()=>{
  assert.deepEqual(namesFromFile('The Wiggles - Fruit Salad.mp3'),{title:'Fruit Salad',artist:'The Wiggles'});
  assert.deepEqual(namesFromFile('lullaby_number_two.m4a'),{title:'lullaby number two',artist:''});
  assert.deepEqual(namesFromFile(''),{title:'Song',artist:''});
  assert.equal(cleanText('  a\u0000b\nc\u202e '),'a b c');
  assert.equal(cleanText('x'.repeat(200)).length,80);
});

test('parent adds, renames and deletes songs; only the paired watch downloads them, resumably; the watch is told each change',{timeout:120000},async()=>{
  const dir=mkdtempSync(join(tmpdir(),'music-')),dbPath=join(dir,'family.sqlite'),origin='https://127.0.0.1:18820',url='http://127.0.0.1:18820';
  let app,key=randomBytes(32);const pushed=[];const deliver=async(kind,sub,note)=>{pushed.push({kind,note});};
  const start=async()=>{app=createFamily({dbPath,key,origin,normalize,song,deliver,autoWorker:false,vapidPublic:'test'});await new Promise((r,j)=>{app.server.once('error',j);app.server.listen(18820,'127.0.0.1',r);});};
  const close=()=>new Promise(r=>app.server.close(r));
  const call=(path,auth={},opts={})=>fetch(url+'/api/v1/'+path,{...opts,headers:{Connection:'close',...auth,...opts.headers}});
  const json=(method,data)=>({method,headers:{'Content-Type':'application/json',Origin:origin},body:JSON.stringify(data)});
  const enroll=async member=>{const code=app.invite(member),r=await call('enroll',{},json('POST',{code,kind:'pwa'}));assert.equal(r.status,201);return {auth:{Cookie:r.headers.get('set-cookie').split(';')[0],Origin:origin}};};
  const pairWatch=async parent=>{const c=await(await call('pair/challenge',{},{method:'POST'})).json();
    assert.equal((await call('pair/authorize',parent.auth,json('POST',{code:c.code}))).status,200);
    const d=await(await call('pair/poll',{},json('POST',{id:c.id,secret:c.secret}))).json();return {auth:{Authorization:'Bearer '+d.token}};};
  const upload=(who,bytes,type,name)=>call('music',who.auth,{method:'POST',headers:{'Content-Type':type,'X-File-Name':encodeURIComponent(name),Origin:origin},body:bytes});
  try{
    await start();
    const a=await enroll('parent-a'),watch=await pairWatch(a);
    assert.equal((await call('devices/me/push',watch.auth,json('PUT',{token:'w'.repeat(80)}))).status,200);
    const empty=await(await call('music',a.auth)).json();
    assert.deepEqual(empty,{version:0,songs:[],used:0,limits:{songBytes:25*1024*1024,songs:40,bytes:500*1024*1024}});

    // Tags are read from the file; the file name stands in when there are none.
    const mp3=tone(dir,'a.mp3',['-metadata','title=Moon Song','-metadata','artist=Test Band','-c:a','libmp3lame']);
    const r1=await upload(a,mp3,'audio/mpeg','whatever.mp3');assert.equal(r1.status,201);const s1=(await r1.json()).song;
    assert.equal(s1.title,'Moon Song');assert.equal(s1.artist,'Test Band');assert.ok(s1.durationMs>=2900&&s1.durationMs<=3200);
    const ogg=tone(dir,'b.ogg',['-c:a','libvorbis']);
    const r2=await upload(a,ogg,'audio/ogg','Bunny Choir - Carrot Waltz.ogg');assert.equal(r2.status,201);const s2=(await r2.json()).song;
    assert.equal(s2.title,'Carrot Waltz');assert.equal(s2.artist,'Bunny Choir');
    const wav=tone(dir,'c.wav',[]);
    assert.equal((await upload(a,wav,'audio/wav','c.wav')).status,201);
    const m4a=tone(dir,'d.m4a',['-c:a','aac']);
    assert.equal((await upload(a,m4a,'audio/mp4','d.m4a')).status,201);

    // Not audio, wrong type, too big, not a parent.
    assert.equal((await upload(a,Buffer.from('<html>not a song</html>'.repeat(50)),'audio/mpeg','x.mp3')).status,422);
    assert.equal((await upload(a,mp3,'video/mp4','x.mp4')).status,415);
    // Refused on the declared length, before the body is read.
    const big=await new Promise((res,rej)=>{const r=request(url+'/api/v1/music',{method:'POST',headers:{...a.auth,'Content-Type':'audio/mpeg','Content-Length':String(SONG_MAX+1)}},x=>{x.resume();res(x.statusCode);});r.on('error',rej);r.flushHeaders();});
    assert.equal(big,413);
    assert.equal((await upload(watch,mp3,'audio/mpeg','w.mp3')).status,403);

    let lib=await(await call('music',watch.auth)).json();
    assert.equal(lib.songs.length,4);assert.equal(lib.version,4);assert.equal(lib.used,lib.songs.reduce((n,s)=>n+s.size,0));
    assert.deepEqual(pushed.map(p=>p.note.music),[1,2,3,4]);assert.ok(pushed.every(p=>p.kind==='fcm'&&!p.note.now));

    // The watch downloads with its token; the parent cannot; checksum and size match; ranges resume.
    const whole=Buffer.from(await(await call('music/'+s1.id+'/audio',watch.auth)).arrayBuffer());
    assert.equal(whole.length,s1.size);assert.equal(sha(whole),s1.sha256);assert.equal(whole.subarray(4,8).toString(),'ftyp');
    assert.equal((await call('music/'+s1.id+'/audio',a.auth)).status,403);
    const tail=await call('music/'+s1.id+'/audio',watch.auth,{headers:{Range:'bytes=1000-'}});
    assert.equal(tail.status,206);assert.equal(tail.headers.get('content-range'),'bytes 1000-'+(s1.size-1)+'/'+s1.size);
    assert.deepEqual(Buffer.concat([whole.subarray(0,1000),Buffer.from(await tail.arrayBuffer())]),whole);
    assert.equal((await call('music/'+s1.id+'/audio',watch.auth,{headers:{Range:'bytes='+s1.size+'-'}})).status,416);
    // Stored sealed: the database never holds the song in the clear.
    assert.ok(!readFileSync(dbPath).includes(whole.subarray(100,400)));

    // Rename and delete move the version on and tell the watch; Send now asks it to fetch straight away.
    assert.equal((await call('music/'+s2.id,a.auth,json('PATCH',{title:'  Carrot\nWaltz  ',artist:'Us'}))).status,200);
    assert.equal((await call('music/'+s2.id,a.auth,json('PATCH',{title:''}))).status,400);
    assert.equal((await call('music/'+s2.id,watch.auth,json('PATCH',{title:'x'}))).status,403);
    assert.equal((await call('music/'+s1.id,a.auth,{method:'DELETE',headers:{Origin:origin}})).status,200);
    assert.equal((await call('music/'+s1.id,a.auth,{method:'DELETE',headers:{Origin:origin}})).status,404);
    assert.equal((await call('music/'+s1.id+'/audio',watch.auth)).status,404);
    lib=await(await call('music',a.auth)).json();
    assert.equal(lib.version,6);assert.equal(lib.songs.length,3);assert.equal(lib.songs.find(s=>s.id===s2.id).title,'Carrot Waltz');
    const sent=await call('music/send',a.auth,{method:'POST',headers:{Origin:origin}});assert.equal(sent.status,202);assert.equal((await sent.json()).pushed,1);
    assert.deepEqual(pushed.at(-1).note,{music:6,now:true});
    assert.equal((await call('music/send',watch.auth,{method:'POST'})).status,403);

    // Survives restart and key rotation; reset empties the library and still moves the version on.
    const s2bytes=Buffer.from(await(await call('music/'+s2.id+'/audio',watch.auth)).arrayBuffer());
    const next=randomBytes(32);app.rotateKey(next);await close();key=next;await start();
    assert.deepEqual(Buffer.from(await(await call('music/'+s2.id+'/audio',watch.auth)).arrayBuffer()),s2bytes);
    app.reset();lib=(await(await call('music',(await enroll('parent-b')).auth)).json());assert.equal(lib.songs.length,0);assert.equal(lib.version,7);
  }finally{if(app?.server.listening)await close();rmSync(dir,{recursive:true,force:true});}
});

test('library caps: 40 songs and 500 MB per family',{timeout:60000},async()=>{
  const dir=mkdtempSync(join(tmpdir(),'music-cap-')),origin='https://127.0.0.1:18821',url='http://127.0.0.1:18821';
  // A stand-in decoder that returns a stored size without decoding, to reach the caps quickly.
  let size=1000;const fake=async()=>({bytes:randomBytes(size),durationMs:2000,title:'',artist:''});
  const app=createFamily({dbPath:join(dir,'f.sqlite'),key:randomBytes(32),origin,normalize,song:fake,deliver:async()=>{},autoWorker:false});
  await new Promise(r=>app.server.listen(18821,'127.0.0.1',r));
  try{
    const code=app.invite('parent-a'),e=await fetch(url+'/api/v1/enroll',{method:'POST',headers:{'Content-Type':'application/json',Origin:origin},body:JSON.stringify({code,kind:'pwa'})});
    const auth={Cookie:e.headers.get('set-cookie').split(';')[0],Origin:origin};
    const up=()=>fetch(url+'/api/v1/music',{method:'POST',headers:{...auth,'Content-Type':'audio/mpeg','X-File-Name':'s.mp3'},body:Buffer.from('x')});
    size=20*1024*1024;for(let i=0;i<24;i++)assert.equal((await up()).status,201);
    size=21*1024*1024;assert.equal((await up()).status,507);
    size=1000;for(let i=0;i<16;i++)assert.equal((await up()).status,201);
    const r=await up();assert.equal(r.status,507);assert.equal((await r.json()).error,'too_many_songs');
  }finally{await new Promise(r=>app.server.close(r));rmSync(dir,{recursive:true,force:true});}
});
