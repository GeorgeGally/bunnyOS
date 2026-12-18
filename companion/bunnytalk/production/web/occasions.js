// Special days in Settings: whether the watch dresses up for them, and the child's birthday. Every change saves at once.
const MONTHS=['January','February','March','April','May','June','July','August','September','October','November','December'];
export function initOccasions({$,api,json,status,mk}){
  const sw=$('occasions-on'),day=$('birthday-day'),month=$('birthday-month'),year=$('birthday-year'),fields=[day,month,year];
  let now=null,saves=0;
  month.append(mk('option','',''),...MONTHS.map((name,i)=>{const o=mk('option','',name);o.value=String(i+1);return o;}));
  month.firstChild.value='';
  function paint(s){
    now=s;$('occasions').hidden=false;sw.setAttribute('aria-checked',String(s.enabled));
    const b=s.birthday;day.value=b?b.day:'';month.value=b?b.month:'';year.value=b&&b.year?b.year:'';
    fields.forEach(f=>f.removeAttribute('aria-invalid'));
  }
  /** The newest save paints, so quick taps never flick back. */
  async function save(change){
    const mine=++saves;
    try{const s=await(await api('occasions',json('PUT',change))).json();if(mine===saves)paint(s);}
    catch(e){
      if(e.message!=='invalid_birthday'){status(e.message);if(mine===saves)void show();return;}
      status('That day is not in the calendar.');fields.forEach(f=>f.setAttribute('aria-invalid','true'));
    }
  }
  async function show(){const mine=saves;try{const s=await(await api('occasions')).json();if(mine===saves)paint(s);}catch{}}
  sw.onclick=()=>{if(now)void save({enabled:!now.enabled});};
  // Saved once a day and a month are both there; all three empty takes the birthday away.
  const changed=()=>{
    if(!now)return;
    const d=day.value.trim(),m=month.value,y=year.value.trim();
    if(!d&&!m&&!y)return void(now.birthday&&save({birthday:null}));
    if(!d||!m)return;
    const b={day:Number(d),month:Number(m),year:y?Number(y):null},old=now.birthday;
    if(!old||old.day!==b.day||old.month!==b.month||old.year!==b.year)void save({birthday:b});else fields.forEach(f=>f.removeAttribute('aria-invalid'));
  };
  fields.forEach(f=>f.addEventListener('change',changed));
  return {show};
}
