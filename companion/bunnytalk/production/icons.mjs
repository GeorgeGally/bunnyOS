import {deflateSync} from 'node:zlib';
function crc(b){let c=0xffffffff;for(const v of b){c^=v;for(let j=0;j<8;j++)c=(c>>>1)^((c&1)?0xedb88320:0);}return (c^0xffffffff)>>>0;}
function chunk(name,data){const kind=Buffer.from(name),len=Buffer.alloc(4),sum=Buffer.alloc(4);len.writeUInt32BE(data.length);sum.writeUInt32BE(crc(Buffer.concat([kind,data])));return Buffer.concat([len,kind,data,sum]);}
export function icon(size){const head=Buffer.alloc(13);head.writeUInt32BE(size,0);head.writeUInt32BE(size,4);head[8]=8;head[9]=2;
const data=Buffer.alloc(size*(1+size*3));for(let y=0;y<size;y++)for(let x=0;x<size;x++){const X=x/size,Y=y/size,ell=(cx,cy,rx,ry)=>((X-cx)/rx)**2+((Y-cy)/ry)**2<1;let col=[250,243,232];if(ell(.5,.57,.31,.25)||ell(.39,.30,.07,.17)||ell(.61,.30,.07,.17))col=[220,186,207];if(ell(.41,.55,.024,.024)||ell(.59,.55,.024,.024)||ell(.5,.64,.025,.013))col=[53,46,50];const i=y*(1+size*3)+1+x*3;data.set(col,i);}
return Buffer.concat([Buffer.from([137,80,78,71,13,10,26,10]),chunk('IHDR',head),chunk('IDAT',deflateSync(data)),chunk('IEND',Buffer.alloc(0))]);}
