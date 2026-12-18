import {deflateSync} from 'node:zlib';

// Original flat bunny face. Unit square; art stays inside the middle 80% so it is maskable.
const BG=[246,166,90],CREAM=[255,246,232],INNER=[245,183,138],INK=[58,45,42],NOSE=[232,128,74],BLUSH=[248,196,160];
const rad=d=>d*Math.PI/180;
const SHAPES=[
  {c:BG,full:true},
  {c:CREAM,cx:.385,cy:.31,rx:.082,ry:.205,a:-9},
  {c:CREAM,cx:.615,cy:.31,rx:.082,ry:.205,a:9},
  {c:INNER,cx:.385,cy:.315,rx:.04,ry:.15,a:-9},
  {c:INNER,cx:.615,cy:.315,rx:.04,ry:.15,a:9},
  {c:CREAM,cx:.5,cy:.62,rx:.29,ry:.22},
  {c:BLUSH,cx:.33,cy:.69,rx:.045,ry:.03},
  {c:BLUSH,cx:.67,cy:.69,rx:.045,ry:.03},
  {c:INK,cx:.405,cy:.6,rx:.03,ry:.036},
  {c:INK,cx:.595,cy:.6,rx:.03,ry:.036},
  {c:NOSE,cx:.5,cy:.665,rx:.042,ry:.03}
];
const inside=(s,x,y)=>{if(s.full)return true;const t=rad(s.a||0),dx=x-s.cx,dy=y-s.cy,u=dx*Math.cos(t)+dy*Math.sin(t),v=-dx*Math.sin(t)+dy*Math.cos(t);return (u/s.rx)**2+(v/s.ry)**2<1;};
const hex=c=>'#'+c.map(v=>v.toString(16).padStart(2,'0')).join('');

export function iconSvg(){
  const body=SHAPES.map(s=>s.full?`<rect width="512" height="512" fill="${hex(s.c)}"/>`:`<ellipse cx="${+(s.cx*512).toFixed(2)}" cy="${+(s.cy*512).toFixed(2)}" rx="${+(s.rx*512).toFixed(2)}" ry="${+(s.ry*512).toFixed(2)}" fill="${hex(s.c)}"${s.a?` transform="rotate(${s.a} ${+(s.cx*512).toFixed(2)} ${+(s.cy*512).toFixed(2)})"`:''}/>`).join('');
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 512 512">${body}</svg>`;
}

function crc(b){let c=0xffffffff;for(const v of b){c^=v;for(let j=0;j<8;j++)c=(c>>>1)^((c&1)?0xedb88320:0);}return (c^0xffffffff)>>>0;}
function chunk(name,data){const kind=Buffer.from(name),len=Buffer.alloc(4),sum=Buffer.alloc(4);len.writeUInt32BE(data.length);sum.writeUInt32BE(crc(Buffer.concat([kind,data])));return Buffer.concat([len,kind,data,sum]);}

const cache=new Map(),SS=4;
export function icon(size){
  if(cache.has(size))return cache.get(size);
  const head=Buffer.alloc(13);head.writeUInt32BE(size,0);head.writeUInt32BE(size,4);head[8]=8;head[9]=2;
  const row=1+size*3,data=Buffer.alloc(size*row);
  for(let y=0;y<size;y++)for(let x=0;x<size;x++){
    const acc=[0,0,0];
    for(let j=0;j<SS;j++)for(let i=0;i<SS;i++){
      const px=(x+(i+.5)/SS)/size,py=(y+(j+.5)/SS)/size;let col=BG;
      for(const s of SHAPES)if(inside(s,px,py))col=s.c;
      acc[0]+=col[0];acc[1]+=col[1];acc[2]+=col[2];
    }
    const o=y*row+1+x*3,n=SS*SS;data[o]=Math.round(acc[0]/n);data[o+1]=Math.round(acc[1]/n);data[o+2]=Math.round(acc[2]/n);
  }
  const png=Buffer.concat([Buffer.from([137,80,78,71,13,10,26,10]),chunk('IHDR',head),chunk('IDAT',deflateSync(data)),chunk('IEND',Buffer.alloc(0))]);
  cache.set(size,png);return png;
}
export const ICON_SIZES={'/icon-192.png':192,'/icon-512.png':512,'/apple-touch-icon.png':180,'/favicon-32.png':32};
