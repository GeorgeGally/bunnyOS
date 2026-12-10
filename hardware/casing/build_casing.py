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
PARTING_GAP = 0.2
WALL = 2.0
WATCH_D = 41.0
WATCH_CLEARANCE = 0.2
WATCH_CAVITY_D = WATCH_D + 2 * WATCH_CLEARANCE
DISPLAY_OPENING_D = 34.0
SCREW_D = 2.2
SCREW_SPAN = 43.0
TAG_POCKET_X = 30.0
TAG_POCKET_Y = 40.0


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
    if name == "Warm porcelain polymer":
        nodes = mat.node_tree.nodes
        links = mat.node_tree.links
        noise = nodes.new("ShaderNodeTexNoise")
        noise.inputs["Scale"].default_value = 260
        bump = nodes.new("ShaderNodeBump")
        bump.inputs["Strength"].default_value = 0.07
        bump.inputs["Distance"].default_value = 0.00008
        links.new(noise.outputs["Fac"], bump.inputs["Height"])
        links.new(bump.outputs["Normal"], shader.inputs["Normal"])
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


def rounded_prism(name, dims, loc, radius, mat=None, chamfer=0.35):
    width, length, depth = dims
    steps = 16
    corners = (
        (width / 2 - radius, length / 2 - radius, 0, 90),
        (-width / 2 + radius, length / 2 - radius, 90, 180),
        (-width / 2 + radius, -length / 2 + radius, 180, 270),
        (width / 2 - radius, -length / 2 + radius, 270, 360),
    )
    outline = []
    for cx, cy, start, end in corners:
        for step in range(steps + 1):
            angle = math.radians(start + (end - start) * step / steps)
            outline.append((cx + radius * math.cos(angle), cy + radius * math.sin(angle)))
    count = len(outline)
    bottom, top = loc[2] - depth / 2, loc[2] + depth / 2
    vertices = [(x * MM, y * MM, z * MM) for z in (bottom, top) for x, y in outline]
    faces = [tuple(reversed(range(count))), tuple(range(count, 2 * count))]
    faces.extend((i, (i + 1) % count, (i + 1) % count + count, i + count) for i in range(count))
    mesh = bpy.data.meshes.new(name + " mesh")
    mesh.from_pydata(vertices, [], faces)
    mesh.update()
    obj = bpy.data.objects.new(name, mesh)
    bpy.context.collection.objects.link(obj)
    obj.location.x = loc[0] * MM
    obj.location.y = loc[1] * MM
    if mat:
        obj.data.materials.append(mat)
    if chamfer:
        bevel = obj.modifiers.new("Fine edge chamfer", "BEVEL")
        bevel.width = chamfer * MM
        bevel.segments = 3
        obj.modifiers.new("Corner normals", "WEIGHTED_NORMAL")
    return obj


def cylinder(name, radius, depth, loc, axis="Z", vertices=96, mat=None, edge_break=0.18):
    bpy.ops.mesh.primitive_cylinder_add(vertices=vertices, radius=radius * MM, depth=depth * MM, location=tuple(v * MM for v in loc))
    obj = bpy.context.object
    obj.name = name
    if axis == "X":
        obj.rotation_euler[1] = math.pi / 2
    if mat:
        obj.data.materials.append(mat)
    if edge_break:
        bevel = obj.modifiers.new("Edge break", "BEVEL")
        bevel.width = min(radius * edge_break, depth * edge_break) * MM
        bevel.segments = 3
        obj.modifiers.new("Corner normals", "WEIGHTED_NORMAL")
    return obj


def star_cutter(name, loc, outer=0.78, inner=0.55, depth=0.32, lobes=6):
    outline = []
    for i in range(lobes * 4):
        angle = math.tau * i / (lobes * 4)
        radius = outer if i % 4 in (0, 3) else inner
        outline.append((radius * math.cos(angle), radius * math.sin(angle)))
    count = len(outline)
    vertices = [(x * MM, y * MM, z * MM) for z in (loc[2] - depth / 2, loc[2] + depth / 2) for x, y in outline]
    faces = [tuple(reversed(range(count))), tuple(range(count, 2 * count))]
    faces.extend((i, (i + 1) % count, (i + 1) % count + count, i + count) for i in range(count))
    mesh = bpy.data.meshes.new(name + " mesh")
    mesh.from_pydata(vertices, [], faces)
    mesh.update()
    obj = bpy.data.objects.new(name, mesh)
    bpy.context.collection.objects.link(obj)
    obj.location.x = loc[0] * MM
    obj.location.y = loc[1] * MM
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


def cut_rounded_prism(target, dims, loc, radius):
    cutter = rounded_prism("temporary rounded cutter", dims, loc, radius, chamfer=0)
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
    cream = material("Warm porcelain polymer", (0.65, 0.60, 0.52), 0.88)
    orange = material("Signal orange", (0.42, 0.08, 0.005), 0.52)
    dark = material("Charcoal hardware", (0.10, 0.105, 0.10), 0.42, 0.55)

    base = rounded_prism("BASE shell", (CASE_X, CASE_Y, BASE_H), (0, 0, BASE_H / 2), CASE_CORNER, cream)
    watch_well_floor = WALL + 0.3
    watch_well = cylinder("temporary watch well", WATCH_CAVITY_D / 2, BASE_H - watch_well_floor + 0.3, (0, 0, (BASE_H + watch_well_floor + 0.3) / 2), edge_break=0)
    boolean(base, watch_well)
    for x in (-SCREW_SPAN / 2, SCREW_SPAN / 2):
        for y in (-SCREW_SPAN / 2, SCREW_SPAN / 2):
            bore = cylinder("temporary screw bore", SCREW_D / 2, BASE_H + 2, (x, y, BASE_H / 2), edge_break=0)
            boolean(base, bore)
    apply_modifiers(base)

    top_z = BASE_H + PARTING_GAP + TOP_H / 2
    top = rounded_prism("TOP shell", (CASE_X, CASE_Y, TOP_H), (0, 0, top_z), CASE_CORNER, cream)
    cut_rounded_prism(top, (CASE_X - 2 * WALL, CASE_Y - 2 * WALL, TOP_H - WALL), (0, 0, top_z - WALL / 2), CASE_CORNER - WALL)
    cut_rounded_prism(top, (CASE_X - 4.0, CASE_Y - 4.0, 0.36), (0, 0, BASE_H + PARTING_GAP + TOP_H - 0.18), CASE_CORNER - 2.0)
    display_cut = cylinder("temporary display opening", DISPLAY_OPENING_D / 2, TOP_H + 2, (0, 0, top_z))
    boolean(top, display_cut)
    for x in (-SCREW_SPAN / 2, SCREW_SPAN / 2):
        for y in (-SCREW_SPAN / 2, SCREW_SPAN / 2):
            recess = cylinder("temporary screw seat", 1.55, 0.5, (x, y, BASE_H + PARTING_GAP + TOP_H - 0.25), edge_break=0)
            boolean(top, recess)
            bore = cylinder("temporary screw bore", SCREW_D / 2, TOP_H + 2, (x, y, top_z))
            boolean(top, bore)
    for i in range(7):
        rib = rounded_box("temporary raised top-edge grille rib", (0.9, 0.8, 12.0), (-11.0 + i * 1.7, CASE_Y / 2 + 0.1, top_z), 0.16, cream)
        boolean(top, rib, "UNION")
    for x in (7.5, 9.5, 11.5):
        for y in (18.5, 20.5, 22.5):
            hole = cylinder("temporary speaker hole", 0.48, TOP_H + 2, (x, y, top_z), vertices=32)
            boolean(top, hole)
    for i in range(3):
        dot = cylinder("temporary status recess", 0.55, 1.2, (-16.0 + i * 2.4, -19.3, BASE_H + PARTING_GAP + TOP_H - 0.3), vertices=32)
        boolean(top, dot)
    apply_modifiers(top)

    crown_y = 6.5
    crown_recess = cylinder("temporary crown seat", 3.95, 2.4, (CASE_X / 2 - 1.0, crown_y, top_z), "X", edge_break=0)
    boolean(top, crown_recess)
    bpy.ops.mesh.primitive_torus_add(major_segments=96, minor_segments=20, major_radius=6.25 * MM, minor_radius=0.62 * MM, location=((CASE_X / 2 + 0.55) * MM, crown_y * MM, top_z * MM), rotation=(0, math.pi / 2, 0))
    ring = bpy.context.object
    ring.name = "Orange dial gasket"
    ring.data.materials.append(orange)
    bpy.ops.wm.obj_import(filepath=os.path.join(ROOT, "watchpod", "WatchPod_Crown-Extension.obj"), global_scale=MM)
    cap = next(obj for obj in bpy.context.scene.objects if obj.type == "MESH" and obj.name.startswith("Crown_Extention"))
    bounds = [tuple(vertex.co[axis] for vertex in cap.data.vertices) for axis in range(3)]
    center = Vector(tuple((min(axis) + max(axis)) / 2 for axis in bounds))
    for vertex in cap.data.vertices:
        vertex.co -= center
    cap.data.materials.clear()
    cap.data.materials.append(cream)
    cap.name = "WatchPod crown dial"
    cap.location = ((CASE_X / 2 + 2.7) * MM, crown_y * MM, top_z * MM)
    button_y = 1.5
    button_z = BASE_H + PARTING_GAP + 2.7
    button_recess = rounded_box("temporary side-button seat", (4.0, 9.0, 3.0), (CASE_X / 2, button_y, button_z), 1.2)
    boolean(top, button_recess)
    button = rounded_box("Side button", (2.2, 8.0, 2.2), (CASE_X / 2 - 0.85, button_y, button_z), 1.0, orange)
    screws = []
    for i, (x, y) in enumerate(((-1, -1), (-1, 1), (1, -1), (1, 1)), 1):
        screw = cylinder("Screw %d" % i, 1.0, 0.9, (x * SCREW_SPAN / 2, y * SCREW_SPAN / 2, BASE_H + PARTING_GAP + TOP_H - 0.45), mat=dark, edge_break=0)
        cutter = star_cutter("temporary screw drive", (x * SCREW_SPAN / 2, y * SCREW_SPAN / 2, BASE_H + PARTING_GAP + TOP_H - 0.08))
        boolean(screw, cutter)
        screws.append(screw)

    dots = []
    for i, color in enumerate((orange, cream, dark)):
        dot = cylinder("Status dot %d" % (i + 1), 0.34, 0.45, (-16.0 + i * 2.4, -19.3, BASE_H + PARTING_GAP + TOP_H - 0.18), vertices=32, mat=color)
        dots.append(dot)

    tag_lid = rounded_box("Tag pocket lid - illustrative only", (TAG_POCKET_X, TAG_POCKET_Y, 1.6), (0, -1, 1.1), 4, cream)
    tag_lid.hide_render = True
    tag_lid.hide_viewport = True

    for obj in (base, top, ring, cap, button, *screws, *dots):
        apply_modifiers(obj)

    for obj in (base, top, ring, cap, button, *screws, *dots, tag_lid):
        obj["units"] = "millimetres"

    floor_mat = material("Backdrop", (0.60, 0.56, 0.50), 0.9)
    floor = rounded_box("Render ground", (200000, 200000, 1), (0, 0, -1.4), 0.2, floor_mat)
    floor.hide_viewport = True
    floor.hide_render = False

    scene = bpy.context.scene
    scene.unit_settings.system = "METRIC"
    scene.unit_settings.scale_length = 1.0
    scene.render.engine = "CYCLES"
    scene.cycles.samples = 24
    scene.render.resolution_x = 1600
    scene.render.resolution_y = 1600
    scene.render.resolution_percentage = 100
    scene.world.use_nodes = True
    world_shader = scene.world.node_tree.nodes.get("Background")
    world_shader.inputs["Color"].default_value = (0.76, 0.72, 0.66, 1)
    world_shader.inputs["Strength"].default_value = 0.85
    scene.view_settings.view_transform = "AgX"
    scene.view_settings.look = "AgX - Medium High Contrast"
    scene.view_settings.exposure = -0.85
    add_area("Key softbox", (65, -65, 105), 0.55, 90, (0, 0, 8))
    add_area("Fill softbox", (-70, -20, 60), 0.32, 80, (0, 0, 8))
    add_area("Rim softbox", (10, 80, 75), 0.42, 70, (0, 0, 8))

    assembled = [base, top, ring, cap, button, *screws, *dots]
    display_objects = list(assembled)
    original_matrices = {obj: obj.matrix_world.copy() for obj in display_objects}
    stage = bpy.data.objects.new("Render-only upright presentation", None)
    bpy.context.collection.objects.link(stage)
    stage.rotation_euler[0] = math.pi / 2
    stage.location.z = CASE_Y * MM / 2
    for obj in display_objects:
        obj.parent = stage
        obj.matrix_parent_inverse.identity()
    views = {
        "assembled-isometric.png": add_camera("Camera isometric", (105, -155, 105), (0, 0, CASE_Y / 2)),
        "front.png": add_camera("Camera front", (0, -155, CASE_Y / 2 + 55), (0, 0, CASE_Y / 2)),
        "side.png": add_camera("Camera side", (155, 0, CASE_Y / 2 + 18), (0, 0, CASE_Y / 2)),
    }
    for filename, camera in views.items():
        scene.camera = camera
        scene.render.filepath = os.path.join(ROOT, filename)
        bpy.ops.render.render(write_still=True)

    exploded_offsets = {top: 12, ring: 7, cap: 10, button: 8, **{s: 2 for s in screws}}
    for obj, offset in exploded_offsets.items():
        obj.location.z += offset * MM
    scene.camera = add_camera("Camera exploded", (110, -155, 112), (0, 0, CASE_Y / 2))
    scene.render.filepath = os.path.join(ROOT, "exploded.png")
    bpy.ops.render.render(write_still=True)
    for obj, offset in exploded_offsets.items():
        obj.location.z -= offset * MM

    for obj, matrix in original_matrices.items():
        obj.parent = None
        obj.matrix_world = matrix
    bpy.data.objects.remove(stage, do_unlink=True)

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
