import {execFile} from 'node:child_process';
import {promisify} from 'node:util';
import {mkdtemp,writeFile,readFile,rm,stat} from 'node:fs/promises';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {existsSync,lstatSync,readlinkSync} from 'node:fs';
const exec=promisify(execFile);
let running=0;
const safeEnv={PATH:process.env.BUNNY_DECODER_SANDBOX==='1'?'/usr/bin:/bin':(process.env.BUNNY_DECODER_PATH||'/usr/bin:/bin'),LANG:'C'};
function decoder(dir,command,args,options){
  if(process.env.BUNNY_DECODER_SANDBOX!=='1')return exec(command,args,{...options,env:safeEnv});
  const mount=['--unshare-all','--die-with-parent','--new-session','--clearenv','--setenv','PATH','/usr/bin:/bin','--setenv','LANG','C','--ro-bind','/usr','/usr','--dir','/etc'];
  for(const p of ['/bin','/lib','/lib64'])if(existsSync(p)){if(lstatSync(p).isSymbolicLink())mount.push('--symlink',readlinkSync(p),p);else mount.push('--ro-bind',p,p);}
  if(existsSync('/etc/ld.so.cache'))mount.push('--ro-bind','/etc/ld.so.cache','/etc/ld.so.cache');
  mount.push('--proc','/proc','--dev','/dev','--tmpfs','/tmp','--bind',dir,'/scratch','--chdir','/scratch','--','/usr/bin/'+command,...args.map(x=>x.startsWith(dir+'/')?'/scratch/'+x.slice(dir.length+1):x));
  return exec('/usr/bin/bwrap',mount,{...options,env:safeEnv});
}
export async function verifyDecoder(){if(process.env.BUNNY_DECODER_SANDBOX!=='1')throw Error('Production requires BUNNY_DECODER_SANDBOX=1 and working bubblewrap user namespaces');const dir=await mkdtemp(join(tmpdir(),'bunny-probe-'));try{await decoder(dir,'ffmpeg',['-version'],{timeout:4000,maxBuffer:32768});await decoder(dir,'ffprobe',['-version'],{timeout:4000,maxBuffer:32768});}finally{await rm(dir,{recursive:true,force:true});}}
const conditioning='highpass=f=80,acompressor=threshold=0.1:ratio=3:attack=20:release=150:makeup=1';
const TARGET_LUFS=-16,MAX_GAIN_DB=18,MIN_GAIN_DB=-30;
let soxrSupport;
function hasSoxr(dir){soxrSupport??=decoder(dir,'ffmpeg',['-version'],{timeout:4000,maxBuffer:65536}).then(r=>/--enable-libsoxr/.test(r.stdout),()=>false);return soxrSupport;}
// Gain that brings integrated loudness to the target; silence and unmeasurable input get none.
export function gainDb(report){const i=[...String(report).matchAll(/^\s*I:\s*(-?[\d.]+|-inf)\s*LUFS/gm)].pop();const v=i?Number(i[1]):NaN;if(!Number.isFinite(v)||v<-65)return 0;return Math.min(MAX_GAIN_DB,Math.max(MIN_GAIN_DB,TARGET_LUFS-v));}
const formats={'audio/mp4':'mov','audio/webm':'matroska','audio/ogg':'ogg','audio/wav':'wav','audio/aac':'aac'};
export async function normalize(bytes,type){
  if(!formats[type])throw Object.assign(Error('unsupported_audio'),{status:415,code:'unsupported_audio'});
  if(running>=2)throw Object.assign(Error('decoder_busy'),{status:503,code:'decoder_busy'});
  running++;let dir;
  try{
    dir=await mkdtemp(join(tmpdir(),'bunny-'));
    const input=join(dir,'input'),out=join(dir,'note.m4a');
    await writeFile(input,bytes,{mode:0o600});
    // Force demuxer, disable network protocols, bound time/threads/output, discard metadata.
    const base=['-nostdin','-hide_banner','-protocol_whitelist','file','-f',formats[type],'-threads','1','-max_alloc','33554432','-i',input,'-map','0:a:0','-vn','-sn','-dn','-map_metadata','-1','-map_chapters','-1','-t','33'];
    const soxr=await hasSoxr(dir);
    // Pass 1: measure loudness of the conditioned signal (high-pass, gentle compression).
    const m=await decoder(dir,'ffmpeg',[...base,'-af',conditioning+',ebur128=peak=true','-f','null','-'],{timeout:12000,maxBuffer:1<<20});
    const gain=gainDb(m.stderr);
    // Pass 2: condition, apply gain, resample to 48 kHz mono, limit to -3 dBFS (AAC overshoots the limiter by up to ~2 dB), encode AAC-LC once.
    const chain=[conditioning,'volume='+gain.toFixed(2)+'dB','aresample=48000'+(soxr?':resampler=soxr:precision=28':''),'alimiter=limit=0.708:attack=3:release=50:level=0','aformat=sample_fmts=fltp:channel_layouts=mono'].join(',');
    await decoder(dir,'ffmpeg',['-loglevel','error',...base,'-af',chain,'-ac','1','-ar','48000','-c:a','aac','-profile:a','aac_low','-b:a','96k','-threads','1','-movflags','+faststart','-fs','524288','-y',out],{timeout:12000,maxBuffer:65536});
    if((await stat(out)).size>512*1024)throw Error('size');
    const probe=await decoder(dir,'ffprobe',['-v','error','-protocol_whitelist','file','-f','mov','-show_entries','format=duration','-of','json',out],{timeout:4000,maxBuffer:16384});
    const durationMs=Math.round(Number(JSON.parse(probe.stdout).format.duration)*1000);
    if(!Number.isFinite(durationMs)||durationMs<300||durationMs>32000)throw Error('duration');
    return {bytes:await readFile(out),durationMs};
  }catch{throw Object.assign(Error('invalid_audio'),{status:422,code:'invalid_audio'});}
  finally{running--;if(dir)await rm(dir,{recursive:true,force:true}).catch(()=>{});}
}
// Songs a parent adds for the watch. Decoded in the same sandbox as voice notes. Real song files often hold a few damaged frames,
// stray bytes after the last frame or the wrong extension, and every player copes, so decode errors are skipped here too; what is
// refused is a file with no audio in it, or one that decodes to clearly less than it should. Re-encoded once to AAC-LC 44.1 kHz
// stereo at 128 kbps in an MP4 (the format watches can decode in hardware), cover art and every other tag dropped; title and
// artist are read from the original's tags and written back as the only tags.
const songFormats={'audio/mpeg':'mp3','audio/mp4':'mov','audio/aac':'aac','audio/wav':'wav','audio/ogg':'ogg'};
export const SONG_SECONDS=20*60, SONG_OUT_MAX=40*1024*1024;
const SONG_KEPT=0.9;
let songsRunning=0;
const tag=(tags,...keys)=>{for(const k of keys){const v=Object.entries(tags||{}).find(([x])=>x.toLowerCase()===k)?.[1];if(typeof v==='string'&&v.trim())return v.replace(/[\p{Cc}\p{Cf}]/gu,' ').trim().slice(0,80);}return '';};
const refuse=(code,reason)=>Object.assign(Error(code),{status:422,code,reason});
/** Why a decoder run failed, safe to log: its first error line without paths, quoted text or addresses. Never e.message, which holds the command line and so the song's title. */
export function decoderReason(e){
  const line=String(e?.stderr||'').split('\n').map(x=>x.trim()).find(Boolean)||'';
  const why=line.replace(/\/\S*\//g,'').replace(/'[^']*'|"[^"]*"/g,'(text)').replace(/ @ 0x[0-9a-f]+/gi,'').replace(/[^\x20-\x7e]/g,'').slice(0,160);
  const how=e?.code==='ERR_CHILD_PROCESS_STDIO_MAXBUFFER'?'too much output':e?.killed?'timed out':e?.signal?'signal '+e.signal:e?.code!=null?'exit '+e.code:e?.name||'failed';
  return how+(why?': '+why:'');
}
export async function song(bytes,type){
  if(!songFormats[type])throw Object.assign(Error('unsupported_audio'),{status:415,code:'unsupported_audio'});
  if(songsRunning>=1)throw Object.assign(Error('decoder_busy'),{status:503,code:'decoder_busy'});
  songsRunning++;let dir,step='prepare';
  try{
    dir=await mkdtemp(join(tmpdir(),'bunny-song-'));
    const input=join(dir,'input'),out=join(dir,'song.m4a');
    await writeFile(input,bytes,{mode:0o600});
    // The content picks the demuxer, from the accepted formats only; the declared type is used when the content is not recognised.
    const safe=['-protocol_whitelist','file','-format_whitelist',Object.values(songFormats).join(',')];
    const look=force=>decoder(dir,'ffprobe',['-v','warning',...safe,...force,'-select_streams','a:0','-show_entries','format=format_name:stream=duration:format_tags:stream_tags','-of','json',input],{timeout:15000,maxBuffer:8<<20});
    step='probe';
    let force=[],probe;
    try{probe=await look(force);}catch{force=['-f',songFormats[type]];probe=await look(force);}
    const info=JSON.parse(probe.stdout),stream=info.streams?.[0];
    if(!stream)throw refuse('invalid_audio','no audio stream');
    const tags={...stream.tags,...info.format?.tags};
    const title=tag(tags,'title'),artist=tag(tags,'artist','album_artist','albumartist');
    // Seconds of audio really in the file. Bytes that are not audio have no duration.
    step='packets';
    const packets=await decoder(dir,'ffprobe',['-v','error',...safe,...force,'-select_streams','a:0','-show_entries','packet=duration_time','-of','csv=p=0',input],{timeout:30000,maxBuffer:16<<20});
    const held=packets.stdout.split('\n').reduce((n,x)=>n+(parseFloat(x)||0),0);
    if(held<1)throw refuse('invalid_audio','no audio frames');
    if(held>SONG_SECONDS+1)throw refuse('song_too_long','longer than the limit');
    // MP3 and MP4 headers state the full length, which shows up a file that was cut short. A length guessed from the bitrate says nothing.
    const stated=/^(mp3|mov)/.test(info.format?.format_name||'')&&!/Estimating duration/.test(probe.stderr)?Number(stream.duration)||0:0;
    // No network protocols, bounded time, threads, memory and output. Damaged frames are skipped; the length check below catches a file that lost too much.
    step='decode';
    await decoder(dir,'ffmpeg',['-nostdin','-hide_banner','-loglevel','error',...safe,...force,'-threads','1','-max_alloc','67108864','-i',input,
      '-map','0:a:0','-vn','-sn','-dn','-map_metadata','-1','-map_chapters','-1','-t',String(SONG_SECONDS),'-ac','2','-ar','44100','-c:a','aac','-profile:a','aac_low','-b:a','128k','-threads','1',
      ...(title?['-metadata','title='+title]:[]),...(artist?['-metadata','artist='+artist]:[]),'-movflags','+faststart','-fs',String(SONG_OUT_MAX),'-y',out],{timeout:240000,maxBuffer:8<<20});
    if((await stat(out)).size>=SONG_OUT_MAX)throw refuse('song_too_long','output too large');
    step='check';
    const check=await decoder(dir,'ffprobe',['-v','error','-protocol_whitelist','file','-f','mov','-show_entries','format=duration','-of','json',out],{timeout:8000,maxBuffer:16384});
    const durationMs=Math.round(Number(JSON.parse(check.stdout).format.duration)*1000),expected=Math.max(held,stated);
    if(!Number.isFinite(durationMs)||durationMs<1000||durationMs<expected*1000*SONG_KEPT)throw refuse('song_unreadable','decoded '+(durationMs/1000).toFixed(1)+' s of '+expected.toFixed(1)+' s');
    return {bytes:await readFile(out),durationMs,title,artist};
  }catch(e){
    const x=e.reason?e:refuse(step==='probe'?'invalid_audio':'song_unreadable',decoderReason(e));
    console.error('Song refused ('+x.code+') at '+step+': '+x.reason);
    throw x;
  }
  finally{songsRunning--;if(dir)await rm(dir,{recursive:true,force:true}).catch(()=>{});}
}
export async function pushAdapter(env){
  const [{default:webpush},{initializeApp,applicationDefault},{getMessaging}]=await Promise.all([import('web-push'),import('firebase-admin/app'),import('firebase-admin/messaging')]);
  if(!env.VAPID_PUBLIC||!env.VAPID_PRIVATE||!env.VAPID_SUBJECT||!env.GOOGLE_APPLICATION_CREDENTIALS)throw Error('Configure Web Push VAPID and Firebase service-account credentials');
  webpush.setVapidDetails(env.VAPID_SUBJECT,env.VAPID_PUBLIC,env.VAPID_PRIVATE);
  const fcm=getMessaging(initializeApp({credential:applicationDefault()}));
  return async(kind,sub,note)=>{
    if(kind==='web'){if(note.find||note.track||note.games||note.occasions||note.notes||note.music!=null)return;try{await webpush.sendNotification(sub,JSON.stringify({id:note.id}),{TTL:86400,urgency:'normal',timeout:10000,topic:note.id.replaceAll('-','').slice(0,32)});}catch(e){if([404,410].includes(e.statusCode))e.permanent=true;throw e;}}
    else if(kind==='fcm'){
      // A find carries only its id (and a stop flag); the watch fetches the ring itself. A ring is useless after ten minutes, a locate after two.
      // A library change carries only its version; "now" asks the watch to fetch even when it is not charging.
      // Changed tracking, games limits and special-day settings carry nothing; the watch fetches them. So does a deleted note.
      const msg=note.notes?{data:{notesChanged:'1'},android:{priority:'high',ttl:86400000}}:note.track?{data:{trackChanged:'1'},android:{priority:'high',ttl:86400000}}:note.games?{data:{gamesChanged:'1'},android:{priority:'high',ttl:86400000}}:note.occasions?{data:{occasionsChanged:'1'},android:{priority:'normal',ttl:86400000}}:note.music!=null?{data:note.now?{musicVersion:String(note.music),musicNow:'1'}:{musicVersion:String(note.music)},android:{priority:note.now?'high':'normal',ttl:86400000}}:note.find?{data:note.stop?{findId:note.find,findStop:'1'}:{findId:note.find},android:{priority:'high',ttl:note.ttl||600000}}:{data:{messageId:note.id},android:{priority:'high',ttl:86400000}};
      try{await fcm.send({token:sub.token,...msg});}catch(e){if(['messaging/registration-token-not-registered','messaging/invalid-registration-token'].includes(e.code))e.permanent=true;throw e;}}
    else throw Object.assign(Error('invalid_push_kind'),{permanent:true});
  };
}
