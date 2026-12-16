import {deflateSync} from 'node:zlib';
function crc(b){let c=0xffffffff;for(const v of b){c^=v;for(let j=0;j<8;j++)c=(c>>>1)^((c&1)?0xedb88320:0);}return (c^0xffffffff)>>>0;}
function chunk(name,data){const kind=Buffer.from(name),len=Buffer.alloc(4),sum=Buffer.alloc(4);len.writeUInt32BE(data.length);sum.writeUInt32BE(crc(Buffer.concat([kind,data])));return Buffer.concat([len,kind,data,sum]);}
// App icon: the toy radio. Warm cream, orange record disc, white mic, a ring of speaker dots. 3x3 supersampled.
const CREAM=[247,242,233],DISC=[239,231,218],ORANGE=[224,122,52],INK=[38,32,27],WHITE=[255,255,255];
const rings=[[.205,14],[.262,18],[.365,32]];
function colorAt(X,Y){
  const dx=X-.5,dy=Y-.5,r=Math.hypot(dx,dy);let c=r<.46?DISC:CREAM;
  if(r<.31)c=ORANGE;
  for(const [rr,n] of rings){const a=Math.atan2(dy,dx),k=Math.round((a*n)/(2*Math.PI)),ang=k*2*Math.PI/n;if(Math.hypot(X-(.5+rr*Math.cos(ang)),Y-(.5+rr*Math.sin(ang)))<.011)c=INK;}
  const cap=Math.abs(dx)<.05&&Y>.39&&Y<.53||Math.hypot(dx,Y-.39)<.05&&Y<.39||Math.hypot(dx,Y-.53)<.05&&Y>.53;
  const u=Y>.5&&Math.abs(Math.hypot(dx,Y-.5)-.085)<.01&&Y<.585;
  const stem=Math.abs(dx)<.01&&Y>.58&&Y<.64,base=Math.abs(dx)<.045&&Y>.63&&Y<.65;
  if(cap||u||stem||base)c=WHITE;
  return c;
}
export function icon(size){const head=Buffer.alloc(13);head.writeUInt32BE(size,0);head.writeUInt32BE(size,4);head[8]=8;head[9]=2;
const data=Buffer.alloc(size*(1+size*3));const S=3;
for(let y=0;y<size;y++)for(let x=0;x<size;x++){let r=0,g=0,b=0;for(let j=0;j<S;j++)for(let i=0;i<S;i++){const c=colorAt((x+(i+.5)/S)/size,(y+(j+.5)/S)/size);r+=c[0];g+=c[1];b+=c[2];}
const o=y*(1+size*3)+1+x*3;data[o]=Math.round(r/(S*S));data[o+1]=Math.round(g/(S*S));data[o+2]=Math.round(b/(S*S));}
return Buffer.concat([Buffer.from([137,80,78,71,13,10,26,10]),chunk('IHDR',head),chunk('IDAT',deflateSync(data)),chunk('IEND',Buffer.alloc(0))]);}
