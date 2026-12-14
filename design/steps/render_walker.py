"""Run Blender with -b -P render_walker.py; append -- --walk to bake the walk sheet."""

from math import cos, pi, radians, sin
import subprocess
import sys
from tempfile import TemporaryDirectory
from pathlib import Path

import bpy
from mathutils import Vector

bpy.ops.wm.read_factory_settings(use_empty=True)
scene = bpy.context.scene
scene.render.engine = "CYCLES"
scene.cycles.samples = 48
scene.cycles.use_denoising = True
scene.render.film_transparent = True
scene.world = bpy.data.worlds.new("Studio")
scene.world.use_nodes = True
scene.world.node_tree.nodes["Background"].inputs["Color"].default_value = (.83, .78, .72, 1)
scene.world.node_tree.nodes["Background"].inputs["Strength"].default_value = .45


def material(name, color, roughness=.57):
    mat = bpy.data.materials.new(name)
    mat.use_nodes = True
    bsdf = mat.node_tree.nodes.get("Principled BSDF")
    bsdf.inputs["Base Color"].default_value = (*color, 1)
    bsdf.inputs["Roughness"].default_value = roughness
    return mat


clay = material("Vanilla clay", (.83, .76, .66))
ear = material("Peach", (.82, .41, .32))
ink = material("Polished charcoal", (.018, .012, .01), .23)
shoe = material("Tangerine", (.97, .17, .034))
sole = material("Gum sole", (.61, .32, .15))


def oval(name, center, radii, mat, rotation=(0, 0, 0)):
    bpy.ops.mesh.primitive_uv_sphere_add(segments=48, ring_count=32, location=center)
    obj = bpy.context.object
    obj.name = name
    obj.scale = radii
    obj.rotation_euler = tuple(map(radians, rotation))
    obj.data.materials.append(mat)
    for face in obj.data.polygons:
        face.use_smooth = True
    return obj


oval("Tail", (-.40, .25, .59), (.22, .22, .22), clay)
oval("Belly", (0, 0, .73), (.48, .43, .59), clay, (-7, 2, 0))
oval("Head", (.03, -.06, 1.45), (.67, .53, .57), clay, (0, 4, 0))
for side, tilt, height in [(-1, -17, 2.12), (1, 9, 2.20)]:
    x = side * .31
    oval("Ear", (x, .035, height), (.172, .145, .48), clay, (-8, tilt, 0))
    oval("Ear inset", (x, -.078, height + .025), (.103, .039, .34), ear, (-8, tilt, 0))
    oval("Eye", (.03 + side * .255, -.543, 1.48), (.074, .066, .093), ink)
oval("Button nose", (.032, -.593, 1.365), (.061, .039, .038), ink)
oval("Left paw", (-.414, -.17, .76), (.154, .17, .30), clay, (-29, -9, 0))
oval("Right paw", (.411, .005, .78), (.15, .162, .26), clay, (33, 10, 0))

feet = []
for x, y, z, pitch in [(-.235, -.27, .24, -15), (.22, .16, .21, 22)]:
    ankle = oval("Ankle", (x, y + .07, z + .12), (.17, .19, .20), clay)
    upper = oval("Shoe", (x, y, z), (.205, .296, .158), shoe, (pitch, 0, 0))
    outsole = oval("Sole", (x, y + .025, z - .056), (.205, .294, .097), sole, (pitch, 0, 0))
    feet.append((ankle, upper, outsole))


def aim(obj, point):
    obj.rotation_euler = (Vector(point) - obj.location).to_track_quat("-Z", "Y").to_euler()


def softbox(name, pos, energy, size):
    bpy.ops.object.light_add(type="AREA", location=pos)
    obj = bpy.context.object
    obj.name = name
    obj.data.energy = energy
    obj.data.shape = "DISK"
    obj.data.size = size
    aim(obj, (0, 0, 1.1))


softbox("Upper left", (-3.5, -4.5, 6), 480, 4)
softbox("Rim", (2, 2.7, 4), 240, 3)
bpy.ops.object.camera_add(location=(-3.4, -8.8, 3.05))
camera = bpy.context.object
aim(camera, (0, 0, 1.36))
camera.data.type = "ORTHO"
camera.data.ortho_scale = 2.85
scene.camera = camera
scene.render.resolution_x = 420
scene.render.resolution_y = 420
scene.render.resolution_percentage = 100
scene.render.image_settings.color_mode = "RGBA"
root = Path(__file__).resolve().parents[2]
assets = root / "app/src/main/res/drawable-nodpi"
if "--walk" not in sys.argv:
    scene.render.filepath = str(assets / "steps_bunny.png")
    bpy.ops.render.render(write_still=True)
else:
    # Pivot each paw at its shoulder. Both ear surfaces rotate together at the root.
    def pivot(name, pos, parts):
        joint = bpy.data.objects.new(name, None)
        scene.collection.objects.link(joint)
        joint.location = pos
        for part in parts:
            part.parent = joint
            part.location -= Vector(pos)
        return joint

    arms = []
    ears = []
    for i, side in enumerate((-1, 1)):
        arm = bpy.data.objects["Left paw" if i == 0 else "Right paw"]
        joint = pivot("Shoulder", (side * .435, -.04, .96), [arm])
        arm.location = (0, -.028, -.21)
        arm.rotation_euler.x = 0
        arms.append(joint)
        suffix = "" if i == 0 else ".001"
        ears.append(pivot("Ear root", (side * .27, .04, 1.84),
                          [bpy.data.objects["Ear" + suffix], bpy.data.objects["Ear inset" + suffix]]))

    shoes = [piece for foot in feet for piece in foot]
    upper_parts = [obj for obj in scene.objects if obj.parent is None and obj not in shoes
                   and obj.type in {"MESH", "EMPTY"}]
    torso = pivot("Torso", (0, 0, .65), upper_parts)
    camera.location = (-5.8, -7.2, 3.12)
    aim(camera, (0, 0, 1.36))
    scene.render.resolution_x = scene.render.resolution_y = 240
    scene.cycles.samples = 32
    with TemporaryDirectory() as tmp:
        frames = []
        for frame in range(24):
            phase = 2 * pi * frame / 24
            torso.location.x = .045 * sin(phase)
            torso.location.z = .65 + .053 * sin(phase) ** 2
            torso.rotation_euler.y = radians(3 * sin(phase))
            torso.rotation_euler.z = radians(6 * cos(phase))
            for i, side in enumerate((-1, 1)):
                swing = cos(phase) * side
                lift = max(0, -sin(phase) * side)
                arms[i].rotation_euler.x = radians(42 * swing)
                ears[i].rotation_euler.x = radians(5 * cos(2 * phase - .45))
                ears[i].rotation_euler.y = radians(4 * sin(phase - .3))
                ankle, upper, outsole = feet[i]
                x = side * .24
                y = -.09 - .39 * swing
                z = .18 + .22 * lift ** 1.5
                ankle.location = (x, y * .72 + .04, z + .14)
                upper.location = (x, y, z)
                pitch = radians(19 * swing - 17 * lift)
                upper.rotation_euler.x = pitch
                outsole.rotation_euler.x = pitch
                outsole.location = (x, y + .056 * sin(pitch), z - .056 * cos(pitch))
            scene.render.filepath = str(Path(tmp) / f"{frame:02}.png")
            bpy.ops.render.render(write_still=True)
            frames.append(scene.render.filepath)
        subprocess.run(["magick", "montage", *frames, "-background", "none", "-tile", "6x4",
                        "-geometry", "+0+0", "-quality", "90", str(assets / "steps_walk.webp")], check=True)
