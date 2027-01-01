"""Validate the curl and breathing loop in the generated Blender scene."""
import bpy
from mathutils.bvhtree import BVHTree

scene = bpy.context.scene
rig = bpy.data.objects["Puppy"]


def pose(frame):
    scene.frame_set(frame)
    return {bone.name: bone.matrix.copy() for bone in rig.pose.bones}


def check_seam(expected, actual):
    for name in expected:
        delta = expected[name] - actual[name]
        assert max(abs(x) for row in delta for x in row) < 0.0001, name


def bottom(name):
    obj = bpy.data.objects[name].evaluated_get(bpy.context.evaluated_depsgraph_get())
    matrix = obj.matrix_world
    return min((matrix @ vertex.co).z for vertex in obj.data.vertices)


# Test each forepaw separately. A planted hind foot can hide a floating
# front paw when checking the minimum height of the whole body.
body = bpy.data.objects["Standing dog"]
toes = [[v.index for v in body.data.vertices
         if v.co.x * side > 0 and v.co.y < -.22 and v.co.z < .15]
        for side in (-1, 1)]


def check_forepaws(frame):
    obj = body.evaluated_get(bpy.context.evaluated_depsgraph_get())
    for indices in toes:
        low = min((obj.matrix_world @ obj.data.vertices[i].co).z for i in indices)
        assert -.015 < low < .015, (frame, "forepaw", low)


def check_cheeks(frame):
    # The two pads stay attached to the face. The lower one rests on the paw.
    graph = bpy.context.evaluated_depsgraph_get()
    head = BVHTree.FromObject(bpy.data.objects["Round head"], graph)
    for name in ("Whisker pad", "Whisker pad.001"):
        pad = BVHTree.FromObject(bpy.data.objects[name], graph)
        assert pad.overlap(head), (frame, name, "detached")
        if name == "Whisker pad":
            assert pad.overlap(BVHTree.FromObject(body, graph)), (frame, name, "floating")


settle = bpy.data.actions["Settle"]
sleep = bpy.data.actions["Sleep"]
rig.animation_data.action = settle
rest = pose(int(settle.frame_range[1]))
rig.animation_data.action = sleep
start, end = map(int, sleep.frame_range)
check_seam(rest, pose(start))
check_seam(rest, pose(end))

def check_ears(frame, head):
    # A tilted head moves the two ear tips by different amounts. Check their
    # height in the room and how far they spread in the head's own axes.
    graph = bpy.context.evaluated_depsgraph_get()
    to_head = (rig.matrix_world @ head).inverted()
    for name in ("Drop ear", "Drop ear.001"):
        ear = bpy.data.objects[name].evaluated_get(graph)
        matrix = ear.matrix_world
        points = [matrix @ v.co for v in ear.data.vertices]
        height = min(p.z for p in points)
        spread = max(abs((to_head @ p).x) for p in points)
        assert -.005 < height < .035, (frame, name, height)
        assert .34 < spread < .5, (frame, name, spread)


chest = []
for frame in range(start, end + 1, 2):
    bones = pose(frame)
    check_ears(frame, bones["Head"])
    chest.append(bones["Chest"].translation.z)
    # The chin stays planted as the rib cage expands.
    assert abs(bones["Head"].translation.z - rest["Head"].translation.z) < .002
    if (frame - start) % 12 == 0:
        check_forepaws(frame)
        check_cheeks(frame)
        for name in ("Standing dog", "Beard", "Plumed curl"):
            low = bottom(name)
            assert -.025 < low < .035, (frame, name, low)
peaks = [b for a, b, c in zip(chest, chest[1:], chest[2:]) if a < b >= c]
assert len(peaks) == 5 and .02 < max(chest) - min(chest) < .04, peaks
print("Sleep checks passed for both seams, five breaths, ear position and rug contact.")
