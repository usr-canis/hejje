# One tiger body from soft-joined shapes: x forward, y left, z up; about 2 long.
import numpy as np, json, base64
from skimage.measure import marching_cubes
def cap(p,a,b,ra,rb):
    a=np.array(a,float);b=np.array(b,float);d=b-a;t=np.clip(((p-a)@d)/max(d@d,1e-9),0,1)
    return np.linalg.norm(p-a-t[...,None]*d,axis=-1)-(ra+(rb-ra)*t)
def ell(p,c,r):
    q=(p-np.array(c))/np.array(r);k=np.linalg.norm(q,axis=-1);return (k-1)*min(r)
def smin(a,b,k):
    h=np.clip(.5+.5*(b-a)/k,0,1);return b+(a-b)*h-k*h*(1-h)
# joints
J=dict(pelvis=(-.55,0,.80),spine=(-.12,0,.82),chest=(.36,0,.80),neck=(.62,0,.86),head=(.88,0,.96))
LEG={}
for s,n in((1,'l'),(-1,'r')):
    LEG['f'+n]=[(.46,s*.120,.70),(.36,s*.135,.42),(.44,s*.130,.13),(.52,s*.130,.07)]
    LEG['h'+n]=[(-.56,s*.100,.72),(-.42,s*.130,.44),(-.68,s*.120,.24),(-.58,s*.120,.07)]
def body(p):
    d=ell(p,(-.54,0,.745),(.30,.165,.205))
    d=smin(d,ell(p,(-.12,0,.745),(.50,.184,.195)),.12)
    d=smin(d,cap(p,(-.60,0,.80),(-.86,0,.80),.125,.052),.10)
    d=smin(d,ell(p,(.26,0,.715),(.36,.190,.262)),.12)
    d=smin(d,ell(p,(.40,0,.885),(.22,.080,.105)),.10)
    d=smin(d,cap(p,(.48,0,.80),(.86,0,.945),.180,.148),.10)
    for s in(1,-1):
        d=smin(d,ell(p,(.42,s*.095,.73),(.165,.112,.235)),.07)
        d=smin(d,ell(p,(-.50,s*.078,.68),(.225,.104,.235)),.10)
    return d
HO=np.array([.93,0,1.08]);HN=np.array([.985,0,.985]);HK=.86
def head(p):
    p=(p-HN)/HK+HO
    d=ell(p,(.90,0,1.09),(.215,.195,.185))
    for s in(1,-1):
        d=smin(d,ell(p,(.90,s*.150,1.0),(.115,.085,.150)),.06)
        d=smin(d,ell(p,(1.155,s*.048,.992),(.090,.062,.060)),.03)
    d=smin(d,cap(p,(1.0,0,1.115),(1.185,0,1.045),.088,.052),.05)
    d=smin(d,ell(p,(1.10,0,.93),(.10,.062,.045)),.03)
    for s in(1,-1):
        e=ell(p,(.845,s*.140,1.262),(.045,.068,.075));e=np.maximum(e,-ell(p,(.90,s*.150,1.268),(.040,.044,.052)))
        d=smin(d,e,.03)
    return d*HK
def leg(p,k):
    a,b,c,e=LEG[k];f=k[0]=='f'
    if f:
        d=smin(cap(p,a,b,.115,.088),cap(p,b,c,.084,.060),.05)
        d=smin(d,ell(p,(c[0]+.07,c[1],.065),(.125,.080,.062)),.04)
    else:
        d=smin(cap(p,a,b,.140,.092),cap(p,b,c,.092,.050),.05);d=smin(d,cap(p,c,(c[0]+.03,c[1],.09),.050,.052),.03)
        d=smin(d,ell(p,(c[0]+.12,c[1],.065),(.125,.076,.060)),.04)
    return d
h=.0225
xs=np.arange(-1.0,1.32,h);ys=np.arange(-.42,.42+h,h);zs=np.arange(-.06,1.46,h)
P=np.stack(np.meshgrid(xs,ys,zs,indexing='ij'),-1)
d=smin(body(P),head(P),.08)
for k in LEG:d=smin(d,leg(P,k),.06)
v,f,n,_=marching_cubes(d,0,spacing=(h,)*3);v=v+np.array([xs[0],ys[0],zs[0]])
# smooth normals from the field itself
e=.012
def F(q):
    d=smin(body(q),head(q),.08)
    for k in LEG:d=smin(d,leg(q,k),.06)
    return d
n=np.stack([F(v+np.eye(3)[i]*e)-F(v-np.eye(3)[i]*e) for i in range(3)],-1);n/=np.linalg.norm(n,axis=1,keepdims=True)
if np.einsum('ij,ij->i',np.cross(v[f[:,1]]-v[f[:,0]],v[f[:,2]]-v[f[:,0]]),n[f[:,0]]).mean()<0:f=f[:,::-1]
# weights: 0 pelvis 1 spine 2 chest 3 neck 4 head, then each leg upper lower paw (5..16)
W=np.zeros((len(v),17));x=v[:,0]
def ss(a,b,t):
    t=np.clip((t-a)/(b-a),0,1);return t*t*(3-2*t)
db=body(v);dh=head(v)
w01=ss(-.50,-.14,x);w12=ss(-.02,.38,x);w23=ss(.50,.72,x)
T=np.zeros((len(v),5));T[:,0]=1-w01;T[:,1]=w01*(1-w12);T[:,2]=w12*(1-w23);T[:,3]=w23
hd=ss(-.02,.05,(v@np.array([.8,0,.6]))-(HN@np.array([.8,0,.6])-.165));T*=1-hd[:,None];T[:,4]+=hd
lm=np.zeros((len(v),4,3));best=np.zeros((len(v),4))
for i,k in enumerate(('fl','fr','hl','hr')):
    a,b,c,e_=map(np.array,LEG[k]);s=np.sign(a[1]);dl=leg(v,k)
    inn=ss(.05,-.02,dl)*ss(.74 if k[0]=='f' else .80,.50,v[:,2])*(s*v[:,1]>0)
    z=v[:,2];kz=b[2];cz=c[2]
    lo=ss(kz+.07,kz-.07,z);pw=ss(cz+.03,cz-.05,z) if k[0]=='f' else ss(cz+.05,cz-.05,z)
    lm[:,i,0]=1-lo;lm[:,i,1]=lo*(1-pw);lm[:,i,2]=lo*pw;best[:,i]=inn
j=best.argmax(1);b=best[np.arange(len(v)),j]
W[:,:5]=T*(1-b)[:,None]
for i in range(4):
    m=j==i;W[np.ix_(m,range(5+3*i,8+3*i))]=lm[m,i]*b[m][:,None]
top=np.argsort(-W,1)[:,:4];tw=np.take_along_axis(W,top,1);tw/=tw.sum(1,keepdims=True)
print(len(v),'points',len(f),'triangles')
B=lambda a:base64.b64encode(a.tobytes()).decode()
json.dump(dict(v=B((v*16000).astype('<i2')),n=B((n*127).astype('i1')),f=B(f.astype('<u2')),j=B(top.astype('u1')),w=B(np.round(tw*255).astype('u1')),J=J,L=LEG),open(__import__('pathlib').Path(__file__).with_name('tiger.json'),'w'))
