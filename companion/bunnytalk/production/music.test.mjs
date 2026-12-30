import {test} from 'node:test';
import assert from 'node:assert/strict';
import {randomBytes,createHash} from 'node:crypto';
import {mkdtempSync,rmSync,readFileSync,writeFileSync} from 'node:fs';
import {execFileSync} from 'node:child_process';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {request} from 'node:http';
import {createFamily} from './family.mjs';
import {normalize,song,decoderReason} from './adapters.mjs';
import {cleanText,namesFromFile,SONG_MAX,songLimits} from './music.mjs';

const sha=b=>createHash('sha256').update(b).digest('hex');
// Synthetic tones only, made with ffmpeg; never real music.
function tone(dir,name,args){const out=join(dir,name);execFileSync('ffmpeg',['-nostdin','-v','error','-f','lavfi','-i','sine=frequency=330:sample_rate=44100','-t','3',...args,'-y',out],{timeout:20000});return readFileSync(out);}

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
    assert.deepEqual(empty,{version:0,songs:[],used:0,limits:{songBytes:25*1024*1024,songs:120,bytes:1024*1024*1024}});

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

test('limits come from the environment: 120 songs and 1 GB unless set, and a bad value stops the server',()=>{
  assert.deepEqual(songLimits({}),{songs:120,bytes:1024*1024*1024});
  assert.deepEqual(songLimits({BUNNY_SONGS_MAX:'',BUNNY_SONGS_MB:''}),{songs:120,bytes:1024*1024*1024});
  assert.deepEqual(songLimits({BUNNY_SONGS_MAX:'60',BUNNY_SONGS_MB:'700'}),{songs:60,bytes:700*1024*1024});
  for(const env of [{BUNNY_SONGS_MAX:'0'},{BUNNY_SONGS_MAX:'lots'},{BUNNY_SONGS_MAX:'1.5'},{BUNNY_SONGS_MB:'24'},{BUNNY_SONGS_MB:'999999'}])assert.throws(()=>songLimits(env),/must be a whole number/);
});

// A stand-in decoder that returns a stored size without decoding, to reach the caps quickly.
async function capped(port,limits,run){
  const dir=mkdtempSync(join(tmpdir(),'music-cap-')),origin='https://127.0.0.1:'+port,url='http://127.0.0.1:'+port;
  const out={size:1000,decoded:0};const fake=async()=>{out.decoded++;return {bytes:randomBytes(out.size),durationMs:2000,title:'',artist:''};};
  const app=createFamily({dbPath:join(dir,'f.sqlite'),key:randomBytes(32),origin,normalize,song:fake,songLimits:limits,deliver:async()=>{},autoWorker:false});
  await new Promise(r=>app.server.listen(port,'127.0.0.1',r));
  try{
    const code=app.invite('parent-a'),e=await fetch(url+'/api/v1/enroll',{method:'POST',headers:{'Content-Type':'application/json',Origin:origin},body:JSON.stringify({code,kind:'pwa'})});
    const auth={Cookie:e.headers.get('set-cookie').split(';')[0],Origin:origin};
    const up=(body=Buffer.from('x'),type='audio/mpeg')=>fetch(url+'/api/v1/music',{method:'POST',headers:{...auth,'Content-Type':type,'X-File-Name':'s.mp3'},body});
    const lib=async()=>(await fetch(url+'/api/v1/music',{headers:auth})).json();
    await run({out,up,lib,url,auth});
  }finally{await new Promise(r=>app.server.close(r));rmSync(dir,{recursive:true,force:true});}
}

test('song cap: the default takes 120 songs in one day and refuses the next, after hearing all of it',{timeout:60000},()=>capped(18821,{},async({out,up,lib,url,auth})=>{
  for(let i=0;i<120;i++)assert.equal((await up()).status,201);
  let r=await up();assert.equal(r.status,507);assert.equal((await r.json()).error,'too_many_songs');
  // The refusal comes only once the whole upload has been read, so a phone that is still sending gets the answer.
  const big=20*1024*1024,before=out.decoded;
  const early=await new Promise((done,fail)=>{
    let sent=0;const q=request(url+'/api/v1/music',{method:'POST',headers:{...auth,'Content-Type':'audio/mpeg','Content-Length':String(big)}},x=>{x.resume();done({status:x.statusCode,sent});});
    q.on('error',fail);const chunk=Buffer.alloc(1024*1024);
    const next=()=>{if(sent>=big){q.end();return;}sent+=chunk.length;q.write(chunk,()=>setTimeout(next,5));};next();
  });
  assert.deepEqual(early,{status:507,sent:big});assert.equal(out.decoded,before);
  r=await up(Buffer.alloc(1024*1024),'video/mp4');assert.equal(r.status,415);assert.equal((await r.json()).error,'unsupported_audio');
  const l=await lib();assert.equal(l.songs.length,120);assert.equal(l.limits.songs,120);
  // Deleting one makes room for one.
  assert.equal((await fetch(url+'/api/v1/music/'+l.songs[0].id,{method:'DELETE',headers:auth})).status,200);
  assert.equal((await up()).status,201);assert.equal((await up()).status,507);
}));

test('space cap and configured limits',{timeout:60000},()=>capped(18822,{songs:5,bytes:50*1024*1024},async({out,up,lib})=>{
  assert.deepEqual((await lib()).limits,{songBytes:SONG_MAX,songs:5,bytes:50*1024*1024});
  out.size=20*1024*1024;for(let i=0;i<2;i++)assert.equal((await up()).status,201);
  let r=await up();assert.equal(r.status,507);assert.equal((await r.json()).error,'library_full');
  out.size=1000;for(let i=0;i<3;i++)assert.equal((await up()).status,201);
  r=await up();assert.equal(r.status,507);assert.equal((await r.json()).error,'too_many_songs');
}));

test('songs that players accept are accepted: tags, cover art, VBR, damaged frames, stray bytes, wrong extension',{timeout:120000},async()=>{
  const dir=mkdtempSync(join(tmpdir(),'music-var-')),L=['-c:a','libmp3lame'];
  const junk=n=>Buffer.from(Array.from({length:n},(_,i)=>(i*73+(i>>3)*11)&0x7f)),edit=(b,f)=>{const c=Buffer.from(b);f(c);return c;};
  // Cover art of random pixels, so the tag is over 1 MB.
  const cover=join(dir,'cover.png');execFileSync('ffmpeg',['-nostdin','-v','error','-f','rawvideo','-pix_fmt','rgb24','-s','700x700','-i','pipe:0','-frames:v','1','-y',cover],{input:randomBytes(700*700*3)});
  const art=v=>tone(dir,'art'+v+'.mp3',['-i',cover,'-map','0:a','-map','1:v','-t','3',...L,'-c:v','copy','-disposition:v','attached_pic','-id3v2_version',v,'-metadata','title=Moon Song']);
  const plain=tone(dir,'p.mp3',[...L,'-b:a','192k']),mid=plain.length>>1;
  const id3v1=Buffer.alloc(128);id3v1.write('TAGMoon');
  try{
    const good={
      'ID3v2.3 with cover':[art('3')],'ID3v2.4 with cover':[art('4')],
      'VBR':[tone(dir,'v.mp3',[...L,'-q:a','2'])],'VBR without a Xing header':[tone(dir,'x.mp3',[...L,'-q:a','2','-write_xing','0'])],
      '320 kbps':[tone(dir,'c.mp3',[...L,'-b:a','320k'])],'48 kHz':[tone(dir,'k.mp3',[...L,'-ar','48000'])],'mono':[tone(dir,'m.mp3',[...L,'-ac','1'])],
      'zeroed frames':[edit(plain,c=>c.fill(0,mid,mid+2000))],'overwritten frames':[edit(plain,c=>junk(2000).copy(c,mid))],'one bad frame header':[edit(plain,c=>{c[c.indexOf(Buffer.from([0xff,0xfb]),mid)+2]^=0xff;})],
      'junk before the first frame':[Buffer.concat([junk(5000),plain])],'junk after the last frame':[Buffer.concat([plain,junk(4000)])],'ID3v1 at the end':[Buffer.concat([plain,id3v1])],
      'M4A named mp3':[tone(dir,'n.m4a',['-c:a','aac'])],'WAV named mp3':[tone(dir,'n.wav',[])],
      'raw AAC':[tone(dir,'r.aac',['-c:a','aac']),'audio/aac'],
      'WAV of unstated length':[execFileSync('ffmpeg',['-nostdin','-v','error','-f','lavfi','-i','sine=frequency=330:sample_rate=44100','-t','3','-f','wav','pipe:1'],{maxBuffer:1<<24}),'audio/wav'],
    };
    for(const [name,[bytes,type='audio/mpeg']] of Object.entries(good)){
      const r=await song(bytes,type).catch(e=>assert.fail(name+': '+e.code+' '+e.reason));
      assert.ok(r.durationMs>=2800&&r.durationMs<=3200,name+': '+r.durationMs);
      assert.equal(r.bytes.subarray(4,8).toString(),'ftyp',name);
      if(name.startsWith('ID3v2'))assert.equal(r.title,'Moon Song',name);
    }
  }finally{rmSync(dir,{recursive:true,force:true});}
});

test('files that are not songs are refused with the reason, and the log never names the song',{timeout:60000},async t=>{
  const dir=mkdtempSync(join(tmpdir(),'music-bad-')),lines=[];
  t.mock.method(console,'error',(...a)=>lines.push(a.join(' ')));
  const refused=async(code,bytes,type='audio/mpeg')=>{const n=lines.length;await assert.rejects(song(bytes,type),e=>e.status===422&&e.code===code&&!!e.reason);assert.equal(lines.length,n+1);assert.ok(lines[n].startsWith('Song refused ('+code+') at '));};
  try{
    const tags=['-metadata','title=Secret Title','-metadata','artist=Secret Artist'];
    const mp3=tone(dir,'a.mp3',['-c:a','libmp3lame',...tags]),m4a=tone(dir,'a.m4a',['-c:a','aac','-movflags','+faststart',...tags]);
    await refused('invalid_audio',Buffer.from('<html>not a song</html>'.repeat(2000)));
    await refused('invalid_audio',randomBytes(200000));
    const png=join(dir,'p.png');execFileSync('ffmpeg',['-nostdin','-v','error','-f','lavfi','-i','testsrc2=size=600x600','-frames:v','1','-y',png]);
    await refused('invalid_audio',readFileSync(png));
    await refused('invalid_audio',Buffer.concat([mp3.subarray(0,200),Buffer.alloc(50000)]));
    // Cut short: the header promises three seconds.
    await refused('song_unreadable',mp3.subarray(0,mp3.length>>1));
    await refused('song_unreadable',m4a.subarray(0,m4a.length*0.6|0),'audio/mp4');
    const long=join(dir,'long.mp3');execFileSync('ffmpeg',['-nostdin','-v','error','-f','lavfi','-i','anullsrc=r=8000:cl=mono','-t','1210','-c:a','libmp3lame','-b:a','8k','-y',long]);
    await refused('song_too_long',readFileSync(long));
    assert.ok(!/Secret|bunny-song|\/input/.test(lines.join('\n')),lines.join('\n'));
  }finally{rmSync(dir,{recursive:true,force:true});}
});

test('the logged decoder reason holds no command line, path or quoted text',()=>{
  const e=Object.assign(Error('Command failed: ffmpeg -metadata title=Secret'),{code:1,stderr:"\n[mp3 @ 0x7f00aa] Bad value 'Secret' in /tmp/bunny-song-x/input: Invalid data\nmore"});
  assert.equal(decoderReason(e),'exit 1: [mp3] Bad value (text) in input: Invalid data');
  assert.equal(decoderReason({killed:true,signal:'SIGTERM',stderr:''}),'timed out');
});
