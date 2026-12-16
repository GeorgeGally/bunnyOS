import {createFamily} from './family.mjs';
import {normalize,pushAdapter,verifyDecoder} from './adapters.mjs';
import {resolve} from 'node:path';
import {mkdirSync,chmodSync} from 'node:fs';
const env=process.env;
const dir=resolve(env.BUNNY_DATA||'./.production-data');
if(!env.BUNNY_KEY||!/^[a-f0-9]{64}$/.test(env.BUNNY_KEY)||!env.BUNNY_ORIGIN)throw Error('BUNNY_KEY and HTTPS BUNNY_ORIGIN required');
mkdirSync(dir,{recursive:true,mode:0o700});chmodSync(dir,0o700);
const command=process.argv[2];
const cli=['invite','backup','rotate-key','reset'].includes(command);
if(command&&!cli)throw Error('Unknown command');
if(!cli)await verifyDecoder();
const deliver=cli?async()=>{throw Error('CLI')}:await pushAdapter(env);
const {server,invite,backupTo,rotateKey,reset}=createFamily({dbPath:resolve(dir,'family.sqlite'),key:Buffer.from(env.BUNNY_KEY,'hex'),origin:env.BUNNY_ORIGIN,normalize,deliver,vapidPublic:env.VAPID_PUBLIC,autoWorker:!cli});
if(cli){
  if(command==='invite')console.log(invite(process.argv[3]));
  if(command==='backup'){if(!process.argv[3])throw Error('Specify new backup file');backupTo(resolve(process.argv[3]));}
  if(command==='rotate-key'){if(process.argv[3]!=='--service-stopped'||!/^[a-f0-9]{64}$/.test(env.BUNNY_NEXT_KEY||''))throw Error('Stop server and provide BUNNY_NEXT_KEY');rotateKey(Buffer.from(env.BUNNY_NEXT_KEY,'hex'));console.log('Database rekeyed; install replacement key before restarting');}
  if(command==='reset'){if(process.argv[3]!=='--confirm-family-reset')throw Error('Explicit confirmation required');reset();console.log('Family reset; remove retained backups separately');}
  process.exit(0);
}
const port=Number(env.PORT||8788);
if(!Number.isInteger(port)||port<1024||port>65535)throw Error('invalid port');
// TLS terminated by same-host trusted reverse proxy. Never bind directly to public interface.
server.listen(port,'127.0.0.1',()=>console.log('BunnyTalk family server ready (loopback, TLS proxy required)'));
for(const signal of ['SIGTERM','SIGINT'])process.on(signal,()=>server.close(()=>process.exit(0)));
