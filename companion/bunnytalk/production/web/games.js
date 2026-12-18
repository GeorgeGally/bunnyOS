// When the watch may play games, in Settings. Every change saves at once; the watch applies it by its own clock.
const DAYS=['Monday','Tuesday','Wednesday','Thursday','Friday','Saturday','Sunday'];
const PROBLEMS={invalid_bedtime:'Bedtime needs two different times.',invalid_school:'School has to end after it starts.',invalid_holidays:'That holiday could not be added.'};
export function initGames({$,api,json,status,mk,ico}){
  const bed=[$('games-bed-start'),$('games-bed-end')],school=[$('games-school-start'),$('games-school-end')],from=$('games-holiday-from'),to=$('games-holiday-to'),name=$('games-holiday-name'),back=$('games-back');
  let now=null,timer=0,saves=0;
  const days=DAYS.map((name,i)=>{
    const b=mk('button','',name[0]);b.type='button';b.setAttribute('aria-label',name);
    b.onclick=()=>{const on=now.school.days.includes(i+1);void save({school:{...now.school,days:on?now.school.days.filter(d=>d!==i+1):[...now.school.days,i+1]}});};
    $('games-days').append(b);return b;
  });
  const local=d=>new Date(d+'T12:00');
  // this phone's date, some days on
  const date=(plus=0)=>{const d=new Date();d.setHours(12,0,0,0);d.setDate(d.getDate()+plus);return [d.getFullYear(),d.getMonth()+1,d.getDate()].map(n=>String(n).padStart(2,'0')).join('-');};
  const current=h=>h.from<=date()&&date()<=h.to;
  const declared=()=>!!now.holidayNow&&(!now.holidayNow.back||date()<now.holidayNow.back);
  const day=(d,year)=>local(d).toLocaleDateString([],{day:'numeric',month:'short',...(year?{year:'numeric'}:{})});
  const span=h=>{const year=local(h.to).getFullYear()!==new Date().getFullYear();return h.from===h.to?day(h.from,year):day(h.from)+' – '+day(h.to,year);};
  function paintAllow(){
    clearTimeout(timer);
    const left=now.allowUntil-Date.now(),open=left>0;
    $('games-allow').textContent=open?'Stop':'1 hour';$('games-allow').classList.toggle('stop',open);
    $('games-allow').setAttribute('aria-label',open?'Stop allowing games':'Allow games for 1 hour');
    $('games-allow-state').textContent=open?'Until '+new Date(now.allowUntil).toLocaleTimeString([],{hour:'numeric',minute:'2-digit'}):'';
    if(open)timer=setTimeout(paintAllow,left+50);
  }
  function paint(s){
    now=s;$('games-limits').hidden=false;
    $('games-on').setAttribute('aria-checked',String(s.enabled));$('games-rules').hidden=!s.enabled;
    [bed,school].forEach((pair,i)=>{const r=i?s.school:s.bedtime;pair[0].value=r.start;pair[1].value=r.end;pair.forEach(f=>f.removeAttribute('aria-invalid'));});
    days.forEach((b,i)=>b.setAttribute('aria-pressed',String(s.school.days.includes(i+1))));
    $('games-school-on').setAttribute('aria-checked',String(s.schoolOn));$('games-school').hidden=$('games-off-school').hidden=!s.schoolOn;
    $('games-holiday-on').setAttribute('aria-checked',String(declared()||s.holidays.some(current)));
    $('games-back-row').hidden=!declared();back.min=date(1);back.value=declared()&&s.holidayNow.back||'';back.removeAttribute('aria-invalid');
    $('games-holidays').replaceChildren(...s.holidays.map(h=>{
      const li=mk('li'),rm=mk('button','del');rm.type='button';rm.setAttribute('aria-label','Remove '+(h.name?h.name+', ':'')+span(h));rm.append(ico('i-x',22));
      rm.onclick=()=>void save({holidays:now.holidays.filter(x=>x!==h)});const text=mk('div','grow');
      if(h.name)text.append(mk('b','',h.name));text.append(mk('span','',span(h)));li.append(text,rm);return li;
    }));
    paintAllow();
  }
  /** True when the server took it. The newest save paints, so quick taps never flick back. */
  async function save(change,pair){
    const mine=++saves;if(change.school)now={...now,school:change.school};
    try{const s=await(await api('games',json('PUT',change))).json();if(mine===saves)paint(s);return true;}
    catch(e){status(PROBLEMS[e.message]||e.message);if(pair)pair.forEach(f=>f.setAttribute('aria-invalid','true'));else if(mine===saves)void show();return false;}
  }
  async function show(){const mine=saves;try{const s=await(await api('games')).json();if(mine===saves)paint(s);}catch{}}
  const timesOf=pair=>({start:pair[0].value.slice(0,5),end:pair[1].value.slice(0,5)});
  // On blur, not on change: a time typed on a keyboard passes through other valid times on the way.
  const watchTimes=(pair,changed)=>pair.forEach(f=>f.addEventListener('blur',()=>{if(!now)return;const t=timesOf(pair),old=changed===saveBed?now.bedtime:now.school;if(t.start&&t.end&&(t.start!==old.start||t.end!==old.end))changed(t);}));
  const saveBed=t=>void save({bedtime:t},bed),saveSchool=t=>void save({school:{days:now.school.days,...t}},school);
  watchTimes(bed,saveBed);watchTimes(school,saveSchool);
  $('games-on').onclick=()=>void save({enabled:!now.enabled});
  $('games-school-on').onclick=()=>void save({schoolOn:!now.schoolOn});
  // Off means school is on today, so it also ends the holiday from the list that covers today.
  $('games-holiday-on').onclick=()=>{
    if(!declared()&&!now.holidays.some(current))return void save({holidayNow:{back:null}});
    void save({holidayNow:null,holidays:now.holidays.flatMap(h=>!current(h)?[h]:h.from<date()?[{...h,to:date(-1)}]:[])});
  };
  back.addEventListener('blur',()=>{
    if(!now||!declared()||back.value===(now.holidayNow.back||''))return;
    if(back.value&&back.value<=date()){back.setAttribute('aria-invalid','true');return status('Back to school has to be after today.');}
    void save({holidayNow:{back:back.value||null}},[back]);
  });
  $('games-allow').onclick=()=>void save({allowNow:!(now.allowUntil>Date.now())});
  from.onchange=()=>{to.min=from.value;if(!to.value||to.value<from.value)to.value=from.value;};
  $('games-holiday-form').onsubmit=async e=>{
    e.preventDefault();
    if(await save({holidays:[...now.holidays,{from:from.value,to:to.value,name:name.value}]})){from.value=to.value=name.value='';to.min='';}
  };
  return {show};
}
