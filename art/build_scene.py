"""Run with Blender --background --factory-startup --python art/build_scene.py."""
from pathlib import Path
import math as m
import random
import bpy
from mathutils import Euler, Matrix, Vector
import numpy as np

ROOT = Path(__file__).resolve().parent
bpy.ops.wm.read_factory_settings(use_empty=True)
scene = bpy.context.scene
scene.render.fps = 24
scene.frame_start = 1
bpy.context.preferences.filepaths.save_version = 0
random.seed(13)

def surface(name, color, roughness=0.9):
    mat = bpy.data.materials.new(name)
    mat.use_nodes = True
    shader = next(n for n in mat.node_tree.nodes if n.type == 'BSDF_PRINCIPLED')
    shader.inputs['Base Color'].default_value = (*color, 1)
    shader.inputs['Roughness'].default_value = roughness
    return mat

def textured(name, image, lit=True):
    mat = surface(name, (1,1,1))
    nodes = mat.node_tree.nodes
    link = mat.node_tree.links.new
    tex = nodes.new('ShaderNodeTexImage')
    tex.image = image
    if lit:
        shader = next(n for n in nodes if n.type == 'BSDF_PRINCIPLED')
        link(tex.outputs['Color'], shader.inputs['Base Color'])
    else:
        out = next(n for n in nodes if n.type == 'OUTPUT_MATERIAL')
        shader = nodes.new('ShaderNodeBackground')
        link(tex.outputs['Color'], shader.inputs['Color'])
        link(shader.outputs[0], out.inputs[0])
    return mat

def geometry(name, points, faces, material, uv=None):
    data = bpy.data.meshes.new(name)
    data.from_pydata(points, [], faces)
    data.update()
    if uv is not None:
        layer = data.uv_layers.new()
        for loop in data.loops:
            layer.data[loop.index].uv = uv[loop.vertex_index]
    data.materials.append(material)
    obj = bpy.data.objects.new(name, data)
    scene.collection.objects.link(obj)
    return obj

def smooth(low,high,v):
    t = max(0,min(1,(v-low)/(high-low)))
    return t*t*(3-2*t)

def woven_rug():
    # Weave, stitched borders and soft contact occlusion in the rug's UVs.
    n = 1024
    v,u = np.mgrid[-1:1:n*1j, -1:1:n*1j].astype(np.float32)
    r = np.sqrt(u*u+v*v)
    a = np.arctan2(v,u)
    rng = np.random.default_rng(72)
    weave = .94+.07*np.sin(1060*r)+.045*np.cos(a*730*r+r*290)
    weave += rng.normal(0,.147,r.shape)
    weave *= .96+.092*np.sin(463*u+3*np.sin(34*v))*np.cos(370*v)
    weave *= .98+.035*np.cos(84*v-5*u)+.026*np.sin(112*u+67*v)
    img = np.zeros((n,n,4),np.float32)
    rgb = img[:,:,:3]
    rgb[:] = (.159,.357,.470)
    rgb[r>.832] = (.056,.141,.192)
    rgb[(r>.851)&(r<.876)] = (.41,.48,.48)
    rgb[(r>.898)&(r<.932)] = (.12,.285,.34)
    rgb[(r>.945)&(r<.96)] = (.42,.49,.47)
    rgb[(r>.98)] = (.043,.15,.25)
    rgb[(abs(r-.794)<.005)&(np.cos(a*103)>.02)] = (.42,.65,.72)
    x,y = u*1.57,v*1.32
    # The puppy's contact shadow follows its paws in the renderer.
    rgb *= weave[:,:,None]
    img[:,:,3] = 1
    im = bpy.data.images.new('Hand-loomed wool',width=n,height=n,alpha=False)
    im.pixels.foreach_set(img.ravel())
    im.pack()
    mat = textured('Aegean wool',im)
    verts,faces,uv = [],[],[]
    rings = [(0,0),(.85,0),(.97,0),(1,-.022),(1,-.06),(.975,-.082)]
    count = 160
    for j,(r,z) in enumerate(rings):
        for i in range(count+1):
            ang = i*m.tau/count
            x,y = m.cos(ang)*r, m.sin(ang)*r
            verts.append((x*1.57,y*1.32,z))
            uv.append((.5+.499*x,.5+.499*y))
            k = len(verts)-1
            if j and i:
                faces.append((k-count-2,k-1,k,k-count-1))
    rug = geometry('Oval rug',verts,faces,mat,uv)
    for f in rug.data.polygons: f.use_smooth=True
    # A soft ground shadow between the bound edge and the wood.
    verts,faces,uv = [],[],[]
    for j in range(2):
        for i in range(count+1):
            a = i*m.tau/count
            verts.append(((1.51+j*.22)*m.cos(a), (1.27+j*.19)*m.sin(a),-.081))
            uv.append((.001+.998*j,.5))
            k = len(verts)-1
            if i and j: faces.append((k-count-2,k-1,k,k-count-1))
    image = bpy.data.images.new('Feather',width=64,height=4,alpha=True)
    image.pixels[:] = [val for _ in range(4) for i in range(64)
                            for val in (.018,.008,.003,.82*(1-i/63)**2)]
    image.pack()
    mat = textured('Ambient shadow',image)
    mat.surface_render_method='BLENDED'
    shader = next(n for n in mat.node_tree.nodes if n.type=='BSDF_PRINCIPLED')
    tex = next(n for n in mat.node_tree.nodes if n.type=='TEX_IMAGE')
    mat.node_tree.links.new(tex.outputs['Alpha'],shader.inputs['Alpha'])
    geometry('Rug shadow',verts,faces,mat,uv)
    # A soft movable contact patch underneath the running dog.
    verts,faces,uv=[],[],[]
    for j in range(2):
        for k in range(49):
            a=m.tau*k/48
            verts.append((.86*j*m.cos(a),1.48*j*m.sin(a),0))
            uv.append((.012+.976*j,.5))
            n=len(verts)-1
            if j and k:faces.append((n-50,n-1,n,n-49))
    geometry('DogShadow',verts,faces,mat,uv).location.z=.006

# A compact standing dog modelled in local coordinates (+Z up, -Y forward).
# Keep the head front-facing at rest for symmetrical grooming, then use
# pose animation to turn it toward the three-quarter portrait camera.
bones = {
    'Treat':((0,-1.15,.88),None),
    'Hips':((0,.47,.63),None),
    'Chest':((0,-.1,.62),'Hips'),
    'Head':((0,-.56,1.23),'Chest'),
    'Jowls':((0,-.91,1.49),'Head'),
    'Tail':((0,.815,1.00),'Hips'),
    'Lid.L':((.172,-1.015,1.562),'Head'),
    'Lid.R':((-.172,-1.015,1.562),'Head'),
    'Ear.L':((.321,-.67,1.73),'Head'),
    'Ear.R':((-.321,-.67,1.73),'Head'),
    'Jaw':((0,-1.056,1.275),'Head'),
    'Tongue':((0,-1.093,1.25),'Jaw'),
}
for side in (-1,1):
    suffix='.L' if side==1 else '.R'
    bones['Closed'+suffix]=((side*.172,-.994,1.56),'Head')
    bones['Cheek'+suffix]=((side*.124,-1.065,1.411),'Head')
legs={}
for side in (-1,1):
    for front in (True,False):
        suffix=('Front' if front else 'Rear')+('.L' if side==1 else '.R')
        legs[side,front]=suffix
        bones['Upper'+suffix]=((.244*side, -.393 if front else .53,.773),'Hips')
        if front:
            bones['Paw'+suffix]=((.244*side, -.443,.34),'Upper'+suffix)
        else:
            # Separate hock/metatarsus ('ShinRear') from the foot ('PawRear') so the
            # lower hind leg lays naturally horizontal along the rug when sitting.
            bones['Shin'+suffix]=((.254*side, .695,.39),'Upper'+suffix)
            bones['Paw'+suffix]=((.250*side, .685,.115),'Shin'+suffix)
    suffix='.L' if side==1 else '.R'
    bones['ToeFur'+suffix]=((side*.244,-.504,.068),'PawFront'+suffix)
arm=bpy.data.armatures.new('Companion silhouette')
rig=bpy.data.objects.new('Puppy',arm)
scene.collection.objects.link(rig)
bpy.context.view_layer.objects.active=rig
bpy.ops.object.mode_set(mode='EDIT')
for name,(anchor,parent) in bones.items():
    b=arm.edit_bones.new(name)
    b.head=anchor
    b.tail=Vector(anchor)+Vector((0,.13,0))
    if parent: b.parent=arm.edit_bones[parent]
bpy.ops.object.mode_set(mode='OBJECT')

def bind(obj,bone,step=1):
    if bone=='Body':
        hip,chest,head=[obj.vertex_groups.new(name=n) for n in ('Hips','Chest','Head')]
        limbs={}
        for key,suffix in legs.items():
            upper=obj.vertex_groups.new(name='Upper'+suffix)
            shin=obj.vertex_groups.new(name='Shin'+suffix) if not key[1] else None
            paw=obj.vertex_groups.new(name='Paw'+suffix)
            limbs[key]=(upper,shin,paw)
        for v in obj.data.vertices:
            x,y,z=v.co
            upper,shin,paw=limbs[1 if x>0 else -1,y<0]
            leg=smooth(.83,.38,z)*smooth(.06,.24,abs(y))*smooth(.01,.14,abs(x))
            leg+=(1-leg)*smooth(.42,.31,z)
            if shin is not None:
                # Let the belly follow the pelvis as the knee swings forward.
                leg*=smooth(.07,.515,y)
            w=smooth(.54,-.18,y)
            # Blend along the diagonal of the neck as the head folds inward.
            neck=smooth(.12,1.14,.73*(z-.68)-.699*y)*smooth(.21,-.47,y)
            weights=[(hip,(1-w)*(1-neck)*(1-leg)),(chest,w*(1-neck)*(1-leg)),(head,neck*(1-leg))]
            if shin is None:
                toe=smooth(.47,.21,z)
                weights.extend([(upper,leg*(1-toe)),(paw,leg*toe)])
            else:
                # Blend along the sloping calf, then around the back of the
                # heel. Keep the toes with the pad as the hock rolls down.
                lower=smooth(.59,.11,z-.10*(y-.62))
                foot=smooth(.31,.015,z+.60*(y-.68))*smooth(.27,.22,z)
                weights.extend([(upper,leg*(1-lower)),(shin,leg*lower*(1-foot)),(paw,leg*lower*foot)])
            for g,wt in weights:
                if wt>.001:g.add([v.index],wt,'REPLACE')
    elif bone=='Jowls':
        # The loose fur below the eye settles with the cheek. Leave the brow,
        # bridge of the nose and the back of the skull on the head joint.
        head,lower=[obj.vertex_groups.new(name=n) for n in ('Head','Jowls')]
        vertices=obj.data.vertices
        for i in range(0,len(vertices),step):
            x,y,z=vertices[i].co
            w=smooth(.07,.16,abs(x))*smooth(-.75,-.98,y)*smooth(1.57,1.48,z)*smooth(1.22,1.39,z)
            indices=list(range(i,i+step))
            if w<1:head.add(indices,1-w,'REPLACE')
            if w>0:lower.add(indices,w,'REPLACE')
    elif bone.startswith('Cheek'):
        # Keep the inner edge joined to the nose leather. The outer pad and
        # its whiskers roll out over the paw, with each strand following its root.
        head,pad=[obj.vertex_groups.new(name=n) for n in ('Head',bone)]
        vertices=obj.data.vertices
        sign=1 if bone.endswith('.L') else -1
        for i in range(0,len(vertices),step):
            x,y,z=vertices[i].co
            w=smooth(.028,.159,sign*x)
            if sign<0:
                w=max(w,.72*smooth(1.413,1.340,z)*smooth(-1.04,-1.138,y))
            indices=list(range(i,i+step))
            if w<1:head.add(indices,1-w,'REPLACE')
            if w>0:pad.add(indices,w,'REPLACE')
    elif bone=='Chin':
        # Follow the lip at the tip, with a stationary hinge under the cheeks.
        # Weight a whole lock by its root so the hairs never shear when barking.
        jaw,head=[obj.vertex_groups.new(name=n) for n in ('Jaw','Head')]
        vertices=obj.data.vertices
        for i in range(0,len(vertices),step):
            w=smooth(-.995,-.64,vertices[i].co.y)
            indices=list(range(i,i+step))
            jaw.add(indices,1-w,'REPLACE')
            head.add(indices,w,'REPLACE')
    else:
        obj.vertex_groups.new(name=bone).add(list(range(len(obj.data.vertices))),1,'REPLACE')
    obj.parent=rig
    obj.modifiers.new('Skin','ARMATURE').object=rig

def oval(name,center,radii,mat=None,bone=None,rot=(0,0,0),n=24):
    bpy.ops.mesh.primitive_uv_sphere_add(segments=n,ring_count=n//2+1,location=center)
    obj=bpy.context.object
    obj.name=name
    obj.scale=radii
    obj.rotation_euler=rot
    bpy.ops.object.transform_apply(location=True,scale=True,rotation=True)
    if mat:obj.data.materials.append(mat)
    for f in obj.data.polygons:f.use_smooth=True
    if bone: bind(obj,bone)
    return obj

def sculpt(name,parts,voxel):
    # Join overlapping volumes, smooth the transitions and keep a low-poly cage.
    pieces=[oval(name,*p[:2],rot=p[2] if len(p)>2 else (0,0,0)) for p in parts]
    bpy.ops.object.select_all(action='DESELECT')
    for p in pieces:p.select_set(True)
    obj=pieces[0]
    bpy.context.view_layer.objects.active=obj
    bpy.ops.object.join()
    obj.data.remesh_voxel_size=voxel
    bpy.ops.object.voxel_remesh()
    mod=obj.modifiers.new('Blend','SMOOTH')
    mod.factor=.79
    mod.iterations=5
    bpy.ops.object.modifier_apply(modifier=mod.name)
    for f in obj.data.polygons:f.use_smooth=True
    obj.data.update()
    return obj

# Each region of the reference atlas lives on separate moving geometry.
portrait=bpy.data.images.load(str(ROOT/'portrait.png'))
silk=bpy.data.images.load(str(ROOT/'silk.png'))
def atlas(name,source,rough=.91):
    mat=textured(name,source)
    shader=next(n for n in mat.node_tree.nodes if n.type=='BSDF_PRINCIPLED')
    shader.inputs['Roughness'].default_value=rough
    return mat

face_mat=atlas('Parted silk',portrait)
eye_mat=atlas('Moist cornea',portrait,.23)
tongue_mat=atlas('Tongue papillae',portrait,.36)
coat_mat=atlas('Wavy undercoat',silk)
# glTF multiplies base color by the active vertex colors. Mirror that for
# Cycles, then disconnect only the mixer during GLB export.
tree=coat_mat.node_tree
coat_shader=next(n for n in tree.nodes if n.type=='BSDF_PRINCIPLED')
strand=next(n for n in tree.nodes if n.type=='TEX_IMAGE')
fibres=tree.nodes.new('ShaderNodeVertexColor')
fibres.layer_name='Coat'
mix=tree.nodes.new('ShaderNodeMixRGB')
mix.blend_type='MULTIPLY'
mix.inputs[0].default_value=1
tree.links.new(strand.outputs['Color'],mix.inputs[1])
tree.links.new(fibres.outputs['Color'],mix.inputs[2])
tree.links.new(mix.outputs[0],coat_shader.inputs['Base Color'])

def map_surface(obj,mat,coords):
    mesh=obj.data
    mesh.materials.clear()
    mesh.materials.append(mat)
    uv=mesh.uv_layers.active or mesh.uv_layers.new()
    for l in mesh.loops:
        uv.data[l.index].uv=coords(*mesh.vertices[l.vertex_index].co)
    return obj

def apply_coat(mesh,zone):
    uv=mesh.uv_layers.active or mesh.uv_layers.new()
    if zone in ('Body','Tail','Ear','Eyelid','Chin'):
        mesh.materials[0]=coat_mat
        paint(mesh,[tint(v.co,zone)*1.17 for v in mesh.vertices])
        for f in mesh.polygons:
            side=max(range(3),key=lambda axis:abs(f.normal[axis]))
            for li in f.loop_indices:
                x,y,z=mesh.vertices[mesh.loops[li].vertex_index].co
                uv.data[li].uv=((y if side==0 else x)*1.12+.2,(z if side!=2 else y)*1.12+.34)
        return

    mesh.materials[0]=face_mat
    mesh.materials.append(coat_mat)
    paint(mesh,[tint(v.co,zone)*1.13 if zone=='Head' and (v.co.y>-.69 or v.co.z<1.34)
                else (1.,1.,1.) for v in mesh.vertices])
    for f in mesh.polygons:
        # The portrait's mouth must not project onto the sides of the jaw.
        back=zone=='Head' and (f.center.y>-.77 or f.center.z<1.34)
        f.material_index=int(back)
        for li in f.loop_indices:
            x,y,z=mesh.vertices[mesh.loops[li].vertex_index].co
            u=.5+x*.91
            v=.5+(z-1.5)*.94
            if back:
                u,v=x*.85+.5,z*.86+.11
            elif zone=='Head':
                # Keep the socket darker than the coat and avoid projecting
                # an eye a second time when the moving eyelids close.
                eye=.5+m.copysign(.158,x)
                d=m.hypot((u-eye)/.054,(v-.568)/.044)
                if d<1.16:
                    # Sample adjacent brown eyelid fur underneath the blinking eye.
                    v=.623+(v-.568)*.18
                    u=eye+(u-eye)*.62
                if abs(x)<.216 and z<1.52:
                    v=max(v,.539)
                if z>1.76:u=.5+x*.81
            elif zone=='Bridge':
                u=.5+x*.69
                v=.55+.43*(z-1.49)
            elif zone=='Muzzle':
                v=max(.386-.146*smooth(.047,.236,abs(x)),min(v,.538-.04*smooth(.096,.165,abs(x))))
                if abs(x)<.093: v=.41+.027*smooth(1.35,1.51,z)
            elif zone=='Lip':
                v=.39+.038*(z-1.407)/.057
                u=.5+x*.70
            uv.data[li].uv=(u,v)

hair=surface('Combed coat',(1,1,1))
hair.use_backface_culling=False
nodes=hair.node_tree.nodes
attr=nodes.new('ShaderNodeVertexColor')
attr.layer_name='Coat'
hair.node_tree.links.new(attr.outputs['Color'],next(n for n in nodes if n.type=='BSDF_PRINCIPLED').inputs['Base Color'])
white=Vector((.788,.801,.795))
buff=Vector((.557,.374,.23))
earBrown=Vector((.216,.141,.081))
umber=Vector((.082,.038,.021))

def tint(p,zone):
    x,y,z=p
    ax=abs(x)
    if zone=='Body':
        wave=.058*m.sin(14*x+5*z)+.014*m.cos(33*z-9*y)+.02*m.sin(41*x+54*z)
        saddle=smooth(-.265,-.118,y+wave)*smooth(.33,.61,z+.044*m.sin(9*y))
        col=white.lerp(buff,saddle)
        if z<.128: col=col.lerp(Vector((.137,.094,.079)),smooth(.128,.049,z)*.84)
        return col*(.44+.56*smooth(.3,.98,z))*(1-.66*smooth(.79,1.24,z)*smooth(-.15,-.66,y))
    if zone=='Eyelid':
        return umber.lerp(buff,.044+.19*smooth(1.545,1.608,z))
    if zone=='Tail':return buff.lerp(white,smooth(1.0,1.30,z))
    if zone=='Ear':return earBrown.lerp(buff,smooth(1.25,1.81,z))*(.81+.14*m.sin(y*46+z*12))
    if zone=='Bridge':return white*.92
    if zone=='Muzzle':
        return white*(.47+.53*smooth(1.29,1.48,z))*(1-.64*smooth(.083,.02,ax)*smooth(1.43,1.35,z))
    if zone=='Lip':return Vector((.101,.090,.085))*(.61+ax*13)
    if zone=='Chin':return white*(.76-.25*smooth(-1.01,-.72,y))
    # Cream blaze widens below the eyes and at the part on the crown.
    blaze=.038+.082*smooth(1.68,1.90,z)+.105*smooth(1.60,1.455,z)
    col=buff.lerp(white,smooth(blaze+.027,blaze-.016,ax+.008*m.sin(z*27)))
    col=col.lerp(white,smooth(1.525,1.33,z)*.98)
    orbit=(((ax-.172)/.147)**2+((z-1.563)/.122)**2)**.5
    col=col.lerp(umber,smooth(1.24,.48,orbit)*smooth(-.80,-.935,y))
    return col*(.73+.27*smooth(1.36,1.85,z))

def paint(mesh,colors):
    layer=mesh.color_attributes.new(name='Coat',type='FLOAT_COLOR',domain='POINT')
    layer.data.foreach_set('color',np.array([(*c,1) for c in colors],dtype=np.float32).ravel())

def groom(obj,bone,zone,density,length):
    mesh=obj.data
    mesh.materials.append(hair)
    mesh.calc_loop_triangles()
    apply_coat(mesh,zone)
    bind(obj,bone)
    pts,faces,normals,colors=[],[],[],[]
    rand=random.uniform
    for f in mesh.loop_triangles:
        count=int(f.area*density+random.random())
        if not count: continue
        v1,v2,v3=[mesh.vertices[i] for i in f.vertices]
        for _ in range(count):
            a,b=random.random(),random.random()
            if a+b>1:a,b=1-a,1-b
            root=v1.co*a+v2.co*b+v3.co*(1-a-b)
            n=(v1.normal*a+v2.normal*b+v3.normal*(1-a-b)).normalized()
            x,y,z=root
            ax=abs(x)
            if z<.065: continue
            size=length*rand(.48,1.18)
            if zone=='Head':
                # Sweep out from the part and curve away from both eyes.
                if y<-.88 and ((ax-.172)**2+(z-1.56)**2)<.0088:continue
                direction=Vector((m.tanh(x*25),.15+.4*(y+.7),-.47+(.25 if z>1.65 else 0)))
                if z<1.59:size*=.50
                if y<-.863:
                    clear=m.hypot(ax-.172,z-1.567)
                    size*=.28+.72*smooth(.094,.171,clear)
                    if ax<.145 and z<1.70:
                        direction.x*=.16
                        direction.z=-.85
                    if ax<.112 and z<1.43:continue
            elif zone=='Eyelid':
                direction=Vector((m.tanh(x*20)*.82,.04,-.85))
                if y>-.986:continue
            elif zone=='Muzzle':
                direction=Vector((m.tanh(x*23),-.19,-.68))
                if ax<.101 and z<1.446:continue
                if ax<.13 and z<1.402:size*=.31
                if ax<.086 and z<1.483:continue
                if z>1.48:size*=.5
            elif zone=='Chin':
                direction=Vector((.32*m.tanh(x*15),.27+.57*smooth(-1.1,-.78,y),-.84))
                # Keep the opening clear along the lower lip.
                size*=1-.82*smooth(1.18,1.24,z)*smooth(-.91,-1.06,y)
            elif zone=='Tail':
                direction=Vector((-.29,-.98,-.58 if y<.87 else .46))
            elif zone=='Ear':
                direction=Vector((x*.25,.28,-1))
            else:
                direction=Vector((x*.43,.36+.25*m.sin(z*25+y*12),-.89))
                if z<.20:size*=.39
            direction+=Vector([rand(-.16,.16) for _ in range(3)])
            t=(direction-n*direction.dot(n)).normalized()
            side=t.cross(n).normalized()
            width=side*rand(.00062,.0023)
            if zone=='Body':
                size*=.82
                bend_wave=.18*m.sin(y*62+z*35+x*92)
                t=(t+side*bend_wave).normalized()
            bend=side*(rand(-.105,.105)+.09*m.sin(x*28+z*21))*size
            root-=n*.003
            mid=root+size*(.52*t+.224*n)+bend
            tip=root+size*(t+n*rand(.15,.38))
            k=len(pts)
            pts.extend([root-width,root+width,mid+width*.59,mid-width*.59,tip])
            faces.extend([(k,k+1,k+2),(k,k+2,k+3),(k+3,k+2,k+4)])
            color=tint(root,zone)*rand(.54,1.06)
            if zone=='Body':
                color*=.92+.18*m.cos(51*y-19*x+6*m.sin(33*z))
            colors.extend((color*.77,color*.8,color*.96,color*1.08,color*1.16))
            normals.extend([n]*5)
    coat=geometry(zone+' locks',pts,faces,hair)
    coat.data.normals_split_custom_set_from_vertices(normals)
    paint(coat.data,colors)
    bind(coat,bone,step=5)

body=[
    ((0,.105,.788),(.405,.846,.408)),
    ((0,.51,.805),(.377,.466,.374)),
    ((0,-.354,.824),(.376,.39,.464)),
    ((0,-.465,1.088),(.322,.358,.457),(.38,0,0)),
]
for s in (-1,1):
    body += [
        ((s*.235,-.394,.535),(.161,.189,.35),(-.12,0,0)),
        ((s*.245,-.437,.313),(.125,.128,.286),(-.065,0,0)),
        ((s*.246,-.475,.185),(.119,.125,.154)),
        ((s*.244,.535,.629),(.168,.239,.362),(.15,0,0)),
        ((s*.252,.628,.433),(.13,.146,.251),(.49,0,0)),
        ((s*.254,.712,.227),(.111,.116,.221),(.06,0,0)),
    ]
    for y0 in (-.504,.662):
        for j in (-1,0,1):
            body.append(((s*.244+j*.059,y0-.023*(1-abs(j)),.063),(.044,.127,.069)))
groom(sculpt('Standing dog',body,.022),'Body','Body',4150,.079)

nail=surface('Paw tips',(.138,.095,.068),.62)
for s in (-1,1):
    for y0 in (-.504,.662):
        for j in (-1,0,1):
            oval('Claw',(s*.244+j*.059,y0-.12-.023*(1-abs(j)),.048),
                (.012,.022,.01),nail,'Paw'+legs[s,y0<0],(.32,0,0),n=10)
tail=[]
for i in range(30):
    t=i/29
    a=t*3.58-.32
    tail.append(((-.023-.152*t,.81+.247*m.cos(a),1.108+.227*m.sin(a)),
                 (.092+.042*t,.098+.052*t,.122+.029*t)))
groom(sculpt('Plumed curl',tail,.025),'Tail','Tail',4800,.174)

head=sculpt('Round head',[
    ((0,-.692,1.532),(.389,.367,.36)),
    ((0,-.763,1.426),(.379,.291,.221)),
    ((-.165,-.80,1.684),(.229,.215,.196)),
    ((.165,-.80,1.684),(.229,.215,.196))
],.02)
groom(head,'Jowls','Head',6900,.119)

lip=surface('Lower lip',(.014,.007,.009),.51)
mouth=surface('Inner mouth',(.034,.004,.009),.76)
ivory=surface('Tooth enamel',(.48,.37,.28),.50)
for s in (-1,1):
    suffix='.L' if s==1 else '.R'
    ear=oval('Drop ear',(s*.367,-.618,1.533),(.087,.19,.224),rot=(-.19,-s*.24,0))
    groom(ear,'Ear'+suffix,'Ear',6100,.128)
    # A slightly vaulted eye with a dark wet rim recessed into the mask.
    lid='Lid'+suffix
    x=s*.172
    oval('Lid rim',(x,-1.017,1.56),(.062,.03,.051),lip,lid,(0,-s*.094,0),n=32)
    eye=oval('Eye',(x,-1.035,1.562),(.056,.025,.048),eye_mat,lid,n=44)
    map_surface(eye,eye_mat,lambda a,b,c:(.5+s*.158+(a-x)*.80,.568+(c-1.562)*.708))

oval('Smile edge',(0,-1.03,1.286),(.152,.125,.128),lip,'Jaw',n=40)
oval('Open smile',(0,-1.057,1.303),(.129,.108,.104),mouth,'Jaw',n=36)
# A single continuous mandible. Widen and lift the back into the cheek
# and throat, keeping the rounded tip just below the lower lip.
chin=oval('Beard',(0,0,0),(1,1,1),n=44)
for v in chin.data.vertices:
    x,y,z=v.co
    t=(1+y)*.5
    cheek=smooth(.12,.62,t)
    v.co=(x*(.195+.058*cheek), -1.116+.51*t,
          1.17+.16*smooth(.08,.94,t)+z*(.093+.046*cheek))
chin.data.update()
groom(chin,'Chin','Chin',7400,.076)
for s in (-1,1):
    tooth=oval('Canine',(s*.098,-1.14,1.322),(.009,.011,.024),ivory,'Jaw',(.07,s*.26,0),n=14)
    for v in tooth.data.vertices:
        v.co.x=s*.098+(v.co.x-s*.098)*smooth(1.293,1.332,v.co.z)**.5
    cheek=oval('Whisker pad',(s*.124,-1.065,1.411),(.182,.12,.113),rot=(0,s*.21,0),n=40)
    groom(cheek,'Cheek'+('.L' if s>0 else '.R'),'Muzzle',11500,.105)

tongue=oval('Tongue',(0,-1.149,1.252),(.092,.107,.032),tongue_mat,'Tongue',n=50)
for v in tongue.data.vertices:
    x,y,z=v.co
    t=(y+1.147)/.105
    v.co.z+=.032*t+.024*t*t-.006*m.exp(-((x/.011)**2))+.01*(x/.095)**2
    v.co.x*=1-.11*t
map_surface(tongue,tongue_mat,lambda x,y,z:(.5+x*.91,.285+(y+1.147)*.513+(z-1.247)*.26))

philtrum=oval('Short muzzle',(0,-1.146,1.4),(.084,.04,.053),n=28)
groom(philtrum,'Head','Lip',14000,.028)
bridge=oval('White blaze',(0,-1.04,1.498),(.133,.111,.081))
groom(bridge,'Head','Bridge',6200,.026)

def button_nose():
    # Shape the nose leather in its own plane, then cant the nostrils upward
    # on the short muzzle. No fur from the portrait runs over the crown.
    leather=surface('Nose leather',(1,1,1),.414)
    tree=leather.node_tree
    shader=next(n for n in tree.nodes if n.type=='BSDF_PRINCIPLED')
    pigment=tree.nodes.new('ShaderNodeVertexColor')
    pigment.layer_name='Coat'
    tree.links.new(pigment.outputs['Color'],shader.inputs['Base Color'])
    cavity=surface('Inside nostrils',(.0014,.001,.0013),.94)
    nose=oval('Button nose',(0,0,0),(1,1,1),leather,'Head',n=128)
    mesh=nose.data
    mesh.materials.append(cavity)
    colors=[]
    depths=[]
    tilt=Matrix.Rotation(-.41,3,'X')
    for v in mesh.vertices:
        x,y,z=v.co
        # Broad paired wings, narrow lower point and a central vertical cleft.
        x*=.080*(.96+.18*z)
        z*=.059
        a=abs(x)
        front=smooth(.05,-.57,y)
        y*=.052
        z+=.006*smooth(.014,.06,a)-.004*m.exp(-(x/.016)**2)
        y+=.006*m.exp(-(x/.004)**2)*smooth(.032,-.016,z)*front
        # Each curved nostril continues into a narrow lateral slit.
        u=(a-.035)/.018
        line=.005-.006*u-.004*u*u
        width=.014*(1-.69*smooth(.0,1.2,u))
        r=m.hypot(u,(z-line)/width)
        rim=m.exp(-((r-1.18)/.31)**2)
        pit=smooth(1.14,.42,r)*front
        y+=.014*pit-.0028*rim*front
        # Fine, shallow grain and a warmer graphite base on the lip.
        grain=m.sin(846*x+2*m.sin(616*z))*m.cos(715*z+414*y)
        y+=.00063*grain*front
        v.co=Vector((0,-1.176,1.486))+tilt@Vector((x,y,z))
        shade=(.014+.014*smooth(-.043,.056,z)+.024*rim*front)
        shade*=(1+.2*grain)*(1-.935*pit)
        colors.append((shade,shade*.89,shade*.92))
        depths.append(pit)
    for face in mesh.polygons:
        if sum(depths[i] for i in face.vertices)>.44*len(face.vertices):
            face.material_index=1
    paint(mesh,colors)
    mesh.update()

button_nose()

def prop(name,scale,mat):
    bpy.ops.mesh.primitive_uv_sphere_add(segments=32,ring_count=20,location=bones[name][0])
    item=bpy.context.object
    item.name=name+' toy'
    item.scale=scale
    bpy.ops.object.transform_apply(location=True,scale=True,rotation=True)
    item.data.materials.append(mat)
    for f in item.data.polygons: f.use_smooth=True
    item.vertex_groups.new(name=name).add(list(range(len(item.data.vertices))),1,'REPLACE')
    item.modifiers.new('Animation','ARMATURE').object=rig
    item.parent=rig
    return item

prop('Treat',(.117,.064,.06),surface('Oat biscuit',(.55,.212,.052)))

# When the eyes close, the upper lids cover the corneal highlights.

for side in (-1,1):
    suffix='.L' if side==1 else '.R'
    name='Closed'+suffix
    x=.172*side
    lid=oval('Resting lid',(x,-.986,1.558),(.081,.033,.033),n=32)
    for v in lid.data.vertices:
        v.co.y+=side*(v.co.x-x)*.46
    groom(lid,name,'Eyelid',81000,.043)
    lash=oval('Lash line',(x,-1.037,1.553),(.069,.006,.0075),lip,name,n=32)
    for v in lash.data.vertices:
        t=(v.co.x-x)/.073
        v.co.y+=.021*t*t+.032*t*side
        v.co.z+=.016*t*t+.004*t*side

def resting_fur():
    """Fine hairs that fan out below the lids and over the supporting toes."""
    rng=random.Random(31)
    rand=rng.uniform
    def lock(root,tip,normal,color):
        i=len(pts)
        cross=(tip-root).cross(normal).normalized()*rand(.0007,.0017)
        mid=root.lerp(tip,.53)+normal*.006
        pts.extend((root-cross,root+cross,mid+cross*.68,mid-cross*.68,tip))
        faces.extend(((i,i+1,i+2),(i,i+2,i+3),(i+3,i+2,i+4)))
        normals.extend([normal]*5)
        c=color*rand(.72,1.12)
        colors.extend((c*.85,c*.85,c,c,c*1.07))
    def finish(label,bone):
        coat=geometry(label,pts,faces,hair)
        coat.data.normals_split_custom_set_from_vertices(normals)
        paint(coat.data,colors)
        bind(coat,bone)
    for side,suffix in [(-1,'.R'),(1,'.L')]:
        pts,faces,normals,colors=[],[],[],[]
        for j in (-1,0,1):
            center=Vector((side*.244+j*.062,-.512-.012*(1-abs(j)),.072))
            toe=oval('Resting toe',center,(.055,.144,.103),n=24)
            for v in toe.data.vertices:
                if v.co.z<center.z:
                    v.co.z=center.z+(v.co.z-center.z)*.50
            toe.data.update()
            toe.data.materials.append(hair)
            paint(toe.data,[white*(.24+.35*smooth(-.435,-.64,v.co.y))*(1-.29*abs(v.normal.x)) for v in toe.data.vertices])
            bind(toe,'ToeFur'+suffix)
            for _ in range(1050):
                angle=rand(-m.pi,m.pi)
                t=rand(.16,1.54)
                dx,dy=m.sin(angle),-m.cos(angle)
                root=center+Vector((.055*dx*m.sin(t),.143*dy*m.sin(t),.107*m.cos(t)))
                normal=Vector((dx*.76*m.sin(t),dy*.52*m.sin(t),m.cos(t))).normalized()
                tip=root+Vector((dx*rand(.003,.009),dy*rand(.008,.02),-rand(.018,.056)))
                tip.z=max(.024,tip.z)
                lock(root,tip,normal,white*(.26+.57*smooth(-.47,-.65,root.y))*(1-.22*abs(dx)))
        finish('Resting toe fur','ToeFur'+suffix)
        pts,faces,normals,colors=[],[],[],[]
        for _ in range(1550):
            u=rand(-.81,1.32)
            v=rand(0,1)
            x=.172+u*.104
            z=1.547-.052*v*(1-u*u)+.02*u*u
            y=-1.038+.038*u+.022*u*u-.019*v
            root=Vector((side*x,y,z))
            tip=root+Vector((side*rand(.015,.05),rand(-.012,.004),-rand(.012,.038)))
            normal=Vector((side*(.4+.43*u),-1,.23)).normalized()
            col=umber.lerp(buff,smooth(.01,.79,v)).lerp(white,.18*v*v)
            col=col.lerp(buff,.74*smooth(.42,.82,u))
            lock(root,tip,normal,col)
        finish('Lower lid fur','Closed'+suffix)
resting_fur()

sleep_cycles=((0,.19,.83),(.19,.405,1),(.405,.58,.79),(.58,.802,1.11),(.802,1,.93))

def curl_pose(bone,p,t=1):
    """Curl from the standing stance, then breathe with the chin at the plume."""
    bone.location=(0,0,0)
    bone.rotation_euler=(0,0,0)
    bone.scale=(1,1,1)
    name=bone.name
    side=1 if name.endswith('.L') else -1
    # Shorter inhales, slower releases, and a pause at the end of each breath.
    # The five cycles share flat endpoints at the animation seam.
    breath=0.0
    for start,end,amplitude in sleep_cycles:
        if start<=p<end:
            phase=(p-start)/(end-start)
            breath=amplitude*smooth(0,.365,phase)*smooth(.93,.365,phase)
            break
    def pulse(at,width):
        return m.exp(-((p-at)/width)**2)
    twitch=pulse(.327,.006)-.32*pulse(.337,.008) if side<0 else .48*pulse(.819,.009)
    flick=pulse(.67,.012)-.43*pulse(.687,.018)
    turn=smooth(.0,.61,t)
    bend=smooth(.23,.91,t)
    fold=smooth(.39,.89,t)
    # Hindquarters lower first. The muzzle follows the chest, pauses,
    # then nestles a little farther into the tail.
    dip=.935*smooth(.48,.857,t)+.065*smooth(.865,1,t)
    eyes=smooth(.642,.853,t)
    snuggle=smooth(.811,.926,t)*smooth(1,.926,t)
    hip_angle=-3.41
    rib_angle=1.47
    # Place the spine in portrait camera coordinates. Convert each anchor
    # back into its parent's local space to keep the curl centred on the rug.
    def room(x,d,h):
        return Matrix.Rotation(-1.03,3,'Z')@Vector((x,d,h))
    rump=room(.398,.213,.228)
    rib=room(-.198,.38,.220+.025*breath)
    nape=room(-.463,-.130,.108+.0006*breath)
    def offset(parent,anchor,angle):
        return Matrix.Rotation(-angle,3,'Z')@(anchor-parent)
    if name=='Hips':
        a=-2.15*turn+(hip_angle+2.15)*bend
        bone.rotation_euler.z=a
        root=Matrix.Rotation(a,3,'Z')@Vector((0,.47,.63))
        bone.location=root.lerp(rump,bend)-Vector((0,.47,.63))
        bone.location.z=-.448*fold
        bone.scale.z=1-.135*fold
    elif name=='Chest':
        bone.rotation_euler.z=rib_angle*bend
        bone.location=(offset(rump,rib,hip_angle)-Vector((0,-.57,-.01)))*bend
        bone.scale=(1+(.09+.026*breath)*bend,1,1-.098*bend)
    elif name=='Head':
        local=offset(rib,nape,hip_angle+rib_angle)
        local.x/=1.09+.026*breath
        local.z/=.902
        local-=Vector((0,-.46,.61))
        # Match the lock screen sleeping pose: face angled gently down-right (~5 o'clock)
        # resting peacefully over both front paws so both closed eyes and the round nose show cleanly.
        bone.rotation_euler=(.220*dip-.082*(1-turn),-.129*(1-turn)-.15*dip-.031*snuggle,
                             -.754*(1-turn)+.74*turn+.879*dip+.052*snuggle)
        bone.scale.z=1+.109*dip
        bone.location=(local.x*bend,local.y*bend,local.z*dip)
    elif name=='Tail':
        wrap=smooth(.43,.921,t)
        # Sweep the plush white plume in a gentle crescent along the lower-right rug edge.
        origin=room(.389,-.108,.067)
        bone.location=(offset(rump,origin,hip_angle)-Vector((0,.345,.37)))*wrap
        bone.rotation_euler=(0,1.708*wrap,(1.713+.022*flick)*wrap)
        bone.scale=(1-.35*wrap,1+.113*wrap,1+.114*wrap)
    elif name.startswith('Upper'):
        front='Front' in name
        lead=(side==1)==front
        phase=2*m.tau*min(1,t/.62)+(0 if lead else m.pi)
        if front:
            # Tuck both front paws cleanly side-by-side so just the round paws peek out
            # beneath the left ear and lower chin (matching the lock screen pose).
            if side < 0:
                shoulder=room(-.574,-.143,.349)
                rot_x,rot_z=-.90*fold,2.44*bend
            else:
                shoulder=room(-.336,-.222,.358)
                rot_x,rot_z=-.88*fold,2.48*bend
            delta=offset(rump,shoulder,hip_angle)-Vector((side*.244,-.863,.143))
            bone.location=delta*bend
            bone.rotation_euler=(rot_x,0,rot_z)
        else:
            # Let the inner hind paw (.L) peek softly out beside the curled tail in the hollow.
            thigh=(.221,.192,.029) if side>0 else (.033,-.158,.029)
            bone.location=Vector(thigh)*fold
            bone.rotation_euler=(-.385*fold,-.27*side*fold,.15*side*fold)
            bone.scale=(1+.12*fold,1+.11*fold,1-(.252 if side>0 else .37)*fold)
        bone.location.y+=.133*m.cos(phase)*m.sin(turn*m.pi)
        bone.location.z+=.115*max(0,m.sin(phase))*m.sin(turn*m.pi)
    elif name.startswith('PawFront'):
        # Plant both front paws flat and side-by-side under the cheek/chin with gentle toe splay.
        unbend=Matrix.Rotation(0.943*fold,3,"X")
        bone.rotation_euler=(unbend @ Matrix.Rotation((.12+.03*side)*fold,3,"Z")).to_euler()
        bone.scale=(1+.09*fold,1-.07*fold,1-.42*fold)
        bone.location=(.015*side*fold,-.024*fold,.095*fold+.057*fold*(1-fold))
    elif name.startswith('ShinRear'):
        x,y,z=(-.138,-.117,.326) if side>0 else (.009,-.071,.201)
        bone.location=(x*fold,y*fold,z*fold**2+.077*fold*(1-fold))
        # Align the paw pad with the rug even when the knee bends outward.
        knee=Euler((-.385*fold,-.27*side*fold,.15*side*fold)).to_matrix()
        stretch=Matrix.Diagonal((1+.12*fold,1+.11*fold,1-(.252 if side>0 else .37)*fold))
        normal=(stretch @ knee.transposed() @ Vector((0,0,1))).normalized()
        align=Vector((0,0,1)).rotation_difference(normal).to_matrix()
        turn_in=Matrix.Rotation((.87 if side>0 else -.46)*fold,3,'Z')
        tuck=Matrix.Rotation(-.78*fold if side>0 else 0,3,'X')
        bone.rotation_euler=(align @ turn_in @ tuck).to_euler()
    elif name=='PawRear.L':
        bone.rotation_euler.x=.78*fold
    elif name.startswith('Ear'):
        # Let the outer ear drape broadly beside the left cheek above the front paw
        # while the inner ear nestles gently between the cheek and body.
        tuck=smooth(.485,.906,t)
        bone.rotation_euler=((.29+.068*twitch)*tuck,.09*side*tuck,.23*side*tuck)
        bone.location=(side*.043*tuck,-.101*tuck,-(.154+.051*side)*dip)
        bone.scale=(1+.075*tuck,1+.1*tuck,1+.055*tuck)
    elif name.startswith('ToeFur'):
        bone.scale=(max(.001,smooth(.48,.86,t)),)*3
    elif name=='Jowls':
        press=smooth(.71,.94,t)
        bone.location=Vector((-.011,-.029,-.013))*press
        bone.scale.x=1+.045*press
    elif name.startswith('Cheek'):
        # Spread the soft muzzle against the supporting paw as the chin settles.
        press=smooth(.71,.94,t)
        if side<0:
            bone.location=Vector((-.018,-.028,.056))*press
            bone.rotation_euler=(.016*press,.186*press,-.21*press)
            bone.scale=(1+.126*press,1-.171*press,1-.171*press)
        else:
            bone.location=Vector((-.017,-.024,-.027))*press
            bone.scale=(1+.10*press,1+.14*press,1+.115*press)
    elif name.startswith('Closed'):
        bone.location=(.014*side*eyes,.006*eyes,.037*eyes)
        bone.scale=tuple(max(.001,v*eyes) for v in (1.19,.87,.92))
    elif name.startswith('Lid'):
        bone.location.y=.116*eyes
        bone.scale=(1,1-.39*eyes,1-.965*eyes)
    elif name=='Jaw':
        bone.location=(0,.014*fold,.044*fold)
        bone.scale.z=1-.535*fold
    elif name=='Tongue':
        bone.scale=(1-.99*fold,)*3
    elif name=='Treat':
        bone.scale=(.001,)*3
    # Compress the soft rump as weight transfers to the rug. Compensate
    # direct children so that the spine and feet retain their contact points.
    if name in ('Chest','Tail') or name.startswith('Upper'):
        height=1-.135*fold
        origin={'Chest':-.01,'Tail':.37}.get(name,.143)
        bone.location.z=(origin+bone.location.z+.046*fold)/height-origin
        if name!='Tail':
            bone.scale.z/=height


def sit_pose(t, breath, wag, pitch, tilt, yaw):
    """Plant the front feet and tuck the hind legs as the pelvis drops."""
    fold=smooth(.08,.93,t)
    brace=smooth(0,.74,t)
    bounce=m.sin(m.pi*fold)
    # Use rigid transforms throughout the chain. Scaling a parent along one
    # axis would shear the rotated hock and tip the pad off the rug.
    targets={}
    def joint(name,end,rotation,weight=1):
        origin,parent=bones[name]
        position=Vector(origin).lerp(Vector(end),weight)
        basis=Euler(rotation).to_matrix()
        targets[name]=position,basis
        bone=rig.pose.bones[name]
        if parent:
            pivot,axes=targets[parent]
            position=axes.transposed()@(position-pivot)
            basis=axes.transposed()@basis
            origin=Vector(origin)-Vector(bones[parent][0])
        bone.location=position-Vector(origin)
        bone.rotation_euler=basis.to_euler()
        bone.scale=(1,1,1)

    joint('Hips',(0,.31,.246),(-.43*fold,0,0),fold)
    joint('Chest',(0,-.068,.667+.014*breath),(-.56*fold,0,0),brace)
    joint('Head',(0,-.304,1.307+.013*breath),
          (-pitch-.061*fold+.095*bounce,tilt+.054*fold,yaw-.095*fold),brace)
    joint('Tail',(-.105,.769,.407),
          (-.83*fold+wag*.16,-.87*fold-wag*.86,.34*fold+wag*.47),fold)
    for side,suffix in [(-1,'.R'),(1,'.L')]:
        joint('UpperFront'+suffix,(side*.238,-.285,.763),(-.235*brace,0,0),brace)
        joint('PawFront'+suffix,bones['PawFront'+suffix][0],(0,0,0))

        # Step one rear paw at a time, leaving the last four frames to settle.
        start=0 if side<0 else 10/24
        step=smooth(start,start+10/24,t)
        lift=m.sin(m.pi*step)
        swing=.5*(fold+step)
        joint('UpperRear'+suffix,(side*.346,.431,.514),
              (-.55*swing,.045*side*swing,.08*side*swing),swing)

        # Work back from the flat pad to keep the metatarsus at rest length.
        # Roll the coat a little less than the joint to round the heel.
        shin,paw='ShinRear'+suffix,'PawRear'+suffix
        ankle=Vector(bones[paw][0])
        foot=ankle.lerp(Vector((side*.409,.142,ankle.z)),step)
        foot.z+=.054*lift
        foot.x+=side*.036*lift
        turn=.21*side*step
        bend=Euler((-1.145*swing,0,turn)).to_matrix()
        hock=foot+bend@(Vector(bones[shin][0])-ankle)
        joint(shin,hock,(-.98*swing,0,turn))
        joint(paw,foot,(0,0,turn))


def motion(name,seconds):
    if rig.animation_data is None:rig.animation_data_create()
    action=bpy.data.actions.new(name=name)
    action.use_fake_user=True
    rig.animation_data.action=action
    for i in range(0,int(seconds*24)+1,1 if name in ("Run","Bark","Shake","Settle","SitDown") else 2):
        t=i/24
        p=t/seconds
        wave=m.sin(p*m.tau)
        ease=m.sin(m.pi*p)**2
        breath=m.sin(m.tau*round(seconds/3)*p)
        tilt,yaw,pitch=-.129,-.754,.082
        wag=.071*m.sin(p*m.tau*4)
        lift=0
        eyes=1
        pant=.5+.5*m.sin(m.tau*p*round(seconds*1.5))
        fold=0
        bark=0
        treat=.001
        cookie_pos=Vector()
        if name=='SitDown':
            breath=wave=wag=0
            pant=.5
            eyes-=.82*m.exp(-((p-.51)/.074)**2)
        elif name=='Sit':
            tilt+=.086*wave+.075*m.sin(p*4*m.pi)*ease
            yaw+=.135*m.sin(p*4*m.pi)*ease
            pitch+=.023*breath+.042*ease
            wag+=.31*m.sin(p*m.tau*12)*m.exp(-((p-.38)*7)**2)
            for at in (1.5,4.1,4.53,7.25):
                eyes-=.95*m.exp(-((t-at)/.075)**2)
        elif name=='Idle':
            tilt+=.039*wave+.05*m.sin(p*4*m.pi)
            yaw+=.087*m.sin(p*4*m.pi)*ease
            pitch+=.019*breath+.022*m.sin(p*6*m.pi)
            wag+=.32*m.sin(p*m.tau*13)*m.exp(-((p-.45)*8)**2)
            for at in [1.75,4.5,4.92,7.35]:
                eyes-=.945*m.exp(-((t-at)/.07)**2)
        elif name=='Pet':
            tilt=-.129-.19*ease
            yaw+=.21*wave
            pitch+=.178*ease
            wag=.56*m.sin(p*m.tau*6)
            eyes=1-.85*ease
        elif name=='Feed':
            lift=-.11*ease
            yaw+=.805*ease
            dip=smooth(.05,.32,p)*smooth(.91,.65,p)
            pitch-=dip*(.39+.064*m.cos(m.tau*p*10))
            cookie_pos=Vector((-.22*(1-dip),-.11*dip,-.72+.84*dip))
            treat=max(.001,smooth(.0,.16,p)*smooth(.52,.36,p))
            wag=.31*m.sin(p*m.tau*6)
            eyes=1-.78*dip
        elif name=='Play':
            alert=smooth(.0,.09,p)*smooth(.85,.54,p)
            yaw+=.58*alert
            pitch+=.35*m.exp(-((t-.54)/.35)**2)-.175*alert*smooth(.9,1.42,t)
            wag=.56*m.sin(m.tau*p*8)
            lift=.084*ease*abs(m.sin(p*m.tau*3))
        elif name=='Run':
            yaw,tilt,pitch=0,.037*wave,-.044
            wag=.5*wave
            lift=.049*m.cos(2*p*m.tau)
        elif name=='Bark':
            bark=sum(m.exp(-((t-a)/.078)**2) for a in (.488,.812))
            pitch+=.27*bark-.063*ease
            yaw-=.22*ease
            tilt+=.09*ease
            lift=.074*bark
            wag=.48*ease*m.sin(4*m.tau*p)
            eyes=1-.32*bark
        elif name=='Sniff':
            lower=smooth(0,.26,p)*smooth(.99,.76,p)
            yaw+=lower*(.63+.37*m.sin(2*m.tau*p))
            lift=-lower*(.368+.023*m.sin(10*m.tau*p))
            pitch-=lower*(1.04+.043*m.sin(9*m.tau*p))
            tilt+=.12*lower
            wag=.24*m.sin(4*m.tau*p)
        elif name=='Bow':
            fold=.74*ease
            pitch+=.132*ease
            tilt+=.15*wave
            lift=-.294*ease
            yaw-=.15*ease
            wag=.58*m.sin(6*m.tau*p)
        elif name=='Shake':
            tilt+=.5*ease*m.sin(p*5*m.tau)
            yaw+=.42*ease*m.sin(p*5*m.tau-.73)
            wag=.32*wave
            eyes=1-.97*ease
        elif name=='Stretch':
            pitch+=.24*ease
            lift=.135*ease
            tilt=.09*wave
            eyes=1-.97*ease
        for bone in rig.pose.bones:
            bone.rotation_mode='XYZ'
            bone.rotation_euler=(0,0,0)
            bone.scale=(1,1,1)
            bone.location=(0,0,0)
            if bone.name.startswith(('Closed','ToeFur')):
                bone.scale=(.001,)*3
            elif name=='Bow' and bone.name.startswith(('UpperFront','PawFront')):
                if bone.name.startswith('Upper'):
                    bone.rotation_euler.x=-.892*fold
                    bone.location.x=(.065 if bone.name.endswith('.L') else -.065)*fold
                    bone.location.z=-.335*fold
                else:
                    bone.rotation_euler.x=.892*fold
                    bone.scale.z=1-.53*fold
                    bone.location.y=-.161*fold
                    bone.location.z=-.249*fold
            elif name=='Run' and bone.name.startswith(('Upper','PawFront','ShinRear')):
                # Diagonal pairs in phase. Feet plant for half the cycle.
                front='Front' in bone.name
                left=bone.name.endswith('.L')
                phase=(p+(.5 if left==front else 0))%1
                up=max(0,-m.sin(phase*m.tau))
                stride=(phase*4-1) if phase<.5 else m.cos((phase-.5)*m.tau)
                if bone.name.startswith('Upper'):
                    bone.location.y=.177*stride+(.058 if front else -.058)*up
                    bone.location.z=.058*up
                else:
                    bone.location.y=.166*stride-(.058 if front else -.058)*up
                    bone.location.z=.135*up
                    bone.rotation_euler.x=.46*up if front else -.22*up
            elif bone.name=='Head':
                bone.rotation_euler=(-pitch,tilt,yaw)
                bone.location.z=lift
                if name=='Sniff': bone.location.y=-.153*lower
                if name=='Bark': bone.location.y=-.069*bark
            elif bone.name=='Tail':
                bone.rotation_euler=(wag*.16,-wag*.86,wag*.47)
            elif bone.name=='Jaw':
                closed = dip if name=='Feed' else 0
                bone.location.z=.062*closed+.011*pant
                bone.scale.z=1-.67*closed
                if name=='Bark':
                    bone.location.z=.062-.141*bark
                    bone.scale.z=.46+.79*bark
            elif bone.name=='Tongue':
                bone.scale=(1,1+.106*pant,1) if name not in ('Bark','Sniff') else (.01,)*3
            elif bone.name.startswith('Ear'):
                bone.rotation_euler=(tilt*.2+.022*breath,wag*.091,-.056*wave)
                if name=='Shake':
                    bone.rotation_euler.y=.65*ease*m.sin(p*5*m.tau-1.2)
            elif bone.name.startswith('Lid'):
                bone.scale.z=max(.045,eyes)
            elif bone.name=='Chest':
                bone.scale=(1+breath*.012,1+breath*.013,1+breath*.011)
                bone.location.z=.011*breath+lift*.27
                if name=='Bow': bone.location.z=-.35*fold
            elif bone.name=='Treat':
                bone.scale=(treat,)*3
                bone.location=cookie_pos
            if name=='Sleep':
                curl_pose(bone,p)
            elif name=='Settle':
                curl_pose(bone,0,p)
        if name in ('SitDown','Sit'):
            sit_pose(p if name=='SitDown' else 1,breath,wag,pitch,tilt,yaw)
        for bone in rig.pose.bones:
            for key in ['rotation_euler','location','scale']:
                bone.keyframe_insert(data_path=key,frame=i+1,group=bone.name)

for label,duration in [('Bark',1.5),('Sniff',3),('Bow',2),('Shake',1.5),('Run',.5),('Pet',2),('Feed',3),('Play',4),('Settle',2.75),('Sleep',18),('Stretch',3),('SitDown',1.0),('Sit',9),('Idle',9)]:
    motion(label,duration)
woven_rug()
import sys
sys.path.insert(0,str(ROOT))
from room import lounge
from hand import build_petting_hand
room_material=lounge(ROOT,geometry,surface,textured,paint)
pet_hand, hand_preview_mats = build_petting_hand(scene)
rig.scale=(1.075,)*3
scene.frame_end=433
scene.frame_set(1)
bpy.ops.object.select_all(action='DESELECT')
rig.select_set(True)
bpy.context.view_layer.objects.active=rig
bpy.ops.file.pack_all()
bpy.context.view_layer.update()
tree.links.new(strand.outputs['Color'],coat_shader.inputs['Base Color'])
# Push all 14 Puppy actions as NLA strips for multi-armature glTF export, then clean up for Puppy.blend.
nla_tracks = []
for act in bpy.data.actions:
    tr = rig.animation_data.nla_tracks.new()
    tr.name = act.name
    tr.strips.new(act.name, 1, act)
    nla_tracks.append(tr)
bpy.ops.export_scene.gltf(export_vertex_color='ACTIVE',filepath=str(ROOT.parent/'app/src/main/assets/puppy.glb'),
    export_format='GLB',export_animations=True, export_animation_mode='NLA_TRACKS',
    export_anim_single_armature=False,
    export_force_sampling=True,export_skins=True,export_cameras=False,
    export_lights=False,export_yup=True, export_image_format='AUTO')
for tr in nla_tracks:
    rig.animation_data.nla_tracks.remove(tr)

tree.links.new(mix.outputs[0],coat_shader.inputs['Base Color'])
for h_mat, h_tex, h_bsdf in hand_preview_mats:
    h_tree = h_mat.node_tree
    h_vc = h_tree.nodes.new('ShaderNodeVertexColor')
    h_vc.layer_name = 'Coat'
    h_mix = h_tree.nodes.new('ShaderNodeMixRGB')
    h_mix.blend_type = 'MULTIPLY'
    h_mix.inputs[0].default_value = 1.0
    h_tree.links.new(h_tex.outputs['Color'], h_mix.inputs[1])
    h_tree.links.new(h_vc.outputs['Color'], h_mix.inputs[2])
    h_tree.links.new(h_mix.outputs[0], h_bsdf.inputs['Base Color'])
# Keep the petting hand out of the default portrait preview in Puppy.blend.
pet_hand.hide_viewport = True
pet_hand.hide_render = True
for child in pet_hand.children:
    child.hide_viewport = True
    child.hide_render = True
# An editable portrait camera and lighting setup for preview in Blender.
# Android positions its own orbit camera and lights around this same origin.
bpy.ops.object.camera_add(location=(-5.015,-3.012,2.75))
camera=bpy.context.object
camera.name='Home portrait'
camera.data.lens=26.2
camera.rotation_euler=(Vector((0,0,1.876))-camera.location).to_track_quat('-Z','Y').to_euler()
scene.camera=camera
scene.render.resolution_x,scene.render.resolution_y=900,2000
scene.render.resolution_percentage=100
scene.render.engine='CYCLES'
scene.cycles.samples=14
scene.cycles.use_denoising=True
scene.world=bpy.data.worlds.new('Afternoon light')
scene.world.color=(.84,.81,.78)
bpy.ops.object.light_add(type='SUN',location=(-4,-3,6))
sun=bpy.context.object
sun.name='Window light'
sun.rotation_euler=Vector((.68,.48,-.77)).to_track_quat('-Z','Y').to_euler()
sun.data.energy=2.3
sun.data.angle=.16
sun.data.color=(1,.93,.82)
bpy.ops.object.light_add(type="AREA",location=(2,-3.8,3.9))
fill=bpy.context.object
fill.name="Linen bounce"
fill.rotation_euler=(Vector((0,0,1))-fill.location).to_track_quat("-Z","Y").to_euler()
fill.data.energy=175
fill.data.size=5
for rm in room_material:
    nodes=rm.node_tree.nodes
    col=nodes.new('ShaderNodeVertexColor')
    col.layer_name='Coat'
    rm.node_tree.links.new(col.outputs['Color'],next(n for n in nodes if n.type=='BACKGROUND').inputs['Color'])
bpy.ops.object.select_all(action='DESELECT')
rig.select_set(True)
bpy.context.view_layer.objects.active=rig
for screen in bpy.data.screens:
    for area in screen.areas:
        if area.type=='VIEW_3D':
            area.spaces.active.region_3d.view_perspective='CAMERA'
            area.spaces.active.overlay.show_overlays=False
            area.spaces.active.shading.color_type='TEXTURE'
bpy.ops.wm.save_as_mainfile(filepath=str(ROOT/'Puppy.blend'))
