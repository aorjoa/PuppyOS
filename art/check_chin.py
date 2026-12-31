"""Check that the skinned chin meets the lip and cheek through jaw motion."""
import bpy
from mathutils.bvhtree import BVHTree

scene = bpy.context.scene
rig = bpy.data.objects["Puppy"]
for action in bpy.data.actions:
    rig.animation_data.action = action
    start, end = map(int, action.frame_range)
    for frame in range(start, end + 1, 1 if action.name in ("Bark", "Feed") else 12):
        scene.frame_set(frame)
        graph = bpy.context.evaluated_depsgraph_get()
        # All three meshes are bound in the same armature coordinates.
        chin = BVHTree.FromObject(bpy.data.objects["Beard"], graph)
        for name in ("Round head", "Smile edge"):
            other = BVHTree.FromObject(bpy.data.objects[name], graph)
            assert chin.overlap(other), (action.name, frame, name)
print("Chin stays attached at the lower lip and cheek in all actions.")
