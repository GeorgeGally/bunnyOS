import {createServer} from 'node:http';
import {DatabaseSync} from 'node:sqlite';
import {randomBytes,randomInt,randomUUID,createHash,createCipheriv,createDecipheriv,timingSafeEqual} from 'node:crypto';
import {readFileSync,mkdirSync,chmodSync} from 'node:fs';
import {resolve} from 'node:path';
import {fileURLToPath} from 'node:url';
import {icon,iconSvg,ICON_SIZES} from './icons.mjs';
import {createVoiceSettings} from './voice.mjs';
import {createStepGoals} from './steps.mjs';
import {createFind} from './find.mjs';
import {createTrack} from './track.mjs';
import {createMusic} from './music.mjs';
import {createGames} from './games.mjs';
import {createOccasions} from './occasions.mjs';
// A parent browser session lasts SESSION_IDLE from its last use and never longer than SESSION_MAX from sign-in.
const DAY=86400000, SESSION_IDLE=90*DAY, SESSION_MAX=365*DAY, MEMBERS=['child','parent-a','parent-b'], MAX=2*1024*1024, PAIR_TTL=5*60000, PAIR_TRIES=5;
const hash=x=>createHash('sha256').update(x).digest('hex');
const secret=()=>randomBytes(32).toString('hex');
const same=(a,b)=>a.length===b.length&&timingSafeEqual(Buffer.from(a),Buffer.from(b));
const err=(status,code)=>Object.assign(new Error(code),{status,code});
const allowed=m=>m==='child'?MEMBERS.slice(1):['child'];
const parent=m=>m!=='child';
const label=m=>({'child':'Watch','parent-a':'Dad','parent-b':'Mum'})[m];
const uuid=/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
const web=fileURLToPath(new URL('./web/',import.meta.url));
const assets=new Map([['/','index.html'],['/app/','index.html'],['/app.js','app.js'],['/style.css','style.css'],['/sw.js','sw.js'],['/voice.js','voice.js'],['/steps.js','steps.js'],['/facts.js','facts.js'],['/find.js','find.js'],['/map.js','map.js'],['/track.js','track.js'],['/music.js','music.js'],['/games.js','games.js'],['/occasions.js','occasions.js'],['/manifest.webmanifest','manifest.webmanifest']]);
const mime={html:'text/html; charset=utf-8',js:'text/javascript; charset=utf-8',css:'text/css',svg:'image/svg+xml',webmanifest:'application/manifest+json',png:'image/png'};
export function validateSubscription(s){
  if(!s||typeof s.endpoint!=='string'||s.endpoint.length>2048)throw err(400,'invalid_subscription');
  let u;try{u=new URL(s.endpoint);}catch{throw err(400,'invalid_subscription');}
  // Fixed provider origins, not a user-supplied fetch target. No redirects; outbound firewall recommended.
  const apple=u.hostname==='web.push.apple.com'||/^[a-z0-9-]+\.push\.apple\.com$/.test(u.hostname);
  const google=u.hostname==='fcm.googleapis.com';
  const mozilla=u.hostname==='updates.push.services.mozilla.com';
  if(u.protocol!=='https:'||u.port||u.username||u.password||u.hash||!(apple||google||mozilla))throw err(400,'invalid_subscription');
  if(!/^\/[A-Za-z0-9_~.%:/+=-]+$/.test(u.pathname)||u.search)throw err(400,'invalid_subscription');
  for(const [k,n] of [['p256dh',65],['auth',16]])if(typeof s.keys?.[k]!=='string'||! /^[A-Za-z0-9_-]+={0,2}$/.test(s.keys[k])||Buffer.from(s.keys[k],'base64url').length!==n)throw err(400,'invalid_subscription');
  return {endpoint:u.href,keys:{p256dh:s.keys.p256dh,auth:s.keys.auth}};
}
export function createFamily({dbPath=':memory:',key,origin,normalize,deliver,vapidPublic='',now=Date.now,autoWorker=true,friendChats=null,voice=null,song=null,songLimits={}}={}){
  if(!Buffer.isBuffer(key)||key.length!==32)throw Error('32-byte encryption key required');
  const site=new URL(origin);if(site.protocol!=='https:'||site.origin!==origin||site.username||site.password)throw Error('HTTPS origin required');
  if(typeof normalize!=='function'||typeof deliver!=='function')throw Error('explicit audio and push adapters required');
  const db=new DatabaseSync(dbPath);db.exec('PRAGMA foreign_keys=ON; PRAGMA journal_mode=WAL; PRAGMA synchronous=FULL; PRAGMA busy_timeout=5000; PRAGMA secure_delete=ON;');
  db.exec('CREATE TABLE IF NOT EXISTS meta(k TEXT PRIMARY KEY,v BLOB NOT NULL); CREATE TABLE IF NOT EXISTS pairings(id TEXT PRIMARY KEY,code_hash TEXT NOT NULL,secret_hash TEXT NOT NULL,expires INTEGER NOT NULL,tries INTEGER NOT NULL DEFAULT 0,device TEXT,token BLOB); CREATE TABLE IF NOT EXISTS invites(hash TEXT PRIMARY KEY, member TEXT NOT NULL,expires INTEGER NOT NULL); CREATE TABLE IF NOT EXISTS devices(id TEXT PRIMARY KEY,member TEXT NOT NULL,kind TEXT NOT NULL,hash TEXT UNIQUE NOT NULL,expires INTEGER NOT NULL,revoked INTEGER,created INTEGER NOT NULL); CREATE TABLE IF NOT EXISTS subscriptions(device TEXT PRIMARY KEY REFERENCES devices(id),kind TEXT NOT NULL,endpoint_hash TEXT UNIQUE NOT NULL,encrypted BLOB NOT NULL); CREATE TABLE IF NOT EXISTS notes(id TEXT PRIMARY KEY,sender TEXT NOT NULL,client_id TEXT NOT NULL,recipients TEXT NOT NULL,digest TEXT NOT NULL,created INTEGER NOT NULL,expires INTEGER NOT NULL,duration INTEGER NOT NULL,audio BLOB,deleted INTEGER,UNIQUE(sender,client_id)); CREATE TABLE IF NOT EXISTS receipts(note TEXT REFERENCES notes(id),recipient TEXT,received INTEGER,listened INTEGER,PRIMARY KEY(note,recipient)); CREATE TABLE IF NOT EXISTS jobs(id TEXT PRIMARY KEY,note TEXT REFERENCES notes(id),device TEXT REFERENCES devices(id),attempts INTEGER DEFAULT 0,due INTEGER NOT NULL,UNIQUE(note,device)); CREATE INDEX IF NOT EXISTS jobs_due ON jobs(due);');
  const q=s=>db.prepare(s);
  function tx(fn){db.exec('BEGIN IMMEDIATE');try{const x=fn();db.exec('COMMIT');return x;}catch(e){db.exec('ROLLBACK');throw e;}}
  function seal(value,aad,k=key){const nonce=randomBytes(12),c=createCipheriv('aes-256-gcm',k,nonce);c.setAAD(Buffer.from(aad));return Buffer.concat([nonce,c.update(value),c.final(),c.getAuthTag()]);}
  function open(value,aad,k=key){const b=Buffer.from(value),c=createDecipheriv('aes-256-gcm',k,b.subarray(0,12));c.setAAD(Buffer.from(aad));c.setAuthTag(b.subarray(-16));return Buffer.concat([c.update(b.subarray(12,-16)),c.final()]);}
  const voiceSettings=createVoiceSettings({q,voice});
  const stepGoals=createStepGoals({q});
  let limit;
  const find=createFind({db,q,tx,seal,open,now,err,limit:(...a)=>limit(...a),deliver,label});
  const track=createTrack({db,q,tx,seal,open,now,err,limit:(...a)=>limit(...a),tell:find.tell,label,place:find.place,forget:find.forget});
  const games=createGames({q,now,err,limit:(...a)=>limit(...a),tell:find.tell});
  const occasions=createOccasions({q,seal,open,now,err,limit:(...a)=>limit(...a),tell:find.tell});
  const music=createMusic({db,q,tx,seal,open,now,err,limit:(...a)=>limit(...a),deliver,song,limits:songLimits});
  const aad=n=>JSON.stringify([n.id,n.sender,n.client_id,n.recipients,n.digest,n.duration]);
  const keycheck=q("SELECT v FROM meta WHERE k='keycheck'").get();
  if(keycheck){if(open(keycheck.v,'keycheck').toString()!=='bunnytalk-family-v1')throw Error('wrong database key');}else q("INSERT INTO meta VALUES('keycheck',?)").run(seal(Buffer.from('bunnytalk-family-v1'),'keycheck'));
  function backupTo(path){q('VACUUM INTO ?').run(path);chmodSync(path,0o600);}
  function reset(){tx(()=>{find.reset();track.reset();music.reset();for(const table of ['jobs','receipts','notes','subscriptions','pairings','devices','invites'])db.exec('DELETE FROM '+table);});db.exec('PRAGMA wal_checkpoint(TRUNCATE)');}
  function rotateKey(next){if(!Buffer.isBuffer(next)||next.length!==32)throw Error('32-byte replacement key required');tx(()=>{for(const n of q('SELECT * FROM notes WHERE audio IS NOT NULL').all())q('UPDATE notes SET audio=? WHERE id=?').run(seal(open(n.audio,aad(n)),aad(n),next),n.id);for(const s of q('SELECT * FROM subscriptions').all())q('UPDATE subscriptions SET encrypted=? WHERE device=?').run(seal(open(s.encrypted,s.device),s.device,next),s.device);for(const p of q('SELECT id,token FROM pairings WHERE token IS NOT NULL').all())q('UPDATE pairings SET token=? WHERE id=?').run(seal(open(p.token,'pair:'+p.id),'pair:'+p.id,next),p.id);find.rekey(next);track.rekey(next);music.rekey(next);occasions.rekey(next);q("UPDATE meta SET v=? WHERE k='keycheck'").run(seal(Buffer.from('bunnytalk-family-v1'),'keycheck',next));});key=next;db.exec('PRAGMA wal_checkpoint(TRUNCATE)');}
  function invite(member){if(!['parent-a','parent-b'].includes(member))throw err(400,'invalid_member');const code=randomBytes(16).toString('hex');tx(()=>{q('DELETE FROM invites WHERE member=?').run(member);q('INSERT INTO invites VALUES(?,?,?)').run(hash(code),member,now()+15*60000);});return code;}
  function redeem(code,kind){
    if(typeof code!=='string'||!/^[a-f0-9]{32}$/.test(code)||kind!=='pwa')throw err(401,'invalid_invite');
    return tx(()=>{const i=q('SELECT * FROM invites WHERE hash=? AND expires>?').get(hash(code),now());if(!i||i.member==='child')throw err(401,'invalid_invite');
      const token=secret(),id=randomUUID();q('DELETE FROM invites WHERE hash=?').run(hash(code));q('INSERT INTO devices VALUES(?,?,?,?,?,NULL,?)').run(id,i.member,kind,hash(token),now()+SESSION_IDLE,now());return {id,member:i.member,token};});
  }
  // Watch pairing: the watch shows a 6-digit code, a parent authorises it. Only one watch challenge is open at a time.
  const pairHash=(id,code)=>hash(id+':'+code);
  function dropPairings(){for(const p of q('SELECT device FROM pairings WHERE device IS NOT NULL AND token IS NOT NULL').all())q('UPDATE devices SET revoked=? WHERE id=? AND revoked IS NULL').run(now(),p.device);q('DELETE FROM pairings').run();}
  function pairChallenge(){
    const id=randomUUID(),code=String(randomInt(0,1000000)).padStart(6,'0'),pairSecret=secret();
    tx(()=>{dropPairings();q('INSERT INTO pairings(id,code_hash,secret_hash,expires) VALUES(?,?,?,?)').run(id,pairHash(id,code),hash(pairSecret),now()+PAIR_TTL);});
    return {id,code,secret:pairSecret,ttlMs:PAIR_TTL};
  }
  function pairAuthorize(code){
    const wellFormed=typeof code==='string'&&/^[0-9]{6}$/.test(code);
    return tx(()=>{
      const p=q('SELECT * FROM pairings WHERE expires>?').get(now());
      if(!p)throw err(404,'no_pairing');
      if(p.tries>=PAIR_TRIES||p.device)throw err(423,'pairing_locked');
      if(!wellFormed)throw err(400,'invalid_code');
      if(!same(pairHash(p.id,code),p.code_hash)){q('UPDATE pairings SET tries=tries+1 WHERE id=?').run(p.id);return {wrong:true,locked:p.tries+1>=PAIR_TRIES};}
      const token=secret(),device=randomUUID();
      q('INSERT INTO devices VALUES(?,?,?,?,?,NULL,?)').run(device,'child','watch',hash(token),now()+90*DAY,now());
      q('UPDATE pairings SET device=?,token=? WHERE id=?').run(device,seal(Buffer.from(token),'pair:'+p.id),p.id);
      return {ok:true};
    });
  }
  function pairPoll(id,pairSecret){
    if(typeof id!=='string'||!uuid.test(id)||typeof pairSecret!=='string'||!/^[a-f0-9]{64}$/.test(pairSecret))throw err(404,'pair_expired');
    return tx(()=>{
      const p=q('SELECT * FROM pairings WHERE id=? AND expires>?').get(id,now());
      if(!p||!same(hash(pairSecret),p.secret_hash))throw err(404,'pair_expired');
      if(p.token){q('DELETE FROM pairings WHERE id=?').run(id);return {status:'paired',id:p.device,member:'child',token:open(p.token,'pair:'+id).toString()};}
      if(p.tries>=PAIR_TRIES)return {status:'locked'};
      return {status:'pending',ttlMs:p.expires-now()};
    });
  }
  function cleanup(){
    const t=now();tx(()=>{q('DELETE FROM invites WHERE expires<=?').run(t);for(const p of q('SELECT device FROM pairings WHERE expires<=? AND token IS NOT NULL').all(t))q('UPDATE devices SET revoked=? WHERE id=? AND revoked IS NULL').run(t,p.device);q('DELETE FROM pairings WHERE expires<=?').run(t);q('UPDATE notes SET audio=NULL WHERE expires<=? AND audio IS NOT NULL').run(t);q('DELETE FROM jobs WHERE note IN (SELECT id FROM notes WHERE audio IS NULL) OR device IN (SELECT id FROM devices WHERE revoked IS NOT NULL OR expires<=?)').run(t);q('DELETE FROM subscriptions WHERE device IN (SELECT id FROM devices WHERE revoked IS NOT NULL OR expires<=?)').run(t);q('DELETE FROM receipts WHERE note IN (SELECT id FROM notes WHERE (expires<=? OR deleted<=?) AND audio IS NULL)').run(t-7*DAY,t-7*DAY);q('DELETE FROM notes WHERE (expires<=? OR deleted<=?) AND audio IS NULL').run(t-7*DAY,t-7*DAY);find.cleanup();track.cleanup();});
  }
  const cookies=req=>(req.headers.cookie||'').split(';').map(x=>x.trim()).find(x=>x.startsWith('__Host-bunny='))?.slice(13);
  function auth(req){
    const bearer=req.headers.authorization;const token=bearer?.startsWith('Bearer ')?bearer.slice(7):cookies(req);
    if(!token||! /^[a-f0-9]{64}$/.test(token))throw err(401,'unauthorized');
    const d=q('SELECT * FROM devices WHERE hash=? AND expires>? AND revoked IS NULL').get(hash(token),now());
    if(!d||(bearer?d.kind!=='watch':d.kind!=='pwa'))throw err(401,'unauthorized');return d;
  }
  // Sliding renewal, at most once a day per session. The same token stays; only its row and cookie get a later end.
  function renew(req,res,d){
    const t=now(),expires=Math.min(t+SESSION_IDLE,d.created+SESSION_MAX);if(expires-d.expires<DAY)return;
    if(!q('UPDATE devices SET expires=? WHERE id=? AND revoked IS NULL').run(expires,d.id).changes)return;
    d.expires=expires;res.setHeader('Set-Cookie',cookie(cookies(req),Math.floor((expires-t)/1000)));
  }
  function revoke(id){tx(()=>{q('UPDATE devices SET revoked=? WHERE id=? AND revoked IS NULL').run(now(),id);find.revoke(id);track.revoke(id);q('DELETE FROM subscriptions WHERE device=?').run(id);q('DELETE FROM jobs WHERE device=?').run(id);});}
  const cookie=(token,max=SESSION_IDLE/1000)=>'__Host-bunny='+token+'; Path=/; Secure; HttpOnly; SameSite=Strict; Max-Age='+max;
  function write(res,status,data,headers={}){const b=Buffer.isBuffer(data)?data:Buffer.from(JSON.stringify(data));res.writeHead(status,{'Content-Type':'application/json','Cache-Control':'no-store','X-Content-Type-Options':'nosniff','Referrer-Policy':'no-referrer','Strict-Transport-Security':'max-age=31536000','Content-Security-Policy':"default-src 'self'; media-src 'self' blob:; img-src 'self' data: https://tile.openstreetmap.org; object-src 'none'; base-uri 'none'; frame-ancestors 'none'; form-action 'self'",'Content-Length':b.length,...headers});res.end(b);}
  async function body(req,limit){if(Number(req.headers['content-length']||0)>limit)throw err(413,'too_large');let n=0;const c=[];for await(const b of req){n+=b.length;if(n>limit)throw err(413,'too_large');c.push(b);}return Buffer.concat(c);}
  async function json(req){try{return JSON.parse((await body(req,8192)).toString());}catch(e){if(e.status)throw e;throw err(400,'invalid_json');}}
  function visible(id,m){const n=q('SELECT * FROM notes WHERE id=? AND expires>? AND audio IS NOT NULL AND deleted IS NULL').get(id,now());if(!n||!(n.sender===m||JSON.parse(n.recipients).includes(m)))throw err(404,'not_found');return n;}
  function dto(n,m){return {id:n.id,clientId:n.client_id,sender:n.sender,recipients:JSON.parse(n.recipients),created:n.created,expires:n.expires,durationMs:n.duration,receipts:q('SELECT recipient,received,listened FROM receipts WHERE note=? ORDER BY recipient').all(n.id).filter(x=>n.sender===m||x.recipient===m)};}
  // The server listens on loopback behind one trusted reverse proxy, which supplies the client address as the last X-Forwarded-For entry.
  const clientIp=req=>{const r=req.socket.remoteAddress||'';const f=String(req.headers['x-forwarded-for']||'').split(',').pop().trim();return (r==='127.0.0.1'||r==='::1'||r==='::ffff:127.0.0.1')&&f?f:r;};
  const attempts=new Map();limit=function(k,n,ms){const t=now(),a=attempts.get(k);if(!a||a.until<=t){attempts.set(k,{n:1,until:t+ms});return;}if(a.n>=n)throw err(429,'rate_limit');a.n++;}
  let working=false,closed=false;
  async function drain(){
    if(working||closed)return;working=true;
    try{
      for(const j of q('SELECT j.*,d.member,d.revoked,d.expires AS device_expiry,s.kind,s.encrypted,n.expires,n.deleted FROM jobs j JOIN devices d ON d.id=j.device JOIN notes n ON n.id=j.note LEFT JOIN subscriptions s ON s.device=j.device WHERE j.due<=? ORDER BY j.due LIMIT 20').all(now())){
        if(closed)break;
        if(!j.encrypted||j.revoked||j.deleted||j.expires<=now()||j.device_expiry<=now()||j.attempts>=8){q('DELETE FROM jobs WHERE id=?').run(j.id);continue;}
        try{const sub=JSON.parse(open(j.encrypted,j.device).toString());await deliver(j.kind,sub,{id:j.note});if(!closed)q('DELETE FROM jobs WHERE id=?').run(j.id);}
        catch(e){if(closed)break;if(e.permanent){q('DELETE FROM subscriptions WHERE device=? AND encrypted=?').run(j.device,j.encrypted);q('DELETE FROM jobs WHERE id=?').run(j.id);}else q('UPDATE jobs SET attempts=attempts+1,due=? WHERE id=?').run(now()+Math.min(3600000,10000*2**j.attempts)+Math.floor(Math.random()*1000),j.id);}
      }
    }finally{working=false;}
  }
  function pushJobs(id,ids){for(const m of ids)for(const d of q('SELECT d.id FROM devices d JOIN subscriptions s ON d.id=s.device WHERE member=? AND revoked IS NULL AND expires>?').all(m,now()))q('INSERT OR IGNORE INTO jobs(id,note,device,due) VALUES(?,?,?,?)').run(randomUUID(),id,d.id,now());}
  async function route(req,res){
    if(req.headers.host!==site.host)throw err(403,'wrong_host');
    const u=new URL(req.url,origin),p=u.pathname,method=req.method;if(u.origin!==origin)throw err(403,'wrong_origin');
    const mutation=!['GET','HEAD'].includes(method);if(mutation&&req.headers.origin&&req.headers.origin!==origin)throw err(403,'wrong_origin');
    if(method==='GET'&&ICON_SIZES[p])return write(res,200,icon(ICON_SIZES[p]),{'Content-Type':'image/png'});
    if(method==='GET'&&p==='/icon.svg')return write(res,200,Buffer.from(iconSvg()),{'Content-Type':'image/svg+xml'});
    if(method==='GET'&&assets.has(p)){const f=assets.get(p);return write(res,200,readFileSync(resolve(web,f)),{'Content-Type':mime[f.split('.').pop()]});}
    if(method==='GET'&&p==='/healthz')return write(res,200,{ok:true});
    if(method==='GET'&&p==='/api/v1/config')return write(res,200,{vapidPublic});
    if(method==='POST'&&p==='/api/v1/enroll'){
      limit('enroll',20,15*60000);const {code,kind}=await json(req);if(kind==='pwa'&&req.headers.origin!==origin)throw err(403,'wrong_origin');
      const d=redeem(code,kind);return write(res,201,{id:d.id,member:d.member},{'Set-Cookie':cookie(d.token)});
    }
    if(method==='POST'&&p==='/api/v1/pair/challenge'){limit('pair-new:'+clientIp(req),5,15*60000);limit('pair-new',20,15*60000);return write(res,201,pairChallenge());}
    if(method==='POST'&&p==='/api/v1/pair/poll'){limit('pair-poll:'+clientIp(req),400,15*60000);const {id,secret:s}=await json(req);if(typeof id==='string')limit('pair-poll-id:'+id,300,6*60000);return write(res,200,pairPoll(id,s));}
    const d=auth(req),m=d.member;if(mutation&&d.kind==='pwa'&&req.headers.origin!==origin)throw err(403,'wrong_origin');
    if(d.kind==='watch')find.seen(d.id,req);else renew(req,res,d);
    if(p==='/api/v1/find')return find.parentRoute(method,d,m,()=>json(req),write,res);
    if(p.startsWith('/api/v1/find/'))return find.watchRoute(method,p,d,()=>json(req),write,res);
    if(p==='/api/v1/track'||p.startsWith('/api/v1/track/'))return track.route(method,p,d,m,u.searchParams,()=>json(req),write,res);
    if(p==='/api/v1/games')return games.route(method,d,m,()=>json(req),write,res);
    if(p==='/api/v1/occasions')return occasions.route(method,d,m,()=>json(req),write,res);
    if(p==='/api/v1/music'||p.startsWith('/api/v1/music/'))return music.route(method,p,d,req,()=>json(req),write,res);
    if(method==='GET'&&p==='/api/v1/me')return write(res,200,{id:d.id,member:m,label:label(m),recipients:allowed(m),expires:d.expires,push:!!q('SELECT 1 FROM subscriptions WHERE device=?').get(d.id)});
    if(method==='POST'&&p==='/api/v1/pair/authorize'){
      if(!parent(m)||d.kind!=='pwa')throw err(403,'parent_only');limit('pair-auth:'+d.id,10,15*60000);limit('pair-auth',30,15*60000);
      const {code}=await json(req),r=pairAuthorize(code);if(r.wrong)throw err(r.locked?423:403,r.locked?'pairing_locked':'invalid_code');return write(res,200,{ok:true});
    }
    if(method==='POST'&&p==='/api/v1/invites'){if(!parent(m))throw err(403,'parent_only');limit('invite:'+d.id,10,DAY);const {member}=await json(req);return write(res,201,{code:invite(member),expires:now()+15*60000});}
    if(p==='/api/v1/voice'){
      if(method==='GET')return write(res,200,voiceSettings.read(m));
      if(method==='PUT'){if(!parent(m))throw err(403,'parent_only');limit('voice:'+d.id,30,60000);const f=voiceSettings.write(await json(req));if(f)throw err(f.status,f.code);return write(res,200,voiceSettings.read(m));}
      throw err(405,'method_not_allowed');
    }
    if(p==='/api/v1/steps'){
      if(method==='GET')return write(res,200,stepGoals.read());
      if(method==='PUT'){if(!parent(m))throw err(403,'parent_only');limit('steps:'+d.id,30,60000);const f=stepGoals.write(await json(req));if(f)throw err(f.status,f.code);return write(res,200,stepGoals.read());}
      throw err(405,'method_not_allowed');
    }
    if(p.startsWith('/api/v1/friend-chats')){
      if(!parent(m))throw err(403,'parent_only');if(!friendChats)throw err(503,'friend_chats_unavailable');limit('chats:'+d.id,120,60000);
      let path,gm='GET';
      if(p==='/api/v1/friend-chats'&&method==='GET')path=u.searchParams.get('flagged')==='1'?'/v1/parent/flagged?limit=100':'/v1/parent/conversations?limit=100';
      else{const x=/^\/api\/v1\/friend-chats\/([0-9a-f-]{36})$/.exec(p);if(!x||method!=='DELETE')throw err(404,'not_found');path='/v1/parent/conversations/'+x[1];gm='DELETE';}
      let r;try{r=await friendChats(gm,path);}catch{throw err(502,'friend_chats_unavailable');}
      if(r.status===404&&gm==='DELETE')throw err(404,'not_found');if(r.status!==200)throw err(502,'friend_chats_unavailable');
      if(gm==='DELETE')return write(res,200,{ok:true});
      return write(res,200,{conversations:(r.body.conversations||[]).map(c=>({id:c.id,created:c.created,friend:c.friend,child:c.child,reply:c.reply,mood:c.mood,flagged:!!c.flagged,replaced:!!c.replaced,fallback:!!c.fallback,category:/^safety: [a-z ]{1,24}$/.test(c.category||'')?c.category:null})),retentionDays:r.body.retentionDays});
    }
    if(p==='/api/v1/friend-contact'){
      if(!parent(m))throw err(403,'parent_only');if(!friendChats)throw err(503,'friend_chats_unavailable');if(!['GET','PUT','DELETE'].includes(method))throw err(405,'method_not_allowed');limit('contact:'+d.id,30,60000);
      let body;if(method==='PUT'){const {name,number}=await json(req);if(typeof name!=='string'||typeof number!=='string')throw err(400,'invalid_contact');body={name,number};}
      let r;try{r=await friendChats(method,'/v1/parent/contact',body);}catch{throw err(502,'friend_chats_unavailable');}
      if(method==='PUT'&&r.status===400)throw err(400,'invalid_contact');if(r.status!==200)throw err(502,'friend_chats_unavailable');
      const c=r.body?.contact;return write(res,200,{contact:c?{name:c.name,number:c.number}:null});
    }
    if(p==='/api/v1/friend-facts'||p.startsWith('/api/v1/friend-facts/')){
      if(!parent(m))throw err(403,'parent_only');if(!friendChats)throw err(503,'friend_chats_unavailable');limit('facts:'+d.id,120,60000);
      const learn=p==='/api/v1/friend-facts/learn'&&method==='POST',id=p.slice('/api/v1/friend-facts'.length);if(!learn&&!(id?/^\/[0-9a-f-]{36}$/.test(id)&&['PUT','DELETE'].includes(method):['GET','DELETE'].includes(method)))throw err(404,'not_found');
      let body;if(method==='PUT'){const {text}=await json(req);if(typeof text!=='string')throw err(400,'bad_request');body={text};}
      if(learn)body={names:voiceSettings.read(m).names}; // so the child's own name is never kept as a fact
      let r;try{r=await friendChats(method,'/v1/parent/facts'+id,body);}catch{throw err(502,'friend_chats_unavailable');}
      if(id&&r.status===404)throw err(404,'not_found');if(method==='PUT'&&r.status===400)throw err(400,'private_fact');if(r.status!==200)throw err(502,'friend_chats_unavailable');
      const l=r.body?.learning,learning=l?{running:!!l.running,done:Number(l.done)||0,total:Number(l.total)||0,found:Number(l.found)||0,failed:!!l.failed}:null;
      if(learn)return write(res,200,{learning});
      if(method!=='GET')return write(res,200,{ok:true});
      return write(res,200,{facts:(r.body.facts||[]).map(f=>({id:f.id,created:f.created,text:f.text,category:f.category||'other',about:f.about||'child'})),learning});
    }
    if(method==='GET'&&p==='/api/v1/devices'){if(!parent(m))throw err(403,'parent_only');return write(res,200,{devices:q('SELECT id,member,kind,expires,created,revoked,EXISTS(SELECT 1 FROM subscriptions WHERE device=devices.id) AS push FROM devices ORDER BY created DESC').all()});}
    if(method==='DELETE'&&p==='/api/v1/session'){revoke(d.id);return write(res,200,{ok:true},{'Set-Cookie':cookie('',0)});}
    const dev=p.match(/^\/api\/v1\/devices\/([a-f0-9-]+)$/);
    if(method==='DELETE'&&dev){if(!parent(m))throw err(403,'parent_only');revoke(dev[1]);return write(res,200,{ok:true});}
    if(method==='POST'&&p==='/api/v1/devices/me/test-push'){limit('test:'+d.id,5,60000);const s=q('SELECT * FROM subscriptions WHERE device=?').get(d.id);if(!s)throw err(409,'push_not_configured');try{await deliver(s.kind,JSON.parse(open(s.encrypted,d.id).toString()),{id:randomUUID()});}catch{throw err(503,'push_unavailable');}return write(res,202,{ok:true});}
    if(p==='/api/v1/devices/me/push'){
      if(method==='DELETE'){q('DELETE FROM subscriptions WHERE device=?').run(d.id);return write(res,200,{ok:true});}
      if(method==='PUT'){const data=await json(req);let kind,sub,endpoint;
        if(d.kind==='watch'){kind='fcm';if(typeof data.token!=='string'||! /^[A-Za-z0-9_:-]{20,4096}$/.test(data.token))throw err(400,'invalid_token');sub={token:data.token};endpoint=data.token;}
        else{kind='web';sub=validateSubscription(data);endpoint=sub.endpoint;}
        tx(()=>{q('DELETE FROM subscriptions WHERE endpoint_hash=? AND device<>?').run(hash(endpoint),d.id);q('INSERT INTO subscriptions VALUES(?,?,?,?) ON CONFLICT(device) DO UPDATE SET kind=excluded.kind,endpoint_hash=excluded.endpoint_hash,encrypted=excluded.encrypted').run(d.id,kind,hash(endpoint),seal(Buffer.from(JSON.stringify(sub)),d.id));});return write(res,200,{ok:true});
      }
    }
    if(method==='GET'&&p==='/api/v1/messages'){
      const rows=q('SELECT id,sender,client_id,recipients,digest,created,expires,duration,deleted FROM notes WHERE audio IS NOT NULL AND deleted IS NULL AND expires>? ORDER BY created DESC,id DESC').all(now()).filter(n=>n.sender===m||JSON.parse(n.recipients).includes(m));
      if(rows.length>1000)throw err(507,'inbox_capacity');return write(res,200,{messages:rows.map(n=>dto(n,m))});
    }
    if(method==='POST'&&p==='/api/v1/messages'){
      const clientId=req.headers['x-client-id'],raw=req.headers['x-recipients'],type=(req.headers['content-type']||'').split(';')[0].toLowerCase();
      if(!uuid.test(clientId||'')||typeof raw!=='string'||!['audio/mp4','audio/webm','audio/aac','audio/ogg','audio/wav'].includes(type))throw err(400,'invalid_metadata');
      const ids=raw.split(',').sort();if(!ids.length||new Set(ids).size!==ids.length||ids.some(x=>!allowed(m).includes(x)))throw err(403,'invalid_recipient');
      const bytes=await body(req,MAX),digest=hash(bytes),recipients=JSON.stringify(ids);
      const existing=()=>q('SELECT * FROM notes WHERE sender=? AND client_id=?').get(m,clientId);
      const duplicate=n=>{if(n.digest!==digest||n.recipients!==recipients)throw err(409,'idempotency_conflict');if(n.expires<=now()||n.deleted||!n.audio)throw err(410,'expired');return dto(n,m);};
      const prior=existing();if(prior)return write(res,200,duplicate(prior));
      limit('upload:'+d.id,120,DAY);
      if(q('SELECT COUNT(*) n FROM notes WHERE sender=? AND created>?').get(m,now()-DAY).n>=100)throw err(429,'daily_limit');
      if(q('SELECT COUNT(*) n FROM notes WHERE audio IS NOT NULL').get().n>=1000)throw err(507,'inbox_capacity');
      const a=await normalize(bytes,type);if(!a||!Buffer.isBuffer(a.bytes)||a.bytes.length>512*1024||!Number.isFinite(a.durationMs)||a.durationMs<300||a.durationMs>32000)throw err(422,'invalid_audio');
      const result=tx(()=>{if(!q('SELECT 1 FROM devices WHERE id=? AND revoked IS NULL AND expires>?').get(d.id,now()))throw err(401,'unauthorized');const again=existing();if(again)return {status:200,note:duplicate(again)};
        const totals=q('SELECT COUNT(*) n,COALESCE(SUM(length(audio)),0) bytes FROM notes WHERE audio IS NOT NULL').get();
        if(totals.n>=1000||totals.bytes+a.bytes.length>100*1024*1024)throw err(507,'inbox_capacity');
        if(q('SELECT COUNT(*) n FROM notes WHERE sender=? AND created>?').get(m,now()-DAY).n>=100)throw err(429,'daily_limit');
        const n={id:randomUUID(),sender:m,client_id:clientId,recipients,digest,created:now(),expires:now()+30*DAY,duration:a.durationMs};q('INSERT INTO notes VALUES(?,?,?,?,?,?,?,?,?,NULL)').run(n.id,m,clientId,recipients,digest,n.created,n.expires,n.duration,seal(a.bytes,aad(n)));
        for(const id of ids)q('INSERT INTO receipts(note,recipient) VALUES(?,?)').run(n.id,id);pushJobs(n.id,ids);return {status:201,note:dto(n,m)};});
      write(res,result.status,result.note);if(autoWorker)void drain().catch(()=>{});return;
    }
    const note=p.match(/^\/api\/v1\/messages\/([a-f0-9-]+)(?:\/(audio|receipt))?$/);
    if(note){
      const n=visible(note[1],m);
      if(method==='GET'&&note[2]==='audio'){
        const bytes=open(n.audio,aad(n)),range=req.headers.range;
        if(range){const a=/^bytes=(\d+)-(\d*)$/.exec(range);if(!a)return write(res,416,{error:'invalid_range'},{'Content-Range':'bytes */'+bytes.length});const start=Number(a[1]),end=a[2]?Math.min(Number(a[2]),bytes.length-1):bytes.length-1;if(start>end||start>=bytes.length)return write(res,416,{error:'invalid_range'},{'Content-Range':'bytes */'+bytes.length});return write(res,206,bytes.subarray(start,end+1),{'Content-Type':'audio/mp4','Accept-Ranges':'bytes','Content-Range':'bytes '+start+'-'+end+'/'+bytes.length});}
        return write(res,200,bytes,{'Content-Type':'audio/mp4','Accept-Ranges':'bytes'});
      }
      if(method==='PUT'&&note[2]==='receipt'){if(!JSON.parse(n.recipients).includes(m))throw err(403,'recipient_only');const {state}=await json(req);if(!['received','listened'].includes(state))throw err(400,'invalid_state');const t=now();if(state==='listened')q('UPDATE receipts SET received=COALESCE(received,?),listened=COALESCE(listened,?) WHERE note=? AND recipient=?').run(t,t,n.id,m);else q('UPDATE receipts SET received=COALESCE(received,?) WHERE note=? AND recipient=?').run(t,n.id,m);return write(res,200,dto(n,m));}
      if(method==='DELETE'&&!note[2]){if(n.sender!==m)throw err(403,'sender_only');tx(()=>{q('UPDATE notes SET audio=NULL,deleted=? WHERE id=?').run(now(),n.id);q('DELETE FROM jobs WHERE note=?').run(n.id);});if(m!=='child')find.tell({notes:true});return write(res,200,{ok:true});}
    }
    throw err(404,'not_found');
  }
  cleanup();
  const timer=autoWorker?setInterval(()=>{try{cleanup();for(const [k,a] of attempts)if(a.until<=now())attempts.delete(k);void drain().catch(()=>{});}catch{}},15000):null;
  timer?.unref();
  const server=createServer({requestTimeout:300000,headersTimeout:10000,maxHeaderSize:8192},(req,res)=>Promise.resolve().then(()=>route(req,res)).catch(e=>{if(!res.headersSent)write(res,e.status||500,{error:e.status?e.code:'internal_error'});else res.destroy();}));
  server.on('close',()=>{closed=true;clearInterval(timer);db.close();});
  return {server,invite,drain,cleanup,backupTo,reset,rotateKey};
}
