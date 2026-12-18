// Where the child's watch has been, for the parents and nobody else. Off until a parent switches it on. While it is on, the watch
// records a position every few minutes, also without a connection, and sends what it recorded when it is next online.
// Every position is sealed with the database key and deleted after 14 days, or when a parent clears the history. Off means off:
// nothing that arrives while tracking is off is stored, and nothing recorded before the last clear comes back.
// A watch that missed the switch going off may still send what it recorded meanwhile: that is dropped too.
// Positions are never written to a log, an error or a push.
export const TRACK_KEY='track_settings', KEEP_MS=14*86400000, QUEUE_MS=3*86400000, OFFLINE_MS=20*60000, BATCH=50, MAX_POINTS=25000;
const DAY=86400000, STATES=['moving','still','not_worn','low_battery','permission','location_off','no_fix'];
const uuid=/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
const num=(x,lo,hi)=>typeof x==='number'&&Number.isFinite(x)&&x>=lo&&x<=hi;
const isObject=x=>!!x&&typeof x==='object'&&!Array.isArray(x);

/** One recorded position, or null when it is not one we accept: older than the watch keeps (with an hour to spare) or from the future. */
export function cleanPoint(p,now){
  if(!isObject(p)||!num(p.lat,-90,90)||!num(p.lon,-180,180)||!num(p.accuracy,0,100000)||!num(p.at,now-QUEUE_MS-3600000,now+60000))return null;
  return {lat:Math.round(p.lat*1e6)/1e6,lon:Math.round(p.lon*1e6)/1e6,accuracy:Math.round(p.accuracy),at:Math.min(Math.round(p.at),now)};
}

/** tell: a push to every paired watch that says only "ask again". place: the newest position, for the Find page's map. forget: clears that. */
export function createTrack({db,q,tx,seal,open,now,err,limit,tell,label,place,forget}){
  db.exec('CREATE TABLE IF NOT EXISTS trail(device TEXT NOT NULL,at INTEGER NOT NULL,point BLOB NOT NULL,PRIMARY KEY(device,at)) WITHOUT ROWID; CREATE INDEX IF NOT EXISTS trail_at ON trail(at); CREATE TABLE IF NOT EXISTS track_status(device TEXT PRIMARY KEY,state TEXT NOT NULL,at INTEGER NOT NULL);');
  const aad=(device,at)=>'trail:'+device+':'+at;
  function load(){
    const r=q('SELECT v FROM meta WHERE k=?').get(TRACK_KEY);let s={};
    if(r)try{s=JSON.parse(Buffer.from(r.v).toString());}catch{}
    return {enabled:s.enabled===true,precise:s.precise===true,by:typeof s.by==='string'?s.by:null,since:Number.isSafeInteger(s.since)?s.since:null,cleared:Number.isSafeInteger(s.cleared)?s.cleared:0};
  }
  const save=s=>q('INSERT INTO meta VALUES(?,?) ON CONFLICT(k) DO UPDATE SET v=excluded.v').run(TRACK_KEY,Buffer.from(JSON.stringify(s)));
  const forWatch=({enabled,precise,since})=>({enabled,precise:enabled&&precise,since:enabled?since:null});
  const watches=()=>q("SELECT id FROM devices WHERE kind='watch' AND revoked IS NULL AND expires>? ORDER BY created DESC").all(now());
  function view(){
    const s=load();
    return {enabled:s.enabled,precise:s.precise,byLabel:s.by?label(s.by):null,since:s.since,offlineAfterMs:OFFLINE_MS,history:!!q('SELECT 1 FROM trail WHERE at>? LIMIT 1').get(now()-KEEP_MS),keepDays:KEEP_MS/DAY,
      watches:watches().map(w=>{const r=q('SELECT state,at FROM track_status WHERE device=?').get(w.id);return {id:w.id,state:s.enabled&&r?r.state:null,stateAt:s.enabled&&r?r.at:null};})};
  }

  /** Parent: GET track, PUT track {enabled?, precise?}, DELETE track (clear the history), GET track/trail?from&to[&device]. */
  async function parentRoute(method,p,d,m,search,body,write,res){
    if(m==='child'||d.kind!=='pwa')throw err(403,'parent_only');
    if(p==='/api/v1/track/trail'){
      if(method!=='GET')throw err(405,'method_not_allowed');
      limit('trail:'+d.id,240,10*60000);
      const from=Number(search.get('from')),to=Number(search.get('to')),want=search.get('device');
      // A parent asks for one day by their own clock; the longest is 25 hours, when the clocks go back.
      if(!search.get('from')||!Number.isSafeInteger(from)||!Number.isSafeInteger(to)||to<=from||to-from>25*3600000||(want!==null&&!uuid.test(want)))throw err(400,'invalid_range');
      const all=watches(),device=want?all.find(w=>w.id===want):all[0];if(!device)return write(res,200,{points:[]});
      const points=[];
      for(const r of q('SELECT at,point FROM trail WHERE device=? AND at>=? AND at<? AND at>? ORDER BY at').all(device.id,from,to,now()-KEEP_MS))
        try{points.push({...JSON.parse(open(r.point,aad(device.id,r.at)).toString()),at:r.at});}catch{}
      return write(res,200,{points});
    }
    if(p!=='/api/v1/track')throw err(404,'not_found');
    if(method==='GET')return write(res,200,view());
    if(method==='PUT'){
      limit('track:'+d.id,60,10*60000);
      const b=await body(),has=k=>isObject(b)&&k in b;
      if(!['enabled','precise'].some(has)||['enabled','precise'].some(k=>has(k)&&typeof b[k]!=='boolean'))throw err(400,'invalid_track');
      tx(()=>{const s=load();
        if(has('enabled')&&b.enabled!==s.enabled){s.enabled=b.enabled;s.by=m;s.since=now();q('DELETE FROM track_status').run();}
        if(has('precise'))s.precise=b.precise;save(s);});
      tell({track:true});return write(res,200,view());
    }
    if(method==='DELETE'){
      limit('track-clear:'+d.id,10,10*60000);
      tx(()=>{const s=load();s.cleared=now();save(s);q('DELETE FROM trail').run();forget();});
      db.exec('PRAGMA wal_checkpoint(TRUNCATE)');
      return write(res,200,view());
    }
    throw err(405,'method_not_allowed');
  }

  /** Watch: GET track, POST track/points {state, points}. Sending the same points twice, after a lost answer, stores them once. */
  async function watchRoute(method,p,d,body,write,res){
    if(method==='GET'&&p==='/api/v1/track')return write(res,200,forWatch(load()));
    if(method!=='POST'||p!=='/api/v1/track/points')throw err(p==='/api/v1/track'?403:404,p==='/api/v1/track'?'parent_only':'not_found');
    // Three days offline is about 90 batches at the closest spacing.
    limit('track-points:'+d.id,240,10*60000);
    const b=await body(),t=now();
    if(!isObject(b)||!Array.isArray(b.points)||b.points.length>BATCH||!STATES.includes(b.state))throw err(400,'invalid_points');
    const s=load();
    // A position that makes no sense is left out, never the whole batch: the watch must not get stuck on one.
    const points=s.enabled?b.points.map(x=>cleanPoint(x,t)).filter(x=>x&&x.at>s.cleared&&x.at>s.since-60000):[];
    if(s.enabled)tx(()=>{
      for(const {at,...point} of points)q('INSERT OR IGNORE INTO trail(device,at,point) VALUES(?,?,?)').run(d.id,at,seal(Buffer.from(JSON.stringify(point)),aad(d.id,at)));
      const last=points.reduce((a,x)=>!a||x.at>a.at?x:a,null);if(last)place(d.id,last);
      q('INSERT INTO track_status VALUES(?,?,?) ON CONFLICT(device) DO UPDATE SET state=excluded.state,at=excluded.at').run(d.id,b.state,t);
      const extra=q('SELECT COUNT(*) n FROM trail WHERE device=?').get(d.id).n-MAX_POINTS;
      if(extra>0)q('DELETE FROM trail WHERE device=? AND at IN (SELECT at FROM trail WHERE device=? ORDER BY at LIMIT ?)').run(d.id,d.id,extra);
    });
    return write(res,200,{stored:points.length,...forWatch(s)});
  }
  function route(method,p,d,m,search,body,write,res){return d.kind==='watch'?watchRoute(method,p,d,body,write,res):parentRoute(method,p,d,m,search,body,write,res);}

  function cleanup(){
    q('DELETE FROM trail WHERE at<=?').run(now()-KEEP_MS);
    for(const t of ['trail','track_status'])q('DELETE FROM '+t+' WHERE device NOT IN (SELECT id FROM devices WHERE revoked IS NULL AND expires>?)').run(now());
  }
  function revoke(device){q('DELETE FROM trail WHERE device=?').run(device);q('DELETE FROM track_status WHERE device=?').run(device);}
  /** A new family starts with tracking off. */
  function reset(){db.exec('DELETE FROM trail; DELETE FROM track_status;');q('DELETE FROM meta WHERE k=?').run(TRACK_KEY);}
  function rekey(next){for(const r of q('SELECT device,at,point FROM trail').all())q('UPDATE trail SET point=? WHERE device=? AND at=?').run(seal(open(r.point,aad(r.device,r.at)),aad(r.device,r.at),next),r.device,r.at);}
  return {route,cleanup,revoke,reset,rekey};
}
