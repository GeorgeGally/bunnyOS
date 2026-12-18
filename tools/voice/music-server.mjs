#!/usr/bin/env node
// The real Bunny family server (companion/bunnytalk/production) run locally for the watch songs test, synthetic data only.
//   node tools/voice/music-server.mjs --cert C.pem --key K.pem --out DIR [--port 8443]
// Serves https://localhost:PORT (the parent page and the API) through a small TLS proxy to the server on loopback.
// Writes to DIR: invite (a parent invitation code for the web page), watch.json (a paired watch's id and token, mode 0600)
// and pushes.log (each push the server would send to the watch over FCM, one JSON line each; the watch has no FCM here).
// The decoder runs without the production sandbox, on synthetic audio only.
import https from 'node:https';
import http from 'node:http';
import {readFileSync,writeFileSync,appendFileSync,mkdtempSync} from 'node:fs';
import {randomBytes} from 'node:crypto';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {createFamily} from '../../companion/bunnytalk/production/family.mjs';
import {normalize,song} from '../../companion/bunnytalk/production/adapters.mjs';
const a=Object.fromEntries(process.argv.slice(2).reduce((r,v,i,all)=>(v.startsWith('--')?[...r,[v.slice(2),all[i+1]]]:r),[]));
const port=Number(a.port||8443),inner=port+1,origin='https://localhost:'+port,out=a.out;
if(!a.cert||!a.key||!out)throw Error('--cert, --key and --out are required');
const deliver=async(kind,sub,note)=>{appendFileSync(join(out,'pushes.log'),JSON.stringify({at:Date.now(),kind,note})+'\n');console.log('push',kind,JSON.stringify(note));};
const app=createFamily({dbPath:join(mkdtempSync(join(tmpdir(),'bunny-music-')),'family.sqlite'),key:randomBytes(32),origin,normalize,song,deliver,vapidPublic:''});
await new Promise(r=>app.server.listen(inner,'127.0.0.1',r));
https.createServer({cert:readFileSync(a.cert),key:readFileSync(a.key)},(req,res)=>{
  const p=http.request({host:'127.0.0.1',port:inner,path:req.url,method:req.method,headers:req.headers},r=>{res.writeHead(r.statusCode,r.headers);r.pipe(res);});
  p.on('error',()=>res.destroy());req.pipe(p);
  res.on('finish',()=>console.log(new Date().toISOString(),req.method,req.url.split('?')[0],res.statusCode));
}).listen(port,'127.0.0.1');
// Pair a watch the way a parent does: a second parent's session authorises the watch's six-digit code.
// http.request, not fetch: the server checks the Host header, which fetch will not set.
const call=(path,{method='GET',headers={},body}={})=>new Promise((resolve,reject)=>{
  const r=http.request({host:'127.0.0.1',port:inner,path:'/api/v1/'+path,method,headers:{Host:'localhost:'+port,Origin:origin,'Content-Type':'application/json',...headers}},res=>{
    const c=[];res.on('data',b=>c.push(b));res.on('end',()=>{let j=null;try{j=JSON.parse(Buffer.concat(c).toString());}catch{}resolve({status:res.statusCode,headers:res.headers,body:j});});});
  r.on('error',reject);r.end(body);});
const enrolled=await call('enroll',{method:'POST',body:JSON.stringify({code:app.invite('parent-b'),kind:'pwa'})});
const cookie=String(enrolled.headers['set-cookie']).split(';')[0];
const c=(await call('pair/challenge',{method:'POST'})).body;
if((await call('pair/authorize',{method:'POST',headers:{Cookie:cookie},body:JSON.stringify({code:c.code})})).status!==200)throw Error('pairing failed');
const w=(await call('pair/poll',{method:'POST',body:JSON.stringify({id:c.id,secret:c.secret})})).body;
writeFileSync(join(out,'parent.cookie'),cookie,{mode:0o600});
writeFileSync(join(out,'watch.json'),JSON.stringify({id:w.id,token:w.token}),{mode:0o600});
// The watch has no FCM on the emulator: register a stand-in token so the server records the pushes it would send.
await call('devices/me/push',{method:'PUT',headers:{Authorization:'Bearer '+w.token},body:JSON.stringify({token:'emulator-stand-in-'+'x'.repeat(40)})});
writeFileSync(join(out,'invite'),app.invite('parent-a'));
console.log('Bunny family server on',origin,'(watch paired; parent invitation in',join(out,'invite')+')');
