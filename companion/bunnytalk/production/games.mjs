// When the watch may play games. Parents set it; the watch reads it with its own token, keeps a copy and applies it by its own clock,
// so every time here is local watch time ("19:00") except allowUntil, which is a moment (ms) because it starts when a parent taps.
export const GAMES_KEY='games_limits', ALLOW_MS=60*60000, MAX_HOLIDAYS=40;
export const DEFAULTS=Object.freeze({enabled:true,bedtime:{start:'19:00',end:'08:00'},schoolOn:true,school:{days:[1,2,3,4,5],start:'08:30',end:'14:30'},holidayNow:null,holidays:[],allowUntil:0});
// Saved settings without a version hold the whole default of their day, school until 15:00. Those exact hours were never a parent's choice.
const VERSION=2, OLD_SCHOOL=JSON.stringify({days:[1,2,3,4,5],start:'08:30',end:'15:00'}), MAX_NAME=40;
const TIME=/^([01]\d|2[0-3]):[0-5]\d$/, DATE=/^\d{4}-\d{2}-\d{2}$/, LONGEST=120*86400000;
const isDate=x=>typeof x==='string'&&DATE.test(x)&&!Number.isNaN(Date.parse(x))&&new Date(x).toISOString().slice(0,10)===x;
const isObject=x=>!!x&&typeof x==='object'&&!Array.isArray(x);

/** Start and end differ; an end before the start means the next morning. Null when not acceptable. */
export function cleanBedtime(b){return isObject(b)&&TIME.test(b.start)&&TIME.test(b.end)&&b.start!==b.end?{start:b.start,end:b.end}:null;}
/** Days are ISO weekdays, 1 Monday to 7 Sunday; none means no school hours at all. School ends the day it starts. */
export function cleanSchool(s){
  if(!isObject(s)||!TIME.test(s.start)||!TIME.test(s.end)||s.start>=s.end||!Array.isArray(s.days)||s.days.some(d=>!Number.isInteger(d)||d<1||d>7))return null;
  return {days:[...new Set(s.days)].sort(),start:s.start,end:s.end};
}
/** Days off school as {from,to}, both included, with a name when it has one, in order. Adding the same days again only renames them. */
export function cleanHolidays(list){
  if(!Array.isArray(list)||list.length>MAX_HOLIDAYS)return null;
  const out=[];
  for(const h of list){
    if(!isObject(h)||!isDate(h.from)||!isDate(h.to)||h.to<h.from||Date.parse(h.to)-Date.parse(h.from)>LONGEST)return null;
    if(h.name!==undefined&&typeof h.name!=='string')return null;
    const name=[...(h.name||'').replace(/\s+/g,' ').trim()].slice(0,MAX_NAME).join('').trim(),same=out.find(o=>o.from===h.from&&o.to===h.to);
    if(!same)out.push({from:h.from,to:h.to,...(name?{name}:{})});else if(name)same.name=name;
  }
  return out.sort((a,b)=>a.from<b.from?-1:a.from>b.from?1:a.to<b.to?-1:1);
}

/** On holiday now: {back}, the first school day again, or {back:null} until a parent says so. Undefined when not acceptable. */
export function cleanHolidayNow(h){return h===null?null:isObject(h)&&(h.back===null||isDate(h.back))?{back:h.back}:undefined;}
const dayBefore=d=>new Date(Date.parse(d)-86400000).toISOString().slice(0,10);
/** What the watch reads: only school days and holiday dates, so every installed version follows the two switches and a holiday ends on the watch's own date. */
export function forWatch({schoolOn,holidayNow,...s}){
  return {...s,school:schoolOn?s.school:{...s.school,days:[]},
    holidays:[...(holidayNow?[{from:'2000-01-01',to:holidayNow.back?dayBefore(holidayNow.back):'9999-12-31'}]:[]),...s.holidays.map(({from,to})=>({from,to}))]};
}

/** tell: pushes a note to every paired watch, so a change arrives before its next sync. */
export function createGames({q,now,err,limit,tell}){
  // a day that is over everywhere in the world
  const gone=()=>new Date(now()-2*86400000).toISOString().slice(0,10);
  function load(){
    const r=q('SELECT v FROM meta WHERE k=?').get(GAMES_KEY);let s={};
    if(r)try{s=JSON.parse(Buffer.from(r.v).toString());}catch{}
    const bool=k=>typeof s[k]==='boolean'?s[k]:DEFAULTS[k],saved=cleanSchool(s.school),off=cleanHolidayNow(s.holidayNow);
    return {enabled:bool('enabled'),bedtime:cleanBedtime(s.bedtime)||DEFAULTS.bedtime,
      schoolOn:bool('schoolOn'),school:saved&&(s.version===VERSION||JSON.stringify(saved)!==OLD_SCHOOL)?saved:DEFAULTS.school,
      holidayNow:off&&(!off.back||off.back>=gone())?off:null,holidays:cleanHolidays(s.holidays)||[],allowUntil:Number.isSafeInteger(s.allowUntil)&&s.allowUntil>now()?s.allowUntil:0};
  }
  /** body: any of enabled, bedtime, schoolOn, school, holidayNow, holidays, and allowNow (true: an hour from now, false: take it back). */
  function change(body){
    const s=load(),has=k=>isObject(body)&&k in body;
    if(!['enabled','bedtime','schoolOn','school','holidayNow','holidays','allowNow'].some(has))throw err(400,'invalid_games');
    for(const k of ['enabled','schoolOn','allowNow'])if(has(k)&&typeof body[k]!=='boolean')throw err(400,'invalid_games');
    for(const k of ['enabled','schoolOn'])if(has(k))s[k]=body[k];
    if(has('bedtime')&&!(s.bedtime=cleanBedtime(body.bedtime)))throw err(400,'invalid_bedtime');
    if(has('school')&&!(s.school=cleanSchool(body.school)))throw err(400,'invalid_school');
    if(has('holidayNow')&&(s.holidayNow=cleanHolidayNow(body.holidayNow))===undefined)throw err(400,'invalid_holidays');
    if(has('holidays')){
      if(!(s.holidays=cleanHolidays(body.holidays)))throw err(400,'invalid_holidays');
      const old=gone();s.holidays=s.holidays.filter(h=>h.to>=old);
    }
    if(has('allowNow'))s.allowUntil=body.allowNow?now()+ALLOW_MS:0;
    q('INSERT INTO meta VALUES(?,?) ON CONFLICT(k) DO UPDATE SET v=excluded.v').run(GAMES_KEY,Buffer.from(JSON.stringify({...s,version:VERSION})));
    return s;
  }
  async function route(method,d,m,body,write,res){
    if(method==='GET')return write(res,200,d.kind==='pwa'?load():forWatch(load()));
    if(method!=='PUT')throw err(405,'method_not_allowed');
    if(m==='child'||d.kind!=='pwa')throw err(403,'parent_only');
    limit('games:'+d.id,60,60000);
    const s=change(await body());tell({games:true});
    return write(res,200,s);
  }
  return {route};
}
