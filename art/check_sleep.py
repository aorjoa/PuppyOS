"""Validate the curl and breathing loop in the generated Blender scene."""
import bpy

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
        for name in ("Standing dog", "Beard", "Plumed curl"):
            low = bottom(name)
            assert -.025 < low < .035, (frame, name, low)
peaks = [b for a, b, c in zip(chest, chest[1:], chest[2:]) if a < b >= c]
assert len(peaks) == 5 and .02 < max(chest) - min(chest) < .04, peaks
print("Sleep checks passed for both seams, five breaths, ear position and rug contact.")
