# Fabrique les paysages de l'application : une image par saison, de jour et de nuit, pour l'écran central et le téléphone.
# python3 dessins/paysages.py ; demande Pillow, Node et Playwright avec Chromium.
import json,os,random,subprocess,sys,tempfile
from PIL import Image
ICI=os.path.dirname(os.path.abspath(__file__));SORTIE=os.path.join(ICI,'../app/src/main/res/drawable-nodpi')
def crete(w,y,amp,seed,pas):
  # ligne de crête douce et irrégulière
  r=random.Random(seed);p=[(-pas,y)];x=-pas
  while x<w+pas:x+=pas*r.uniform(.7,1.3);p.append((x,y-amp*r.uniform(-.55,1)))
  d=f'M{p[0][0]:.0f} {p[0][1]:.0f}'
  for (a,b),(c,e) in zip(p,p[1:]):m=(a+c)/2;d+=f'C{m:.0f} {b:.0f} {m:.0f} {e:.0f} {c:.0f} {e:.0f}'
  def h(x):
    for (a,b),(c,e) in zip(p,p[1:]):
      if a<=x<=c:t=(x-a)/(c-a);t=t*t*(3-2*t);return b+(e-b)*t
    return y
  return d,h
def decor(w,H,hz,nuit,c):
  k=w/1080 if w>=800 else .5;K='s'
  G=lambda i,st,**a:f'<linearGradient id="{i}" x1="0" y1="0" x2="0" y2="1">'+''.join(f'<stop offset="{o}" stop-color="{q}"/>' for o,q in st)+'</linearGradient>'
  o=f'<svg aria-hidden="true" width="{w}" height="{H}" viewBox="0 0 {w} {H}" preserveAspectRatio="xMidYMid slice" style="position:absolute;inset:0;display:block"><defs>'+G(K+'ky',[(0,c['s'][0]),(.45,c['s'][1]),(.8,c['s'][2])])+G(K+'mt',[(0,c['m']),(1,c['mf'])])+G(K+'h1',[(0,c['s1'][0]),(1,c['s1'][1])])+G(K+'h2',[(0,c['s2'][0]),(.85,c['s2'][1])])
  o+=f'<radialGradient id="{K}nu"><stop offset="0" stop-color="#FFFFFF" stop-opacity=".95"/><stop offset=".55" stop-color="#FFFFFF" stop-opacity=".6"/><stop offset="1" stop-color="#FFFFFF" stop-opacity="0"/></radialGradient><radialGradient id="{K}lu"><stop offset="0" stop-color="{"#C9DBFF" if nuit else "#FFE9C4"}" stop-opacity="{.42 if nuit else .75}"/><stop offset="1" stop-color="{"#C9DBFF" if nuit else "#FFF3DC"}" stop-opacity="0"/></radialGradient></defs><rect width="{w}" height="{H}" fill="url(#{K}ky)"/>'
  r=random.Random(11)
  if nuit:
    o+=''.join(f'<circle cx="{r.uniform(0,w):.0f}" cy="{r.uniform(0,hz*.85):.0f}" r="{r.choice([.8,1.1,1.6,2.1])*max(k,.6):.1f}" fill="#FFFFFF" opacity="{r.choice([.35,.55,.8,1])}"/>' for _ in range(int(110*k)))
    mx,my,mr=w*(.72 if w<500 else .535),min(H*.4,H*(.24 if w<500 else .13 if H>600 else .4)),46*k+(-13 if w<500 else 4)
    o+=f'<circle cx="{mx:.0f}" cy="{my:.0f}" r="{mr*4.2:.0f}" fill="url(#{K}lu)"/><circle cx="{mx:.0f}" cy="{my:.0f}" r="{mr:.0f}" fill="#F4EFDD"/><g fill="#D9D2BC" opacity=".55">'+''.join(f'<circle cx="{mx+a*mr:.0f}" cy="{my+b*mr:.0f}" r="{q*mr:.1f}"/>' for a,b,q in((-.35,-.25,.22),(.3,.1,.28),(-.15,.42,.16),(.38,-.45,.12),(-.6,.2,.1)))+'</g>'
  else:
    o+=f'<circle cx="{w*.8:.0f}" cy="{hz*.78:.0f}" r="{w*.42:.0f}" fill="url(#{K}lu)"/>'
  A=min(H-hz+hz*.35,190*k if H>600 else H*.3)
  haut=H>600
  # trois coteaux : rangs lointains, parcelles, puis ceps au premier plan
  def rangs(h,bas,pas,pente,seed):
    r=random.Random(seed);o='';x=-60*k
    while x<w+60:
      L=r.uniform(190,330)*k+30;q=pente*r.choice([-1.5,-.7,.8,1.6]);e=x+L-pas*1.6
      while x<e:
        y=h(x)+2;dy=bas-y;xm=x+q*dy*.45;xe=x+q*dy;x+=pas
        if dy>6:o+=f'M{x:.1f} {y:.1f}Q{xm:.1f} {y+dy*.5:.1f} {xe:.1f} {bas:.1f}'
      x+=pas*1.6
    return o
  def ceps(h,vx,vy,bas,n,t,ec=1.9):
    # chaque rang : une haie de ceps taillés, de plus en plus grande vers l'avant
    v='';c='';pd='';el=lambda x,y,a,b:f'M{x-a:.1f} {y:.1f}a{a:.1f} {b:.1f} 0 1 0 {2*a:.1f} 0a{a:.1f} {b:.1f} 0 1 0 {-2*a:.1f} 0'
    P=[.13*1.085**i for i in range(26)]
    for p in P:
      for a in range(-n,n+1):
        x=vx+a*(w*ec/n)*p;y=vy+(bas-vy)*p;z=t*p
        if -z<x<w+z and y>h(x)+z*.35:
          v+=el(x,y-z*.62,z*.44,z*.34);c+=el(x-z*.03,y-z*.8,z*.33,z*.13);pd+=f'M{x:.1f} {y-z*.4:.1f}V{y:.1f}'
    return v,c,pd
  def arbres(h,seed,n,t):
    r=random.Random(seed);o=''
    for _ in range(n):
      c=r.uniform(0,w)
      for _ in range(r.randint(1,3)):
        x=c+r.gauss(0,t*1.2);z=t*r.uniform(.6,1);y=h(x)-z*.75;o+=f'M{x-z*.5:.1f} {y:.1f}a{z*.5:.1f} {z*.55:.1f} 0 1 0 {z:.1f} 0a{z*.5:.1f} {z*.55:.1f} 0 1 0 {-z:.1f} 0M{x-z*.05:.1f} {y:.1f}h{z*.1:.1f}V{h(x)+2:.1f}h{-z*.1:.1f}z'
    return o
  rang=c['rang']
  A=A*(1 if haut else 1.15)
  d,h=crete(w,hz-A*.62,A*.34,5,300*k+60);y2=hz-A*.05
  o+=f'<path d="{d}V{H}H0Z" fill="url(#{K}mt)"/><path d="{rangs(h,y2+A*.2,(11*k+3),.9,4)}" fill="none" stroke="{rang[0]}" stroke-width="{1.3*k+.5:.1f}" opacity=".5"/>'
  d,h=crete(w,hz-A*.12,A*.26,3,270*k+50)
  o+=f'<path d="{arbres(h,2,int(5*k+2),(26*k+7))}" fill="{c["f1"]}" opacity=".8"/><path d="{d}V{H}H0Z" fill="url(#{K}h1)"/><path d="{rangs(h,hz+A*.62,(19*k+4),1.1,6)}" fill="none" stroke="{rang[1]}" stroke-width="{2.6*k+.7:.1f}" stroke-dasharray="{5*k+2:.1f} {3.4*k+1.2:.1f}" opacity=".62"/>'
  d,h=crete(w,hz+A*(.36 if haut else .16),A*(.16 if haut else .07),8,380*k+60);bas=min(H-2,hz+A*(1.9 if haut else 1.25));vi,ca,pd=ceps(h,w*.56,hz-A*(.25 if haut else .12),bas,14 if w>500 else 11,(58*k+8) if haut else (30*k+7),2.3 if haut else 3.6)
  vc=c['ceps']
  o+=f'<linearGradient id="{K}fo" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="{c["s2"][1]}" stop-opacity="0"/><stop offset="1" stop-color="{c["s2"][1]}"/></linearGradient><path d="{d}V{H}H0Z" fill="url(#{K}h2)"/><path d="{pd}" stroke="{vc[2]}" stroke-width="{3*k+.7:.1f}"/><path d="{vi}" fill="{vc[0]}"/><path d="{ca}" fill="{vc[1]}" opacity=".7"/>'
  yf=hz+A*(.8 if haut else .75);o+=f'<rect x="0" y="{yf:.0f}" width="{w}" height="{bas-yf+1:.0f}" fill="url(#{K}fo)"/><rect x="0" y="{bas:.0f}" width="{w}" height="{max(0,H-bas):.0f}" fill="{c["s2"][1]}"/></svg>'
  return o

def melange(a,b,t):
  x,y=([int(q[i:i+2],16) for i in(1,3,5)] for q in(a,b));return '#'+''.join(f'{round(p+(q-p)*t):02X}' for p,q in zip(x,y))
# s ciel, m/mf coteau lointain, s1 parcelles, f1 arbres, s2 premier plan, rang rangs de vigne, ceps haie/dessus/pied
JOUR=dict(
 neige=dict(s=['#8DA9C4','#BDD1E3','#E6EEF6'],m='#A9C0D6',mf='#CBDAE8',s1=['#BED0E0','#D3E0EB'],f1='#7F9DB2',s2=['#E3ECF4','#DDE7EF'],rang=('#7F9BB3','#6E8AA2'),ceps=('#8AA0AE','#FFFFFF','#6B7F8D')),
 hiver=dict(s=['#8FAEC9','#C3D5E4','#EDF1F3'],m='#A9B7BE',mf='#C2C9C4',s1=['#B7B9A6','#C9C7B4'],f1='#8A9187',s2=['#C3BCA4','#DDE7EF'],rang=('#8B958F','#8A7B66'),ceps=('#8E7A66','#B7A48C','#5F4D3E')),
 printemps=dict(s=['#7FB2E0','#B9DAF2','#EAF5F6'],m='#A3C9B4',mf='#C1DDB8',s1=['#A9D08E','#C2DFA0'],f1='#7FB47A',s2=['#B4D894','#DDE7EF'],rang=('#7FAE92','#79A865'),ceps=('#7DB35E','#B5DB86','#7A6044')),
 ete=dict(s=['#5FA3DF','#A6D2F1','#F6EFD9'],m='#8DB79A',mf='#AECB95',s1=['#93BA6A','#B0C877'],f1='#5F9359',s2=['#A5C46E','#DDE7EF'],rang=('#6C9C78','#5F8D44'),ceps=('#4F8A3E','#85B553','#6B5238')),
 automne=dict(s=['#8FB0CB','#D3D9DB','#F8E6CB'],m='#C2AE94',mf='#DDBB8B',s1=['#DBA560','#E6BC78'],f1='#B9743C',s2=['#DDB277','#DDE7EF'],rang=('#A98A6C','#B5662E'),ceps=('#C4622D','#EBA94B','#6B4A33')))
def nuit(j):
  g=lambda q,t=.8:melange(q,'#0A1734',t)
  return dict(s=['#060C1C','#12224A','#2D4A7E'],m=g(j['m'],.84),mf=g(j['mf'],.8),s1=[g(q,.84) for q in j['s1']],f1=g(j['f1'],.88),s2=[g(j['s2'][0],.82),'#0B1322'],rang=tuple(g(q,.9) for q in j['rang']),ceps=(g(j['ceps'][0],.84),g(j['ceps'][1],.72),g(j['ceps'][2],.92)))
MAISON=dict(
 neige=dict(snow=True,winter=True,lawn='#F3F8FB',tree=['#2F5D50','#FFFFFF'],roof='#A5523C'),
 hiver=dict(nu=True,lawn='#A7B08C',tree=['#3F6B55','#4E7D64'],roof='#A5523C'),
 printemps=dict(lawn='#9CCB74',tree=['#E9A9BF','#F7D3DE'],roof='#A5523C'),
 ete=dict(lawn='#86B455',tree=['#4E8A3F','#73AB52'],roof='#A5523C'),
 automne=dict(lawn='#B9B25E',tree=['#CF6A2C','#EDA63F'],roof='#A5523C'))
def maison(t,n):
  r=subprocess.run(['node','-e','const m=require(process.argv[1]);console.log(JSON.stringify(m(JSON.parse(process.argv[2]),-0.55)))',os.path.join(ICI,'maison.js'),json.dumps({**t,'night':n})],capture_output=True,text=True,check=True)
  return ''.join(f'<path d="{d}" fill="{c}"/>' for d,c in json.loads(r.stdout))
def nuage():
  r=random.Random(5);o=''
  for i in range(9):
    a=(i-4)/4;o+=f'<ellipse cx="{240+a*171:.0f}" cy="{130-40*(1-a*a)+r.uniform(-9,9):.0f}" rx="{90*(1.05-.45*abs(a)):.0f}" ry="{90*(.62-.25*abs(a)):.0f}"/>'
  return f'<svg width="480" height="200"><radialGradient id="n"><stop offset="0" stop-color="#FFF" stop-opacity=".95"/><stop offset=".55" stop-color="#FFF" stop-opacity=".6"/><stop offset="1" stop-color="#FFF" stop-opacity="0"/></radialGradient><g fill="url(#n)">{o}</g></svg>'
pages=[('nuage',480,200,1,nuage())]
for s in JOUR:
  for n in(False,True):
    c=nuit(JOUR[s]) if n else JOUR[s];q='nuit' if n else 'jour'
    pages.append((f'central_{s}_{q}',1080,840,1.5,decor(1080,840,385,n,c)[:-6]+maison(MAISON[s],n)+'</svg>'))
    pages.append((f'tel_{s}_{q}',390,140,3.5,decor(390,140,76,n,c)))
d=tempfile.mkdtemp()
for i,p in enumerate(pages):open(f'{d}/{i}.html','w').write(f'<!doctype html><meta charset=utf-8><body style="margin:0;position:relative;width:{p[1]}px;height:{p[2]}px;overflow:hidden">{p[4]}</body>')
open(d+'/l.json','w').write(json.dumps([[p[0],p[1],p[2],p[3]] for p in pages]))
subprocess.run(['node','-e',"""const{chromium}=require('playwright'),d=process.argv[1],l=JSON.parse(require('fs').readFileSync(d+'/l.json'));
(async()=>{const b=await chromium.launch();await Promise.all([0,1,2].map(async k=>{for(let i=k;i<l.length;i+=3){const[n,w,h,s]=l[i],p=await b.newPage({viewport:{width:w,height:h},deviceScaleFactor:s});await p.goto('file://'+d+'/'+i+'.html');await p.screenshot({path:d+'/'+n+'.png',omitBackground:true});await p.close()}}));await b.close()})()""",d],check=True)
for p in pages:Image.open(f'{d}/{p[0]}.png').convert('RGBA' if p[0]=='nuage' else 'RGB').save(f'{SORTIE}/{p[0]}.webp',quality=82,method=6)
print(len(pages),sum(os.path.getsize(f'{SORTIE}/{p[0]}.webp') for p in pages)//1024,'Ko')
