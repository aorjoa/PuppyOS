"""Build a warm, sculpted 3D bare petting hand with articulated fingers and a fading wrist."""
import math as m
import bpy
import bmesh
from mathutils import Matrix, Vector
import numpy as np


def _smooth(lo, hi, v):
    t = max(0.0, min(1.0, (v - lo) / (hi - lo)))
    return t * t * (3.0 - 2.0 * t)


def _oval(name, center, radii, rot=(0.0, 0.0, 0.0), n=20):
    bpy.ops.mesh.primitive_uv_sphere_add(segments=n, ring_count=n // 2 + 1, location=center)
    obj = bpy.context.object
    obj.name = name
    obj.scale = radii
    obj.rotation_euler = rot
    bpy.ops.object.transform_apply(location=True, scale=True, rotation=True)
    return obj


def _capsule_parts(p0, p1, r0, r1, steps=6, z_ratio=0.86):
    """Build smooth overlapping ellipsoids along a segment for organic voxel fusion."""
    p0, p1 = Vector(p0), Vector(p1)
    d = p1 - p0
    length = d.length
    if length < 1e-6:
        return []
    q = d.normalized().to_track_quat('-Y', 'Z').to_euler()
    out = []
    for i in range(steps):
        t = i / max(1, steps - 1)
        pos = p0.lerp(p1, t)
        r = r0 + (r1 - r0) * t
        seg_len = max(r * 1.15, length / max(1, steps - 1) * 0.95)
        out.append((pos, (r, seg_len, r * z_ratio), q))
    return out


def _skin_textures():
    """Create subtle fine organic skin grain (opaque) and silky 1D wrist alpha-fade textures."""
    rng = np.random.default_rng(42)

    # 1. Fine organic skin micro-variation (256x256 tileable)
    n = 256
    yy, xx = np.mgrid[0:n, 0:n].astype(np.float32) / n * m.tau
    fine = (
        1.0
        + 0.012 * np.sin(xx * 9 + np.sin(yy * 5)) * np.cos(yy * 11)
        + 0.008 * np.sin(xx * 23 - yy * 19)
        + rng.normal(0.0, 0.012, (n, n)).astype(np.float32)
    )
    fine = (fine + np.roll(fine, 1, 0) + np.roll(fine, -1, 0) + np.roll(fine, 1, 1) + np.roll(fine, -1, 1)) / 5.0
    skin_arr = np.ones((n, n, 4), dtype=np.float32)
    skin_arr[:, :, 0] = np.clip(fine * 1.004, 0.88, 1.0)
    skin_arr[:, :, 1] = np.clip(fine * 0.994, 0.88, 1.0)
    skin_arr[:, :, 2] = np.clip(fine * 0.988, 0.88, 1.0)
    skin_im = bpy.data.images.new('Hand skin grain', width=n, height=n, alpha=False)
    skin_im.pixels.foreach_set(skin_arr.ravel())
    skin_im.pack()

    # 2. Pure 1D smooth wrist fade texture (U: 0 = wrist seam alpha=1 -> 1 = forearm end alpha=0)
    w, h = 128, 4
    u = np.linspace(0.0, 1.0, w, dtype=np.float32)[None, :]
    # Hold alpha=1.0 briefly across the seam (u <= 0.05) then dissolve smoothly to 0.0 by u=0.92
    fade_u = np.clip(1.0 - (u - 0.05) / 0.87, 0.0, 1.0)
    alpha = (0.5 - 0.5 * np.cos(m.pi * fade_u)) ** 1.6
    fade_arr = np.ones((h, w, 4), dtype=np.float32)
    fade_arr[:, :, 0] = 1.0
    fade_arr[:, :, 1] = 0.994
    fade_arr[:, :, 2] = 0.988
    fade_arr[:, :, 3] = np.broadcast_to(alpha, (h, w))
    fade_im = bpy.data.images.new('Hand wrist fade', width=w, height=h, alpha=True)
    fade_im.pixels.foreach_set(fade_arr.ravel())
    fade_im.pack()
    return skin_im, fade_im


def _make_hand_materials(skin_im, fade_im):
    """Build opaque skin, faded-wrist skin, and flush natural nail materials."""
    def build_mat(name, image, roughness, blended=False):
        mat = bpy.data.materials.new(name)
        mat.use_nodes = True
        nodes = mat.node_tree.nodes
        links = mat.node_tree.links
        shader = next(n for n in nodes if n.type == 'BSDF_PRINCIPLED')
        shader.inputs['Roughness'].default_value = roughness
        # Keep default Specular IOR Level (0.5) so glTF exports standard core PBR without
        # KHR_materials_specular (which causes intermittent white-flash frames on Filament Vulkan).

        tex = nodes.new('ShaderNodeTexImage')
        tex.image = image
        tex.extension = 'EXTEND' if blended else 'REPEAT'
        # Direct TEX_IMAGE -> Base Color so glTF export multiplies by active vertex color ('Coat').
        links.new(tex.outputs['Color'], shader.inputs['Base Color'])
        mat.use_backface_culling = True
        if blended:
            mat.surface_render_method = 'BLENDED'
            links.new(tex.outputs['Alpha'], shader.inputs['Alpha'])
        return mat, tex, shader

    opaque_mat, opaque_tex, opaque_bsdf = build_mat('HandSkin', skin_im, 0.88, blended=False)
    fade_mat, fade_tex, fade_bsdf = build_mat('HandSkinFade', fade_im, 0.88, blended=True)

    # Warm, natural translucent-looking fingernails (soft rosy ivory, no white glare)
    nail_mat = bpy.data.materials.new('HandNail')
    nail_mat.use_nodes = True
    n_shader = next(n for n in nail_mat.node_tree.nodes if n.type == 'BSDF_PRINCIPLED')
    n_shader.inputs['Base Color'].default_value = (0.62, 0.41, 0.31, 1.0)
    n_shader.inputs['Roughness'].default_value = 0.56

    return (opaque_mat, fade_mat, nail_mat), [(opaque_mat, opaque_tex, opaque_bsdf), (fade_mat, fade_tex, fade_bsdf)]


def _paint_vertex_colors(mesh, finger_specs, wrist_y):
    """Paint warm sunlit skin variation, rosy fingertip/knuckle warmth and soft web AO."""
    # True PBR linear skin albedo tuned for PuppyOS's bright 73k-lux sun + 20.5k-lux IBL
    # so the hand stays warm natural skin tone and never blows out to white under ACES.
    skin_base = Vector((0.52, 0.275, 0.172))
    skin_blush = Vector((0.56, 0.225, 0.140))  # knuckles, fingertips, gentle warmth
    skin_palm = Vector((0.57, 0.325, 0.215))   # slightly lighter warm palm underside
    skin_crease = Vector((0.30, 0.135, 0.085)) # soft natural AO between fingers

    # Replace or create active 'Coat' color attribute
    while mesh.color_attributes:
        mesh.color_attributes.remove(mesh.color_attributes[0])
    col_attr = mesh.color_attributes.new('Coat', 'FLOAT_COLOR', 'CORNER')
    mesh.color_attributes.active_color = col_attr
    mesh.color_attributes.render_color_index = 0

    v_cols = []
    for v in mesh.vertices:
        p = v.co
        n = v.normal
        col = skin_base.lerp(skin_palm, _smooth(0.05, -0.03, p.z) * 0.48)
        tip_warm = _smooth(-0.18, -0.52, p.y) * 0.40
        knuckle_warm = m.exp(-((p.y + 0.03) / 0.10) ** 2) * _smooth(0.07, 0.17, p.z) * 0.28
        col = col.lerp(skin_blush, min(0.55, tip_warm + knuckle_warm))

        # Soft ambient darkening inside inter-finger webs so adjacent fingers read clearly
        web_ao = 0.0
        for name, joints, _ in finger_specs:
            if name == 'Thumb':
                continue
            mcp, pip = joints[0], joints[1]
            ab = pip - mcp
            t = max(0.0, min(1.0, (p - mcp).dot(ab) / max(1e-6, ab.length_squared)))
            closest = mcp + ab * t
            d = (p - closest).length
            if d < 0.090 and abs(p.x - closest.x) > 0.034 and p.y < 0.02:
                web_ao = max(web_ao, (1.0 - t * 0.65) * _smooth(0.090, 0.044, d) * 0.36)

        thumb_web = m.exp(-(((p.x - 0.22) / 0.085) ** 2 + ((p.y - 0.08) / 0.095) ** 2))
        web_ao = max(web_ao, thumb_web * _smooth(0.13, 0.04, p.z) * 0.25)

        shade = 0.94 + 0.07 * max(0.0, n.z)
        col = col.lerp(skin_crease, web_ao) * shade

        # Smooth neutral blend across wrist_y seam so PetHandMesh and PetHandFade match 100%
        wrist_blend = _smooth(wrist_y - 0.10, wrist_y + 0.02, p.y)
        wrist_col = skin_base * (0.95 + 0.06 * max(0.0, n.z))
        col = col.lerp(wrist_col, wrist_blend)
        v_cols.append((col.x, col.y, col.z, 1.0))

    for loop in mesh.loops:
        col_attr.data[loop.index].color = v_cols[loop.vertex_index]


def build_petting_hand(scene):
    """Create the articulated 3D bare petting hand (opaque hand + fading wrist) in the scene.

    Local Blender coordinates (before glTF Y-up export):
      - Origin (0, 0, 0): palm/finger-pad contact center on the puppy's coat
      - -Y: fingertips (forward along hand)
      - +Y: wrist & smoothly fading lower forearm (backward)
      - +Z: dorsal back of hand (pointing along puppy's surface normal)
      - +X: thumb side (right hand viewed from back)
      - -X: pinky side
    """
    # Fuller, closely nestled, softly curved natural petting fingers
    finger_specs = [
        # (name, [MCP, PIP, DIP, TIP], [r_mcp, r_pip, r_dip, r_tip])
        ('Index', [
            Vector((0.155, -0.052, 0.082)),
            Vector((0.164, -0.232, 0.062)),
            Vector((0.168, -0.376, 0.018)),
            Vector((0.168, -0.490, -0.036)),
        ], [0.060, 0.053, 0.047, 0.039]),
        ('Middle', [
            Vector((0.036, -0.068, 0.088)),
            Vector((0.036, -0.268, 0.066)),
            Vector((0.036, -0.430, 0.018)),
            Vector((0.036, -0.554, -0.040)),
        ], [0.062, 0.055, 0.048, 0.040]),
        ('Ring', [
            Vector((-0.080, -0.040, 0.083)),
            Vector((-0.090, -0.228, 0.060)),
            Vector((-0.098, -0.374, 0.016)),
            Vector((-0.102, -0.488, -0.036)),
        ], [0.058, 0.051, 0.045, 0.038]),
        ('Pinky', [
            Vector((-0.184, 0.022, 0.072)),
            Vector((-0.205, -0.130, 0.052)),
            Vector((-0.220, -0.248, 0.016)),
            Vector((-0.230, -0.344, -0.026)),
        ], [0.051, 0.045, 0.040, 0.033]),
        ('Thumb', [
            Vector((0.195, 0.245, 0.066)),  # CMC at smooth thenar base
            Vector((0.288, 0.095, 0.036)),  # MCP gently angled down-forward
            Vector((0.335, -0.055, -0.002)),# IP
            Vector((0.348, -0.162, -0.044)),# TIP
        ], [0.072, 0.063, 0.054, 0.044]),
    ]

    wrist_y = 0.48
    forearm_end_y = 0.96

    # 1. Assemble smooth organic anatomical volumes
    parts = []

    # Smooth palm & metacarpals: continuous, gentle curves with no abrupt side bumps
    palm_blobs = [
        # Metacarpal arch across knuckle line
        ((0.150, 0.02, 0.084), (0.094, 0.145, 0.076), (0.06, 0.07, 0.05)),
        ((0.036, 0.01, 0.092), (0.100, 0.158, 0.080), (0.06, 0.00, 0.00)),
        ((-0.076, 0.03, 0.086), (0.094, 0.148, 0.076), (0.06, -0.05, -0.04)),
        ((-0.162, 0.08, 0.075), (0.076, 0.130, 0.068), (0.05, -0.10, -0.08)),
        # Continuous mid-palm transitioning smoothly into wrist (tapered, clean silhouette)
        ((0.065, 0.17, 0.096), (0.148, 0.180, 0.084), (0.04, 0.03, 0.04)),
        ((-0.062, 0.18, 0.093), (0.142, 0.180, 0.082), (0.04, -0.03, -0.04)),
        ((0.000, 0.28, 0.102), (0.184, 0.168, 0.088), (0.02, 0.00, 0.00)),
        ((0.000, 0.37, 0.106), (0.168, 0.145, 0.090), (0.00, 0.00, 0.00)),
        # Smooth, subtle thenar pad flowing naturally from wrist to thumb
        ((0.165, 0.25, 0.074), (0.096, 0.145, 0.070), (0.06, 0.16, -0.26)),
        ((0.228, 0.15, 0.056), (0.082, 0.118, 0.062), (0.06, 0.22, -0.38)),
        # Gentle thumb-index web
        ((0.215, 0.04, 0.060), (0.068, 0.082, 0.044), (0.06, 0.14, -0.30)),
        # Smooth hypothenar heel flowing cleanly from wrist to pinky (no protruding bump!)
        ((-0.145, 0.24, 0.080), (0.072, 0.155, 0.068), (0.04, -0.10, 0.12)),
        # Soft, subtle dorsal knuckle mounds
        ((0.155, -0.045, 0.122), (0.044, 0.048, 0.030), (0.0, 0.0, 0.0)),
        ((0.036, -0.060, 0.130), (0.046, 0.050, 0.032), (0.0, 0.0, 0.0)),
        ((-0.080, -0.032, 0.124), (0.042, 0.046, 0.030), (0.0, 0.0, 0.0)),
        ((-0.180, 0.028, 0.110), (0.036, 0.040, 0.026), (0.0, 0.0, 0.0)),
        # Organic interdigital webs
        ((0.096, -0.070, 0.070), (0.044, 0.056, 0.038), (0.14, 0.0, 0.0)),
        ((-0.022, -0.062, 0.070), (0.044, 0.056, 0.038), (0.14, 0.0, 0.0)),
        ((-0.132, -0.015, 0.064), (0.042, 0.052, 0.036), (0.14, 0.0, -0.06)),
    ]
    parts.extend(palm_blobs)

    # Smooth, clean wrist & gently tapered lower forearm (extending past wrist_y to forearm_end_y)
    wrist_steps = 12
    for i in range(wrist_steps):
        t = i / (wrist_steps - 1)
        y = 0.36 + (forearm_end_y + 0.08 - 0.36) * t
        waist = 1.0 - 0.06 * m.exp(-((y - 0.46) / 0.14) ** 2) + 0.12 * _smooth(0.48, 1.02, y)
        rx = 0.168 * waist
        rz = 0.108 * (0.98 + 0.14 * _smooth(0.48, 1.02, y))
        z = 0.110 + 0.085 * _smooth(0.36, 1.04, y)
        parts.append(((0.0, y, z), (rx, 0.105, rz), (-0.11, 0.0, 0.0)))

    # Five smoothly sculpted natural fingers
    for name, joints, radii in finger_specs:
        z_ratio = 0.87 if name != 'Thumb' else 0.90
        for s in range(3):
            steps = 6 if s < 2 else 5
            parts.extend(_capsule_parts(joints[s], joints[s + 1], radii[s], radii[s + 1], steps=steps, z_ratio=z_ratio))
        tip = joints[-1]
        rt = radii[-1]
        parts.append((tip + Vector((0.0, -0.005, -0.004)), (rt * 0.96, rt * 1.12, rt * 0.84), (0.32, 0.0, 0.0)))

    # Fuse pieces with fine voxel remesh + smooth (same organic sculpt aesthetic as Puppy!)
    pieces = [_oval('HandPart', pos, rad, rot, n=18) for pos, rad, rot in parts]
    bpy.ops.object.select_all(action='DESELECT')
    for p in pieces:
        p.select_set(True)
    sculpt_obj = pieces[0]
    sculpt_obj.name = 'PetHandSculpt'
    bpy.context.view_layer.objects.active = sculpt_obj
    bpy.ops.object.join()

    sculpt_obj.data.remesh_voxel_size = 0.0145
    bpy.ops.object.voxel_remesh()

    sm = sculpt_obj.modifiers.new('OrganicSmooth', 'SMOOTH')
    sm.factor = 0.68
    sm.iterations = 7
    bpy.ops.object.modifier_apply(modifier=sm.name)

    dec = sculpt_obj.modifiers.new('CleanPoly', 'DECIMATE')
    dec.ratio = 0.34
    bpy.ops.object.modifier_apply(modifier=dec.name)

    # 2. Slice cleanly at forearm_end_y (open transparent end) and wrist_y (seam ring)
    bm = bmesh.new()
    bm.from_mesh(sculpt_obj.data)
    bmesh.ops.bisect_plane(
        bm,
        geom=bm.verts[:] + bm.edges[:] + bm.faces[:],
        plane_co=(0.0, forearm_end_y, 0.0),
        plane_no=(0.0, 1.0, 0.0),
        clear_outer=True,
        clear_inner=False,
    )
    bmesh.ops.bisect_plane(
        bm,
        geom=bm.verts[:] + bm.edges[:] + bm.faces[:],
        plane_co=(0.0, wrist_y, 0.0),
        plane_no=(0.0, 1.0, 0.0),
        clear_outer=False,
        clear_inner=False,
    )
    bm.normal_update()
    bm.to_mesh(sculpt_obj.data)
    bm.free()
    for poly in sculpt_obj.data.polygons:
        poly.use_smooth = True
    sculpt_obj.data.update()

    # 3. Materials & split into PetHandMesh (OPAQUE) and PetHandFade (BLENDED)
    skin_im, fade_im = _skin_textures()
    (opaque_mat, fade_mat, nail_mat), preview_mats = _make_hand_materials(skin_im, fade_im)

    hand_mesh = sculpt_obj.data.copy()
    fade_mesh = sculpt_obj.data.copy()
    bpy.data.objects.remove(sculpt_obj, do_unlink=True)

    def keep_faces(mesh, predicate, mat):
        bm = bmesh.new()
        bm.from_mesh(mesh)
        bm.faces.ensure_lookup_table()
        to_del = [f for f in bm.faces if not predicate(f.calc_center_median().y)]
        bmesh.ops.delete(bm, geom=to_del, context='FACES')
        orphan = [v for v in bm.verts if not v.link_faces]
        if orphan:
            bmesh.ops.delete(bm, geom=orphan, context='VERTS')
        bm.normal_update()
        bm.to_mesh(mesh)
        bm.free()
        mesh.materials.clear()
        mesh.materials.append(mat)
        for p in mesh.polygons:
            p.use_smooth = True
        mesh.update()

    keep_faces(hand_mesh, lambda y: y <= wrist_y, opaque_mat)
    keep_faces(fade_mesh, lambda y: y > wrist_y, fade_mat)

    # Paint vertex colors & compute UVs AFTER splitting — always write into the active UV layer!
    _paint_vertex_colors(hand_mesh, finger_specs, wrist_y)
    _paint_vertex_colors(fade_mesh, finger_specs, wrist_y)

    while len(hand_mesh.uv_layers) > 1:
        hand_mesh.uv_layers.remove(hand_mesh.uv_layers[-1])
    h_uv = hand_mesh.uv_layers.active or hand_mesh.uv_layers.new()
    for li, loop in enumerate(hand_mesh.loops):
        co = hand_mesh.vertices[loop.vertex_index].co
        h_uv.data[li].uv = (co.x * 2.2 + 0.5, co.y * 2.2 + 0.5)

    while len(fade_mesh.uv_layers) > 1:
        fade_mesh.uv_layers.remove(fade_mesh.uv_layers[-1])
    f_uv = fade_mesh.uv_layers.active or fade_mesh.uv_layers.new()
    for li, loop in enumerate(fade_mesh.loops):
        co = fade_mesh.vertices[loop.vertex_index].co
        u = max(0.0, min(1.0, (co.y - wrist_y) / (forearm_end_y - wrist_y)))
        f_uv.data[li].uv = (u, 0.5)

    hand_obj = bpy.data.objects.new('PetHandMesh', hand_mesh)
    fade_obj = bpy.data.objects.new('PetHandFade', fade_mesh)
    scene.collection.objects.link(hand_obj)
    scene.collection.objects.link(fade_obj)

    # 4. Sleek, flush, subtly contoured fingernails nestled cleanly onto dorsal fingertips
    nail_pieces = []
    for name, joints, radii in finger_specs:
        dip, tip = joints[2], joints[3]
        rt = radii[3]
        axis = (tip - dip).normalized()
        up_dir = Vector((0.36, 0.0, 0.93)).normalized() if name == 'Thumb' else Vector((0.0, 0.0, 1.0))
        side_dir = up_dir.cross(axis).normalized()
        dorsal = axis.cross(side_dir).normalized()
        # Nest flush inside the fingertip dorsal curve so only a thin sleek nail cap emerges
        nail_pos = dip.lerp(tip, 0.74) + dorsal * (rt * 0.66)
        q = axis.to_track_quat('-Y', 'Z').to_euler()
        if name == 'Thumb':
            q = (Matrix.Rotation(0.36, 3, axis) @ q.to_matrix()).to_euler()
        nail = _oval(f'Nail_{name}', nail_pos, (rt * 0.66, rt * 0.96, rt * 0.20), q, n=14)
        nail_pieces.append(nail)

    bpy.ops.object.select_all(action='DESELECT')
    for npiece in nail_pieces:
        npiece.select_set(True)
    nails_obj = nail_pieces[0]
    nails_obj.name = 'PetHandNails'
    bpy.context.view_layer.objects.active = nails_obj
    bpy.ops.object.join()
    nails_obj.data.materials.clear()
    nails_obj.data.materials.append(nail_mat)
    n_col = nails_obj.data.color_attributes.new('Coat', 'FLOAT_COLOR', 'CORNER')
    nails_obj.data.color_attributes.active_color = n_col
    for loop in nails_obj.data.loops:
        n_col.data[loop.index].color = (1.0, 1.0, 1.0, 1.0)
    for p in nails_obj.data.polygons:
        p.use_smooth = True

    # 5. Lightweight articulated armature ('PetHand') for real-time body-conforming curl & wrist flex
    arm_data = bpy.data.armatures.new('PetHandArmature')
    arm_obj = bpy.data.objects.new('PetHand', arm_data)
    scene.collection.objects.link(arm_obj)
    bpy.context.view_layer.objects.active = arm_obj
    bpy.ops.object.mode_set(mode='EDIT')

    def add_bone(bname, head, tail, parent_name=None):
        b = arm_data.edit_bones.new(bname)
        b.head = Vector(head)
        b.tail = Vector(tail)
        if parent_name:
            b.parent = arm_data.edit_bones[parent_name]
        return b

    add_bone('HandPalm', (0.0, 0.20, 0.085), (0.0, 0.04, 0.085), None)
    add_bone('HandWrist', (0.0, 0.42, 0.108), (0.0, 0.60, 0.108), 'HandPalm')

    for name, joints, _ in finger_specs:
        j0, j1, _, _ = joints
        add_bone(f'{name}1', j0, j0 + Vector((0.0, -0.12, 0.0)), 'HandPalm')
        add_bone(f'{name}2', j1, j1 + Vector((0.0, -0.12, 0.0)), f'{name}1')

    bpy.ops.object.mode_set(mode='OBJECT')

    # 6. Smooth anatomical skinning weights for hand_obj, fade_obj, and nails_obj
    def bind_hand_mesh(obj):
        vg_palm = obj.vertex_groups.new(name='HandPalm')
        vg_wrist = obj.vertex_groups.new(name='HandWrist')
        f_groups = {
            name: (obj.vertex_groups.new(name=f'{name}1'), obj.vertex_groups.new(name=f'{name}2'))
            for name, _, _ in finger_specs
        }

        for v in obj.data.vertices:
            p = v.co
            w_wrist = _smooth(0.32, 0.50, p.y)
            if w_wrist > 0.999:
                vg_wrist.add([v.index], 1.0, 'REPLACE')
                continue

            best_finger = None
            best_dist = 1e9
            best_t_prox = 0.0
            best_t_dist = 0.0

            for name, joints, _ in finger_specs:
                j0, j1, j2, j3 = joints
                d_min = 1e9
                along = 0.0
                seg_lens = [(j1 - j0).length, (j2 - j1).length, (j3 - j2).length]
                acc = 0.0
                for si, (a, b) in enumerate([(j0, j1), (j1, j2), (j2, j3)]):
                    ab = b - a
                    t = max(0.0, min(1.0, (p - a).dot(ab) / max(1e-6, ab.length_squared)))
                    d = (p - (a + ab * t)).length
                    if d < d_min:
                        d_min = d
                        along = acc + t * seg_lens[si]
                    acc += seg_lens[si]

                dir0 = (j1 - j0).normalized()
                proj = (p - j0).dot(dir0)
                if proj > -0.055 and d_min < best_dist:
                    best_dist = d_min
                    best_finger = name
                    best_t_prox = _smooth(-0.04, 0.075, proj)
                    best_t_dist = _smooth(seg_lens[0] - 0.042, seg_lens[0] + 0.052, along)

            w_f = 0.0
            if best_finger is not None and best_dist < 0.105:
                radial = _smooth(0.105, 0.062, best_dist)
                w_f = best_t_prox * radial * (1.0 - w_wrist)

            w_p = max(0.0, 1.0 - w_wrist - w_f)
            if w_p > 0.001:
                vg_palm.add([v.index], w_p, 'REPLACE')
            if w_wrist > 0.001:
                vg_wrist.add([v.index], w_wrist, 'REPLACE')
            if w_f > 0.001 and best_finger is not None:
                g1, g2 = f_groups[best_finger]
                w2 = w_f * best_t_dist
                w1 = w_f * (1.0 - best_t_dist)
                if w1 > 0.001:
                    g1.add([v.index], w1, 'REPLACE')
                if w2 > 0.001:
                    g2.add([v.index], w2, 'REPLACE')

        obj.parent = arm_obj
        obj.modifiers.new('Skin', 'ARMATURE').object = arm_obj

    bind_hand_mesh(hand_obj)
    bind_hand_mesh(fade_obj)
    bind_hand_mesh(nails_obj)

    return arm_obj, preview_mats
