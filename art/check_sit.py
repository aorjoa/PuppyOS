"""Run in the exported Puppy.blend to verify sitting, rising and paw contact."""
import bpy

rig = bpy.data.objects["Puppy"]
scene = bpy.context.scene


def pose(action, frame):
    rig.animation_data.action = bpy.data.actions[action]
    scene.frame_set(frame)
    return {bone.name: bone.matrix.copy() for bone in rig.pose.bones}


def check_match(first, second):
    for name in first:
        difference = first[name] - second[name]
        assert max(abs(v) for row in difference for v in row) < .0001, name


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
    height = bones["Hips"].translation.z
    assert height <= last + .0001
    last = height
    for side in (".L", ".R"):
        front = "PawFront" + side
        assert (bones[front].translation - stand[front].translation).length < .0001
        rear = "PawRear" + side
        assert bones[rear].translation.z >= stand[rear].translation.z - .0001
assert last < stand["Hips"].translation.z - .35

breaths = []
for frame in range(1, loop_end + 1, 2):
    bones = pose("Sit", frame)
    breaths.append(bones["Chest"].translation.z)
    for name in bones:
        if name.startswith("Paw") or name == "Hips":
            assert (bones[name].translation - seated[name].translation).length < .0001
assert max(breaths) - min(breaths) > .02
print("Sit and stand match at both ends. All paws stay planted during seated breathing.")
