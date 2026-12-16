import {createFamily} from './family.mjs';
import {normalize,pushAdapter} from './adapters.mjs';
import {resolve} from 'node:path';
import {mkdirSync,chmodSync} from 'node:fs';
const env=process.env;
const dir=resolve(env.BUNNY_DATA||'./.production-data');
if(!env.BUNNY_KEY||!/^[a-f0-9]{64}$/.test(env.BUNNY_KEY)||!env.BUNNY_ORIGIN)throw Error('BUNNY_KEY and HTTPS BUNNY_ORIGIN required');
mkdirSync(dir,{recursive:true,mode:0o700});chmodSync(dir,0o700);
const cli=process.argv[2]==='invite';
const deliver=cli?async()=>{throw Error('CLI')}:await pushAdapter(env);
const {server,invite}=createFamily({dbPath:resolve(dir,'family.sqlite'),key:Buffer.from(env.BUNNY_KEY,'hex'),origin:env.BUNNY_ORIGIN,normalize,deliver,vapidPublic:env.VAPID_PUBLIC,autoWorker:!cli});
if(cli){console.log(invite(process.argv[3]));process.exit(0);}
const port=Number(env.PORT||8788);
if(!Number.isInteger(port)||port<1024||port>65535)throw Error('invalid port');
// TLS terminated by same-host trusted reverse proxy. Never bind directly to public interface.
server.listen(port,'127.0.0.1',()=>console.log('BunnyTalk family server ready (loopback, TLS proxy required)'));
for(const signal of ['SIGTERM','SIGINT'])process.on(signal,()=>server.close(()=>process.exit(0)));
