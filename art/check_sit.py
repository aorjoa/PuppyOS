"""Run in the exported Puppy.blend to verify sitting, rising and paw contact."""
import bpy
from mathutils.bvhtree import BVHTree

rig = bpy.data.objects["Puppy"]
scene = bpy.context.scene
body = bpy.data.objects["Standing dog"]
# Locate the contact patches on the standing mesh, before skinning.
pads = [[v.index for v in body.data.vertices
         if sign * v.co.x > 0 and v.co.y > 0 and v.co.z < .01] for sign in (-1, 1)]
heels = [[v.index for v in body.data.vertices
          if sign * v.co.x > 0 and v.co.y > .75 and .15 < v.co.z < .25] for sign in (-1, 1)]
triangles = [tuple(t.vertices) for t in body.data.loop_triangles]


def pose(action, frame):
    rig.animation_data.action = bpy.data.actions[action]
    scene.frame_set(frame)
    return {bone.name: bone.matrix.copy() for bone in rig.pose.bones}


def check_match(first, second):
    for name in first:
        difference = first[name] - second[name]
        assert max(abs(v) for row in difference for v in row) < .0001, name


def check_skin(frame, seated):
    obj = body.evaluated_get(bpy.context.evaluated_depsgraph_get())
    points = [obj.matrix_world @ v.co for v in obj.data.vertices]
    assert min(p.z for p in points) >= -.001, frame
    # At least one rear foot supports the dog during each step.
    heights = [min(points[i].z for i in pad) for pad in pads]
    assert min(heights) < .001, (frame, heights)
    if seated:
        assert max(heights) < .001, (frame, heights)
        for heel in heels:
            assert min(points[i].z for i in heel) < .005, frame
    # A flat paw pivot alone cannot detect a folded-over heel.
    tree = BVHTree.FromPolygons(points, triangles, all_triangles=True)
    for a, b in tree.overlap(tree):
        if a < b:
            assert not set(triangles[a]).isdisjoint(triangles[b]), (frame, a, b)


stand = pose("Idle", 1)
check_match(stand, pose("SitDown", 1))
end = int(bpy.data.actions["SitDown"].frame_range[1])
seated = pose("SitDown", end)
loop_end = int(bpy.data.actions["Sit"].frame_range[1])
check_match(seated, pose("Sit", 1))
check_match(seated, pose("Sit", loop_end))

last = stand["Hips"].translation.z
for frame in range(1, end + 1):
    bones = pose("SitDown", frame)
    check_skin(frame, frame == end)
    height = bones["Hips"].translation.z
    assert height <= last + .0001
    last = height
    for side in (".L", ".R"):
        front = "PawFront" + side
        assert (bones[front].translation - stand[front].translation).length < .0001
        rear = "PawRear" + side
        shin = "ShinRear" + side
        assert bones[rear].translation.z >= stand[rear].translation.z - .0001
        length = (bones[shin].translation - bones[rear].translation).length
        rest = (stand[shin].translation - stand[rear].translation).length
        assert abs(length - rest) < .0001, (frame, side, length)
        assert abs(bones[rear][2][2] - 1) < .0001, (frame, side)
assert last < stand["Hips"].translation.z - .35

breaths = []
for frame in range(1, loop_end + 1, 2):
    bones = pose("Sit", frame)
    breaths.append(bones["Chest"].translation.z)
    check_match({name: matrix for name, matrix in bones.items()
                 if name.startswith(("Paw", "ShinRear", "UpperRear", "Hips"))}, seated)
    if (frame - 1) % 18 == 0:
        check_skin(frame, True)
assert max(breaths) - min(breaths) > .02
print("Sit and stand match at both ends. All paws stay planted during seated breathing.")
