"""Build the lounge in room coordinates (right, away from camera, height)."""
import bpy
from math import cos, sin, tau, pi, sqrt, ceil
from mathutils import Vector, Matrix
from mathutils.bvhtree import BVHTree
import numpy as np
import random

def lounge(root, geometry, surface, textured, paint):
    rotate = Matrix.Rotation(-1.03, 3, 'Z')
    rng = random.Random(88)
    rand = rng.uniform
    cream=(.91,.785,.61)
    trim=(.98,.89,.73)
    oak=(.46,.215,.085)
    walnut=(.215,.084,.036)
    apricot=(.88,.248,.084)
    teal=(.046,.223,.223)
    moss=(.27,.355,.145)
    ink=(.043,.026,.016)
    wheat=(.87,.552,.226)
    clay=(.59,.177,.083)
    groups={}
    shapes=[]
    def solid(label,x,d,z,w,l,h):
        shapes.append((label,x-w/2,d-l/2,z-h/2,x+w/2,d+l/2,z+h/2))
    def part(vertices,faces,col):
        points,polys,colors=groups.setdefault(group,([],[],[]))
        i=len(points)
        points.extend(vertices)
        polys.extend(tuple(i+j for j in f) for f in faces)
        colors.extend([col]*len(vertices))

    def box(x,d,z,w,l,h,col,r=.015,tilt=0,roll=0,step=.55,collider=None):
        if collider: solid(collider,x,d,z,w,l,h)
        # Six patches share an analytic rounded edge, with extra rings for upholstery.
        half=Vector((w,l,h))*.5
        r=min(r,min(half)*.97)
        inner=half-Vector((r,r,r))
        rot=Matrix.Rotation(tilt,3,'X') @ Matrix.Rotation(roll,3,'Y')
        center=Vector((x,d,z))
        axes=[]
        for i in range(3):
            a,b=half[i],inner[i]
            s=max(1,ceil(2*b/step))
            axis=[-b+2*b*j/s for j in range(s+1)]
            if r>.002:
                if r>.07: axis=[-b-r*.45]+axis+[b+r*.45]
                axis=[-a]+axis+[a]
            else: axis=[-a+2*a*j/s for j in range(s+1)]
            axes.append(axis)
        vs,fs=[],[]
        for k in range(3):
            u,v=(k+1)%3,(k+2)%3
            stride=len(axes[u])
            for sign in [-1,1]:
                for j,b in enumerate(axes[v]):
                    for i,a in enumerate(axes[u]):
                        p=Vector((0,0,0))
                        p[k],p[u],p[v]=half[k]*sign,a,b
                        q=Vector([min(max(p[t],-inner[t]),inner[t]) for t in range(3)])
                        if r>.002: p=q+(p-q).normalized()*r
                        vs.append(center+rot@p)
                        n=len(vs)-1
                        if i and j: fs.append((n-stride-1,n-stride,n,n-1)[::sign])
        part(vs,fs,col)

    def spindle(x,d,z,profile,col,N=36):
        vs,fs=[],[]
        for j,(r,h) in enumerate(profile):
            for i in range(N):
                a=tau*i/N
                vs.append(Vector((x+r*cos(a),d+r*sin(a),z+h)))
                n=len(vs)-1
                if j: fs.append((n-N,n-N+(1 if i<N-1 else 1-N),n+(1 if i<N-1 else 1-N),n))
        part(vs,fs,col)

    def rod(a,b,r,col,top=1):
        a,b=Vector(a),Vector(b)
        q=(b-a).to_track_quat('Z','Y')
        vs=[p+q@Vector((s*cos(i*pi/5),s*sin(i*pi/5),0)) for p,s in [(a,r),(b,r*top)] for i in range(10)]
        part(vs,[(i,(i+1)%10,(i+1)%10+10,i+10) for i in range(10)],col)

    group='Plaster and ceiling'
    solid('Room',0,0,4.4575,16,16,9.085)
    box(0,0,9.1,16.4,16.4,.2,cream,0)
    for side in (-1,1):
        box(side*8.10,0,4.45,.2,16.1,9.2,cream,0)
        box(side*7.94,0,.13,.12,16,.43,trim)
    box(0,-8.1,4.45,16,.2,9.2,(.48,.59,.51),0)
    box(0,-7.94,.13,16,.12,.43,trim)
    # A deep window opening, sill and divided transom.
    for x,w in [(-7,2),(3.7,8.6)]:
        box(x,8.1,4.45,w,.2,9.2,cream,0)
    box(-3.3,8.1,.44,5.4,.2,1.07,cream,0)
    box(-3.3,8.1,8.1,5.4,.2,1.8,cream,0)
    box(0,7.94,.13,16,.12,.43,trim)
    group='Window frame'
    for x in [-6,-4.2,-2.4,-.6]:
        box(x,7.97,4.08,.136,.28,6.38,trim)
    for z in [.98,5.39,7.19]:
        box(-3.3,7.98,z,5.62,.28,.14,trim)
    box(-3.3,7.77,.96,5.98,.78,.16,trim,.035,collider='Sill')
    group='Garden window'
    box(-3.3,14,4,24,.1,22,(3.6,4.05,4.65),0)
    # Branches and individual leaf clusters beyond the casement.
    garden=random.Random(172)
    for i in range(44):
        c=Vector((garden.uniform(-8,.5),garden.uniform(9.8,13.1),garden.uniform(-1,6.4)))
        b=c+Vector((garden.uniform(-1,1),.11,-garden.uniform(.88,2)))
        rod(b,c,.033,(.56,.42,.26),.24)
        for j in range(8):
            a=garden.uniform(0,tau)
            twig=c+Vector((.65*cos(a),0,.62*sin(a)))
            rod(c,twig,.014,(.47,.403,.221),.32)
            for k in range(12):
                a=garden.uniform(0,pi)
                p=twig+Vector((garden.gauss(0,.196),garden.uniform(-.1,.1),garden.gauss(0,.186)))
                u=Vector((cos(a),0,sin(a)))*garden.uniform(.075,.187)
                v=Vector((-u.z,0,u.x))*.47
                g=garden.uniform(.29,1.31)
                part([p+u,p+u*.2+v,p-u*.5+v*.8,p-u,p-u*.5-v*.8,p+u*.2-v],
                     [(0,1,2,3,4,5)],(.63*g,g,.235*g))
    group='Curtain rod'
    rod((-7.45,7.31,7.64),(.74,7.31,7.64),.044,walnut)
    for bx in (-7.28, .57):
        rod((bx,7.31,7.64),(bx,7.99,7.64),.028,walnut)
    anchored = {}
    for cname, anchor_x, direction in [('Curtain left', -7.00, 1.0), ('Curtain right', .40, -1.0)]:
        group=cname
        anchored[cname]=Vector((anchor_x, 7.26, 0.0))
        vs,fs=[],[]
        for j in range(31):
            f=j/30
            for i in range(97):
                t=i/96
                a=t*tau*7+.29*sin(f*6+t*13)
                span=1.94-.10*f
                px=anchor_x + direction*(t*span + .042*sin(f*8+t*11)*t)
                py=7.26+.115*cos(a)+.030*sin(2*a+.7*f)+.028*cos(18*t+f*4)
                pz=.014+.03*sin(a+2)+f*7.58
                vs.append(Vector((px, py, pz)))
                n=len(vs)-1
                if j and i:
                    face=(n-98,n-97,n,n-1)
                    fs.append(face if direction > 0 else face[::-1])
        part(vs,fs,(1.18,1.03,.81))

    sofa_center=3.91
    group='Honey oak sofa'
    for x in [1.27,6.56]:
        for d in [5.91,7.36]:
            rod((x,d,-.08),(x,d,.51),.083,walnut,1.42)
    box(sofa_center,6.68,.465,5.94,2.19,.25,oak,.042,collider='Sofa base')
    flax=(.685,.49,.309)
    linen=(.88,.707,.506)
    box(sofa_center,7.42,1.55,5.84,.5,2.13,flax,.19,-.08,collider='Sofa back')
    for x in [1.18,6.64]:
        box(x,6.69,1.14,.54,2.22,1.35,flax,.196,collider='Armrest')
    for x in [2.69,5.13]:
        box(x,6.38,.872,2.48,1.77,.64,linen,.208,step=.24,collider='Seat')
        box(x,6.98,1.97,2.48,.72,1.74,linen,.294,-.178,step=.24,collider='Cushion')
        box(x,5.497,.883,2.16,.02,.024,cream,.008)
    for x,d,z,c,a in [(2.02,6.14,1.77,teal,-.24),(5.86,6.12,1.76,apricot,.21),(2.91,5.97,1.59,wheat,.15)]:
        box(x,d,z,1.05,.52,1.13,c,.245,-.275,a,step=.16,collider='Pillow')
    group='Inlaid sunset'
    box(3.14,7.875,5.48,3.85,.16,3.72,walnut,.022)
    box(3.14,7.78,5.48,3.71,.057,3.57,trim,.005)
    box(3.14,7.743,5.48,3.14,.04,2.99,(.93,.721,.494),0)
    part([Vector((2.56+.52*cos(i*tau/48),7.713,5.95+.52*sin(i*tau/48))) for i in range(48)],
          [tuple(range(48))],(.99,.251,.059))
    for j,col in enumerate([clay,(.151,.363,.345),teal]):
        vs=[]
        for i in range(41):
            t=i/40
            for z in [4,5.51-j*.45+.256*sin(t*6-1.71*j+2.16)]:
                vs.append(Vector((1.57+3.14*t,7.70-.016*j,z)))
        part(vs,[(i-2,i,i+1,i-1) for i in range(2,81,2)],col)

    def plant(x,d,scale):
        corner=d<0
        def local(p):
            v=Vector(p)*scale
            if corner:
                v.x*=.58
                v.y*=.65
            return Vector((x,d,-.085))+v
        def pot(profile,c):spindle(x,d,-.085,[(r*scale,z*scale) for r,z in profile],c)
        pot([(.001,0),(.39,0),(.53,.09),(.64,.73),(.63,.87),(.54,.89),(.5,.73),(.001,.73)],(.78,.565,.344))
        pot([(.001,.749),(.541,.749)],walnut)
        # The corner foliage deflects throws away from the narrow wall gap.
        if corner:
            depth=d+.72*scale+8
            height=3.58*scale
            solid('Corner tree',x,-8+depth/2,height/2-.085,1.22*scale,depth,height)
        else:
            solid('Planter',x,d,.45*scale-.085,1.22*scale,1.22*scale,.9*scale)
        rod(local((0,0,.72)),local((.07,0,3.21)),.072*scale,walnut,.53)
        for j in range(10):
            a=j*2.397
            z=1.34+j*.19
            b=Vector((.61*cos(a),.61*sin(a),z+.47))
            rod(local((0,0,z)),local(b),.036*scale,oak,.32)
            for k in range(5):
                phi=a+rand(-1.86,1.86)
                u,v=Vector((cos(phi),sin(phi),0)),Vector((-sin(phi),cos(phi),0))
                vs,fs=[],[]
                slope=rand(.11,.88)
                for l in range(9):
                    t=l/8
                    for i in range(5):
                        s=(i-2)/2
                        p=b+u*t*.84+v*(sin(t*pi)**.72*.255*s)
                        p.z+=slope*t-.48*t*t-.11*s*s*sin(pi*t)+k*.06
                        vs.append(local(p))
                        n=len(vs)-1
                        if i and l: fs.append((n-6,n-5,n,n-1))
                c=rand(.63,1.47)
                part(vs,fs,(.114*c,.261*c,.043*c))
    group='Rubber trees'
    plant(-3.85,6.29,1.2)
    plant(7.45,-7.19,.83)
    plant(-7.65,-7.39,.52)
    group='Reading corner'
    spindle(-1.93,5.99,-.085,[(.001,0),(.55,0),(.55,.105),(.43,.176),(.28,.95),(.67,1.03),(.68,1.14),(.001,1.15)],oak)
    solid('Stool',-1.93,5.99,.49,1.29,1.29,1.15)
    for i,c in enumerate([teal,cream,clay]):
        box(-1.98,5.91,1.127+i*.114,.72,.53,.114,c,.014)
    spindle(-1.94,5.93,1.405,[(.01,0),(.15,0),(.215,.32),(.212,.34),(.176,.34),(.15,.05),(.01,.05)],trim)
    rod((-1.57,6.22,9),(-1.57,6.22,5.76),.019,ink)
    spindle(-1.57,6.22,5.13,[(.89,0),(.902,.046),(.82,.235),(.57,.51),(.16,.64),(.075,.76),(.001,.76)],(.688,.327,.091))
    group='Pendant bulb'
    spindle(-1.57,6.22,5.04,[(.001,0),(.177,.085),(.876,.095)],(3,2.3,1.41))
    # Central flush-mount mid-century ceiling light above the lounge.
    group='Ceiling light'
    spindle(0,0,8.85,[(.94,0),(.98,.04),(.98,.15),(.001,.15)],oak)
    group='Ceiling bulb'
    spindle(0,0,8.76,[(.001,0),(.48,.02),(.84,.085),(.91,.12),(.001,.12)],(2.6,2.35,1.95))
    # 3-gang smart wall switch mounted on the cream wall between bookcase and sideboard.
    sw_d, sw_z = -4.65, 3.62
    solid('Switch', -7.92, sw_d, sw_z, .16, 1.30, .92)
    group='Wall switch'
    box(-7.985, sw_d, sw_z, .035, 1.24, .88, walnut, .025)
    box(-7.948, sw_d, sw_z, .072, 1.18, .82, trim, .024)
    box(-7.916, sw_d, sw_z, .024, 1.02, .64, ink, .010)
    for pname, lname, dy in [
        ('Switch paddle ceiling', 'Switch led ceiling', -.33),
        ('Switch paddle pendant', 'Switch led pendant', 0.0),
        ('Switch paddle curtain', 'Switch led curtain', .33),
    ]:
        pd = sw_d + dy
        anchor = Vector((-7.91, pd, sw_z))
        group = pname
        anchored[pname] = anchor
        box(-7.895, pd, sw_z, .055, .28, .58, (.95,.88,.76), .014)
        box(-7.866, pd, sw_z - .14, .010, .12, .014, walnut, .002)
        group = lname
        anchored[lname] = anchor
        box(-7.865, pd, sw_z + .19, .014, .16, .036, (2.2, 2.2, 2.2), .004)
    # The sofa looks toward -d, so the viewer's right points along -x.
    group='Library'
    library_center=-3.29
    for x in [library_center-2.68,library_center,library_center+2.68]:
        for t in [-1.27,1.27]:
            box(x+t,-7.29,2.74,.127,1.29,5.65,oak,.021,collider='Upright')
        for j in range(6):
            h=.126+j*1.08
            box(x,-7.29,h,2.48,1.29,.127,oak,.019,collider='Shelf')
            if j==5:continue
            for i in range(rng.randrange(4,11)):
                c=rng.choice([moss,teal,clay,wheat,cream,walnut,trim])
                height=rand(.56,.92)
                spine=x-1.08+i*.226
                box(spine,-7.21,h+.064+height/2,.216,.83,height,c,.012)
                if (i+j)%3:
                    band=trim if c in (moss,teal,clay,walnut) else walnut
                    box(spine,-6.792,h+height-.07,.156,.009,.023,band,0)
                    if i%3==0:
                        box(spine,-6.792,h+.165,.156,.009,.018,band,0)

    # A low slatted oak cabinet with a recessed plinth and open center bay.
    group='Media console'
    cx=sofa_center
    charcoal=(.016,.018,.022)
    solid('Media console',cx,-7.25,.6175,5.96,1.34,1.405)
    box(cx,-7.26,.035,5.48,1.02,.24,walnut,.024)
    for z in [.207,1.254]:
        box(cx,-7.25,z,5.96,1.34,.13,oak,.035)
    box(cx,-7.86,.73,5.83,.10,.94,walnut)
    for side in (-1,1):
        x=cx+side*1.985
        box(x,-7.262,.73,1.906,1.23,.95,walnut,.024)
        for i in range(16):
            box(x+(i-7.5)*.118,-6.616,.73,.099,.078,.901,(.57,.303,.128),.017)
    box(cx,-7.27,.715,2.12,1.21,.078,oak)
    box(cx,-7.06,.881,1.69,.626,.229,charcoal,.033)
    box(cx,-6.742,.882,1.56,.02,.146,(.036,.04,.047),.006)
    box(cx-.695,-6.727,.884,.047,.012,.02,(.38,.84,.79),0)
    for i,c in enumerate([teal,cream,clay]):
        box(cx+.445+i*.038,-7.15,.329+i*.107,.745,.79,.103,c)
    box(cx-.468,-7.14,.447,.79,.8,.35,(.27,.146,.075),.014)
    box(cx-.468,-6.731,.466,.184,.035,.046,walnut)

    # The 16:9 panel faces +d. Splayed feet sit on the cabinet top.
    group='Television'
    for side in (-1,1):
        mount=(cx+side*1.807,-7.36,1.69)
        for d in (-7.69,-6.89):
            rod(mount,(cx+side*2.063,d,1.344),.054,charcoal,.65)
    # Include the glass and the space behind the panel so the ball stays reachable.
    solid('TV',cx,-7.63,3.166,5.58,.74,3.178)
    box(cx,-7.391,3.166,5.58,.159,3.178,charcoal,.048)
    box(cx,-7.296,3.166,5.557,.057,3.145,(.006,.007,.009),.017)
    box(cx,-7.253,1.619,.366,.061,.061,charcoal)
    box(cx-.124,-7.218,1.62,.022,.013,.019,(.86,.127,.023),0)

    # Three smart wall displays mounted in a clean row above the TV:
    # Left (+x): Air Quality (AQI), Center: Digital LED Clock, Right (-x): Weather Forecast.
    group='Wall displays'
    wd_z = 6.18
    solid('WallDisplay', cx, -7.925, wd_z, 4.66, .16, 1.18)
    for dx, w in [(1.74, 1.18), (0.0, 2.10), (-1.74, 1.18)]:
        box(cx + dx, -7.925, wd_z, w, .15, 1.18, (.018, .021, .026), .068)
        box(cx + dx, -7.860, wd_z, w - .09, .028, 1.09, (.007, .009, .012), .038)

    # A dark glass surface catches a soft, oblique reflection of the window.
    group='TV glass'
    def glass(v):
        u=(v.x-cx)/5.44+.5
        t=max(0,min(1,(v.z-1.65)/3.06))
        a=u+.253*t
        def pane(lo,hi,s):
            return max(0,min(1,(s-lo)*32,(hi-s)*32))
        light=sum(pane(.636+i*.147,.775+i*.147,a) for i in range(3))
        light*=pane(.28,1.12,t-.12*u)*(t**1.4)
        glow=.29*t+.54*u*t+.85*light
        return (.008+.035*glow,.012+.048*glow,.019+.064*glow)
    vs,fs=[],[]
    for j in range(37):
        for i in range(65):
            vs.append(Vector((cx-2.72+5.44*i/64,-7.26,1.65+3.06*j/36)))
            n=len(vs)-1
            if i and j: fs.append((n-66,n-1,n,n-65))
    part(vs,fs,charcoal)
    for side in [-1,1]:
        group='Sideboard '+str(side)
        x=7.19*side
        box(x,0,1.14,1.4,6.3,2.12,oak,.06,collider='Sideboard')
        box(x,0,2.23,1.53,6.44,.17,walnut,.03)
        for i in range(4):
            d=-2.34+1.56*i
            box(6.45*side,d,1.17,.09,1.48,1.86,(.58,.317,.142))
            box(6.347*side,d,1.55,.16,.43,.053,ink)
        for j,c in enumerate([teal,cream,clay]):
            height=[.88,1.42,.59][j]
            spindle(x,-2+j*.77,2.3,[(.001,0),(.22,0),(.38,height*.44),(.14,height*.82),(.12,height),(.001,height)],c)
        for j in [-1,1]:
            box(7.91*side,j*1.43,4.84,.17,2.11,3.22,walnut)
            box(7.78*side,j*1.43,4.84,.15,1.99,3.10,trim)
            box(7.69*side,j*1.43,4.84,.07,1.61,2.72,teal if j==1 else clay)
            box(7.64*side,j*1.43,4.84,.03,.84,1.84,wheat,.01)
    # Corded desk phone on the clear end of the cabinet under the two prints.
    # Build facing -x, then mirror onto the sideboard with the vases at left.
    group='Desk phone'
    red=(.83,.064,.041)
    scarlet=(.99,.11,.069)
    ruby=(.39,.023,.014)
    ivory=(1.12,.956,.702)
    px,pd,top=7.05,1.39,2.315
    solid('Phone',-px,pd,top+.6,1.18,1.93,1.2)
    box(px,pd,top+.066,1.05,1.39,.129,ruby,.057)
    box(px,pd,top+.18,1.19,1.56,.269,red,.116)
    box(px+.24,pd,top+.397,.697,1.493,.648,red,.131)
    slope=-.65
    box(px-.115,pd,top+.424,.921,1.51,.226,scarlet,.096,roll=slope)
    def key(u,v,height,w,l,h,color):
        x=px-.115+u*cos(slope)+height*sin(slope)
        z=top+.424-u*sin(slope)+height*cos(slope)
        box(x,pd+v,z,w,l,h,color,.021,roll=slope)
    key(0,0,.112,.702,.76,.055,ruby)
    for row in range(4):
        for col in range(3):
            key((1.5-row)*.16,(col-1)*.221,.162,.132,.183,.073,ivory)
    for side in (-1,1):
        box(px+.214,pd+side*.56,top+.727,.49,.326,.278,ruby,.108)
    # Coiled lead lies on the tabletop, then curves up into the receiver.
    last=(px+.31,pd+.71,top+.26)
    for i in range(181):
        t=i/180
        angle=t*tau*16
        p=(px+.31-.63*sin(t*pi)+.048*cos(angle),
           pd+.76+.57*sin(t*pi)+.043*sin(angle),top+.065+.195*(1-t)**8+.807*t**6)
        rod(last,p,.021,ink)
        last=p
    group='Receiver'
    # Elliptical cross sections form the arch and enlarged earpieces.
    vs,fs=[],[]
    for j in range(65):
        t=j/32-1
        end=max(0,min(1,(abs(t)-.47)*4.6))
        end=end*end*(3-2*end)
        cap=sqrt(max(.0001,1-max(0,(abs(t)-.8)/.2)**2))
        for i in range(24):
            a=tau*i/24
            vs.append(Vector((px+.243+(.143+.124*end)*cap*cos(a),pd+t*.964,
                              top+1.08-.173*t*t-.032*end+(.113+.081*end)*cap*sin(a))))
            n=len(vs)-1
            if j:
                k=n+(1 if i<23 else -23)
                fs.append((n-24,n,k,k-24))
    part(vs,fs,scarlet)
    for side in (-1,1):
        spindle(px+.242,pd+side*.742,top+.733,[(.01,0),(.213,.015),(.213,.063),(.185,.091)],ruby)
    for name in ('Desk phone','Receiver'):
        points,faces,_=groups[name]
        for p in points: p.x=-p.x
        faces[:]=[f[::-1] for f in faces]
    # A low stoneware dish on a teal trivet beside the telephone cabinet.
    group='Food bowl'
    x,d,z=-6.72,4.72,-.085
    solid(group,x,d,z+.20,1.22,1.22,.40)
    spindle(x,d,z,[(.88,0),(.91,.012),(.90,.032),(.87,.04),(.01,.04)],teal,72)
    spindle(x,d,z,[(.834,.041),(.818,.041)],(.38,.72,.60),72)
    spindle(x,d,z,[(.57,.04),(.615,.055),(.616,.079),(.59,.096)],ink,64)
    coral=(.96,.116,.067)
    spindle(x,d,z,[(.59,.08),(.613,.093),(.61,.14),(.56,.325),(.55,.36)],coral,64)
    spindle(x,d,z,[(.55,.35),(.56,.376),(.55,.40),(.52,.417),(.49,.412),
                   (.468,.39),(.447,.218),(.424,.178),(.34,.162),(.001,.162)],trim,64)

    def bead(center,u,v,w,color,n=10):
        # A small ellipsoid in the local tangent frame.
        vs,fs=[],[]
        for j in range(7):
            b=pi*(j/6-.5)
            for i in range(n):
                a=tau*i/n
                vs.append(center+(u*cos(a)+v*sin(a))*cos(b)+w*sin(b))
                k=len(vs)-1
                step=1 if i<n-1 else 1-n
                if j: fs.append((k-n,k-n+step,k+step,k))
        part(vs,fs,color)

    # Raised cream paw prints, alternating with small golden dots.
    for i in range(12):
        a=tau*i/12
        out=Vector((cos(a),sin(a),0))
        across=Vector((-sin(a),cos(a),0))
        up=Vector((0,0,1))-.26*out
        center=Vector((x,d,z+.22))+.588*out
        if i%2:
            bead(center,across*.029,up*.029,out*.013,wheat)
            continue
        bead(center-up*.032,across*.079,up*.056,out*.022,trim,16)
        for toe in (-3,-1,1,3):
            pos=center+across*(toe*.032)+up*(.078 if abs(toe)==1 else .035)
            bead(pos,across*.026,up*.033,out*.017,trim)

    # Separate local origin lets the food settle into the dish with each bite.
    group='Kibble'
    anchored[group]=Vector((x,d,z+.165))
    food=random.Random(7)
    for i in range(65):
        r=.409*sqrt(i/65)
        a=i*2.4
        p=Vector((x+r*cos(a),d+r*sin(a),z+.438-.61*r*r+food.uniform(-.017,.017)))
        bead(p,Vector((.069,0,0)),Vector((0,.063,0)),Vector((0,0,.058)),
             food.choice([(.43,.135,.038),(.29,.075,.022),(.64,.272,.064)]),7)
    spindle(x,d,z,[(.425,.18),(.428,.326),(.32,.38),(.001,.411)],walnut)

    assets=root.parent/'app/src/main/assets'
    (assets/'room.csv').write_text(''.join(','.join([name]+[f'{v:.4f}' for v in values])+'\n' for name,*values in shapes))

    # Bake sky occlusion on the fixed furnishings. The wall opening and furniture
    # positions are used for the visibility rays. The puppy stays dynamically lit.
    allverts,allfaces=[],[]
    for points,faces,_ in groups.values():
        n=len(allverts)
        allverts.extend(points)
        allfaces.extend(tuple(i+n for i in f) for f in faces)
    tree=BVHTree.FromPolygons(allverts,allfaces)
    rays=[Vector((cos(i*2.4)*sqrt(1-((i+.5)/24)**2),sin(i*2.4)*sqrt(1-((i+.5)/24)**2),(i+.5)/24)) for i in range(24)]
    def unlit_material(mat_name):
        m = surface(mat_name, (1, 1, 1))
        nt = m.node_tree
        bg = nt.nodes.new('ShaderNodeBackground')
        nt.links.new(bg.outputs[0], next(n for n in nt.nodes if n.type == 'OUTPUT_MATERIAL').inputs[0])
        return m

    mat = unlit_material('Afternoon bounce')
    special_mats = {
        'Curtain fabric': unlit_material('Curtain fabric'),
        'Garden sky': unlit_material('Garden sky'),
        'TV glass mat': unlit_material('TV glass mat'),
        'Pendant bulb mat': unlit_material('Pendant bulb mat'),
        'Ceiling bulb mat': unlit_material('Ceiling bulb mat'),
        'Switch led ceiling mat': unlit_material('Switch led ceiling mat'),
        'Switch led pendant mat': unlit_material('Switch led pendant mat'),
        'Switch led curtain mat': unlit_material('Switch led curtain mat'),
    }
    group_material = {
        'Curtain left': special_mats['Curtain fabric'],
        'Curtain right': special_mats['Curtain fabric'],
        'Garden window': special_mats['Garden sky'],
        'TV glass': special_mats['TV glass mat'],
        'Pendant bulb': special_mats['Pendant bulb mat'],
        'Ceiling bulb': special_mats['Ceiling bulb mat'],
        'Switch led ceiling': special_mats['Switch led ceiling mat'],
        'Switch led pendant': special_mats['Switch led pendant mat'],
        'Switch led curtain': special_mats['Switch led curtain mat'],
    }
    for name,(vs,fs,cs) in groups.items():
        anchor = anchored.get(name)
        local_vs = [v - anchor for v in vs] if anchor is not None else vs
        obj=geometry(name,local_vs,fs,group_material.get(name, mat))
        colors=[]
        for vert,c in zip(obj.data.vertices,cs):
            p=vert.co + anchor if anchor is not None else vert.co
            n=vert.normal
            if name=='TV glass':
                colors.append(glass(p))
                continue
            if name=='Inlaid sunset' or p.y>9 or max(c)>2:
                colors.append(c)
                continue
            q=n.to_track_quat('Z','Y')
            start=p+n*.008
            occ=0
            for ray in rays:
                dist=tree.ray_cast(start,q@ray,2.12)[3]
                if dist is not None:occ+=(1-dist/2.12)
            delta=Vector((-3.3,7.94,4.3))-p
            facing=n.dot(delta.normalized())
            direct=max(0,facing)+.38*max(0,n.z)
            ambient=(1-.86*occ/24)**1.65
            exposure=(.64+.18*n.z+.76*direct+1.33/(1+delta.length_squared*.15))
            if name in ('Curtain left', 'Curtain right'):exposure*=1.27
            if name in ('Garden window', 'Window frame'):exposure*=.61
            if name=='Rubber trees' and p.z>1.1:exposure*=1.43
            colors.append(tuple(min(1.0,v*exposure*ambient) for v in c))
        paint(obj.data,colors)
        if anchor is not None:
            obj.location = rotate @ anchor
        obj.rotation_euler.z=-1.03
        obj.visible_shadow=False
        obj.visible_diffuse=False
        obj.visible_glossy=False
    floor_map(geometry,textured,shapes)
    ball_and_shadow(geometry,surface,rotate)
    # Self-illuminated alpha-blended material prototype for true 3D depth-tested floor ripples.
    ripple_mat = bpy.data.materials.new('Floor ripple mat')
    ripple_mat.use_nodes = True
    ripple_mat.surface_render_method = 'BLENDED'
    r_nt = ripple_mat.node_tree
    r_bsdf = next(n for n in r_nt.nodes if n.type == 'BSDF_PRINCIPLED')
    r_bsdf.inputs['Base Color'].default_value = (0, 0, 0, 1)
    r_bsdf.inputs['Roughness'].default_value = 1.0
    r_bsdf.inputs['Metallic'].default_value = 0.0
    r_bsdf.inputs['Emission Strength'].default_value = 1.0
    r_tex = r_nt.nodes.new('ShaderNodeTexImage')
    r_tex.image = bpy.data.images['Feather']
    r_nt.links.new(r_tex.outputs['Color'], r_bsdf.inputs['Base Color'])
    r_nt.links.new(r_tex.outputs['Alpha'], r_bsdf.inputs['Alpha'])
    r_nt.links.new(r_tex.outputs['Color'], r_bsdf.inputs['Emission Color'])
    proto = geometry(
        'WalkRippleProto',
        [(-.01, -.01, -2.0), (.01, -.01, -2.0), (.01, .01, -2.0), (-.01, .01, -2.0)],
        [(0, 1, 2, 3)],
        ripple_mat,
        [(0, 0), (1, 0), (1, 1), (0, 1)]
    )
    proto.visible_shadow = False
    proto.visible_diffuse = False
    proto.visible_glossy = False
    return [mat] + list(special_mats.values())

def floor_map(geometry,textured,shapes):
    size=2048
    y,x=np.mgrid[-8:8:size*1j,-8:8:size*1j].astype('f')
    rng=np.random.default_rng(32)
    def noise(h,w):
        array=rng.normal(0,1,(h,w))
        indices=np.linspace(0,w-1,size)
        a=np.array([np.interp(indices,np.arange(w),row) for row in array])
        idx=np.linspace(0,h-1,size)
        f=(idx%1)[:,None]
        return ((1-f)*a[np.floor(idx).astype(int)]+f*a[np.ceil(idx).astype(int)]).astype('f')
    # Rift-sawn boards at an angle to the window.
    u,v=x*.85+y*.527,y*.85-x*.527
    t=(v+.147)/.78
    i=np.floor(t)
    s=(u+i*2.714)/5.1
    j=np.floor(s)
    board=np.sin(i*93+j*34)
    wave=v*49+1.7*np.sin(u*2+board*4)+.6*np.sin(u*4+v*6)+.5*noise(120,120)+board*33
    grain=.93+.038*np.sin(wave*2)+.031*np.sin(wave*4)+.042*np.sin(wave*6)+.035*np.cos(wave*.45)+.074*board
    grain+=.023*noise(30,30)+.022*noise(240,240)+rng.normal(0,.033,grain.shape)
    grain*=1-.27*np.exp(-np.minimum(t%1,1-t%1)**2/.00011)
    grain*=1-.31*np.exp(-np.minimum(s%1,1-s%1)**2/.000003)
    shade=1-.34*np.exp((np.maximum(abs(x),abs(y))-8)*2)
    # Derive the shadows from the same footprints as fetch and navigation.
    footprints=[(-.52,7.36,.93,.18),(-6.08,7.36,.93,.18)]
    uprights=[]
    for label,x0,d0,_,x1,d1,_ in shapes:
        if label=='Food bowl':
            radius=np.hypot(x-(x0+x1)/2,y-(d0+d1)/2)
            shade*=1-.62*np.exp(-np.maximum(radius-.85,0)**2*48)
        if label=='Upright':
            uprights.extend([x0,x1])
            shelf_depth=(d0,d1)
        if label in ('Sofa base','Stool','Planter','Corner tree','Sideboard','Media console'):
            footprints.append(((x0+x1)/2,(d0+d1)/2,(x1-x0)/2+.08,(d1-d0)/2+.08))
    if uprights:
        d0,d1=shelf_depth
        footprints.append(((min(uprights)+max(uprights))/2,(d0+d1)/2,
                           (max(uprights)-min(uprights))/2,(d1-d0)/2))
    for cx,cy,w,l in footprints:
        dist=np.maximum(abs(x-cx)-w,0)**2+np.maximum(abs(y-cy)-l,0)**2
        shade*=1-.48*np.exp(-dist*6)-.21*np.exp(-dist*.7)
    # Window light, including the transom and soft leaf shadows.
    projected=x-(8-y)*.505
    sun=np.zeros_like(x)
    def edge(t):return .5+.5*np.tanh(10*t)
    for center in [-5.1,-3.3,-1.5]:
        sun+=edge(.79-abs(projected-center))
    sun*=edge(y+.96)*edge(6.58-y)*(1-.92*edge(.115-abs(y-1.27)))
    shade*=.91+.088*np.cos((x+3)*.46)+.084*np.cos((y-3)*.5)
    shade+=sun*np.clip(.54+noise(52,48)*.25+noise(164,167)*.126,.03,.97)
    img=np.ones((size,size,4),'f')
    img[:,:,:3]=(grain*shade)[:,:,None]*(.763,.505,.281)
    im=bpy.data.images.new('Quarter sawn oak',width=size,height=size,alpha=False)
    im.pixels.foreach_set(img.ravel())
    im.pack()
    floor=geometry('Oak floor',[(-8,-8,-.085),(8,-8,-.085),(8,8,-.085),(-8,8,-.085)],[(0,1,2,3)],
                   textured('Natural oak',im),[(0,0),(1,0),(1,1),(0,1)])
    floor.rotation_euler.z=-1.03

def ball_and_shadow(geometry,surface,rotate):
    bpy.ops.mesh.primitive_uv_sphere_add(segments=56,ring_count=40,radius=.202)
    ball=bpy.context.object
    ball.name='FetchBall'
    ball.data.materials.append(surface('Clementine rubber',(.97,.088,.011),.48))
    ball.data.materials.append(surface('Cream stripe',(.99,.836,.58),.55))
    for f in ball.data.polygons:
        f.use_smooth=True
        if .030<abs(f.center.z)<.065:f.material_index=1
    ball.location=rotate@Vector((.91,-1.68,.117))
    ball.rotation_euler.y=.45
    vs,fs,uv=[],[],[]
    for j in range(2):
        for k in range(49):
            a=tau*k/48
            vs.append((.39*j*cos(a),.39*j*sin(a),0))
            uv.append((.012+.976*j,.5))
            n=len(vs)-1
            if j and k:fs.append((n-50,n-1,n,n-49))
    shadow=geometry('BallShadow',vs,fs,bpy.data.materials['Ambient shadow'],uv)
    shadow.location=rotate@Vector((.91,-1.68,-.08))
