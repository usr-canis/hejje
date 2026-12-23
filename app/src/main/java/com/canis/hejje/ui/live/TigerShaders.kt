package com.canis.hejje.ui.live

/** The tiger's shaders (GLSL ES 1.00): its body with the stripes painted by position, its tail, and its shadow. */
internal object TigerShaders {
    const val BODY_V = """precision highp float;
attribute vec3 p;
attribute vec3 n;
attribute vec4 j;
attribute vec4 w;
uniform vec4 B[51];
uniform vec4 V;
uniform vec4 C;
uniform float ol,br;
uniform vec2 bl;
varying vec3 r,rn,wn;
varying float dz;
void main(){vec3 q=p/16000.*32767.;
vec3 nn=normalize(n);
float bs=(q.y>0.?bl.x:bl.y)*exp(-(pow((q.x-.44)/.15,2.)+pow((abs(q.y)-.095)/.06,2.)))*smoothstep(.76,.93,q.z);
vec4 h=vec4(q+vec3(0.,0.,.075*bs)+nn*(br*smoothstep(.6,0.,abs(q.x+.05))*step(.5,q.z)),1.);
vec3 a=vec3(0.),m=vec3(0.);
for(int i=0;i<4;i++){float k=i==0?w.x:i==1?w.y:i==2?w.z:w.w;
int b=int((i==0?j.x:i==1?j.y:i==2?j.z:j.w)+.5)*3;
vec4 x=B[b],y=B[b+1],z=B[b+2];
a+=k*vec3(dot(x,h),dot(y,h),dot(z,h));
m+=k*vec3(dot(x.xyz,nn),dot(y.xyz,nn),dot(z.xyz,nn));}
m=normalize(m);
r=q;
rn=nn;
wn=m;
vec2 e=vec2(a.x*V.x-a.y*V.y,a.x*V.y+a.y*V.x);
vec2 en=vec2(m.x*V.x-m.y*V.y,m.x*V.y+m.y*V.x);
vec2 s=vec2(e.x,e.y*V.w+a.z*V.z);
float d=e.y*V.z-a.z*V.w;
dz=d;
s/=1.+d*.05;
s=s*C.xy+C.zw;
vec2 sn=vec2(en.x,en.y*V.w+m.z*V.z);
s+=normalize(sn+1e-5)*ol*C.xy;
gl_Position=vec4(s,d*.12+(ol>0.?.06:0.),1.);}"""

    const val BODY_F = """#extension GL_OES_standard_derivatives:enable
precision highp float;
varying vec3 r,rn,wn;
varying float dz;
uniform float dark,mode,shut;
uniform vec3 line;
uniform vec4 V;
float hs(vec3 p){return fract(sin(dot(p,vec3(12.99,78.23,37.72)))*43758.5);}
float ns(vec3 p){vec3 i=floor(p),f=fract(p);
f=f*f*(3.-2.*f);
return mix(mix(mix(hs(i),hs(i+vec3(1,0,0)),f.x),mix(hs(i+vec3(0,1,0)),hs(i+vec3(1,1,0)),f.x),f.y),mix(mix(hs(i+vec3(0,0,1)),hs(i+vec3(1,0,1)),f.x),mix(hs(i+vec3(0,1,1)),hs(i+vec3(1,1,1)),f.x),f.y),f.z);}
void main(){vec3 col;
if(mode>.5){gl_FragColor=vec4(line,1.);
return;}
vec3 O=vec3(.945,.49,.115),W=vec3(.985,.95,.885),K=vec3(.105,.085,.075);
float ay=abs(r.y);
float nz=ns(r*9.),n2=ns(r*vec3(5.,6.,5.)+7.);
float head=smoothstep(-.145,-.075,dot(r-vec3(.985,0.,.985),vec3(.8,0.,.6)));
vec3 g=(r-vec3(.985,0.,.985))/.86+vec3(.93,0.,1.08);
float gy=abs(g.y);
float up=smoothstep(-.75,.35,rn.z+(r.z-.62)*1.8);
col=mix(O*.80,O,up);
col=mix(col,O*vec3(.93,.84,.72),smoothstep(.93,1.02,r.z)*(1.-head)*.7);
float belly=(1.-smoothstep(-.72,-.35,rn.z))*step(.45,r.z)*(1.-head);
belly=max(belly,smoothstep(.10,.02,ay)*smoothstep(.74,.60,r.z)*step(.4,r.z));
col=mix(col,W,belly);
float lg=smoothstep(.56,.46,r.z);
col=mix(col,mix(O,W,.35),lg*.55);
col=mix(col,W,smoothstep(.13,.08,r.z)*.75);
// body stripes: rings round the body, broken and leaning
float wob=(nz-.5)*.10+(n2-.5)*.09;
float x=r.x+wob+ay*.35-(r.z-.8)*.10;
float f=fract(x*5.6);
float wd=mix(.13,.17,smoothstep(.02,.13,ay))+.10*(n2-.4);
float aa=min(.5,fwidth(x*5.6));
float st=smoothstep(wd+aa*.5,wd-.07-aa*.5,abs(f-.5))*(1.-head)*(1.-lg)*smoothstep(.36,.50,r.z)*(1.-belly*.45);
float shoulder=smoothstep(.10,.0,abs(r.x-.46)-.10)*smoothstep(.92,.80,r.z);
st*=1.-.55*shoulder;
float lf=fract((r.z+wob*.7)*11.);
st=max(st,smoothstep(.20,.13,abs(lf-.5))*lg*smoothstep(.12,.17,r.z)*step(.35,ns(r*6.+3.))*(r.x<0.?1.:.55));
// head
vec3 h=g-vec3(.93,0.,1.08);
float a=atan(h.z+.02,abs(h.y));
float fr=smoothstep(.10,.18,h.x);
float ck=smoothstep(.05,-.05,h.z)*smoothstep(.02,.10,h.x);
col=mix(col,W,head*ck);
float brow=smoothstep(.045,.02,length(vec2(abs(h.y)-.085,(h.z-.105)*1.2)))*fr;
col=mix(col,W,brow*head);
float hs1=smoothstep(.24,.12,abs(fract((h.z*1.6+abs(h.y)*.55+(nz-.5)*.05)*8.)-.5))*smoothstep(.09,.13,h.z)*smoothstep(.20,.05,gy);
float hb=smoothstep(.24,.13,abs(fract((g.x+(nz-.5)*.07+gy*.25)*9.)-.5))*smoothstep(.06,-.02,h.x)*step(-.12,h.z);
float cs=smoothstep(.22,.12,abs(fract((h.x*1.1+h.z*.6)*8.5)-.5))*smoothstep(.12,.17,gy)*smoothstep(.12,.0,h.z)*step(-.14,h.z);
st=max(st,head*max(max(hs1,hb),cs*.9)*(1.-brow));
col=mix(col,K,clamp(st,0.,1.)*.95);
float ear=smoothstep(1.225,1.25,g.z);
col=mix(col,rn.x>.15?vec3(.93,.80,.72):mix(O*.82,K,smoothstep(1.285,1.305,g.z)),ear);
vec2 ey=vec2(gy-.080,g.z-1.115);
float ew=smoothstep(.036,.030,length(ey*vec2(1.,1.25)))*step(1.03,g.x);
col=mix(col,K,ew);
vec3 c0=col;
col=mix(col,vec3(.98,.78,.25),smoothstep(.024,.019,length(ey))*step(1.03,g.x));
col=mix(col,vec3(.03),smoothstep(.0125,.009,length(ey))*step(1.03,g.x));
if(shut>.5)col=mix(c0,O,smoothstep(-.012,.0,g.z-1.12)*ew);
col=mix(col,vec3(.80,.43,.40),smoothstep(.040,.030,length(vec2(g.y,(g.z-1.045)*1.4)))*step(1.17,g.x));
col=mix(col,K,smoothstep(.008,.004,abs(g.y))*step(.93,g.z)*step(g.z,1.02)*step(1.15,g.x));
vec2 en=vec2(wn.x*V.x-wn.y*V.y,wn.x*V.y+wn.y*V.x);
vec3 q=normalize(vec3(en,wn.z));
float l=clamp(dot(q,normalize(vec3(-.55,.05,.85))),0.,1.);
float amb=.52+.20*q.z;
float see=clamp(-(q.y*V.z)+q.z*V.w,0.,1.);
col*=amb+.62*l;
col+=pow(1.-see,3.)*mix(vec3(.10,.09,.07),vec3(.16,.17,.15),dark);
col*=mix(1.,.86,dark);
gl_FragColor=vec4(col,1.);}"""

    const val TAIL_V = """precision highp float;
attribute vec3 p;
attribute vec3 n;
attribute vec2 t;
uniform vec4 V;
uniform vec4 C;
uniform float ol;
varying vec2 u;
varying vec3 wn;
void main(){vec3 a=p;
u=t;
wn=n;
vec2 s=vec2(a.x*V.x-a.y*V.y,(a.x*V.y+a.y*V.x)*V.w+a.z*V.z);
float d=(a.x*V.y+a.y*V.x)*V.z-a.z*V.w;
s/=1.+d*.05;
vec2 e=vec2(n.x*V.x-n.y*V.y,(n.x*V.y+n.y*V.x)*V.w+n.z*V.z);
s=(s+normalize(e+1e-5)*ol)*C.xy+C.zw;
gl_Position=vec4(s,d*.12+(ol>0.?.06:0.),1.);}"""

    const val TAIL_F = """precision highp float;
varying vec2 u;
varying vec3 wn;
uniform float dark,mode;
uniform vec3 line;
uniform vec4 V;
void main(){float al=1.;
if(mode>.5){gl_FragColor=vec4(line,1.)*al;
return;}vec3 c=mix(vec3(.945,.49,.115),vec3(.105,.085,.075),max(smoothstep(.90,.93,u.y),smoothstep(.19,.14,abs(fract(u.x)-.5))*smoothstep(.10,.16,u.y)));
vec2 en=vec2(wn.x*V.x-wn.y*V.y,wn.x*V.y+wn.y*V.x);
vec3 q=vec3(en,wn.z);
c*=.66+.48*clamp(dot(q,normalize(vec3(-.55,.05,.85))),0.,1.);
c*=mix(1.,.86,dark);
gl_FragColor=vec4(c,1.)*al;}"""

    const val SHADE_V = """attribute vec2 p;
uniform vec4 V;
uniform vec4 C;
uniform vec4 E;
varying vec2 u;
void main(){u=p;
vec2 a=vec2(E.x+p.x*E.z,E.y+p.y*E.w);
vec2 s=vec2(a.x*V.x-a.y*V.y,(a.x*V.y+a.y*V.x)*V.w);
gl_Position=vec4(s*C.xy+C.zw,.99,1.);}"""

    const val SHADE_F = """precision mediump float;
varying vec2 u;
uniform float dark,al;
void main(){float a=exp(-dot(u,u)*3.2)-.04;
gl_FragColor=vec4(0.,0.,0.,max(a,0.)*mix(.42,.62,dark)*al);}"""
}
