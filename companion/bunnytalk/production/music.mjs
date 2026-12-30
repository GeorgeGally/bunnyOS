// Songs for the watch. A parent adds songs the family owns from a phone or computer; the server decodes each one
// (anything that is not audio is refused), keeps it as AAC sealed with the database key, and tells the paired watch
// the library changed. The watch fetches songs itself with its own token, on Wi-Fi while charging or when a parent
// presses Send now, and checks size and SHA-256 before a song can play.
import {randomUUID,createHash} from 'node:crypto';
export const SONG_MAX=25*1024*1024, SONGS_MAX=120, LIBRARY_MAX=1024*1024*1024;

/** The family's limits from BUNNY_SONGS_MAX (songs) and BUNNY_SONGS_MB (megabytes); unset means the defaults. */
export function songLimits(env={}){
  const read=(k,fallback,min,max)=>{if(env[k]==null||env[k]==='')return fallback;const n=Number(env[k]);if(!Number.isInteger(n)||n<min||n>max)throw Error(k+' must be a whole number from '+min+' to '+max);return n;};
  return {songs:read('BUNNY_SONGS_MAX',SONGS_MAX,1,500),bytes:read('BUNNY_SONGS_MB',LIBRARY_MAX/1048576,25,8192)*1048576};
}
const uuid=/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
const VERSION='music_version';
export const TYPES=['audio/mpeg','audio/mp4','audio/aac','audio/wav','audio/ogg'];

/** A title or artist as stored: one line, no control characters, at most 80 characters. Empty when nothing usable is left. */
export function cleanText(x){
  if(typeof x!=='string')return '';
  return x.normalize('NFC').replace(/[\p{Cc}\p{Cf}\u2028\u2029]/gu,' ').replace(/\s+/g,' ').trim().slice(0,80).trim();
}

/** Title and artist from a file name like "Artist - Title.mp3", for songs with no tags. */
export function namesFromFile(name){
  const base=cleanText(String(name||'').replace(/\.[A-Za-z0-9]{1,5}$/,'').replace(/_/g,' '));
  const i=base.indexOf(' - ');
  return i>0&&i<base.length-3?{title:cleanText(base.slice(i+3)),artist:cleanText(base.slice(0,i))}:{title:base||'Song',artist:''};
}

/** Decodes a percent-encoded header value; empty when it is not valid. */
const header=v=>{try{return decodeURIComponent(String(v||''));}catch{return '';}};

export function createMusic({db,q,tx,seal,open,now,err,limit,deliver,song,limits={}}){
  const max={songs:limits.songs??SONGS_MAX,bytes:limits.bytes??LIBRARY_MAX};
  db.exec('CREATE TABLE IF NOT EXISTS songs(id TEXT PRIMARY KEY,title TEXT NOT NULL,artist TEXT NOT NULL,size INTEGER NOT NULL,sha256 TEXT NOT NULL,duration INTEGER NOT NULL,created INTEGER NOT NULL,added_by TEXT NOT NULL,audio BLOB NOT NULL);');
  const aad=s=>'song:'+s.id+':'+s.sha256;
  const version=()=>{const r=q('SELECT v FROM meta WHERE k=?').get(VERSION);return r?Number(Buffer.from(r.v).toString())||0:0;};
  /** Every change to the library moves the version on by one, inside the change's own transaction. */
  const bump=()=>{const v=version()+1;q('INSERT INTO meta(k,v) VALUES(?,?) ON CONFLICT(k) DO UPDATE SET v=excluded.v').run(VERSION,Buffer.from(String(v)));return v;};
  const view=s=>({id:s.id,title:s.title,artist:s.artist,size:s.size,sha256:s.sha256,durationMs:s.duration,created:s.created});
  function library(){
    const songs=q('SELECT id,title,artist,size,sha256,duration,created FROM songs ORDER BY created,id').all().map(view);
    return {version:version(),songs,used:songs.reduce((n,s)=>n+s.size,0),limits:{songBytes:SONG_MAX,songs:max.songs,bytes:max.bytes}};
  }
  const watches=()=>q("SELECT d.id,s.kind,s.encrypted FROM devices d JOIN subscriptions s ON s.device=d.id WHERE d.kind='watch' AND d.revoked IS NULL AND d.expires>?").all(now());
  /** Tells every paired watch the library is at version v; "now" asks it to fetch even when it is not charging. */
  async function tell(v,soon){
    let sent=0;
    for(const w of watches()){
      let sub;try{sub=JSON.parse(open(w.encrypted,w.id).toString());}catch{continue;}
      for(let i=0;i<3;i++){try{await deliver(w.kind,sub,{music:v,now:soon});sent++;break;}catch(e){if(e.permanent){q('DELETE FROM subscriptions WHERE device=? AND encrypted=?').run(w.id,w.encrypted);break;}await new Promise(r=>setTimeout(r,1000*(i+1)));}}
    }
    return sent;
  }
  /** Reads an upload that is being refused to its end: a phone still sending when the answer comes back through the proxy can miss it and wait for ever. */
  const drain=req=>new Promise(done=>{
    if(req.readableEnded||req.destroyed||Number(req.headers['content-length']||0)>SONG_MAX)return done();
    let n=0;req.on('data',b=>{n+=b.length;if(n>SONG_MAX)done();});for(const e of ['end','close','error'])req.on(e,done);
  });
  async function readBody(req){
    if(Number(req.headers['content-length']||0)>SONG_MAX)throw err(413,'song_too_large');
    let n=0;const c=[];for await(const b of req){n+=b.length;if(n>SONG_MAX)throw err(413,'song_too_large');c.push(b);}return Buffer.concat(c);
  }

  /** Parent and watch: GET music. Parent: POST music (raw audio), POST music/send, PATCH and DELETE music/:id. Watch: GET music/:id/audio. */
  async function route(method,p,d,req,json,write,res){
    const parent=d.member!=='child'&&d.kind==='pwa',watch=d.kind==='watch';
    if(p==='/api/v1/music'){
      if(method==='GET')return write(res,200,library());
      if(method!=='POST')throw err(405,'method_not_allowed');
      if(!parent)throw err(403,'parent_only');
      const type=(req.headers['content-type']||'').split(';')[0].trim().toLowerCase();
      try{
        if(!TYPES.includes(type))throw err(415,'unsupported_audio');
        if(library().songs.length>=max.songs)throw err(507,'too_many_songs');
        limit('song:'+d.id,Math.max(60,max.songs*2),86400000);
      }catch(e){await drain(req);throw e;}
      const bytes=await readBody(req);if(!bytes.length)throw err(422,'invalid_audio');
      if(typeof song!=='function')throw err(503,'songs_unavailable');
      const a=await song(bytes,type);
      if(!a||!Buffer.isBuffer(a.bytes)||!a.bytes.length||a.bytes.length>SONG_MAX||!Number.isFinite(a.durationMs)||a.durationMs<1000)throw err(422,'invalid_audio');
      const named=namesFromFile(header(req.headers['x-file-name']));
      const s={id:randomUUID(),title:cleanText(a.title)||named.title,artist:cleanText(a.artist)||named.artist,size:a.bytes.length,sha256:createHash('sha256').update(a.bytes).digest('hex'),duration:Math.round(a.durationMs),created:now()};
      const v=tx(()=>{
        const t=q('SELECT COUNT(*) n,COALESCE(SUM(size),0) bytes FROM songs').get();
        if(t.n>=max.songs)throw err(507,'too_many_songs');
        if(t.bytes+s.size>max.bytes)throw err(507,'library_full');
        q('INSERT INTO songs VALUES(?,?,?,?,?,?,?,?,?)').run(s.id,s.title,s.artist,s.size,s.sha256,s.duration,s.created,d.member,seal(a.bytes,aad(s)));
        return bump();
      });
      write(res,201,{song:view(s),version:v});void tell(v,false).catch(()=>{});return;
    }
    if(p==='/api/v1/music/send'){
      if(method!=='POST')throw err(405,'method_not_allowed');
      if(!parent)throw err(403,'parent_only');
      limit('song-send:'+d.id,10,10*60000);
      if(!watches().length)throw err(409,'no_watch_push');
      return write(res,202,{pushed:await tell(version(),true)});
    }
    const one=/^\/api\/v1\/music\/([0-9a-f-]{36})(\/audio)?$/.exec(p);
    if(!one||!uuid.test(one[1]))throw err(404,'not_found');
    if(one[2]){
      if(method!=='GET')throw err(405,'method_not_allowed');
      if(!watch)throw err(403,'watch_only');
      limit('song-get:'+d.id,600,3600000);
      const s=q('SELECT * FROM songs WHERE id=?').get(one[1]);if(!s)throw err(404,'not_found');
      const bytes=open(s.audio,aad(s)),range=req.headers.range,head={'Content-Type':'audio/mp4','Accept-Ranges':'bytes','ETag':'"'+s.sha256+'"'};
      if(range){
        const r=/^bytes=(\d+)-(\d*)$/.exec(range);
        const start=r?Number(r[1]):NaN,end=r?(r[2]?Math.min(Number(r[2]),bytes.length-1):bytes.length-1):NaN;
        if(!r||start>end||start>=bytes.length)return write(res,416,{error:'invalid_range'},{'Content-Range':'bytes */'+bytes.length});
        return write(res,206,bytes.subarray(start,end+1),{...head,'Content-Range':'bytes '+start+'-'+end+'/'+bytes.length});
      }
      return write(res,200,bytes,head);
    }
    if(!parent)throw err(403,'parent_only');
    limit('song-edit:'+d.id,120,10*60000);
    if(method==='PATCH'){
      const data=await json(),title=cleanText(data?.title),artist=data?.artist==null?null:cleanText(data.artist);
      if(!title)throw err(400,'invalid_title');
      const r=tx(()=>{const s=q('SELECT id FROM songs WHERE id=?').get(one[1]);if(!s)throw err(404,'not_found');
        q('UPDATE songs SET title=?,artist=COALESCE(?,artist) WHERE id=?').run(title,artist,s.id);return bump();});
      write(res,200,{song:view(q('SELECT * FROM songs WHERE id=?').get(one[1])),version:r});void tell(r,false).catch(()=>{});return;
    }
    if(method==='DELETE'){
      const v=tx(()=>{if(!q('DELETE FROM songs WHERE id=?').run(one[1]).changes)throw err(404,'not_found');return bump();});
      write(res,200,{ok:true,version:v});void tell(v,false).catch(()=>{});return;
    }
    throw err(405,'method_not_allowed');
  }
  /** Reset keeps the version moving forward, so a watch never mistakes an emptied library for one it already has. */
  function reset(){q('DELETE FROM songs').run();bump();}
  // One song in memory at a time: a full library is larger than the server's memory.
  function rekey(next){for(const {id} of q('SELECT id FROM songs').all()){const s=q('SELECT id,sha256,audio FROM songs WHERE id=?').get(id);q('UPDATE songs SET audio=? WHERE id=?').run(seal(open(s.audio,aad(s)),aad(s),next),s.id);}}
  return {route,reset,rekey,library};
}
