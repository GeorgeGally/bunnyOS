// Local developer pilot ONLY. No child recordings, public deployment or production credentials.
import { createServer } from 'node:http';
import { DatabaseSync } from 'node:sqlite';
import { createHash, createCipheriv, createDecipheriv, randomBytes, randomUUID, timingSafeEqual } from 'node:crypto';
import { readFileSync, mkdirSync, chmodSync } from 'node:fs';
import { resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const MEMBERS = ['child','parent-a','parent-b'];
const MAX_BYTES = 192044; // 6s of mono 16kHz PCM
const TTL = 24 * 3600 * 1000;
const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
const hash = x => createHash('sha256').update(x).digest();
const fail = (status, code) => Object.assign(new Error(code), {status,code});
const allowed = member => member === 'child' ? MEMBERS.slice(1) : ['child'];
const web = fileURLToPath(new URL('./web/', import.meta.url));
const assets = new Map([['/','index.html'],['/app.js','app.js'],['/style.css','style.css'],['/sw.js','sw.js'],['/manifest.webmanifest','manifest.webmanifest'],['/icon.svg','icon.svg']]);
const types = {'html':'text/html','js':'text/javascript','css':'text/css','webmanifest':'application/manifest+json','svg':'image/svg+xml'};
export function tone() {
  const n=16000, b=Buffer.alloc(44+n*2);
  b.write('RIFF',0); b.writeUInt32LE(b.length-8,4); b.write('WAVEfmt ',8);
  b.writeUInt32LE(16,16); b.writeUInt16LE(1,20); b.writeUInt16LE(1,22);
  b.writeUInt32LE(16000,24); b.writeUInt32LE(32000,28); b.writeUInt16LE(2,32); b.writeUInt16LE(16,34);
  b.write('data',36); b.writeUInt32LE(n*2,40);
  for(let i=0;i<n;i++) b.writeInt16LE(Math.round(3000*Math.sin(2*Math.PI*440*i/16000)),44+i*2);
  return b;
}
const fixture=tone(), fixtureHash=hash(fixture);
export function createPilot({dbPath=':memory:', key, tokens, origin='http://127.0.0.1:8787', clock=Date.now}={}) {
  if(!Buffer.isBuffer(key)||key.length!==32) throw new Error('32-byte pilot key required');
  if(!tokens||MEMBERS.some(m=>typeof tokens[m]!=='string'||! /^[a-f0-9]{64}$/.test(tokens[m]))||new Set(Object.values(tokens)).size!==3) throw new Error('three independent 32-byte hex tokens required');
  if(!/^http:\/\/(?:127\.0\.0\.1|localhost):\d+$/.test(origin)) throw new Error('pilot origin must be localhost HTTP');
  const credentials=Object.fromEntries(MEMBERS.map(m=>[m,hash(tokens[m])]));
  const sessions=new Map(); // intentionally restart-invalidated pilot sessions
  const db=new DatabaseSync(dbPath);
  db.exec('PRAGMA foreign_keys=ON; PRAGMA journal_mode=WAL; PRAGMA synchronous=FULL; PRAGMA busy_timeout=5000;');
  db.exec('CREATE TABLE IF NOT EXISTS notes(id TEXT PRIMARY KEY, sender TEXT NOT NULL, client_id TEXT NOT NULL, recipients TEXT NOT NULL, digest TEXT NOT NULL, created INTEGER NOT NULL, expires INTEGER NOT NULL, nonce BLOB, tag BLOB, ciphertext BLOB, UNIQUE(sender,client_id)); CREATE TABLE IF NOT EXISTS receipts(note TEXT REFERENCES notes(id), recipient TEXT, received INTEGER, listened INTEGER, PRIMARY KEY(note,recipient));');
  const stmt = sql=>db.prepare(sql);
  function tx(fn){db.exec('BEGIN IMMEDIATE');try{const result=fn();db.exec('COMMIT');return result;}catch(e){db.exec('ROLLBACK');throw e;}}
  function cleanup(){
    const now=clock();
    tx(()=>{stmt('UPDATE notes SET nonce=NULL,tag=NULL,ciphertext=NULL WHERE expires<=? AND ciphertext IS NOT NULL').run(now);
      stmt('DELETE FROM receipts WHERE note IN (SELECT id FROM notes WHERE expires<=?)').run(now-7*TTL);
      stmt('DELETE FROM notes WHERE expires<=?').run(now-7*TTL);});
    for(const [id,s] of sessions) if(s.expires<=now) sessions.delete(id);
  }
  function authenticate(token) {
    if(typeof token!=='string'||! /^[a-f0-9]{64}$/.test(token)) return null;
    const digest=hash(token);
    return MEMBERS.find(m=>timingSafeEqual(credentials[m],digest))||null;
  }
  function cookie(req){return (req.headers.cookie||'').split(';').map(x=>x.trim()).find(x=>x.startsWith('pilot_session='))?.slice(14);}
  function identity(req){
    const auth=req.headers.authorization;
    if(auth) {const member=authenticate(auth.startsWith('Bearer ')?auth.slice(7):'');if(member)return member;throw fail(401,'unauthorized');}
    const session=sessions.get(cookie(req));if(!session||session.expires<=clock()) throw fail(401,'unauthorized');
    return session.member;
  }
  function write(res,status,data,headers={}) {
    const body=Buffer.isBuffer(data)?data:Buffer.from(JSON.stringify(data));
    res.writeHead(status,{'Content-Type':'application/json','Cache-Control':'no-store','X-Content-Type-Options':'nosniff','Referrer-Policy':'no-referrer','Content-Security-Policy':"default-src 'self'; media-src 'self' blob:; object-src 'none'; base-uri 'none'; frame-ancestors 'none'; form-action 'self'",'Content-Length':body.length,...headers});res.end(body);
  }
  async function body(req,limit){
    const chunks=[];let total=0;
    if(Number(req.headers['content-length']||0)>limit)throw fail(413,'too_large');
    for await(const c of req){total+=c.length;if(total>limit)throw fail(413,'too_large');chunks.push(c);}
    return Buffer.concat(chunks);
  }
  async function json(req){try{return JSON.parse((await body(req,4096)).toString());}catch(e){if(e.status)throw e;throw fail(400,'invalid_json');}}
  function visible(id,member){
    const row=stmt('SELECT * FROM notes WHERE id=? AND expires>? AND ciphertext IS NOT NULL').get(id,clock());
    if(!row||!(row.sender===member||JSON.parse(row.recipients).includes(member)))throw fail(404,'not_found');return row;
  }
  function dto(row,member){
    return {id:row.id,clientId:row.client_id,sender:row.sender,recipients:JSON.parse(row.recipients),created:row.created,expires:row.expires,durationMs:1000,
      receipts:stmt('SELECT recipient,received,listened FROM receipts WHERE note=? ORDER BY recipient').all(row.id).filter(x=>row.sender===member||x.recipient===member)};
  }
  function aad(row){return Buffer.from(JSON.stringify([row.id,row.sender,row.client_id,row.recipients,row.digest]));}
  async function route(req,res){
    if(req.headers.host!==new URL(origin).host)throw fail(403,'wrong_host');
    const u=new URL(req.url,origin);if(u.origin!==origin)throw fail(403,'wrong_origin');
    const path=u.pathname,method=req.method;
    if(!['GET','HEAD'].includes(method) && req.headers.origin && req.headers.origin!==origin)throw fail(403,'wrong_origin');
    if(method==='GET'&&assets.has(path)){
      const file=assets.get(path);return write(res,200,readFileSync(resolve(web,file)),{'Content-Type':types[file.split('.').pop()]});
    }
    if(method==='GET'&&path==='/healthz')return write(res,200,{mode:'synthetic-local-only'});
    if(method==='POST'&&path==='/pilot/v1/login'){
      if(req.headers.origin!==origin)throw fail(403,'wrong_origin');
      const {token}=await json(req);const member=authenticate(token);if(!member||member==='child')throw fail(401,'unauthorized');
      if(sessions.size>=100)throw fail(429,'session_limit');
      sessions.delete(cookie(req));const id=randomBytes(32).toString('hex');
      sessions.set(id,{member,expires:clock()+TTL});
      return write(res,200,{member,recipients:allowed(member)},{'Set-Cookie':'pilot_session='+id+'; HttpOnly; SameSite=Strict; Path=/pilot/v1; Max-Age=86400'});
    }
    const member=identity(req);
    if(!['GET','HEAD'].includes(method)&&!req.headers.authorization&&req.headers.origin!==origin)throw fail(403,'wrong_origin');
    if(method==='POST'&&path==='/pilot/v1/logout'){sessions.delete(cookie(req));return write(res,200,{ok:true},{'Set-Cookie':'pilot_session=; HttpOnly; SameSite=Strict; Path=/pilot/v1; Max-Age=0'});}
    if(method==='GET'&&path==='/pilot/v1/me')return write(res,200,{member,recipients:allowed(member)});
    if(method==='GET'&&path==='/pilot/v1/fixture')return write(res,200,fixture,{'Content-Type':'audio/wav'});
    if(method==='GET'&&path==='/pilot/v1/messages'){
      const rows=stmt('SELECT * FROM notes WHERE expires>? AND ciphertext IS NOT NULL ORDER BY created DESC,id DESC LIMIT 3001').all(clock());
      if(rows.length>3000)throw fail(507,'pilot_capacity');
      const messages=rows.filter(x=>x.sender===member||JSON.parse(x.recipients).includes(member));
      if(messages.length>1000)throw fail(507,'pilot_capacity');
      return write(res,200,{messages:messages.map(x=>dto(x,member))});
    }
    if(method==='POST'&&path==='/pilot/v1/messages'){
      const clientId=req.headers['x-client-id'], raw=req.headers['x-recipients'];
      if(!uuid.test(clientId||'')||typeof raw!=='string'||req.headers['content-type']!=='audio/wav')throw fail(400,'invalid_metadata');
      const ids=raw.split(',').sort();if(!ids.length||new Set(ids).size!==ids.length||ids.some(x=>!allowed(member).includes(x)))throw fail(403,'invalid_recipient');
      const bytes=await body(req,MAX_BYTES), digest=hash(bytes);
      // Hard gate: accept exactly the generated fixture, not arbitrary/real recordings.
      if(bytes.length!==fixture.length||!timingSafeEqual(digest,fixtureHash))throw fail(422,'synthetic_fixture_only');
      const recipients=JSON.stringify(ids), hex=digest.toString('hex');
      const result=tx(()=>{
        const existing=stmt('SELECT * FROM notes WHERE sender=? AND client_id=?').get(member,clientId);
        if(existing){if(existing.digest!==hex||existing.recipients!==recipients)throw fail(409,'idempotency_conflict');if(existing.expires<=clock())throw fail(410,'expired');return {status:200,note:dto(existing,member)};}
        if(stmt('SELECT COUNT(*) n FROM notes WHERE sender=? AND created>?').get(member,clock()-TTL).n>=100)throw fail(429,'daily_limit');
        if(stmt('SELECT COUNT(*) n FROM notes WHERE ciphertext IS NOT NULL').get().n>=1000)throw fail(507,'pilot_capacity');
        const row={id:randomUUID(),sender:member,client_id:clientId,recipients,digest:hex,created:clock(),expires:clock()+TTL};
        const nonce=randomBytes(12), cipher=createCipheriv('aes-256-gcm',key,nonce);cipher.setAAD(aad(row));
        const ciphertext=Buffer.concat([cipher.update(bytes),cipher.final()]);
        stmt('INSERT INTO notes VALUES(?,?,?,?,?,?,?,?,?,?)').run(row.id,row.sender,row.client_id,row.recipients,row.digest,row.created,row.expires,nonce,cipher.getAuthTag(),ciphertext);
        for(const id of ids)stmt('INSERT INTO receipts(note,recipient) VALUES(?,?)').run(row.id,id);
        return {status:201,note:dto(row,member)};
      });return write(res,result.status,result.note);
    }
    const match=path.match(/^\/pilot\/v1\/messages\/([a-f0-9-]+)\/(audio|receipt)$/);
    if(match){
      const row=visible(match[1],member);
      if(method==='GET'&&match[2]==='audio'){
        const decipher=createDecipheriv('aes-256-gcm',key,row.nonce);decipher.setAAD(aad(row));decipher.setAuthTag(row.tag);
        return write(res,200,Buffer.concat([decipher.update(row.ciphertext),decipher.final()]),{'Content-Type':'audio/wav'});
      }
      if(method==='PUT'&&match[2]==='receipt'){
        if(!JSON.parse(row.recipients).includes(member))throw fail(403,'recipient_only');
        const {state}=await json(req);if(!['received','listened'].includes(state))throw fail(400,'invalid_state');
        const now=clock();
        if(state==='listened')stmt('UPDATE receipts SET received=COALESCE(received,?),listened=COALESCE(listened,?) WHERE note=? AND recipient=?').run(now,now,row.id,member);
        else stmt('UPDATE receipts SET received=COALESCE(received,?) WHERE note=? AND recipient=?').run(now,row.id,member);
        return write(res,200,dto(row,member));
      }
    }
    throw fail(404,'not_found');
  }
  const server=createServer({requestTimeout:10000,headersTimeout:5000,maxHeaderSize:8192},(req,res)=>{
    Promise.resolve().then(()=>{cleanup();return route(req,res);}).catch(e=>{if(!res.headersSent)write(res,e.status||500,{error:e.code&&e.status?e.code:'internal_error'});else res.destroy();});
  });
  server.on('close',()=>db.close());return server;
}
if(process.argv[1]&&resolve(process.argv[1])===fileURLToPath(import.meta.url)){
  if(process.env.BUNNY_PILOT!=='synthetic')throw new Error('Set BUNNY_PILOT=synthetic; local synthetic only');
  const port=Number(process.env.PORT||8787);if(!Number.isInteger(port)||port<1024||port>65535)throw new Error('invalid port');
  const dir=resolve(process.env.PILOT_DATA||'./.pilot-data');mkdirSync(dir,{recursive:true,mode:0o700});chmodSync(dir,0o700);
  const server=createPilot({dbPath:resolve(dir,'pilot.sqlite'),key:Buffer.from(process.env.PILOT_KEY||'','hex'),tokens:{child:process.env.PILOT_CHILD,'parent-a':process.env.PILOT_PARENT_A,'parent-b':process.env.PILOT_PARENT_B},origin:'http://127.0.0.1:'+port});
  server.listen(port,'127.0.0.1',()=>console.log('Synthetic BunnyTalk pilot listening on loopback only'));
}
