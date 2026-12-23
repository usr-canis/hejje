// The tiger: one skinned body, posed from numbers and drawn over the map.
const TigerKit=(()=>{
const b64=(s,T)=>{const u=Uint8Array.from(atob(s),c=>c.charCodeAt(0));return new T(u.buffer)};
const mul=(a,b)=>{const o=new Float32Array(12);for(let r=0;r<3;r++)for(let c=0;c<4;c++)o[r*4+c]=a[r*4]*b[c]+a[r*4+1]*b[4+c]+a[r*4+2]*b[8+c]+(c===3?a[r*4+3]:0);return o};
const ap=(m,p)=>[0,1,2].map(r=>m[r*4]*p[0]+m[r*4+1]*p[1]+m[r*4+2]*p[2]+m[r*4+3]);
// turn about pivot: p nose down, y to the left, r roll
const rot=(c,p=0,y=0,r=0)=>{const cp=Math.cos(p),sp=Math.sin(p),cy=Math.cos(y),sy=Math.sin(y),cr=Math.cos(r),sr=Math.sin(r);
 const R=[cy*cp,cy*sp*sr-sy*cr,cy*sp*cr+sy*sr, sy*cp,sy*sp*sr+cy*cr,sy*sp*cr-cy*sr, -sp,cp*sr,cp*cr],o=new Float32Array(12);
 for(let i=0;i<3;i++){o[i*4]=R[i*3];o[i*4+1]=R[i*3+1];o[i*4+2]=R[i*3+2];o[i*4+3]=c[i]-R[i*3]*c[0]-R[i*3+1]*c[1]-R[i*3+2]*c[2]}return o};
const KEYS=['rp','rr','sp','sy','cp','cy','np','ny','hp','hy','hr'],LEGS=['fl','fr','hl','hr_'];LEGS.forEach(l=>KEYS.push(l+'u',l+'l',l+'p',l+'o',l+'x',l+'z',l+'a',l+'w'));KEYS.push('ts','up','ik','td','tu','ty','st');
const N=KEYS.length,ix=Object.fromEntries(KEYS.map((k,i)=>[k,i])),P=o=>{const a=new Float32Array(N);for(const k in o)a[ix[k]]=o[k];return a};
const T2=Math.PI*2,fr=x=>x-Math.floor(x),sm=(a,b,x)=>{x=Math.min(1,Math.max(0,(x-a)/(b-a)));return x*x*(3-2*x)};
// One paw. Planted, it goes straight back with the road. In the air it follows one curve that leaves and
// meets the road at the road's own speed, so nothing snaps: it trails, folds, overreaches and comes down.
function paw(o,l,ph,duty,S,lift,front){ph=fr(ph);let x,z,a,w;const heel=front?.05:.10;
 if(ph<duty){const p=ph/duty,e=sm(.25,1,p)**1.2;x=S*(1-2*p);z=heel*e;a=.6*e;w=Math.sin(Math.PI*p)**.7}
 else{const q=(ph-duty)/(1-duty),v=-2*S*(1-duty)/duty,q2=q*q,q3=q2*q;x=-S*(2*q3-3*q2+1)+v*(q3-2*q2+q)+S*(3*q2-2*q3)+v*(q3-q2);
  const b=Math.sin(Math.PI*q**.85)**1.25;z=heel*(1-sm(0,.45,q))+lift*b;a=.6*(1-sm(.15,.9,q))+(front?.8:.4)*b*(1-sm(.35,1,q))-.10*Math.sin(Math.PI*sm(.6,1,q));w=-.35*b}
 o[ix[l+'x']]=x;o[ix[l+'z']]=z;o[ix[l+'a']]=a;o[ix[l+'w']]=w}
// The three gaits as numbers. Between two of them the numbers change, never two pictures mixed.
//        paws: fl fr hl hr        on the road, stride, lift, hind ahead, bob, flex, roll, sway, neck, drop, tail
const GA=[{f:[.75,.25,0,.5],d:.64,S:.31,l:.10,h:0,  b:.006,x:0,  r:.075,y:.13,n:.26,u:-.05, td:.80,tu:.95,ts:.5},
          {f:[.5,1,0,.5],   d:.46,S:.40,l:.16,h:.05,b:.022,x:.10,r:.035,y:.09,n:.16,u:-.05, td:.70,tu:1.0,ts:.42},
          {f:[.44,.57,0,.12],d:.27,S:.60,l:.20,h:.16,b:.030,x:1,  r:.015,y:.02,n:.14,u:-.035,td:.66,tu:.95,ts:.80}];
function gait(ph,g,short=1){const i=Math.min(1,Math.floor(g)),k=sm(0,1,g-i),A=GA[i],Z=GA[i+1],m=n=>A[n]+(Z[n]-A[n])*k,w=Math.sin(ph*T2),c=Math.cos(ph*T2),fx=m('x'),f=Math.cos((ph-.02)*T2),f2=Math.cos((ph-.10)*T2),y=m('y')*short,b2=Math.cos((2*ph-.08)*T2);
 const o=P({ik:1,up:m('u')+m('b')*b2+fx*.02*Math.cos((ph+.62)*T2),rr:m('r')*w*short,sy:y*c,cy:-y*1.35*Math.cos((ph-.06)*T2),ny:y*.45*c,hr:-m('r')*.7*w,
  rp:-.24*fx*f,sp:.26*fx*f,cp:.20*fx*f2,st:-.075*fx*f,np:m('n')+(1-fx)*.035*b2-.20*fx*f2,hp:-m('n')*.8+.02*b2-.02*fx*f,ts:m('ts'),td:m('td')+.05*fx*f2,tu:m('tu')});
 LEGS.forEach((l,j)=>{paw(o,l,ph+A.f[j]+(Z.f[j]-A.f[j])*k,m('d'),m('S')*short,m('l')*(.6+.4*short),j<2);// As filmed: the hind legs push off close together under the body, and open only as they swing forward, to
  // pass outside the front legs. The front paws land near the middle line.
  const s=j%2?-1:1,q=o[ix[l+'x']]/(m('S')*short);o[ix[l+'o']]=s*(j<2?-.05-.03*fx:-.055+fx*(.215*sm(-.25,.95,q)-.02));
  o[ix[l+'x']]+=j<2?.03+.03*fx:m('h')});return o}
const G={
 walk:ph=>gait(ph,0),trot:ph=>gait(ph,1),run:ph=>gait(ph,2),
 stand:()=>P({np:.04,hp:-.02,ts:.6,td:.95,tu:1.1}),
 sit(t){return P({rp:-.50,np:.12,hp:.34,hy:-.35,ny:-.15,flu:.48,fru:.48,fll:0,frl:0,hlu:-.42,hr_u:-.42,hll:1.29,hr_l:1.29,hlp:-1.02,hr_p:-1.02,hlo:-.18,hr_o:.18,ts:.7,td:.35,tu:.1,ty:.55})},
 groom(t){const l=Math.sin(t*5.2),o=G.sit();o[ix.np]=.50+.03*l;o[ix.hp]=.55+.10*l;o[ix.hy]=.10;o[ix.ny]=.10;o[ix.hr]=.12;o[ix.flu]=-.85+.03*l;o[ix.fll]=-1.15+.05*l;o[ix.flp]=1.15;o[ix.flo]=.12;return o},
 look(t){const o=G.sit();o[ix.hy]=-.35+.6*Math.sin(t*.55);o[ix.ny]=-.15+.32*Math.sin(t*.55);return o},
 lie:()=>P({np:.05,hp:0,flu:.9,fru:.9,fll:-2.1,frl:-2.1,flp:1.1,frp:1.1,hlu:-.9,hr_u:-.9,hll:1.29,hr_l:1.29,hlp:-1.05,hr_p:-1.05,hlo:-.15,hr_o:.15,ts:.4,td:.7,tu:.2,ty:.5}),
 sleep:()=>P({rr:.12,sy:.50,cy:.48,ny:.50,cp:.12,np:.88,hp:-.75,hy:.30,hr:-.10,flu:.8,fru:.8,fll:-2.1,frl:-2.1,flp:1.1,frp:1.1,hlu:-.9,hr_u:-.9,hll:1.29,hr_l:1.29,hlp:-1.05,hr_p:-1.05,ts:.06,td:.8,tu:.1,ty:1.5})
};
const VS=`precision highp float;attribute vec3 p;attribute vec3 n;attribute vec4 j;attribute vec4 w;uniform vec4 B[51];uniform vec4 V;uniform vec4 C;uniform float ol,br;uniform vec2 bl;varying vec3 r,rn,wn;varying float dz;
void main(){vec3 q=p/16000.*32767.;vec3 nn=normalize(n);float bs=(q.y>0.?bl.x:bl.y)*exp(-(pow((q.x-.44)/.15,2.)+pow((abs(q.y)-.095)/.06,2.)))*smoothstep(.76,.93,q.z);vec4 h=vec4(q+vec3(0.,0.,.075*bs)+nn*(br*smoothstep(.6,0.,abs(q.x+.05))*step(.5,q.z)),1.);vec3 a=vec3(0.),m=vec3(0.);
for(int i=0;i<4;i++){float k=i==0?w.x:i==1?w.y:i==2?w.z:w.w;int b=int((i==0?j.x:i==1?j.y:i==2?j.z:j.w)+.5)*3;vec4 x=B[b],y=B[b+1],z=B[b+2];a+=k*vec3(dot(x,h),dot(y,h),dot(z,h));m+=k*vec3(dot(x.xyz,nn),dot(y.xyz,nn),dot(z.xyz,nn));}
m=normalize(m);r=q;rn=nn;wn=m;
vec2 e=vec2(a.x*V.x-a.y*V.y,a.x*V.y+a.y*V.x);vec2 en=vec2(m.x*V.x-m.y*V.y,m.x*V.y+m.y*V.x);vec2 s=vec2(e.x,e.y*V.w+a.z*V.z);float d=e.y*V.z-a.z*V.w;dz=d;
s/=1.+d*.05;s=s*C.xy+C.zw;vec2 sn=vec2(en.x,en.y*V.w+m.z*V.z);s+=normalize(sn+1e-5)*ol*C.xy;gl_Position=vec4(s,d*.12+(ol>0.?.06:0.),1.);}`;
const FS=`#extension GL_OES_standard_derivatives:enable
precision highp float;varying vec3 r,rn,wn;varying float dz;uniform float dark,mode,shut;uniform vec3 line;uniform vec4 V;
float hs(vec3 p){return fract(sin(dot(p,vec3(12.99,78.23,37.72)))*43758.5);}
float ns(vec3 p){vec3 i=floor(p),f=fract(p);f=f*f*(3.-2.*f);return mix(mix(mix(hs(i),hs(i+vec3(1,0,0)),f.x),mix(hs(i+vec3(0,1,0)),hs(i+vec3(1,1,0)),f.x),f.y),mix(mix(hs(i+vec3(0,0,1)),hs(i+vec3(1,0,1)),f.x),mix(hs(i+vec3(0,1,1)),hs(i+vec3(1,1,1)),f.x),f.y),f.z);}
void main(){vec3 col;if(mode>.5){gl_FragColor=vec4(line,1.);return;}
vec3 O=vec3(.945,.49,.115),W=vec3(.985,.95,.885),K=vec3(.105,.085,.075);float ay=abs(r.y);
float nz=ns(r*9.),n2=ns(r*vec3(5.,6.,5.)+7.);
float head=smoothstep(-.145,-.075,dot(r-vec3(.985,0.,.985),vec3(.8,0.,.6)));vec3 g=(r-vec3(.985,0.,.985))/.86+vec3(.93,0.,1.08);float gy=abs(g.y);
float up=smoothstep(-.75,.35,rn.z+(r.z-.62)*1.8);col=mix(O*.80,O,up);col=mix(col,O*vec3(.93,.84,.72),smoothstep(.93,1.02,r.z)*(1.-head)*.7);
float belly=(1.-smoothstep(-.72,-.35,rn.z))*step(.45,r.z)*(1.-head);belly=max(belly,smoothstep(.10,.02,ay)*smoothstep(.74,.60,r.z)*step(.4,r.z));col=mix(col,W,belly);
float lg=smoothstep(.56,.46,r.z);col=mix(col,mix(O,W,.35),lg*.55);col=mix(col,W,smoothstep(.13,.08,r.z)*.75);
// body stripes: rings round the body, broken and leaning
float wob=(nz-.5)*.10+(n2-.5)*.09;float x=r.x+wob+ay*.35-(r.z-.8)*.10;float f=fract(x*5.6);float wd=mix(.13,.17,smoothstep(.02,.13,ay))+.10*(n2-.4);
float aa=min(.5,fwidth(x*5.6));float st=smoothstep(wd+aa*.5,wd-.07-aa*.5,abs(f-.5))*(1.-head)*(1.-lg)*smoothstep(.36,.50,r.z)*(1.-belly*.45);
float shoulder=smoothstep(.10,.0,abs(r.x-.46)-.10)*smoothstep(.92,.80,r.z);st*=1.-.55*shoulder;
float lf=fract((r.z+wob*.7)*11.);st=max(st,smoothstep(.20,.13,abs(lf-.5))*lg*smoothstep(.12,.17,r.z)*step(.35,ns(r*6.+3.))*(r.x<0.?1.:.55));
// head
vec3 h=g-vec3(.93,0.,1.08);float a=atan(h.z+.02,abs(h.y));float fr=smoothstep(.10,.18,h.x);
float ck=smoothstep(.05,-.05,h.z)*smoothstep(.02,.10,h.x);col=mix(col,W,head*ck);float brow=smoothstep(.045,.02,length(vec2(abs(h.y)-.085,(h.z-.105)*1.2)))*fr;col=mix(col,W,brow*head);
float hs1=smoothstep(.24,.12,abs(fract((h.z*1.6+abs(h.y)*.55+(nz-.5)*.05)*8.)-.5))*smoothstep(.09,.13,h.z)*smoothstep(.20,.05,gy);float hb=smoothstep(.24,.13,abs(fract((g.x+(nz-.5)*.07+gy*.25)*9.)-.5))*smoothstep(.06,-.02,h.x)*step(-.12,h.z);float cs=smoothstep(.22,.12,abs(fract((h.x*1.1+h.z*.6)*8.5)-.5))*smoothstep(.12,.17,gy)*smoothstep(.12,.0,h.z)*step(-.14,h.z);
st=max(st,head*max(max(hs1,hb),cs*.9)*(1.-brow));
col=mix(col,K,clamp(st,0.,1.)*.95);
float ear=smoothstep(1.225,1.25,g.z);col=mix(col,rn.x>.15?vec3(.93,.80,.72):mix(O*.82,K,smoothstep(1.285,1.305,g.z)),ear);
vec2 ey=vec2(gy-.080,g.z-1.115);float ew=smoothstep(.036,.030,length(ey*vec2(1.,1.25)))*step(1.03,g.x);col=mix(col,K,ew);vec3 c0=col;col=mix(col,vec3(.98,.78,.25),smoothstep(.024,.019,length(ey))*step(1.03,g.x));col=mix(col,vec3(.03),smoothstep(.0125,.009,length(ey))*step(1.03,g.x));if(shut>.5)col=mix(c0,O,smoothstep(-.012,.0,g.z-1.12)*ew);
col=mix(col,vec3(.80,.43,.40),smoothstep(.040,.030,length(vec2(g.y,(g.z-1.045)*1.4)))*step(1.17,g.x));col=mix(col,K,smoothstep(.008,.004,abs(g.y))*step(.93,g.z)*step(g.z,1.02)*step(1.15,g.x));
vec2 en=vec2(wn.x*V.x-wn.y*V.y,wn.x*V.y+wn.y*V.x);vec3 q=normalize(vec3(en,wn.z));float l=clamp(dot(q,normalize(vec3(-.55,.05,.85))),0.,1.);float amb=.52+.20*q.z;float see=clamp(-(q.y*V.z)+q.z*V.w,0.,1.);
col*=amb+.62*l;col+=pow(1.-see,3.)*mix(vec3(.10,.09,.07),vec3(.16,.17,.15),dark);col*=mix(1.,.86,dark);gl_FragColor=vec4(col,1.);}`;
const TVS=`precision highp float;attribute vec3 p;attribute vec3 n;attribute vec2 t;uniform vec4 V;uniform vec4 C;uniform float ol;varying vec2 u;varying vec3 wn;void main(){vec3 a=p;u=t;wn=n;vec2 s=vec2(a.x*V.x-a.y*V.y,(a.x*V.y+a.y*V.x)*V.w+a.z*V.z);float d=(a.x*V.y+a.y*V.x)*V.z-a.z*V.w;s/=1.+d*.05;vec2 e=vec2(n.x*V.x-n.y*V.y,(n.x*V.y+n.y*V.x)*V.w+n.z*V.z);s=(s+normalize(e+1e-5)*ol)*C.xy+C.zw;gl_Position=vec4(s,d*.12+(ol>0.?.06:0.),1.);}`;
const TFS=`precision highp float;varying vec2 u;varying vec3 wn;uniform float dark,mode;uniform vec3 line;uniform vec4 V;void main(){float al=1.;if(mode>.5){gl_FragColor=vec4(line,1.)*al;return;}vec3 c=mix(vec3(.945,.49,.115),vec3(.105,.085,.075),max(smoothstep(.90,.93,u.y),smoothstep(.19,.14,abs(fract(u.x)-.5))*smoothstep(.10,.16,u.y)));vec2 en=vec2(wn.x*V.x-wn.y*V.y,wn.x*V.y+wn.y*V.x);vec3 q=vec3(en,wn.z);c*=.66+.48*clamp(dot(q,normalize(vec3(-.55,.05,.85))),0.,1.);c*=mix(1.,.86,dark);gl_FragColor=vec4(c,1.)*al;}`;
const SVS=`attribute vec2 p;uniform vec4 V;uniform vec4 C;uniform vec4 E;varying vec2 u;void main(){u=p;vec2 a=vec2(E.x+p.x*E.z,E.y+p.y*E.w);vec2 s=vec2(a.x*V.x-a.y*V.y,(a.x*V.y+a.y*V.x)*V.w);gl_Position=vec4(s*C.xy+C.zw,.99,1.);}`;
const SFS=`precision mediump float;varying vec2 u;uniform float dark,al;void main(){float a=exp(-dot(u,u)*3.2)-.04;gl_FragColor=vec4(0.,0.,0.,max(a,0.)*mix(.42,.62,dark)*al);}`;
function make(cv,D){
 const gl=cv.getContext('webgl',{antialias:true,premultipliedAlpha:true,alpha:true});if(!gl)return null;gl.getExtension('OES_standard_derivatives');
 const pr=(v,f)=>{const p=gl.createProgram();for(const[t,s]of[[gl.VERTEX_SHADER,v],[gl.FRAGMENT_SHADER,f]]){const h=gl.createShader(t);gl.shaderSource(h,s);gl.compileShader(h);if(!gl.getShaderParameter(h,gl.COMPILE_STATUS))throw Error(gl.getShaderInfoLog(h));gl.attachShader(p,h)}gl.linkProgram(p);const o={p,u:{},a:{}};for(let i=0,k=gl.getProgramParameter(p,gl.ACTIVE_UNIFORMS);i<k;i++){const n=gl.getActiveUniform(p,i).name.replace('[0]','');o.u[n]=gl.getUniformLocation(p,n)}for(let i=0,k=gl.getProgramParameter(p,gl.ACTIVE_ATTRIBUTES);i<k;i++){const n=gl.getActiveAttrib(p,i).name;o.a[n]=gl.getAttribLocation(p,n)}return o};
 const body=pr(VS,FS),tail=pr(TVS,TFS),shade=pr(SVS,SFS);const buf=(d,t=gl.ARRAY_BUFFER)=>{const b=gl.createBuffer();gl.bindBuffer(t,b);gl.bufferData(t,d,gl.STATIC_DRAW);return b};
 const v=b64(D.v,Int16Array),bn=b64(D.n,Int8Array),f=b64(D.f,Uint16Array),jj=b64(D.j,Uint8Array),ww=b64(D.w,Uint8Array);
 const bv=buf(v),bN=buf(bn),bf=buf(f,gl.ELEMENT_ARRAY_BUFFER),bj=buf(jj),bw=buf(ww),bq=buf(new Float32Array([-1,-1,1,-1,-1,1,1,1])),bt=gl.createBuffer();
 const at=(l,b,n,t,norm,st=0,o=0)=>{if(l==null||l<0)return;gl.bindBuffer(gl.ARRAY_BUFFER,b);gl.enableVertexAttribArray(l);gl.vertexAttribPointer(l,n,t,norm,st,o)};
 const J=D.J,L=D.L,samp=[];for(let i=0;i<v.length/3;i+=17)samp.push(i);
 function bones(q){const g=k=>q[ix[k]],m=[];const root=rot(J.pelvis,g('rp'),0,g('rr'));m[0]=root;m[1]=mul(m[0],rot(J.spine,g('sp'),g('sy')));m[2]=mul(m[1],rot(J.chest,g('cp'),g('cy')));{const e=g('st');for(let q=0;q<3;q++){m[1][q*4+3]+=m[1][q*4]*e*.4;m[2][q*4+3]+=m[2][q*4]*e}}m[3]=mul(m[2],rot(J.neck,g('np'),g('ny')));m[4]=mul(m[3],rot(J.head,g('hp'),g('hy'),g('hr')));
  [['fl','fl',2],['fr','fr',2],['hl','hl',0],['hr','hr_',0]].forEach(([k,l,par],i)=>{const c=L[k],b=5+3*i,Q=m[par],ik=g('ik');let c0=c[0],u=g(l+'u'),lo=g(l+'l'),pw=g(l+'p');
   if(ik>.001){const F=i<2,gl=(F?.34:.10)*g(l+'x')*ik;c0=[c[0][0]+gl,c[0][1],c[0][2]+(F?.02:0)*g(l+'w')*ik];const wx=c[2][0]+g(l+'x')-J.pelvis[0],wz=c[2][2]+g(l+'z');const X=wx+J.pelvis[0]-Q[3],Z=wz-g('up')-Q[11],tx=Q[0]*X+Q[8]*Z-c0[0],tz=Q[2]*X+Q[10]*Z-c0[2],v1=[c[1][0]-c[0][0],c[1][2]-c[0][2]],v2=[c[2][0]-c[1][0],c[2][2]-c[1][2]],A=Math.hypot(...v1),Bn=Math.hypot(...v2);
    const dm=(A+Bn)*.998,sf=.045,d0=Math.hypot(tx,tz),d=d0>dm-sf?dm-sf*Math.exp(-(d0-dm+sf)/sf):Math.max(Math.abs(A-Bn)+.06,d0),th=Math.atan2(tz,tx),al=Math.acos(Math.max(-1,Math.min(1,(A*A+d*d-Bn*Bn)/(2*A*d)))),t1=F?th-al:th+al,kx=A*Math.cos(t1),kz=A*Math.sin(t1),t2=Math.atan2(d*Math.sin(th)-kz,d*Math.cos(th)-kx),wr=a=>Math.atan2(Math.sin(a),Math.cos(a));
    const U=wr(Math.atan2(v1[1],v1[0])-t1),T=wr(Math.atan2(v2[1],v2[0])-t2),pp=Math.atan2(-Q[8],Q[10]);u+=(U-u)*ik;lo+=(wr(T-U)-lo)*ik;pw+=(wr(g(l+'a')-pp-T)-pw)*ik}
   const ub=rot(c[0],u,0,g(l+'o'));ub[3]+=c0[0]-c[0][0];ub[11]+=c0[2]-c[0][2];m[b]=mul(m[par],ub);m[b+1]=mul(m[b],rot(c[1],lo));m[b+2]=mul(m[b+1],rot(c[2],pw))});
  let low=9,cx=0;for(const i of samp){let z=0;for(let k=0;k<4;k++){const w=ww[i*4+k];if(!w)continue;const M=m[jj[i*4+k]];z+=w/255*(M[8]*v[i*3]+M[9]*v[i*3+1]+M[10]*v[i*3+2]+M[11]*16000)}z/=16000;if(z<low)low=z}
  for(const M of m){M[11]+=g('up')-low*(1-g('ik'))}return m}
 function draw(o){ // pose, yaw (screen, clockwise from up), pitch, px per unit, dark, trail: points behind [x,y] in units, t
  const W=cv.width,H=cv.height,s=o.scale;gl.viewport(0,0,W,H);gl.clearColor(0,0,0,0);gl.clear(gl.COLOR_BUFFER_BIT|gl.DEPTH_BUFFER_BIT);
  const M=bones(o.pose),V=[Math.sin(o.yaw),Math.cos(o.yaw),Math.sin(o.pitch),Math.cos(o.pitch)],C=[2*s/W,2*s/H,o.ox||0,o.oy||0];const mid=ap(M[1],[-.1,0,.8]),hd=ap(M[4],[.98,0,.98]),pv=ap(M[0],[-.5,0,.8]);
  gl.enable(gl.BLEND);gl.blendFunc(gl.ONE,gl.ONE_MINUS_SRC_ALPHA);gl.disable(gl.DEPTH_TEST);
  gl.useProgram(shade.p);gl.uniform4fv(shade.u.V,V);gl.uniform4fv(shade.u.C,C);gl.uniform1f(shade.u.dark,o.dark?1:0);at(shade.a.p,bq,2,gl.FLOAT,false);const flat=mid[2]<.5?1.15:1;
  for(const[a,b,c,d]of[[(pv[0]+hd[0])/2-.08,(pv[1]+hd[1])/2,1.05*flat,.50*flat],[pv[0],pv[1],.5,.42],[mid[0]+.35,mid[1],.5,.42]]){gl.uniform4f(shade.u.E,a,b,c,d*.85);gl.uniform1f(shade.u.al,.62);gl.drawArrays(gl.TRIANGLE_STRIP,0,4)}
  ['fl','fr','hl','hr'].forEach((k,i)=>{const p=ap(M[7+3*i],[L[k][3][0]+.05,L[k][3][1],0]);gl.uniform4f(shade.u.E,p[0],p[1],.20,.15);gl.uniform1f(shade.u.al,1.1*Math.exp(-Math.max(0,p[2])*14));gl.drawArrays(gl.TRIANGLE_STRIP,0,4)})
  gl.enable(gl.DEPTH_TEST);const line=o.dark?[.06,.09,.07]:[1,1,1];
  // tail tube: out of the rump, down to the road, then along it
  let nt=0;{const g=k=>o.pose[ix[k]],n=20,L=1.12,ds=L/(n-1),pt=[];let p=[-.80,0,.80];for(let i=0;i<n;i++){const k=i/(n-1),w=ap(M[0],p);pt.push([w[0],w[1],Math.max(.06,w[2]),.043*(1+.75*Math.exp(-k*9))*Math.sqrt(Math.max(0,1-Math.max(0,(k-.9)/.1)**2)),k*L,k]);
   const pi=g('td')*sm(-.1,.35,k)+.9*g('rp')*g('ik')-g('tu')*1.25*sm(.45,1,k),ya=g('ty')*1.5*k+g('ts')*(.20+1.15*k)*Math.sin(o.tt-k*4.6);p=[p[0]-ds*Math.cos(pi)*Math.cos(ya),p[1]+ds*Math.cos(pi)*Math.sin(ya),p[2]-ds*Math.sin(pi)]}
   const R=8,A=[];const ring=i=>{const p=pt[i],q=pt[Math.min(i+1,n-1)],r=pt[Math.max(i-1,0)];let t=[q[0]-r[0],q[1]-r[1],q[2]-r[2]],l=Math.hypot(...t)||1;t=t.map(x=>x/l);let s=[-t[1],t[0],0],ls=Math.hypot(s[0],s[1])||1;s=[s[0]/ls,s[1]/ls,0];const u=[t[1]*s[2]-t[2]*s[1],t[2]*s[0]-t[0]*s[2],t[0]*s[1]-t[1]*s[0]];if(u[2]<0)u.forEach((_,k)=>u[k]*=-1);return k=>{const a=k/R*T2,c=Math.cos(a),e=Math.sin(a),N=[0,1,2].map(h=>s[h]*c+u[h]*Math.sin(a));return[p[0]+(s[0]*c+u[0]*e)*p[3],p[1]+(s[1]*c+u[1]*e)*p[3],p[2]+(s[2]*c+u[2]*e)*p[3],...N,p[4]*6.2,p[5]]}};
   let c=ring(0);for(let i=0;i<n-1;i++){const d=ring(i+1);for(let k=0;k<=R;k++){const x=c(k),y=d(k);if(k===0&&i)A.push(...x);A.push(...x,...y);if(k===R&&i<n-2)A.push(...y)}c=d}
   gl.useProgram(tail.p);gl.uniform4fv(tail.u.V,V);gl.uniform4fv(tail.u.C,C);gl.uniform1f(tail.u.dark,o.dark?1:0);gl.uniform3fv(tail.u.line,line);gl.bindBuffer(gl.ARRAY_BUFFER,bt);gl.bufferData(gl.ARRAY_BUFFER,new Float32Array(A),gl.DYNAMIC_DRAW);at(tail.a.p,bt,3,gl.FLOAT,false,32,0);at(tail.a.n,bt,3,gl.FLOAT,false,32,12);at(tail.a.t,bt,2,gl.FLOAT,false,32,24);nt=A.length/8;
   for(const w of[o.outline/s,0]){gl.uniform1f(tail.u.ol,w);gl.uniform1f(tail.u.mode,w?1:0);gl.drawArrays(gl.TRIANGLE_STRIP,0,nt)}}
  gl.useProgram(body.p);const bu=new Float32Array(204);M.forEach((m,i)=>bu.set(m,i*12));gl.uniform4fv(body.u.B,bu);gl.uniform4fv(body.u.V,V);gl.uniform4fv(body.u.C,C);gl.uniform1f(body.u.dark,o.dark?1:0);gl.uniform3fv(body.u.line,line);gl.uniform1f(body.u.shut,o.shut?1:0);gl.uniform1f(body.u.br,o.breath||0);{const k=o.pose[ix.ik];gl.uniform2f(body.u.bl,o.pose[ix.flw]*k,o.pose[ix.frw]*k)}
  at(body.a.p,bv,3,gl.SHORT,true);at(body.a.n,bN,3,gl.BYTE,true);at(body.a.j,bj,4,gl.UNSIGNED_BYTE,false);at(body.a.w,bw,4,gl.UNSIGNED_BYTE,true);gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER,bf);
  for(const w of[o.outline/s,0]){gl.uniform1f(body.u.ol,w);gl.uniform1f(body.u.mode,w?1:0);gl.drawElements(gl.TRIANGLES,f.length,gl.UNSIGNED_SHORT,0)}
 }
 return{draw,cv}}
/** What the tiger does, from the speed (km/h) alone. Poses run into each other. */
class Mind{
 constructor(){this.t=0;this.ph=0;this.v=0;this.pose=G.stand();this.still=0;this.turn=0;this.act='walk';this.w={}}
 step(dt,v,parked,calm){this.t+=dt;this.v+=(v-this.v)*(1-Math.exp(-dt/.35));const s=this.v;this.still=s<1.5?this.still+dt:0;
  // It keeps a gait until the speed clearly calls for another, then changes within a second.
  if(this.g==null)this.g=this.gw=0;const up=[17,46],dn=[13,38];if(this.gw<2&&s>up[this.gw])this.gw++;else if(this.gw>0&&s<dn[this.gw-1])this.gw--;
  const gd=this.gw-this.g;this.g+=Math.sign(gd)*Math.min(Math.abs(gd),dt/.75);
  const HZ=[.72+Math.min(18,s)*.022,1.28+Math.min(30,Math.max(0,s-14))*.013,1.75+Math.min(1,Math.max(0,s-40)/60)*.6],gi=Math.min(1,Math.floor(this.g)),hz=HZ[gi]+(HZ[gi+1]-HZ[gi])*(this.g-gi),mv=sm(.6,3,s);this.ph+=hz*dt*sm(.2,1.2,s);
  this.tt=(this.tt||0)+dt*(mv?T2*hz*.5*mv+1.7*(1-mv):1.7);
  const t={};if(mv>0||this.still<1.2)t.stand=1;else if(parked){if(this.still<4.2&&!parked.now)t.lie=1;else t.sleep=1}
  else{const c=(this.still-1.2)%26;t[calm?'sit':c<7?'sit':c<17?'groom':'look']=1}
  this.act=mv>.4?['walk','trot','run'][Math.round(this.g)]:Object.keys(t)[0];
  const tau=t.sleep||t.lie?.9:.45,k=1-Math.exp(-dt/tau),q=G[Object.keys(t)[0]](this.t),kk=parked&&parked.now&&!this.set?1:k;this.set=true;
  this.rest=this.rest||G.stand();for(let i=0;i<N;i++)this.rest[i]+=(q[i]-this.rest[i])*kk;
  this.go=(this.go||0)+(mv-(this.go||0))*(1-Math.exp(-dt/.22));const mg=gait(this.ph,this.g,.45+.55*sm(1,9,s));for(let i=0;i<N;i++)this.pose[i]=this.rest[i]+(mg[i]-this.rest[i])*(this.go<.004?0:this.go);
  const wt=this.still>1.2?1:0;this.turn+=(wt-this.turn)*(1-Math.exp(-dt/(wt?.7:.28)));
  this.breath=(t.sleep?.016:t.sit||t.groom||t.look?.009:.004)*Math.sin(this.t*(t.sleep?1.5:2.4));}
}
return{make,Mind,G,gait,KEYS,ix}})();
