import {execFile} from 'node:child_process';
import {promisify} from 'node:util';
import {mkdtemp,writeFile,readFile,rm,stat} from 'node:fs/promises';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
const exec=promisify(execFile);
let running=0;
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
    await exec('ffmpeg',['-nostdin','-hide_banner','-loglevel','error','-max_alloc','33554432','-protocol_whitelist','file','-f',formats[type],'-threads','1','-i',input,'-map','0:a:0','-vn','-sn','-dn','-map_metadata','-1','-map_chapters','-1','-t','33','-ac','1','-ar','24000','-c:a','aac','-b:a','48k','-threads','1','-movflags','+faststart','-fs','524288','-y',out],{timeout:12000,maxBuffer:65536});
    if((await stat(out)).size>512*1024)throw Error('size');
    const probe=await exec('ffprobe',['-v','error','-protocol_whitelist','file','-f','mov','-show_entries','format=duration','-of','json',out],{timeout:4000,maxBuffer:16384});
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
