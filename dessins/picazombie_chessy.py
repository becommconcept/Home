# Dessine Mme Picazombie, la galette des rois et le coffre de Chessy Zombies, avec les outils de heros_chessy.py.
# Usage : python picazombie_chessy.py dossier 520 96 [picazombie galette coffre], puis enregistrer en webp dans drawable-nodpi.
import os, sys
choisis = sys.argv[4:]; sys.argv = sys.argv[:4] + ['-']
exec(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'heros_chessy.py')).read())
def boite(p, e, m, rot=(0,0,0)):
    bpy.ops.mesh.primitive_cube_add(size=1, location=p, rotation=rot); o=bpy.context.object; o.scale=e; fin(o,m)
    for f in o.data.polygons: f.use_smooth=False
    b=o.modifiers.new('b','BEVEL'); b.width=.03; b.segments=3; return o
TACHES=['#E23B3B','#2F6FE0','#F4C22B','#2FA866','#E86BB0']
def tache(p, r, c, n=None):
    """Une éclaboussure : une goutte épaisse et deux petites."""
    m=mat(c,0,.25); boule(p,(r,r*.35,r),m); boule(V(p)+V((r*1.1,0,-r*.7)),(r*.4,r*.25,r*.4),m); boule(V(p)+V((-r*.8,0,-r*1.1)),(r*.3,r*.2,r*.45),m)
def picazombie():
    vert=mat('#86B36A',0,.55); sombre=mat('#6F9A58',0,.55); blouse=mat('#F1ECE2',0,.75); encre=mat('#1D1B2A',0,.4)
    # blouse évasée, col et nœud
    cone((0,0,.2),(0,0,1.32),.6,.3,blouse,48); boule((0,0,1.3),(.33,.29,.14),blouse); tore((0,0,.22),.59,.045,mat('#D9D2C4',0,.7))
    for s in (-1,1): boule((s*.2,-.1,.1),(.19,.27,.12),encre)
    for i,(x,z,r) in enumerate([(-.24,.95,.07),(.12,1.02,.055),(.02,.66,.09),(-.36,.5,.075),(.3,.55,.08),(-.08,.38,.06),(.16,.82,.04)]):
        R=.6-(z-.2)*.27; y=-math.sqrt(max(.01,R*R-x*x)); tache((x,y,z),r,TACHES[i%5])
    lav=mat('#7B2FA0',0,.5)
    for s in (-1,1): boule((s*.17,-.34,1.3),(.17,.08,.12),lav,(0,s*.35,0))
    boule((0,-.38,1.3),(.07,.07,.07),lav)
    # tête de zombie, d'un visage à la Picasso : un œil plus grand et plus haut, une moitié d'une autre couleur
    boule(T,(.62,.59,.58),vert); jaune=mat('#FFF27A',0,.3,1.1); noir=mat('#17161F',0,.2)
    for az,el,r in ((-26,4,.165),(21,-5,.125)):
        e=sur(az,el,.56); q=(0,0,math.radians(az)); boule(e,(r,.07,r),jaune,q); boule(e+V((-.03,-.07,-.01)),(r*.36,.03,r*.5),noir,q)
        boule(sur(az,el+15,.575),(r*1.25,.09,.06),sombre,(0,math.radians(18 if az<0 else -14),math.radians(az)))
        for d in (-10,0,10): tube([sur(az+d,el+13,.66),sur(az+d*1.5,el+21,.72)],.013,noir)
    tube([sur(4,16,.6),sur(-4,2,.68),sur(-9,-9,.72),sur(2,-10,.62)],.035,mat('#5B8FD0',0,.5))
    tube([sur(-20,-24,.62),sur(-8,-29,.64),sur(5,-22,.64),sur(17,-27,.62)],.036,mat('#D42B45',0,.3))
    for a in (-14,-2,10): tube([sur(a,-19,.64),sur(a,-31,.64)],.012,noir)
    boule(sur(34,-16,.6),(.1,.05,.075),mat('#E86BB0',0,.5),(0,0,math.radians(34))); boule(sur(-42,-14,.6),(.09,.05,.075),mat('#2F6FE0',0,.5),(0,0,math.radians(-42)))
    boule(sur(92,-6,.6),(.09,.1,.13),vert); tore(sur(90,-20,.66),.07,.018,OR,rot=(0,math.radians(90),0)); tore(sur(-90,-20,.66),.07,.018,OR,rot=(0,math.radians(90),0))
    # carré noir avec une mèche grise, et béret rouge penché
    ch=mat('#26222E',0,.5); boule(T+V((0,.13,.05)),(.68,.6,.62),ch)
    for s in (-1,1):
        for i in range(4): tube([T+V((s*(.5+.03*i),.1+.1*i,.25)),T+V((s*.7,.05+.1*i,-.1)),T+V((s*.66,-.02+.1*i,-.5))],.13,ch,[1,1,.5])
    for i,(a,e) in enumerate([(-46,38),(-24,42),(0,42),(24,40),(46,36)]): tube([sur(a,e+18,.58),sur(a,e+4,.66),sur(a+4,e-7,.655)],.12,mat('#B9B4C4',0,.5) if i==1 else ch,[1,1,.5])
    rouge=mat('#C8242F',0,.75); boule(T+V((.1,.06,.56)),(.74,.68,.2),rouge,(0,.2,0)); tore(T+V((.01,.03,.43)),.56,.06,mat('#8E1520',0,.7),rot=(-.06,.13,0),e=(1,.97,1)); tube([T+V((.13,.06,.72)),T+V((.1,.05,.88))],.035,rouge)
    # bras, palette et pinceau géant tenu comme une lance
    md=V((-.72,-.42,1.02)); mg=V((.62,-.42,.95)); bras(blouse,vert,md=md,mg=mg)
    for s,h in ((-1,md),(1,mg)):
        for d in (-.07,0,.07): tube([h+V((d,-.08,.02)),h+V((d-.02,-.19,-.01)),h+V((d-.02,-.2,-.09))],.033,vert)
    k=V((.72,-.62,1.0)); n=V((-.25,-1,.25)); q=n.to_track_quat('Z','Y').to_euler(); p=cone(k,k+n.normalized()*.06,.4,.4,mat('#C98F52',0,.5),48); p.scale=(1,.78,1)
    u=q.to_matrix()@V((1,0,0)); v=q.to_matrix()@V((0,1,0)); f=k+n.normalized()*.085
    for i,(a,c) in enumerate(zip((20,75,130,185,240),TACHES)): a=math.radians(a); boule(f+u*.27*math.cos(a)+v*.2*math.sin(a),(.08,.08,.05),mat(c,0,.25),q)
    boule(f+u*.24*math.cos(5.2)+v*.18*math.sin(5.2),(.06,.06,.04),encre,q)
    a=md+V((.16,.02,-.82)); d=V((-.17,-.03,1)).normalized(); w=d.to_track_quat('Z','Y').to_euler(); cone(a,a+d*1.5,.05,.075,mat('#D8442F',0,.35)); b=a+d*1.46; cone(b,b+d*.27,.11,.19,ACIER); tore(b+d*.06,.125,.025,ACIER,rot=w)
    c=b+d*.27; boule(c+d*.15,(.25,.21,.26),mat('#E9D3A4',0,.8),w); bleu=mat('#2F6FE0',0,.2); boule(c+d*.33,(.245,.21,.25),bleu,w); cone(c+d*.44,c+d*.82+V((-.07,0,0)),.19,.01,bleu)
    boule(c+d*.08+V((-.24,-.1,.04)),(.05,.04,.11),bleu); boule(c+V((-.28,-.08,-.2)),(.04,.04,.06),bleu)
def galette():
    dore=mat('#D98E2B',0,.35); clair=mat('#F0B650',0,.4); brun=mat('#A85E1A',0,.45); z=1.1; X=.02
    cone((X,0,z-.1),(X,0,z+.06),1.12,1.2,mat('#F4F1EA',0,.25),64); tore((X,0,z+.05),1.19,.035,OR)
    for i in range(28): a=i*math.tau/28; boule((X+.93*math.cos(a),.93*math.sin(a),z+.17),(.13,.09,.11),clair if i%2 else dore,(0,0,a))
    boule((X,0,z+.16),(.95,.95,.25),dore)
    for i in range(10):
        a=i*math.tau/10; pts=[]
        for j in range(5): t=j/4; b=a+t*.9; r=.08+t*.76; pts.append((X+r*math.cos(b),r*math.sin(b),z+.16+.25*math.sqrt(max(.02,1-(r/.95)**2))+.008))
        tube(pts,.022,brun)
    # couronne dorée posée dessus
    h=z+.44; 
    for i in range(24): a=i*math.tau/24; 
    bpy.ops.mesh.primitive_cylinder_add(vertices=64,radius=.5,depth=.24,location=(X,0,h+.1),end_fill_type='NOTHING'); o=bpy.context.object; fin(o,OR); s=o.modifiers.new('s','SOLIDIFY'); s.thickness=.05
    tore((X,0,h),.5,.045,OR)
    for i in range(8):
        a=i*math.tau/8+.2; c=V((X+.5*math.cos(a),.5*math.sin(a),h+.2)); cone(c,c+V((.06*math.cos(a),.06*math.sin(a),.32)),.17,.015,OR,4); boule(c+V((.07*math.cos(a),.07*math.sin(a),.35)),.055,mat(TACHES[i%3],0,.15))
        boule(V((X+.53*math.cos(a+.39),.53*math.sin(a+.39),h+.1)),.05,mat(TACHES[(i+1)%3],0,.15))
def plat(o):
    for f in o.data.polygons: f.use_smooth=len(f.vertices)<5
def coffre():
    b=mat('#8A4F27',0,.55); f=mat('#6B3A1B',0,.6); z=.85; boite((0,0,z),(1.8,1.1,.75),b)
    for x in (-.8,0,.8): boite((x,0,z),(.16,1.16,.8),OR)
    for h in (z-.34,z+.34): boite((0,0,h),(1.86,1.15,.1),OR)
    bpy.ops.mesh.primitive_cylinder_add(vertices=64,radius=.55,depth=1.84,location=(0,0,z+.39),rotation=(0,math.pi/2,0)); c=bpy.context.object; c.scale=(.8,1,1); fin(c,f); plat(c)
    for x in (-.8,0,.8): bpy.ops.mesh.primitive_cylinder_add(vertices=64,radius=.58,depth=.16,location=(x,0,z+.39),rotation=(0,math.pi/2,0)); c=bpy.context.object; c.scale=(.82,1,1); fin(c,OR); plat(c)
    boite((0,-.6,z+.3),(.34,.1,.38),OR); boule((0,-.67,z+.34),(.06,.03,.06),NOIR); cone((0,-.66,z+.34),(0,-.66,z+.2),.025,.045,NOIR,16)
    for i,(x,y) in enumerate([(-1.05,-.5),(-.85,-.75),(1.0,-.6),(.75,-.85),(1.15,-.35)]): bpy.ops.mesh.primitive_cylinder_add(vertices=40,radius=.15,depth=.05,location=(x,y,.5+.03*(i%2)),rotation=(.15*i,.1*i,0)); fin(bpy.context.object,mat('#F2C230',.9,.25))
for n,faire in (('picazombie',picazombie),('galette',galette),('coffre',coffre)):
    if choisis and n not in choisis: continue
    raz(); M.clear()
    OR=mat('#E2A62B',1,.3); ACIER=mat('#AEB9CC',1,.28); BOIS=mat('#7A4A2A',0,.6); CUIR=mat('#4A3024',0,.55); NOIR=mat('#17161F',0,.2); BLANC=mat('#FFFFFF',0,.3,.6)
    faire(); c=bpy.context.scene.camera
    if n=='picazombie': c.data.ortho_scale=3.3; c.location.x-=.05; c.location.z-=.06
    else: c.location=(-1.6,-7,5.6); c.rotation_euler=(V((0,0,1.15))-c.location).to_track_quat('-Z','Y').to_euler(); c.data.ortho_scale=2.9
    bpy.context.scene.render.filepath=f'{out}/{n}.png'; bpy.ops.render.render(write_still=True)
