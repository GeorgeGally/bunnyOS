import math
import os

import bpy
from mathutils import Vector


ROOT = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(ROOT, "exports")
MM = 0.001
CASE_X = 56.0
CASE_Y = 56.0
CASE_CORNER = 11.0
BASE_H = 7.0
TOP_H = 8.0
WALL = 2.0
WATCH_D = 41.0
WATCH_CLEARANCE = 0.2
WATCH_CAVITY_D = WATCH_D + 2 * WATCH_CLEARANCE
DISPLAY_OPENING_D = 34.0
SCREW_D = 2.2
SCREW_SPAN = 43.0
TAG_POCKET_X = 30.0
TAG_POCKET_Y = 40.0
TAG_POCKET_D = 4.0
EXPORT_PARTS = ("TOP shell", "BASE shell", "Crown cap", "Side button", "Screw 1", "Screw 2", "Screw 3", "Screw 4")


def clear_scene():
    bpy.ops.object.select_all(action="SELECT")
    bpy.ops.object.delete(use_global=False)
    for datablocks in (bpy.data.meshes, bpy.data.curves, bpy.data.materials, bpy.data.cameras, bpy.data.lights):
        for block in list(datablocks):
            if block.users == 0:
                datablocks.remove(block)


def material(name, color, roughness=0.7, metallic=0.0):
    mat = bpy.data.materials.new(name)
    mat.diffuse_color = (*color, 1)
    mat.use_nodes = True
    shader = mat.node_tree.nodes.get("Principled BSDF")
    shader.inputs["Base Color"].default_value = (*color, 1)
    shader.inputs["Roughness"].default_value = roughness
    shader.inputs["Metallic"].default_value = metallic
    return mat


def rounded_box(name, dims, loc, radius, mat=None):
    bpy.ops.mesh.primitive_cube_add(size=1, location=tuple(v * MM for v in loc))
    obj = bpy.context.object
    obj.name = name
    obj.dimensions = tuple(v * MM for v in dims)
    bpy.ops.object.transform_apply(location=False, rotation=False, scale=True)
    bevel = obj.modifiers.new("Soft radii", "BEVEL")
    bevel.width = radius * MM
    bevel.segments = 6
    bevel.limit_method = "ANGLE"
    normal = obj.modifiers.new("Corner normals", "WEIGHTED_NORMAL")
    if mat:
        obj.data.materials.append(mat)
    return obj


def cylinder(name, radius, depth, loc, axis="Z", vertices=96, mat=None):
    bpy.ops.mesh.primitive_cylinder_add(vertices=vertices, radius=radius * MM, depth=depth * MM, location=tuple(v * MM for v in loc))
    obj = bpy.context.object
    obj.name = name
    if axis == "X":
        obj.rotation_euler[1] = math.pi / 2
    if mat:
        obj.data.materials.append(mat)
    bevel = obj.modifiers.new("Edge break", "BEVEL")
    bevel.width = min(radius * 0.18, depth * 0.18) * MM
    bevel.segments = 3
    obj.modifiers.new("Corner normals", "WEIGHTED_NORMAL")
    return obj


def boolean(target, cutter, operation="DIFFERENCE"):
    mod = target.modifiers.new("Machined feature", "BOOLEAN")
    mod.operation = operation
    mod.solver = "EXACT"
    mod.object = cutter
    bpy.context.view_layer.objects.active = target
    bpy.ops.object.modifier_apply(modifier=mod.name)
    bpy.data.objects.remove(cutter, do_unlink=True)


def cut_rounded_box(target, dims, loc, radius):
    cutter = rounded_box("temporary cutter", dims, loc, radius)
    boolean(target, cutter)


def apply_modifiers(obj):
    bpy.context.view_layer.objects.active = obj
    for mod in list(obj.modifiers):
        bpy.ops.object.modifier_apply(modifier=mod.name)


def aim(obj, point):
    obj.rotation_euler = (Vector(point) - obj.location).to_track_quat("-Z", "Y").to_euler()


def add_camera(name, location, target, lens=55):
    data = bpy.data.cameras.new(name)
    cam = bpy.data.objects.new(name, data)
    bpy.context.collection.objects.link(cam)
    cam.location = tuple(v * MM for v in location)
    data.lens = lens
    aim(cam, tuple(v * MM for v in target))
    return cam


def add_area(name, location, energy, size, target):
    data = bpy.data.lights.new(name, "AREA")
    obj = bpy.data.objects.new(name, data)
    bpy.context.collection.objects.link(obj)
    obj.location = tuple(v * MM for v in location)
    data.energy = energy
    data.shape = "DISK"
    data.size = size * MM
    aim(obj, tuple(v * MM for v in target))


def select_export(objects):
    bpy.ops.object.select_all(action="DESELECT")
    for obj in objects:
        obj.select_set(True)
    bpy.context.view_layer.objects.active = objects[0]


def export_stl(filename, objects):
    select_export(objects)
    bpy.ops.wm.stl_export(filepath=os.path.join(OUT, filename), export_selected_objects=True, global_scale=1000.0, apply_modifiers=True, ascii_format=False)


def build():
    os.makedirs(OUT, exist_ok=True)
    clear_scene()
    cream = material("Warm porcelain polymer", (0.82, 0.80, 0.73), 0.78)
    orange = material("Signal orange", (0.95, 0.22, 0.035), 0.48)
    dark = material("Charcoal hardware", (0.10, 0.105, 0.10), 0.42, 0.55)
    glass = material("Display glass placeholder", (0.025, 0.04, 0.045), 0.2, 0.18)

    base = rounded_box("BASE shell", (CASE_X, CASE_Y, BASE_H), (0, 0, BASE_H / 2), CASE_CORNER, cream)
    cut_rounded_box(base, (CASE_X - 2 * WALL, CASE_Y - 2 * WALL, BASE_H), (0, 0, BASE_H / 2 + WALL), CASE_CORNER - WALL)
    cavity = cylinder("temporary watch cavity", WATCH_CAVITY_D / 2, 3.0, (0, 0, 5.5))
    boolean(base, cavity)
    cut_rounded_box(base, (TAG_POCKET_X, TAG_POCKET_Y, TAG_POCKET_D), (0, -1, 2.4), 4)
    for x in (-SCREW_SPAN / 2, SCREW_SPAN / 2):
        for y in (-SCREW_SPAN / 2, SCREW_SPAN / 2):
            bore = cylinder("temporary screw bore", SCREW_D / 2, BASE_H + 2, (x, y, BASE_H / 2))
            boolean(base, bore)
    apply_modifiers(base)

    top_z = BASE_H + TOP_H / 2
    top = rounded_box("TOP shell", (CASE_X, CASE_Y, TOP_H), (0, 0, top_z), CASE_CORNER, cream)
    cut_rounded_box(top, (CASE_X - 2 * WALL, CASE_Y - 2 * WALL, TOP_H), (0, 0, top_z + 1), CASE_CORNER - WALL)
    display_cut = cylinder("temporary display opening", DISPLAY_OPENING_D / 2, TOP_H + 2, (0, 0, top_z))
    boolean(top, display_cut)
    for x in (-SCREW_SPAN / 2, SCREW_SPAN / 2):
        for y in (-SCREW_SPAN / 2, SCREW_SPAN / 2):
            bore = cylinder("temporary screw bore", SCREW_D / 2, TOP_H + 2, (x, y, top_z))
            boolean(top, bore)
    for i in range(5):
        y = 17.0 + i * 2.0
        slot = rounded_box("temporary grille slot", (14.0, 0.9, TOP_H + 2), (-3.0, y, top_z), 0.42)
        boolean(top, slot)
    for i in range(3):
        hole = cylinder("temporary speaker hole", 0.65, TOP_H + 2, (7.6 + i * 2.0, 20.0, top_z), vertices=32)
        boolean(top, hole)
    for i in range(3):
        dot = cylinder("temporary status recess", 0.55, 1.2, (-16.0 + i * 2.4, -19.3, BASE_H + TOP_H - 0.3), vertices=32)
        boolean(top, dot)
    apply_modifiers(top)

    ring = cylinder("Crown extension", 4.5, 2.8, (CASE_X / 2, 6.5, BASE_H + TOP_H / 2), "X", mat=orange)
    cap = cylinder("Crown cap", 3.0, 4.0, (CASE_X / 2 + 3.2, 6.5, BASE_H + TOP_H / 2), "X", vertices=48, mat=orange)
    button = rounded_box("Side button", (3.8, 9.0, 2.6), (CASE_X / 2 + 1.0, 6.5, BASE_H + 2.7), 0.8, orange)
    screws = []
    for i, (x, y) in enumerate(((-1, -1), (-1, 1), (1, -1), (1, 1)), 1):
        screw = cylinder("Screw %d" % i, 1.0, 0.9, (x * SCREW_SPAN / 2, y * SCREW_SPAN / 2, BASE_H + TOP_H - 0.45), mat=dark)
        screws.append(screw)

    dots = []
    for i, color in enumerate((orange, cream, dark)):
        dot = cylinder("Status dot %d" % (i + 1), 0.34, 0.45, (-16.0 + i * 2.4, -19.3, BASE_H + TOP_H - 0.18), vertices=32, mat=color)
        dots.append(dot)

    crown_parts = [ring, cap]
    watch_placeholder = cylinder("Watch envelope reference - not printable", WATCH_D / 2, 12.3, (0, 0, BASE_H + TOP_H - 6.15), mat=glass)
    tag_lid = rounded_box("Tag pocket lid - illustrative only", (TAG_POCKET_X, TAG_POCKET_Y, 1.6), (0, -1, 1.1), 4, cream)
    tag_lid.hide_render = True
    tag_lid.hide_viewport = True

    for obj in (base, top, ring, cap, button, *screws, *dots, watch_placeholder):
        apply_modifiers(obj)

    for obj in (base, top, ring, cap, button, *screws, *dots, watch_placeholder, tag_lid):
        obj["units"] = "millimetres"
    watch_placeholder.hide_render = False
    watch_placeholder.hide_viewport = True

    floor_mat = material("Backdrop", (0.93, 0.92, 0.88), 0.9)
    floor = rounded_box("Render ground", (220, 220, 1), (0, 0, -1.4), 0.2, floor_mat)
    floor.hide_viewport = True
    floor.hide_render = False

    scene = bpy.context.scene
    scene.unit_settings.system = "METRIC"
    scene.unit_settings.scale_length = 1.0
    scene.render.engine = "CYCLES"
    scene.cycles.samples = 24
    scene.render.resolution_x = 1000
    scene.render.resolution_y = 1000
    scene.render.resolution_percentage = 100
    scene.world.color = (0.8, 0.8, 0.8)
    scene.view_settings.view_transform = "AgX"
    add_area("Key softbox", (65, -65, 105), 0.55, 90, (0, 0, 8))
    add_area("Fill softbox", (-70, -20, 60), 0.32, 80, (0, 0, 8))
    add_area("Rim softbox", (10, 80, 75), 0.42, 70, (0, 0, 8))

    assembled = [base, top, ring, cap, button, *screws, *dots]
    views = {
        "assembled-isometric.png": add_camera("Camera isometric", (105, -125, 110), (0, 0, 8)),
        "front.png": add_camera("Camera front", (0, -140, 60), (0, 0, 8)),
        "back.png": add_camera("Camera back", (0, 140, 62), (0, 0, 7)),
    }
    for filename, camera in views.items():
        scene.camera = camera
        scene.render.filepath = os.path.join(ROOT, filename)
        bpy.ops.render.render(write_still=True)

    exploded_offsets = {top: 12, ring: 7, cap: 10, button: 8, **{s: 2 for s in screws}}
    for obj, offset in exploded_offsets.items():
        obj.location.z += offset * MM
    scene.camera = add_camera("Camera exploded", (110, -140, 120), (0, 0, 15))
    scene.render.filepath = os.path.join(ROOT, "exploded.png")
    bpy.ops.render.render(write_still=True)
    for obj, offset in exploded_offsets.items():
        obj.location.z -= offset * MM

    bpy.ops.wm.save_as_mainfile(filepath=os.path.join(ROOT, "bunnyos_casing.blend"))
    export_stl("top_shell.stl", [top])
    export_stl("base_shell.stl", [base])
    export_stl("crown_extension.stl", [ring])
    export_stl("crown_cap.stl", [cap])
    export_stl("side_button.stl", [button])
    for screw in screws:
        export_stl(screw.name.lower().replace(" ", "_") + ".stl", [screw])
    export_stl("assembly.stl", assembled)


build()
