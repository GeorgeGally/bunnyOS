// Special days on the watch. A parent may enter the child's birthday (day, month and, if they like, the year) and may turn the
// special touches off. The watch reads both with its own token and works out every day by its own date. The birthday is kept
// encrypted and is never logged, pushed or sent anywhere else.
export const OCCASIONS_KEY='occasions', MIN_YEAR=1900;
const AAD='occasions', DAYS=[31,29,31,30,31,30,31,31,30,31,30,31];
const isObject=x=>!!x&&typeof x==='object'&&!Array.isArray(x);

/** {day,month,year}: a real day of the year (the 29th of February counts) and a year that is not in the future, or null for no year. Null clears; undefined is not acceptable. */
export function cleanBirthday(b,thisYear){
  if(b===null)return null;
  if(!isObject(b)||!Number.isInteger(b.month)||b.month<1||b.month>12||!Number.isInteger(b.day)||b.day<1||b.day>DAYS[b.month-1])return undefined;
  const year=b.year??null;
  if(year!==null&&(!Number.isInteger(year)||year<MIN_YEAR||year>thisYear))return undefined;
  // a year is given: the day has to exist in it
  if(year!==null&&b.month===2&&b.day===29&&new Date(Date.UTC(year,1,29)).getUTCMonth()!==1)return undefined;
  return {day:b.day,month:b.month,year};
}

/** tell: pushes a note to every paired watch, so a change arrives before its next sync. The note says only that something changed. */
export function createOccasions({q,seal,open,now,err,limit,tell}){
  const put=(s,k)=>q('INSERT INTO meta VALUES(?,?) ON CONFLICT(k) DO UPDATE SET v=excluded.v').run(OCCASIONS_KEY,seal(Buffer.from(JSON.stringify(s)),AAD,k));
  function load(){
    const r=q('SELECT v FROM meta WHERE k=?').get(OCCASIONS_KEY);let s={};
    if(r)try{s=JSON.parse(open(r.v,AAD).toString());}catch{}
    return {enabled:typeof s.enabled==='boolean'?s.enabled:true,birthday:cleanBirthday(s.birthday??null,new Date(now()).getUTCFullYear()+1)??null};
  }
  /** body: any of enabled and birthday. */
  function change(body){
    const s=load(),has=k=>isObject(body)&&k in body;
    if(!has('enabled')&&!has('birthday'))throw err(400,'invalid_occasions');
    if(has('enabled')){if(typeof body.enabled!=='boolean')throw err(400,'invalid_occasions');s.enabled=body.enabled;}
    // the year turns over a little earlier east of the server
    if(has('birthday')&&(s.birthday=cleanBirthday(body.birthday,new Date(now()+86400000).getUTCFullYear()))===undefined)throw err(400,'invalid_birthday');
    put(s);return s;
  }
  async function route(method,d,m,body,write,res){
    if(method==='GET')return write(res,200,load());
    if(method!=='PUT')throw err(405,'method_not_allowed');
    if(m==='child'||d.kind!=='pwa')throw err(403,'parent_only');
    limit('occasions:'+d.id,30,60000);
    const s=change(await body());tell({occasions:true});
    return write(res,200,s);
  }
  function rekey(next){const r=q('SELECT v FROM meta WHERE k=?').get(OCCASIONS_KEY);if(r)put(JSON.parse(open(r.v,AAD).toString()),next);}
  return {route,rekey};
}
