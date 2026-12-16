import {execFile} from 'node:child_process';
import {promisify} from 'node:util';
import {mkdtemp,writeFile,readFile,rm,stat} from 'node:fs/promises';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {existsSync,lstatSync,readlinkSync} from 'node:fs';
const exec=promisify(execFile);
let running=0;
const safeEnv={PATH:'/usr/bin:/bin',LANG:'C'};
function decoder(dir,command,args,options){
  if(process.env.BUNNY_DECODER_SANDBOX!=='1')return exec(command,args,{...options,env:safeEnv});
  const mount=['--unshare-all','--die-with-parent','--new-session','--clearenv','--setenv','PATH','/usr/bin:/bin','--setenv','LANG','C','--ro-bind','/usr','/usr','--dir','/etc'];
  for(const p of ['/bin','/lib','/lib64'])if(existsSync(p)){if(lstatSync(p).isSymbolicLink())mount.push('--symlink',readlinkSync(p),p);else mount.push('--ro-bind',p,p);}
  if(existsSync('/etc/ld.so.cache'))mount.push('--ro-bind','/etc/ld.so.cache','/etc/ld.so.cache');
  mount.push('--proc','/proc','--dev','/dev','--tmpfs','/tmp','--bind',dir,'/scratch','--chdir','/scratch','--','/usr/bin/'+command,...args.map(x=>x.startsWith(dir+'/')?'/scratch/'+x.slice(dir.length+1):x));
  return exec('/usr/bin/bwrap',mount,{...options,env:safeEnv});
}
export async function verifyDecoder(){if(process.env.BUNNY_DECODER_SANDBOX!=='1')throw Error('Production requires BUNNY_DECODER_SANDBOX=1 and working bubblewrap user namespaces');const dir=await mkdtemp(join(tmpdir(),'bunny-probe-'));try{await decoder(dir,'ffmpeg',['-version'],{timeout:4000,maxBuffer:32768});await decoder(dir,'ffprobe',['-version'],{timeout:4000,maxBuffer:32768});}finally{await rm(dir,{recursive:true,force:true});}}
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
    await decoder(dir,'ffmpeg',['-nostdin','-hide_banner','-loglevel','error','-max_alloc','33554432','-protocol_whitelist','file','-f',formats[type],'-threads','1','-i',input,'-map','0:a:0','-vn','-sn','-dn','-map_metadata','-1','-map_chapters','-1','-t','33','-ac','1','-ar','24000','-c:a','aac','-b:a','48k','-threads','1','-movflags','+faststart','-fs','524288','-y',out],{timeout:12000,maxBuffer:65536});
    if((await stat(out)).size>512*1024)throw Error('size');
    const probe=await decoder(dir,'ffprobe',['-v','error','-protocol_whitelist','file','-f','mov','-show_entries','format=duration','-of','json',out],{timeout:4000,maxBuffer:16384});
    const durationMs=Math.round(Number(JSON.parse(probe.stdout).format.duration)*1000);
    if(!Number.isFinite(durationMs)||durationMs<300||durationMs>32000)throw Error('duration');
    return {bytes:await readFile(out),durationMs};
  }catch{throw Object.assign(Error('invalid_audio'),{status:422,code:'invalid_audio'});}
  finally{running--;if(dir)await rm(dir,{recursive:true,force:true}).catch(()=>{});}
}
export async function pushAdapter(env){
  const [{default:webpush},{initializeApp,applicationDefault},{getMessaging}]=await Promise.all([import('web-push'),import('firebase-admin/app'),import('firebase-admin/messaging')]);
  if(!env.VAPID_PUBLIC||!env.VAPID_PRIVATE||!env.VAPID_SUBJECT||!env.GOOGLE_APPLICATION_CREDENTIALS)throw Error('Configure Web Push VAPID and Firebase service-account credentials');
  webpush.setVapidDetails(env.VAPID_SUBJECT,env.VAPID_PUBLIC,env.VAPID_PRIVATE);
  const fcm=getMessaging(initializeApp({credential:applicationDefault()}));
  return async(kind,sub,note)=>{
    if(kind==='web'){try{await webpush.sendNotification(sub,JSON.stringify({id:note.id}),{TTL:86400,urgency:'normal',timeout:10000,topic:note.id.replaceAll('-','').slice(0,32)});}catch(e){if([404,410].includes(e.statusCode))e.permanent=true;throw e;}}
    else if(kind==='fcm'){try{await fcm.send({token:sub.token,data:{messageId:note.id},android:{priority:'high',ttl:86400000}});}catch(e){if(['messaging/registration-token-not-registered','messaging/invalid-registration-token'].includes(e.code))e.permanent=true;throw e;}}
    else throw Object.assign(Error('invalid_push_kind'),{permanent:true});
  };
}
