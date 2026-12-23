// Writes the app's tiger: assets/tiger.bin, TigerShaders.kt and the test's golden.txt, from tiger.js and tiger.json.
const fs=require('fs');let s=fs.readFileSync(__dirname+'/tiger.js','utf8');
globalThis.atob=x=>Buffer.from(x,'base64').toString('binary');
const T=eval(s.replace('const TigerKit=','globalThis.TK=')+';TK');
const D=JSON.parse(fs.readFileSync(__dirname+'/tiger.json'));
const b=(k,A)=>{const u=Uint8Array.from(Buffer.from(D[k],'base64'));return new A(u.buffer)};
const v=b('v',Int16Array),n=b('n',Int8Array),f=b('f',Uint16Array),j=b('j',Uint8Array),w=b('w',Uint8Array),nv=v.length/3;
const out=Buffer.alloc(8+nv*20+f.length*2);out.writeInt32LE(nv,0);out.writeInt32LE(f.length,4);
for(let i=0;i<nv;i++){const o=8+i*20;for(let k=0;k<3;k++){out.writeInt16LE(v[i*3+k],o+2*k);out.writeInt8(n[i*3+k],o+8+k)}for(let k=0;k<4;k++){out[o+12+k]=j[i*4+k];out[o+16+k]=w[i*4+k]}}
for(let i=0;i<f.length;i++)out.writeUInt16LE(f[i],8+nv*20+2*i);
const R=__dirname+'/../../app/src/';fs.mkdirSync(R+'main/assets',{recursive:true});fs.writeFileSync(R+'main/assets/tiger.bin',out);
// a gl that only listens
let uni={},dyn=null,cur=0;const gl=new Proxy({},{get:(t,k)=>{if(k==='getProgramParameter')return(p,q)=>q==='AU'?20:q==='AA'?0:true;if(k==='ACTIVE_UNIFORMS')return'AU';if(k==='ACTIVE_ATTRIBUTES')return'AA';if(k==='DYNAMIC_DRAW')return'DYN';
 if(k==='getActiveUniform')return(p,i)=>({name:['V','C','B[0]','E','ol','br','bl','dark','mode','shut','line','al'][i]||'q'+i});if(k==='getUniformLocation')return(p,x)=>x;if(k==='getShaderParameter')return()=>true;
 if(k==='bufferData')return(t,d,u)=>{if(u==='DYN')dyn=d};if(/^uniform/.test(k))return(l,...a)=>{(uni[l]??=[]).push(a.length===1&&a[0].length?Array.from(a[0]):a)};if(typeof k==='string'&&/^[a-z]/.test(k))return()=>({});return k}});
const kit=T.make({width:400,height:400,getContext:()=>gl},D);
const r=(a)=>Array.from(a,x=>+x.toFixed(4)),snaps=[];
function snap(m,name){uni={};kit.draw({pose:m.pose,yaw:.3,pitch:.9,scale:40,dark:false,tt:m.tt||0,outline:2,breath:m.breath,shut:0});const key=Object.keys(uni).find(k=>uni[k][0].length===204);
 snaps.push({name,act:m.act,turn:+m.turn.toFixed(4),breath:+m.breath.toFixed(5),tt:+m.tt.toFixed(3),pose:r(m.pose),bones:r(uni[key][0]),tail:r(dyn.filter((_,i)=>i%37===0)),tailN:dyn.length})}
let m=new T.Mind();const run=(sec,v,p,calm)=>{for(let i=0;i<Math.round(sec*60);i++)m.step(1/60,v,p,calm)};
run(2,0);snap(m,'2 0');run(6,0);snap(m,'6 0');run(8,0);snap(m,'8 0');run(12,0);snap(m,'12 0');run(3.1,9);snap(m,'3.1 9');run(3.3,30);snap(m,'3.3 30');run(.4,60);snap(m,'0.4 60');run(4.7,75);snap(m,'4.7 75');run(.37,75);snap(m,'0.37 75');run(2,0,{now:false});snap(m,'2 0 park');run(9,0,{now:false});snap(m,'9 0 park');
const a=snaps.map(x=>[x.name,x.act,[x.turn,x.breath,x.tt].join(','),x.pose.join(','),x.bones.join(','),x.tail.join(','),x.tailN].join('|')).join('\n');fs.mkdirSync(R+'test/resources/tiger',{recursive:true});fs.writeFileSync(R+'test/resources/tiger/golden.txt',a+'\n');
const pick=(a)=>{const i=s.indexOf('const '+a+'=`')+a.length+8;return s.slice(i,s.indexOf('`;',i))};
let k='package com.canis.hejje.ui.live\n\n/** The tiger\'s shaders (GLSL ES 1.00): its body with the stripes painted by position, its tail, and its shadow. */\ninternal object TigerShaders {\n';
for(const[a,b]of[['BODY_V','VS'],['BODY_F','FS'],['TAIL_V','TVS'],['TAIL_F','TFS'],['SHADE_V','SVS'],['SHADE_F','SFS']]){const src=pick(b);k+=`    const val ${a} = """${src.replace(/;(?=[a-z])(?![^(]*\))/g,';\n')}"""\n\n`}
fs.writeFileSync(R+'main/java/com/canis/hejje/ui/live/TigerShaders.kt',k.trimEnd()+'\n}\n');
console.log(nv,f.length,out.length,a.length,snaps.map(x=>x.act),T.KEYS.length,k.length)
