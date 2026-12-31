# Dessine le garçon et la fille de Chessy Zombies dans les quatre rôles, avec Blender (pip install bpy).
# Usage : python heros_chessy.py dossier 480 96 [tank_fille ...], puis enregistrer en webp dans drawable-nodpi.
import bpy, sys, math
from mathutils import Vector
out, taille, ech = sys.argv[1], int(sys.argv[2]), int(sys.argv[3]); voulus = sys.argv[4:]
V=Vector
def raz():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    s=bpy.context.scene; s.render.engine='CYCLES'; s.cycles.samples=ech; s.cycles.use_denoising=True; s.cycles.device='CPU'
    s.render.film_transparent=True; s.render.resolution_x=s.render.resolution_y=taille; s.view_settings.view_transform='AgX' if False else 'Standard'
    w=bpy.data.worlds.new('w'); s.world=w; w.use_nodes=True; b=w.node_tree.nodes.get('Background') or w.node_tree.nodes.new('ShaderNodeBackground'); b.inputs[0].default_value=(.55,.65,.9,1); b.inputs[1].default_value=.45
    o=w.node_tree.nodes.get('World Output') or w.node_tree.nodes.new('ShaderNodeOutputWorld'); w.node_tree.links.new(b.outputs[0],o.inputs[0])
    def lampe(p,e,t,c):
        l=bpy.data.lights.new('l','AREA'); l.energy=e; l.size=t; l.color=c; ob=bpy.data.objects.new('l',l); ob.location=p; ob.rotation_euler=(V((0,0,1.2))-V(p)).to_track_quat('-Z','Y').to_euler(); s.collection.objects.link(ob)
    lampe((-3,-5,5.5),420,3,(1,.95,.88)); lampe((4,-3,2.5),130,3,(.75,.85,1)); lampe((1,4,5),380,2,(.8,.88,1))
    c=bpy.data.cameras.new('c'); c.type='ORTHO'; c.ortho_scale=3.4; ob=bpy.data.objects.new('c',c); ob.location=(-2.6,-8,2.7); ob.rotation_euler=(V((.0,0,1.37))-ob.location).to_track_quat('-Z','Y').to_euler(); s.collection.objects.link(ob); s.camera=ob
M={}
def mat(c,metal=0,rug=.45,emi=0):
    k=(c,metal,rug,emi)
    if k in M: return M[k]
    m=bpy.data.materials.new('m'); m.use_nodes=True; b=next(n for n in m.node_tree.nodes if n.type=='BSDF_PRINCIPLED')
    h=c.lstrip('#'); rgb=[(int(h[i:i+2],16)/255)**2.2 for i in (0,2,4)]
    b.inputs['Base Color'].default_value=(*rgb,1); b.inputs['Metallic'].default_value=metal; b.inputs['Roughness'].default_value=rug
    if emi: b.inputs['Emission Color'].default_value=(*rgb,1); b.inputs['Emission Strength'].default_value=emi
    M[k]=m; return m
def fin(o,m):
    o.data.materials.append(m)
    for p in o.data.polygons: p.use_smooth=True
    return o
def boule(p,r,m,rot=(0,0,0)):
    if not hasattr(r,'__len__'): r=(r,r,r)
    bpy.ops.mesh.primitive_uv_sphere_add(segments=40,ring_count=24,location=p,rotation=rot); o=bpy.context.object; o.scale=r; return fin(o,m)
def cone(a,b,r1,r2,m,n=32):
    a,b=V(a),V(b); d=b-a
    bpy.ops.mesh.primitive_cone_add(vertices=n,radius1=r1,radius2=r2,depth=d.length,location=(a+b)/2,rotation=d.to_track_quat('Z','Y').to_euler()); o=bpy.context.object; fin(o,m)
    if n>8:
        bv=o.modifiers.new('b','BEVEL'); bv.width=min(.03,max(r1,r2)*.3); bv.segments=3; bv.limit_method='ANGLE'
    return o
def membre(a,b,r1,r2,m): cone(a,b,r1,r2,m); boule(a,r1,m); boule(b,r2,m)
def tore(p,R,r,m,rot=(0,0,0),e=(1,1,1)):
    bpy.ops.mesh.primitive_torus_add(major_radius=R,minor_radius=r,major_segments=56,minor_segments=14,location=p,rotation=rot); o=bpy.context.object; o.scale=e; return fin(o,m)
def tube(pts,r,m,rayons=None):
    cu=bpy.data.curves.new('c','CURVE'); cu.dimensions='3D'; cu.bevel_depth=r; cu.bevel_resolution=6; cu.use_fill_caps=True
    sp=cu.splines.new('NURBS'); sp.points.add(len(pts)-1); sp.use_endpoint_u=True; sp.order_u=min(4,len(pts))
    for i,p in enumerate(pts): sp.points[i].co=(*p,1); sp.points[i].radius=rayons[i] if rayons else 1
    o=bpy.data.objects.new('c',cu); bpy.context.scene.collection.objects.link(o); cu.materials.append(m); return o
OR=mat('#E2A62B',1,.3); ACIER=mat('#AEB9CC',1,.28); BOIS=mat('#7A4A2A',0,.6); CUIR=mat('#4A3024',0,.55); NOIR=mat('#17161F',0,.2); BLANC=mat('#FFFFFF',0,.3,.6)
T=V((0,0,1.98)) # centre de la tête
def sur(az,el,r=.62):
    a,e=math.radians(az),math.radians(el); return T+V((math.sin(a)*math.cos(e)*r,-math.cos(a)*math.cos(e)*r*.95,math.sin(e)*r*.93))
def visage(fille):
    peau=mat('#F0BC96' if not fille else '#F4C7A6',0,.5); boule(T,(.62,.59,.58),peau)
    for s in (-1,1):
        boule(sur(s*92,-6,.6),(.09,.1,.13),peau)
        e=sur(s*23,-2,.585); r=(0,0,math.radians(s*23)); boule(e,(.105,.05,.15),NOIR,r); boule(e+V((-.03,-.05,.055)),(.036,.02,.042),BLANC); 
        iris=mat('#3F7D4E' if fille else '#3C6FB0',0,.3); boule(e+V((0,-.035,-.05)),(.06,.03,.06),iris,r)
        coul=mat('#8A4322' if fille else '#3B2418'); 
        tube([sur(s*13,17,.612),sur(s*23,22,.612),sur(s*34,18,.612)],.017 if fille else .026,coul)
        if fille:
            for k,(da,de) in enumerate([(10,9),(13,4)]): tube([sur(s*(23+7),3+de/2,.6),sur(s*(23+da+4),7+de,.63)],.013,NOIR)
        boule(sur(s*40,-17,.575),(.085,.04,.055),mat('#F09A8C' if fille else '#E9A587',0,.7),(0,0,math.radians(s*40)))
    boule(sur(0,-12,.6),(.05,.05,.045),mat('#E3A07E' if not fille else '#EBAE92',0,.5))
    tube([sur(-10,-23,.625),sur(0,-28,.64),sur(10,-23,.625)],.022,mat('#A84848' if not fille else '#C2475A'))
def cheveux(fille,coiffe=None):
    m=mat('#C2622B' if fille else '#5B3420',0,.5)
    if coiffe!='casque' and coiffe!='capuche':
        boule(T+V((0,.07,.06)),(.655,.62,.61),m) if not fille else boule(T+V((0,.08,.05)),(.665,.64,.63),m)
    # mèches du front
    if coiffe!='casque':
        meches=[(-52,30),(-30,40),(-8,44),(16,42),(38,36),(56,26)] if not fille else [(-58,20),(-40,34),(-18,43),(8,46),(32,40),(54,24)]
        for i,(a,e) in enumerate(meches):
            if coiffe=='capuche' and abs(a)>45: continue
            h=sur(a,e+22,.6); b=sur(a+(12 if not fille else (-10 if a<0 else 10)),e-(8 if not fille else 12),.66)
            tube([h,(h+b)/2+(b-T).normalized()*.08,b],.13,m,[1,1,.15 if not fille else .4])
        if not fille and coiffe is None:
            for a,e in [(-20,78),(25,72),(70,60),(-75,55),(10,95)]:
                h=sur(a,e,.55); b=sur(a+14,e-4,.86); tube([h,(h+b)/2,b],.13,m,[1,.8,.05])
    if fille:
        # deux nattes, reconnaissables dans tous les rôles
        lien=mat('#F2C230',0,.4)
        for s in (-1,1):
            p=[T+V((s*.56,.02,-.2)),T+V((s*.7,-.08,-.42)),T+V((s*.68,-.2,-.66)),T+V((s*.6,-.27,-.88))]
            for i in range(7):
                t=i/6; q=p[0].lerp(p[1],min(1,t*3)) if t<1/3 else p[1].lerp(p[2],t*3-1) if t<2/3 else p[2].lerp(p[3],t*3-2)
                boule(q+V((.025*(-1)**i,0,0)),(.115-.004*i,.11,.1),m)
            tore(p[3]+V((0,0,-.06)),.055,.03,lien); cone(p[3]+V((0,0,-.07)),p[3]+V((s*-.02,-.02,-.25)),.05,.085,m)
def corps(haut,bas,botte,robe=False,fille=False):
    if robe:
        cone((0,0,.18),(0,0,1.32),.55,.3,haut,48); tore((0,0,.2),.545,.045,bas)
    else:
        cone((0,0,.5),(0,0,1.3),.4,.31,haut,48); boule((0,0,.55),(.4,.36,.22),haut)
        if fille: cone((0,0,.42),(0,0,.78),.52,.36,haut,48)
        for s in (-1,1): membre((s*.18,0,.5),(s*.19,0,.2),.15,.14,bas)
    for s in (-1,1): boule((s*.2,-.07,.12),(.18,.25,.13),botte)
    boule((0,0,1.3),(.32,.28,.14),haut)
def ceinture(m=None,z=.78,R=.4): tore((0,0,z),R,.045,m or CUIR,e=(1,.95,1)); bpy.ops.mesh.primitive_cube_add(size=.13,location=(.02,-R-.02,z)); o=bpy.context.object; o.scale=(1,.35,1); fin(o,OR)
# main droite du personnage : à gauche de l'image
MD=V((-.6,-.38,.95)); MG=V((.62,-.3,.95))
def bras(m,main,md=MD,mg=MG):
    membre((-.33,0,1.2),md+V((.05,.08,.03)),.13,.11,m); membre((.33,0,1.2),mg+V((-.05,.08,.03)),.13,.11,m); boule(md,.15,main); boule(mg,.15,main)
def tank(f):
    B=mat('#2F5FB3',0,.5); corps(B,mat('#2B3A5E'),ACIER,fille=f); bras(B,ACIER,mg=V((.55,-.4,.9)))
    boule((0,0,1.08),(.4,.36,.34),ACIER); ceinture(z=.72,R=.42)
    for s in (-1,1): boule((s*.4,0,1.26),(.22,.21,.18),ACIER); tore((s*.42,0,1.2),.2,.028,OR,rot=(0,s*.25,0))
    # casque ouvert
    boule(T+V((0,.09,.13)),(.7,.67,.62),ACIER); 
    bpy.ops.mesh.primitive_uv_sphere_add(segments=48,ring_count=32,location=T+V((0,-.62,-.2))); k=bpy.context.object; k.scale=(.56,.6,.47); fin(k,ACIER); k.hide_render=True
    c=[o for o in bpy.context.scene.objects if o.type=='MESH' and o is not k][-1]; h=[o for o in bpy.context.scene.objects if o.type=='MESH'][-2]; md=h.modifiers.new('x','BOOLEAN'); md.object=k; md.operation='DIFFERENCE'
    tore(T+V((0,.05,.26)),.69,.045,OR,rot=(math.radians(-6),0,0),e=(1,.97,1))
    R=mat('#D8322F',0,.6)
    for i in range(9): a=math.radians(-28+i*15); boule(T+V((0,.09+.74*math.sin(a),.13+.71*math.cos(a))),(.075,.13,.16),R,(-a,0,0))
    # bouclier et masse
    b=V((.62,-.62,.88)); r=V((.35,-1,.08)); q=r.to_track_quat('Z','Y').to_euler(); cone(b,b+r.normalized()*.07,.5,.47,B,48); tore(b+r.normalized()*.06,.49,.05,OR,rot=q); boule(b+r.normalized()*.09,.12,OR)
    cone(MD+V((0,-.02,-.25)),MD+V((-.04,-.06,.55)),.045,.045,BOIS); t=MD+V((-.05,-.07,.68)); boule(t,.17,ACIER)
    for d in [(1,0,0),(-1,0,0),(0,-1,0),(0,0,1),(.7,-.7,.3),(-.7,-.7,.3),(.6,-.3,.8),(-.6,-.3,.8)]: v=V(d).normalized(); cone(t+v*.13,t+v*.27,.05,0,OR,8)
def epeiste(f):
    R=mat('#C93A43',0,.5); corps(R,mat('#3A3550'),CUIR,fille=f); bras(R,CUIR); ceinture()
    for i in range(7): x=-.42+i*.14; tube([(x*.7,.26,1.3),(x,.42,.9),(x*1.35,.52,.42)],.1,mat('#8E1F2E',0,.7),[.7,1,1.15])
    tube([(-.3,-.24,1.28),(0,-.36,1.0),(.36,-.3,.8)],.035,CUIR); tore(T+V((0,.03,.24)),.655,.045,mat('#F2C230',0,.4),rot=(math.radians(-8),0,0),e=(1,.96,1))
    g=MD+V((0,-.04,0)); cone(g+V((.02,0,-.2)),g+V((0,0,.12)),.04,.04,CUIR); boule(g+V((.02,0,-.22)),.06,OR); bpy.ops.mesh.primitive_cube_add(size=1,location=g+V((0,0,.17))); o=bpy.context.object; o.scale=(.36,.09,.07); fin(o,OR)
    l=cone(g+V((0,0,.2)),g+V((-.06,0,1.2)),.1,.085,ACIER,4); l.scale=(1,1,1); p=cone(g+V((-.06,0,1.2)),g+V((-.075,0,1.4)),.085,0,ACIER,4)
def tireur(f):
    G=mat('#2E8B57',0,.6); corps(G,CUIR,CUIR,fille=f); md=V((.62,-.5,1.12)); mg=V((-.5,-.52,1.2)); bras(G,CUIR,mg,md); ceinture()
    # capuche
    boule(T+V((0,.1,.08)),(.71,.68,.67),G); h=[o for o in bpy.context.scene.objects if o.type=='MESH'][-1]
    bpy.ops.mesh.primitive_uv_sphere_add(segments=48,ring_count=32,location=T+V((0,-.6,-.06))); k=bpy.context.object; k.scale=(.54,.62,.52); fin(k,G); k.hide_render=True
    m=h.modifiers.new('x','BOOLEAN'); m.object=k; m.operation='DIFFERENCE'; tube([T+V((0,.55,.45)),T+V((0,.85,.3)),T+V((0,.95,.0))],.2,G,[1,.7,.1])
    tore((0,-.02,1.36),.33,.09,mat('#E8B93A',0,.6),e=(1,.9,.8))
    pts=[md+V((-.12,-.02,.72)),md+V((.06,-.06,.42)),md+V((.1,-.08,0)),md+V((.06,-.06,-.42)),md+V((-.12,-.02,-.72))]; tube(pts,.042,BOIS)
    F=mat('#F1E9D2'); cone(pts[0],mg+V((.08,-.05,0)),.01,.01,F,8); cone(pts[4],mg+V((.08,-.05,0)),.01,.01,F,8); cone(mg+V((.05,-.05,0)),md+V((.3,-.1,-.02)),.02,.02,F,8); cone(md+V((.28,-.1,-.02)),md+V((.46,-.11,-.03)),.06,0,ACIER,8)
def soigneur(f):
    Bl=mat('#EFEAE2',0,.7); Vi=mat('#7B4FC4',0,.5); corps(Bl,Vi,Vi,robe=True); mg=V((.66,-.4,1.12)); peau=mat('#F0BC96' if not f else '#F4C7A6',0,.5); bras(Bl,peau,mg=mg)
    tore((0,-.01,1.34),.3,.09,Vi,e=(1,.9,.8)); tore((0,0,.8),.42,.04,Vi)
    tube([(.02,-.44,.78),(.03,-.5,.55),(.03,-.56,.28)],.07,Vi); tore(T+V((0,.03,.24)),.66,.035,Vi,rot=(math.radians(-8),0,0),e=(1,.96,1)); boule(sur(0,17,.67),(.07,.05,.08),mat('#7FF5DC',0,.2,2))
    cone(MD+V((0,-.05,-.85)),MD+V((0,-.05,.75)),.042,.042,BOIS); t=MD+V((0,-.06,.93)); tore(t,.18,.045,OR,rot=(math.radians(90),0,math.radians(10))); boule(t,.13,mat('#A8FFE9',0,.2,3))
    boule(mg+V((.05,-.08,.24)),.085,mat('#C9FFF2',0,.2,4)); tore(mg+V((.05,-.08,.24)),.16,.013,mat('#C9FFF2',0,.2,2),rot=(math.radians(75),.3,0))
ROLES={'tank':(tank,'casque'),'epeiste':(epeiste,None),'tireur':(tireur,'capuche'),'soigneur':(soigneur,None)}
for g,f in (('garcon',False),('fille',True)):
    for r,(faire,coiffe) in ROLES.items():
        n=f'{r}_{g}'
        if voulus and n not in voulus: continue
        raz(); M.clear()
        OR=mat('#E2A62B',1,.3); ACIER=mat('#AEB9CC',1,.28); BOIS=mat('#7A4A2A',0,.6); CUIR=mat('#4A3024',0,.55); NOIR=mat('#17161F',0,.2); BLANC=mat('#FFFFFF',0,.3,.6)
        visage(f); cheveux(f,coiffe); faire(f)
        bpy.context.scene.render.filepath=f'{out}/{n}.png'; bpy.ops.render.render(write_still=True)
