// Find my watch. A parent rings one paired watch; the watch fetches the ring itself with its own token, rings until a tap,
// a parent's Stop or two minutes, and reports how it ended, its battery and, while its ring screen is up, where it is.
// A parent can also locate it: the watch takes one position fix without ringing and reports that.
// Only the latest location is kept here, sealed with the database key, for seven days. This server sends it to nobody but the parents.
// The trail, when a parent switched tracking on, is in track.mjs.
import {randomUUID} from 'node:crypto';
export const RING_MS=2*60000, EXPIRE_MS=10*60000, LOCATION_MS=7*86400000, KEEP_MS=30*86400000, SEEN_EVERY_MS=30000;
// A locate is for now: not fetched within two minutes it expires, and once fetched the watch has a minute (its fix takes up to 30 s).
export const LOCATE_MS=2*60000, FIX_MS=60000;
const DAY=86400000;
const LIVE="('sent','ringing','locating')", ENDED=['found','located','stopped','timeout','expired','failed'], REASONS=['off','permission','no_fix'];
const uuid=/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
const num=(x,lo,hi)=>typeof x==='number'&&Number.isFinite(x)&&x>=lo&&x<=hi;

/** Battery header sent by the watch on every request: "73", or "73+" while charging. Null when absent or malformed. */
export function parseBattery(h){const m=/^(\d{1,3})(\+?)$/.exec(String(h||''));if(!m||Number(m[1])>100)return null;return {battery:Number(m[1]),charging:m[2]==='+'};}

/** A location from the watch, or null when it is not one we accept. `at` must be within the last day and not in the future. */
export function cleanLocation(l,now){
  if(!l||typeof l!=='object')return null;
  if(!num(l.lat,-90,90)||!num(l.lon,-180,180)||!num(l.accuracy,0,100000)||!num(l.at,now-DAY,now+60000))return null;
  return {lat:Math.round(l.lat*1e6)/1e6,lon:Math.round(l.lon*1e6)/1e6,accuracy:Math.round(l.accuracy),at:Math.min(l.at,now)};
}

export function createFind({db,q,tx,seal,open,now,err,limit,deliver,label}){
  db.exec('CREATE TABLE IF NOT EXISTS finds(id TEXT PRIMARY KEY,device TEXT NOT NULL,requested_by TEXT NOT NULL,created INTEGER NOT NULL,ringing INTEGER,state TEXT NOT NULL,ended INTEGER,ended_by TEXT); CREATE INDEX IF NOT EXISTS finds_device ON finds(device,created); CREATE TABLE IF NOT EXISTS watch_status(device TEXT PRIMARY KEY,last_seen INTEGER,battery INTEGER,charging INTEGER,location BLOB,location_at INTEGER,location_off INTEGER);');
  const columns=new Set(db.prepare('PRAGMA table_info(finds)').all().map(c=>c.name));
  if(!columns.has('kind'))db.exec("ALTER TABLE finds ADD COLUMN kind TEXT NOT NULL DEFAULT 'ring'");
  if(!columns.has('reason'))db.exec('ALTER TABLE finds ADD COLUMN reason TEXT');
  const aad=device=>'find-location:'+device;
  /** Ends rings and locates that nobody answered: never fetched in time, or started and never finished. `ringing` is when the watch started. */
  function settle(){
    const t=now();
    q("UPDATE finds SET state='expired',ended=? WHERE state='sent' AND created<=CASE kind WHEN 'locate' THEN ? ELSE ? END").run(t,t-LOCATE_MS,t-EXPIRE_MS);
    q("UPDATE finds SET state='timeout',ended=? WHERE state='locating' AND ringing<=?").run(t,t-FIX_MS);
    q("UPDATE finds SET state='timeout',ended=? WHERE state='ringing' AND ringing<=?").run(t,t-RING_MS-30000);
  }
  const active=(device,kind='ring')=>{settle();return q('SELECT * FROM finds WHERE device=? AND kind=? AND state IN '+LIVE+' ORDER BY created DESC').get(device,kind);};
  const watches=()=>q("SELECT id,created FROM devices WHERE kind='watch' AND revoked IS NULL AND expires>? ORDER BY created DESC").all(now());
  const view=f=>!f?null:{id:f.id,kind:f.kind,by:f.requested_by,byLabel:label(f.requested_by),created:f.created,ringing:f.ringing,state:f.state,reason:f.reason,ended:f.ended,endedBy:f.ended_by,endedByLabel:f.ended_by?label(f.ended_by):null};

  /** Stamps the watch as seen (at most every 30 s) and keeps the battery it reported. */
  function seen(device,req){
    const b=parseBattery(req.headers['x-bunny-battery']),t=now(),row=q('SELECT last_seen,battery,charging FROM watch_status WHERE device=?').get(device);
    if(row&&row.last_seen>t-SEEN_EVERY_MS&&(!b||(b.battery===row.battery&&+b.charging===row.charging)))return;
    q('INSERT INTO watch_status(device,last_seen,battery,charging) VALUES(?,?,?,?) ON CONFLICT(device) DO UPDATE SET last_seen=excluded.last_seen,battery=COALESCE(excluded.battery,battery),charging=COALESCE(excluded.charging,charging)').run(device,t,b?b.battery:null,b?+b.charging:null);
  }

  async function push(device,data){
    const s=q('SELECT * FROM subscriptions WHERE device=?').get(device);if(!s)return false;
    let sub;try{sub=JSON.parse(open(s.encrypted,device).toString());}catch{return false;}
    for(let i=0;i<3;i++){try{await deliver(s.kind,sub,data);return true;}catch(e){if(e.permanent){q('DELETE FROM subscriptions WHERE device=? AND encrypted=?').run(device,s.encrypted);return false;}await new Promise(r=>setTimeout(r,1000*(i+1)));}}
    return false;
  }

  /** Sends [data] to every paired watch, without waiting for it to arrive. */
  function tell(data){for(const w of watches())void push(w.id,data).catch(()=>{});}

  function status(device){
    const s=q('SELECT * FROM watch_status WHERE device=?').get(device.id);let location=null;
    if(s?.location&&s.location_at>now()-LOCATION_MS){try{location=JSON.parse(open(s.location,aad(device.id)).toString());}catch{location=null;}}
    return {id:device.id,paired:device.created,lastSeen:s?.last_seen??null,battery:s?.battery??null,charging:s?.charging==null?null:!!s.charging,location,locationOff:!!s?.location_off,
      active:view(active(device.id)),locating:view(active(device.id,'locate')),recent:q('SELECT * FROM finds WHERE device=? ORDER BY created DESC LIMIT 10').all(device.id).map(view)};
  }

  /** Parent: GET find, POST find {action, device?}. Returns true when it answered. */
  async function parentRoute(method,d,m,body,write,res){
    if(m==='child'||d.kind!=='pwa')throw err(403,'parent_only');
    if(method==='GET')return write(res,200,{watches:watches().map(status)});
    if(method!=='POST')throw err(405,'method_not_allowed');
    const {action,device:want}=await body();
    if(!['ring','stop','locate'].includes(action)||(want!=null&&(typeof want!=='string'||!uuid.test(want))))throw err(400,'invalid_find');
    const all=watches(),device=want?all.find(w=>w.id===want):all[0];if(!device)throw err(409,'no_watch');
    if(action!=='stop'){
      const kind=action,key=kind==='ring'?'find':'locate';
      limit(key+':'+d.id,10,10*60000);limit(key,30,60*60000);
      const result=tx(()=>{const live=active(device.id,kind);if(live)return {find:live,fresh:false};
        const f={id:randomUUID(),kind,reason:null,device:device.id,requested_by:m,created:now(),ringing:null,state:'sent',ended:null,ended_by:null};
        q('INSERT INTO finds(id,kind,device,requested_by,created,state) VALUES(?,?,?,?,?,?)').run(f.id,kind,f.device,m,f.created,'sent');return {find:f,fresh:true};});
      const sent=await push(device.id,kind==='ring'?{find:result.find.id}:{find:result.find.id,ttl:LOCATE_MS});
      return write(res,result.fresh?201:200,{find:view(result.find),pushed:sent});
    }
    limit('find-stop:'+d.id,30,10*60000);
    const f=tx(()=>{const live=active(device.id);if(!live)return null;q("UPDATE finds SET state='stopped',ended=?,ended_by=? WHERE id=?").run(now(),m,live.id);return q('SELECT * FROM finds WHERE id=?').get(live.id);});
    if(f)void push(device.id,{find:f.id,stop:true}).catch(()=>{});
    return write(res,200,{find:view(f)});
  }

  /** Watch: GET find/pending, POST find/:id/report. */
  async function watchRoute(method,p,d,body,write,res){
    if(d.kind!=='watch')throw err(403,'watch_only');
    if(method==='GET'&&p==='/api/v1/find/pending'){
      // A locate has its own field: a watch app from before Locate reads only `find`, so it can never mistake one for a ring.
      const brief=f=>f?{id:f.id,by:f.requested_by,byLabel:label(f.requested_by),created:f.created,state:f.state}:null;
      return write(res,200,{find:brief(active(d.id)),locate:brief(active(d.id,'locate'))});
    }
    const r=/^\/api\/v1\/find\/([0-9a-f-]{36})\/report$/.exec(p);
    if(method!=='POST'||!r)throw err(404,'not_found');
    limit('find-report:'+d.id,120,10*60000);
    const data=await body(),state=data?.state,t=now();
    if(!['ringing','found','timeout','failed','location','locating'].includes(state))throw err(400,'invalid_report');
    const location=data.location==null?null:cleanLocation(data.location,t);if(data.location!=null&&!location)throw err(400,'invalid_location');
    const b=data.battery==null?null:(num(data.battery,0,100)?Math.round(data.battery):undefined);if(b===undefined)throw err(400,'invalid_battery');
    if(data.reason!=null&&!REASONS.includes(data.reason))throw err(400,'invalid_report');
    const answer=tx(()=>{
      settle();
      const f=q('SELECT * FROM finds WHERE id=? AND device=?').get(r[1],d.id);if(!f)throw err(404,'not_found');
      const locate=f.kind==='locate',over=ENDED.includes(f.state);
      if(locate?!['locating','location','failed'].includes(state)||(state==='location'&&!location):state==='locating')throw err(400,'invalid_report');
      if(locate&&!over){
        if(state==='locating')q("UPDATE finds SET state='locating',ringing=COALESCE(ringing,?) WHERE id=?").run(t,f.id);
        else q('UPDATE finds SET state=?,reason=?,ended=? WHERE id=?').run(state==='location'?'located':'failed',state==='failed'?data.reason??'no_fix':null,t,f.id);
      }
      if(state==='ringing'&&f.state==='sent')q("UPDATE finds SET state='ringing',ringing=? WHERE id=?").run(t,f.id);
      if(!locate&&['found','timeout','failed'].includes(state)&&!over)q('UPDATE finds SET state=?,ended=?,ended_by=? WHERE id=?').run(state,t,state==='found'?'child':null,f.id);
      q('INSERT INTO watch_status(device,last_seen) VALUES(?,?) ON CONFLICT(device) DO UPDATE SET last_seen=excluded.last_seen').run(d.id,t);
      if(b!=null)q('UPDATE watch_status SET battery=?,charging=? WHERE device=?').run(b,data.charging===true?1:0,d.id);
      // A locate that already ended stores nothing, and an older fix never replaces a newer one.
      if(location&&!(locate&&over))q('UPDATE watch_status SET location=?,location_at=?,location_off=0 WHERE device=? AND (location_at IS NULL OR location_at<=?)').run(seal(Buffer.from(JSON.stringify(location)),aad(d.id)),location.at,d.id,location.at);
      else if(data.locationOff===true||data.reason==='off')q('UPDATE watch_status SET location_off=1 WHERE device=?').run(d.id);
      return q('SELECT state FROM finds WHERE id=?').get(f.id).state;
    });
    // The answer tells the watch whether to keep ringing: anything but sent/ringing means stop.
    return write(res,200,{state:answer,ring:['sent','ringing'].includes(answer)&&q('SELECT kind FROM finds WHERE id=?').get(r[1]).kind==='ring'});
  }

  /** A newer position from the trail also becomes the one on the map. Within the caller's transaction. */
  function place(device,l){q('INSERT INTO watch_status(device,location,location_at,location_off) VALUES(?,?,?,0) ON CONFLICT(device) DO UPDATE SET location=excluded.location,location_at=excluded.location_at,location_off=0 WHERE watch_status.location_at IS NULL OR watch_status.location_at<=excluded.location_at').run(device,seal(Buffer.from(JSON.stringify(l)),aad(device)),l.at);}
  /** Clearing the location history takes the last known place with it. */
  function forget(){q('UPDATE watch_status SET location=NULL,location_at=NULL').run();}
  function cleanup(){
    const t=now();settle();
    q('DELETE FROM finds WHERE created<=?').run(t-KEEP_MS);
    q('UPDATE watch_status SET location=NULL,location_at=NULL WHERE location_at<=?').run(t-LOCATION_MS);
    q('DELETE FROM finds WHERE device IN (SELECT id FROM devices WHERE revoked IS NOT NULL OR expires<=?)').run(t);
    q('DELETE FROM watch_status WHERE device NOT IN (SELECT id FROM devices WHERE revoked IS NULL AND expires>?)').run(t);
  }
  function revoke(device){q('DELETE FROM finds WHERE device=?').run(device);q('DELETE FROM watch_status WHERE device=?').run(device);}
  function reset(){db.exec('DELETE FROM finds; DELETE FROM watch_status;');}
  function rekey(next){for(const s of q('SELECT device,location FROM watch_status WHERE location IS NOT NULL').all())q('UPDATE watch_status SET location=? WHERE device=?').run(seal(open(s.location,aad(s.device)),aad(s.device),next),s.device);}
  return {seen,tell,place,forget,parentRoute,watchRoute,cleanup,revoke,reset,rekey};
}
