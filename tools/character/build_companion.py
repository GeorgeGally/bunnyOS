import math
import os
import sys
from pathlib import Path

import bpy
from mathutils import Vector

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / "tools" / "character"
PREVIEWS = OUT / "previews"
SHEETS = ROOT / "design" / "companion"
WIDTH = 450
HEIGHT = 450
SAMPLES = 12


def clear_scene():
    bpy.ops.object.select_all(action="SELECT")
    bpy.ops.object.delete(use_global=False)
    for block in bpy.data.materials:
        bpy.data.materials.remove(block)


def pearl_material():
    mat = bpy.data.materials.new("Pearl | cyan · lavender · rose")
    mat.diffuse_color = (0.48, 0.74, 0.91, 1)
    mat.use_nodes = True
    nodes = mat.node_tree.nodes
    links = mat.node_tree.links
    shader = nodes.get("Principled BSDF")
    shader.inputs["Roughness"].default_value = 0.31
    shader.inputs["Metallic"].default_value = 0.08
    shader.inputs["Thin Film Thickness"].default_value = 320.0
    shader.inputs["Thin Film IOR"].default_value = 1.32
    tex = nodes.new("ShaderNodeTexCoord")
    sep = nodes.new("ShaderNodeSeparateXYZ")
    links.new(tex.outputs["Generated"], sep.inputs[0])
    ramp = nodes.new("ShaderNodeValToRGB")
    ramp.color_ramp.elements[0].position = 0.05
    ramp.color_ramp.elements[0].color = (0.97, 0.56, 0.73, 1)
    ramp.color_ramp.elements[1].position = 0.96
    ramp.color_ramp.elements[1].color = (0.78, 1.0, 0.92, 1)
    mid = ramp.color_ramp.elements.new(0.48)
    mid.color = (0.61, 0.57, 0.91, 1)
    links.new(sep.outputs["Z"], ramp.inputs[0])
    links.new(ramp.outputs["Color"], shader.inputs["Base Color"])
    mat["gradient_cyan"] = "#C7FFE8"
    mat["gradient_lavender"] = "#9C92E8"
    mat["gradient_rose"] = "#F78FBA"
    mat["roughness_control"] = 0.31
    return mat


def simple_material(name, color, roughness=0.3, metallic=0.0):
    mat = bpy.data.materials.new(name)
    mat.diffuse_color = (*color, 1)
    mat.use_nodes = True
    shader = mat.node_tree.nodes.get("Principled BSDF")
    shader.inputs["Base Color"].default_value = (*color, 1)
    shader.inputs["Roughness"].default_value = roughness
    shader.inputs["Metallic"].default_value = metallic
    return mat


def uv_sphere(name, location, scale, material, segments=24, rings=16):
    bpy.ops.mesh.primitive_uv_sphere_add(segments=segments, ring_count=rings, radius=1, location=location)
    obj = bpy.context.object
    obj.name = name
    obj.scale = scale
    bpy.ops.object.shade_smooth()
    obj.data.materials.append(material)
    return obj


def create_body(material):
    rings = 28
    segments = 48
    verts = [(0, 0, 1.72)]
    faces = []
    for row in range(1, rings):
        theta = math.pi * row / rings
        z = 1.72 * math.cos(theta)
        radius = 1.02 * math.sin(theta) * (0.88 - 0.14 * math.cos(theta))
        for col in range(segments):
            angle = math.tau * col / segments
            verts.append((radius * math.cos(angle), radius * math.sin(angle), z))
    bottom = len(verts)
    verts.append((0, 0, -1.72))
    for col in range(segments):
        faces.append((0, 1 + col, 1 + (col + 1) % segments))
    for row in range(rings - 2):
        for col in range(segments):
            a = 1 + row * segments + col
            b = 1 + row * segments + (col + 1) % segments
            faces.append((a, b, b + segments, a + segments))
    last_ring = 1 + (rings - 2) * segments
    for col in range(segments):
        faces.append((bottom, last_ring + (col + 1) % segments, last_ring + col))
    mesh = bpy.data.meshes.new("Closed pear-drop surface")
    mesh.from_pydata(verts, [], faces)
    mesh.update()
    edge_uses = {}
    for face in faces:
        for index, vertex in enumerate(face):
            edge = tuple(sorted((vertex, face[(index + 1) % len(face)])))
            edge_uses[edge] = edge_uses.get(edge, 0) + 1
    assert all(uses == 2 for uses in edge_uses.values())
    body = bpy.data.objects.new("Companion | body", mesh)
    bpy.context.collection.objects.link(body)
    body.data.materials.append(material)
    for poly in mesh.polygons:
        poly.use_smooth = True
    uv = mesh.uv_layers.new(name="PearlUV")
    for poly in mesh.polygons:
        for loop_index in poly.loop_indices:
            vertex = mesh.vertices[mesh.loops[loop_index].vertex_index].co
            uv.data[loop_index].uv = (math.atan2(vertex.y, vertex.x) / math.tau + 0.5, vertex.z / 3.44 + 0.5)
    body.shape_key_add(name="Basis")
    keys = {}
    for name in ("idle_puff", "squash", "stretch", "tilt_l", "tilt_r", "blink_l", "blink_r", "happy", "sleepy", "surprised", "listening"):
        keys[name] = body.shape_key_add(name=name)
    for index, vertex in enumerate(mesh.vertices):
        p = vertex.co
        for name, key in keys.items():
            co = p.copy()
            if name in ("idle_puff", "happy", "surprised"):
                factor = {"idle_puff": 1.035, "happy": 1.018, "surprised": 1.025}[name]
                co.x *= factor
                co.y *= factor
                co.z *= factor
            elif name == "squash":
                co.z *= 0.82
                co.x *= 1.08
                co.y *= 1.08
            elif name == "stretch":
                co.z *= 1.15
                co.x *= 0.94
                co.y *= 0.94
            elif name == "tilt_l":
                co.x += 0.10 * (p.z / 1.72)
            elif name == "tilt_r":
                co.x -= 0.10 * (p.z / 1.72)
            elif name == "listening":
                co.x += 0.07 * (p.z / 1.72)
                co.z += 0.04 * (p.z / 1.72)
            elif name in ("blink_l", "blink_r", "sleepy"):
                co.z *= 0.98
            key.data[index].co = co
    return body


def create_face(body):
    eye = simple_material("Eyes | glossy plum", (0.055, 0.035, 0.09), 0.16)
    glint = simple_material("Eye glints", (1.0, 0.96, 0.9), 0.12)
    blush = simple_material("Blush | translucent rose", (0.96, 0.42, 0.61), 0.42)
    mouth = simple_material("Mouth | warm plum", (0.25, 0.10, 0.21), 0.34)
    parts = []
    for side in (-1, 1):
        x = side * 0.285
        eye_obj = uv_sphere("Eye.L" if side < 0 else "Eye.R", (x, -0.76, 0.63), (0.078, 0.045, 0.105), eye)
        eye_obj.shape_key_add(name="Basis")
        for name in ("blink_l", "blink_r", "sleepy"):
            key = eye_obj.shape_key_add(name=name)
            for vertex in key.data:
                vertex.co.z = 0.08
            driver = key.driver_add("value").driver
            blink = driver.variables.new()
            blink.name = "blink"
            blink.type = "SINGLE_PROP"
            blink.targets[0].id = body
            blink.targets[0].data_path = f'data.shape_keys.key_blocks["{name}"].value'
            driver.expression = "min(blink, 1.0)" if name == ("blink_l" if side < 0 else "blink_r") else "0.0"
            if name == "sleepy":
                driver.expression = "min(blink, 0.7)"
        parts.append(eye_obj)
        parts.append(uv_sphere("Eye glint", (x - 0.023, -0.802, 0.675), (0.022, 0.013, 0.027), glint, 16, 12))
        parts.append(uv_sphere("Cheek", (side * 0.49, -0.72, 0.43), (0.105, 0.027, 0.055), blush))
    smile = uv_sphere("Mouth | tiny smile", (0, -0.86, 0.40), (0.065, 0.018, 0.024), mouth, 20, 12)
    parts.append(smile)
    for obj in parts:
        obj.parent = body
        obj["anchor"] = "face"
    return parts


def create_feet(material, parent):
    feet = []
    for side in (-1, 1):
        foot = uv_sphere("Foot.L" if side < 0 else "Foot.R", (side * 0.35, -0.06, -1.49), (0.23, 0.28, 0.15), material)
        foot.parent = parent
        feet.append(foot)
    return feet


def make_rig(body, feet):
    arm = bpy.data.armatures.new("Companion controls")
    rig = bpy.data.objects.new("Companion | minimal rig", arm)
    bpy.context.collection.objects.link(rig)
    bpy.context.view_layer.objects.active = rig
    rig.select_set(True)
    bpy.ops.object.mode_set(mode="EDIT")
    root = arm.edit_bones.new("root")
    root.head, root.tail = (0, 0, -1.55), (0, 0, -1.0)
    torso = arm.edit_bones.new("body_squash")
    torso.head, torso.tail, torso.parent = (0, 0, -1.0), (0, 0, 1.3), root
    anchors = arm.edit_bones.new("crown_anchor")
    anchors.head, anchors.tail, anchors.parent = (0, 0, 1.35), (0, 0, 1.7), torso
    for side, label in ((-1, "foot.L"), (1, "foot.R")):
        footbone = arm.edit_bones.new(label)
        footbone.head, footbone.tail, footbone.parent = (side * 0.35, 0, -1.45), (side * 0.35, 0, -1.15), root
    bpy.ops.object.mode_set(mode="OBJECT")
    body.parent = rig
    body.parent_type = "ARMATURE"
    body["anchors"] = "crown_anchor, glasses, headwear, outfit, back, foot.L, foot.R"
    torso_group = body.vertex_groups.new(name="body_squash")
    torso_group.add(list(range(len(body.data.vertices))), 1.0, "REPLACE")
    modifier = body.modifiers.new("Companion rig", "ARMATURE")
    modifier.object = rig
    for foot in feet:
        foot.parent = rig
        foot.parent_type = "OBJECT"
        group = foot.vertex_groups.new(name="foot.L" if foot.name.endswith(".L") else "foot.R")
        group.add(list(range(len(foot.data.vertices))), 1.0, "REPLACE")
        modifier = foot.modifiers.new("Companion rig", "ARMATURE")
        modifier.object = rig
    rig["anchor_glasses"] = (0.0, -0.76, 0.63)
    rig["anchor_headwear"] = (0.0, 0.0, 1.62)
    rig["anchor_outfit"] = (0.0, 0.0, -0.42)
    rig["anchor_back"] = (0.0, 0.75, -0.2)
    rig["anchor_foot_left"] = (-0.35, 0.0, -1.48)
    rig["anchor_foot_right"] = (0.35, 0.0, -1.48)
    for name, location in (
        ("Anchor | crown", (0, 0, 1.62)),
        ("Anchor | glasses", (0, -0.76, 0.63)),
        ("Anchor | headwear", (0, 0, 1.62)),
        ("Anchor | outfit", (0, 0, -0.42)),
        ("Anchor | back", (0, 0.75, -0.2)),
        ("Anchor | foot left", (-0.35, 0, -1.48)),
        ("Anchor | foot right", (0.35, 0, -1.48)),
    ):
        anchor = bpy.data.objects.new(name, None)
        anchor.empty_display_type = "PLAIN_AXES"
        anchor.empty_display_size = 0.1
        bpy.context.collection.objects.link(anchor)
        anchor.location = location
        anchor.parent = rig
    return rig


def accessory_parent(obj, rig, bone="body_squash"):
    obj.parent = rig
    obj.parent_type = "OBJECT"


def add_wardrobe(rig, pearl):
    gold = simple_material("Warm champagne metal", (0.88, 0.62, 0.37), 0.24, 0.48)
    rain = simple_material("Raincoat | soft butter", (0.94, 0.70, 0.42), 0.42)
    lenses = simple_material("Rose glass", (0.72, 0.51, 0.73), 0.25, 0.14)
    for side in (-1, 1):
        bpy.ops.mesh.primitive_torus_add(major_radius=0.19, minor_radius=0.018, major_segments=32, minor_segments=8, location=(side * 0.285, -0.91, 0.63), rotation=(math.pi / 2, 0, 0))
        ring = bpy.context.object
        ring.name = "Round glasses | left" if side < 0 else "Round glasses | right"
        ring.data.materials.append(gold)
        accessory_parent(ring, rig, "body_squash")
        lens = uv_sphere("Glasses lens", (side * 0.285, -0.88, 0.63), (0.17, 0.01, 0.17), lenses)
        accessory_parent(lens, rig)
    bridge = uv_sphere("Glasses bridge", (0, -0.91, 0.63), (0.09, 0.018, 0.018), gold)
    accessory_parent(bridge, rig)
    star_verts = []
    for index in range(10):
        angle = math.pi / 2 + index * math.pi / 5
        radius = 0.13 if index % 2 == 0 else 0.06
        star_verts.append((0.50 + radius * math.cos(angle), -0.56, 1.16 + radius * math.sin(angle)))
    star_mesh = bpy.data.meshes.new("Five-point star clip")
    star_mesh.from_pydata(star_verts, [], [tuple(range(10))])
    star_mesh.materials.append(gold)
    star = bpy.data.objects.new("Star clip | five point", star_mesh)
    bpy.context.collection.objects.link(star)
    solidify = star.modifiers.new("Star thickness", "SOLIDIFY")
    solidify.thickness = 0.025
    bevel = star.modifiers.new("Soft star edge", "BEVEL")
    bevel.width = 0.012
    bevel.segments = 2
    accessory_parent(star, rig)
    coat = uv_sphere("Raincoat | fitted shell", (0, 0, -0.30), (1.08, 1.08, 1.42), rain, 32, 20)
    coat.name = "Raincoat | fitted lower-body shell"
    accessory_parent(coat, rig)
    coat["wardrobe_slot"] = "outfit"
    coat["shape_compatibility"] = "idle_puff, squash, stretch, tilt_l, tilt_r, listening"
    return [coat, star, bridge]


def add_camera(name, location, target=(0, 0, 0)):
    data = bpy.data.cameras.new(name)
    camera = bpy.data.objects.new(name, data)
    bpy.context.collection.objects.link(camera)
    camera.location = location
    camera.rotation_euler = (Vector(target) - camera.location).to_track_quat("-Z", "Y").to_euler()
    data.type = "ORTHO"
    data.ortho_scale = 4.5
    bpy.context.scene.camera = camera
    return camera


def setup_scene():
    scene = bpy.context.scene
    scene.render.engine = "CYCLES"
    scene.cycles.samples = SAMPLES
    scene.render.resolution_x = WIDTH
    scene.render.resolution_y = HEIGHT
    scene.render.resolution_percentage = 100
    scene.render.image_settings.file_format = "PNG"
    scene.render.film_transparent = False
    scene.world.color = (0.48, 0.48, 0.48)
    scene.view_settings.view_transform = "Standard"
    scene.view_settings.look = "Medium High Contrast"
    scene.render.image_settings.color_mode = "RGBA"
    scene.render.resolution_percentage = 100
    scene.render.filepath = str(PREVIEWS / "neutral.png")
    scene.world.use_nodes = True
    scene.world.node_tree.nodes["Background"].inputs["Color"].default_value = (0.36, 0.31, 0.39, 1)
    scene.world.node_tree.nodes["Background"].inputs["Strength"].default_value = 0.48
    for loc, power, size in (((-3.8, -4.0, 5.2), 260, 4.0), ((3.5, -2.2, 2.0), 150, 3.0), ((0.0, 3.0, 4.5), 210, 3.0)):
        bpy.ops.object.light_add(type="AREA", location=loc)
        light = bpy.context.object
        light.data.energy = power
        light.data.shape = "DISK"
        light.data.size = size
        light.rotation_euler = (Vector((0, 0, 0)) - light.location).to_track_quat("-Z", "Y").to_euler()
    bpy.ops.mesh.primitive_plane_add(size=200, location=(0, 0, -1.72))
    floor = bpy.context.object
    floor.name = "Studio floor"
    floor.data.materials.append(simple_material("Backdrop | mauve mist", (0.34, 0.27, 0.36), 0.8))


def render_state(body, name, key=None, wardrobe=False, view=(0, -7.5, 2.1), target=(0, 0, 0)):
    scene = bpy.context.scene
    for item in bpy.data.objects:
        if item.name.startswith(("Round glasses", "Glasses lens", "Glasses bridge", "Star clip", "Raincoat")):
            item.hide_render = not wardrobe
    for block in body.data.shape_keys.key_blocks:
        block.value = 0
    if key:
        body.data.shape_keys.key_blocks[key].value = 0.42 if key in ("sleepy", "listening") else 0.7
    camera = add_camera("Preview camera", view, target)
    scene.render.filepath = str(PREVIEWS / f"{name}.png")
    bpy.ops.render.render(write_still=True)
    bpy.data.objects.remove(camera, do_unlink=True)


def render_turnaround(body):
    views = {
        "front": ((0, -7.5, 0.0), (0, 0, 0)),
        "side": ((7.5, 0, 0.0), (0, 0, 0)),
        "three-quarter": ((-5.3, -5.3, 0.0), (0, 0, 0)),
        "back": ((0, 7.5, 0.0), (0, 0, 0)),
    }
    for name, (view, target) in views.items():
        render_state(body, name, view=view, target=target)


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    PREVIEWS.mkdir(parents=True, exist_ok=True)
    SHEETS.mkdir(parents=True, exist_ok=True)
    clear_scene()
    setup_scene()
    pearl = pearl_material()
    body = create_body(pearl)
    create_face(body)
    feet = create_feet(pearl, body)
    rig = make_rig(body, feet)
    add_wardrobe(rig, pearl)
    render_turnaround(body)
    for state, key, dressed in (
        ("neutral", None, False),
        ("listening", "listening", False),
        ("happy", "happy", False),
        ("sleepy", "sleepy", False),
        ("dressed", None, True),
    ):
        render_state(body, state, key, dressed)
    bpy.context.scene.render.filepath = str(PREVIEWS / "turntable.png")
    render_state(body, "turntable", view=(-5.4, -6.2, 2.4))
    bpy.ops.wm.save_as_mainfile(filepath=str(OUT / "companion.blend"))
    glb = OUT / "companion.glb"
    bpy.ops.object.select_all(action="DESELECT")
    for obj in bpy.context.scene.objects:
        if obj.type not in ("CAMERA", "LIGHT") and obj.name != "Studio floor":
            obj.select_set(True)
    bpy.context.view_layer.objects.active = rig
    bpy.ops.export_scene.gltf(filepath=str(glb), export_format="GLB", export_morph=True, export_skins=True, export_animations=True, use_selection=True)
    sheet = SHEETS / "companion-v1-turnaround.svg"
    images = "".join(f'<figure><img src="../../tools/character/previews/{name}.png"><figcaption>{label}</figcaption></figure>' for name, label in (
        ("front", "Front"), ("side", "Side"), ("three-quarter", "Three-quarter"), ("back", "Back")
    ))
    sheet.write_text(f'''<svg xmlns="http://www.w3.org/2000/svg" width="1200" height="400" viewBox="0 0 1200 400"><foreignObject width="1200" height="400"><html xmlns="http://www.w3.org/1999/xhtml"><head><style>body{{margin:0;background:#f7edf7;color:#423347;font:16px Arial}}main{{display:flex;gap:12px;padding:18px}}figure{{margin:0;width:280px;text-align:center}}img{{width:280px;height:280px;object-fit:contain}}figcaption{{font-weight:bold}}small{{display:block;font-weight:normal;margin-top:5px}}</style></head><body><main>{images}</main></body></html></foreignObject><text x="40" y="382" fill="#59465a" font-size="13">Face position: eyes z=0.63 · mouth z=0.40 · integrated feet z=−1.49. Eyes and smile sit high on the face; feet are shallow lobes.</text></svg>''')


if __name__ == "__main__":
    main()
