"""Shared Blender kit for OOTD: scene, materials, modelling helpers, layer renderer.

World: Z up, camera looks along +Y from the front (-Y). Canvas is 3 wide x 4 tall world units,
centred on (0, 0, 2). Pim stands on z=0.12.
"""
import math
import os
import bpy
import bmesh
from mathutils import Vector, Matrix

CANVAS_W, CANVAS_H = 3.0, 4.0
CENTER = Vector((0.0, 0.0, 2.0))

# ----------------------------------------------------------------------------- scene


def reset():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    for c in list(bpy.data.collections):
        bpy.data.collections.remove(c)


def setup_scene(px_w=960, px_h=1280, samples=48):
    sc = bpy.context.scene
    sc.render.engine = "CYCLES"
    prefs = bpy.context.preferences.addons["cycles"].preferences
    try:
        if os.environ.get("OOTD_CPU") == "1":
            raise RuntimeError("cpu")
        prefs.compute_device_type = "METAL"
        prefs.get_devices()
        for d in prefs.devices:
            d.use = True
        sc.cycles.device = "GPU"
    except Exception:
        sc.cycles.device = "CPU"
    sc.cycles.samples = samples
    sc.cycles.use_denoising = True
    sc.cycles.max_bounces = 6
    sc.render.film_transparent = True
    sc.render.resolution_x = px_w
    sc.render.resolution_y = px_h
    sc.render.resolution_percentage = 100
    sc.render.image_settings.file_format = "PNG"
    sc.render.image_settings.color_mode = "RGBA"
    sc.render.image_settings.color_depth = "8"
    sc.view_settings.view_transform = "Standard"
    sc.view_settings.look = "None"
    sc.view_settings.exposure = 0.0
    sc.display_settings.display_device = "sRGB"
    sc.render.filter_size = 1.0

    cam_data = bpy.data.cameras.new("cam")
    cam_data.type = "ORTHO"
    cam_data.ortho_scale = CANVAS_H
    cam_data.sensor_fit = "VERTICAL"
    cam = bpy.data.objects.new("cam", cam_data)
    bpy.context.collection.objects.link(cam)
    cam.location = (0, -12, CENTER.z + 1.12)
    cam.rotation_euler = (CENTER - cam.location).to_track_quat("-Z", "Y").to_euler()
    sc.camera = cam

    # soft studio: big key upper left, gentle fill right, low bounce from the floor, even sky
    world = bpy.data.worlds.new("w")
    sc.world = world
    world.use_nodes = True
    bg = world.node_tree.nodes["Background"]
    bg.inputs[0].default_value = (1, 1, 1, 1)
    bg.inputs[1].default_value = 0.115
    def area(name, loc, size, energy, target=(0, 0, 2.0)):
        d = bpy.data.lights.new(name, "AREA")
        d.energy = energy
        d.size = size
        d.shape = "DISK"
        o = bpy.data.objects.new(name, d)
        bpy.context.collection.objects.link(o)
        o.location = loc
        direction = Vector(target) - Vector(loc)
        o.rotation_euler = direction.to_track_quat("-Z", "Y").to_euler()
        return o
    area("key", (-4.5, -6.0, 6.5), 4.7, 365)
    area("fill", (5.0, -5.0, 3.0), 4.8, 110)
    area("under", (0.0, -4.0, -1.0), 4.0, 55)
    area("rim", (3.4, 2, 5), 3.0, 285)
    area("strip", (-3, 1, 3.6), 2.4, 78)
    return sc


# ----------------------------------------------------------------------------- materials


def _principled(nt):
    for n in nt.nodes:
        if n.type == "BSDF_PRINCIPLED":
            return n
    return nt.nodes.new("ShaderNodeBsdfPrincipled")


def _set(node, name, value):
    if name in node.inputs:
        node.inputs[name].default_value = value


def material(name, kind="clay", color=(0.75, 0.75, 0.75, 1)):
    """kind: clay, fuzz, felt, vinyl, gloss, jelly, dark, flat.
    Albedo stays near white so the app can tint it by multiplication."""
    m = bpy.data.materials.new(name)
    m.use_nodes = True
    nt = m.node_tree
    p = _principled(nt)
    _set(p, "Base Color", color)
    tex = nt.nodes.new("ShaderNodeTexCoord")
    bump = nt.nodes.new("ShaderNodeBump")
    noise = nt.nodes.new("ShaderNodeTexNoise")
    nt.links.new(tex.outputs["Object"], noise.inputs["Vector"])
    nt.links.new(noise.outputs["Fac"], bump.inputs["Height"])
    nt.links.new(bump.outputs["Normal"], p.inputs["Normal"])
    if kind == "clay":
        _set(p, "Roughness", 0.62)
        _set(p, "Subsurface Weight", 0.085)
        _set(p, "Subsurface Radius", (0.2, 0.1, 0.08))
        _set(p, "Specular IOR Level", 0.35)
        noise.inputs["Scale"].default_value = 90
        noise.inputs["Detail"].default_value = 6
        bump.inputs["Strength"].default_value = 0.04
    elif kind == "fuzz":
        _set(p, "Roughness", 0.95)
        _set(p, "Sheen Weight", 1.0)
        _set(p, "Sheen Roughness", 0.35)
        _set(p, "Specular IOR Level", 0.1)
        noise.inputs["Scale"].default_value = 88
        noise.inputs["Detail"].default_value = 3
        noise.inputs["Roughness"].default_value = 0.8
        bump.inputs["Strength"].default_value = 0.7
        bump.inputs["Distance"].default_value = 0.02
    elif kind == "felt":
        _set(p, "Roughness", 0.9)
        _set(p, "Sheen Weight", 0.6)
        noise.inputs["Scale"].default_value = 128
        noise.inputs["Detail"].default_value = 5
        bump.inputs["Strength"].default_value = 0.45
    elif kind == "vinyl":
        _set(p, "Roughness", 0.32)
        _set(p, "Specular IOR Level", 0.6)
        _set(p, "Coat Weight", 0.35)
        _set(p, "Coat Roughness", 0.15)
        noise.inputs["Scale"].default_value = 60
        bump.inputs["Strength"].default_value = 0.02
    elif kind == "gloss":
        _set(p, "Roughness", 0.14)
        _set(p, "Coat Weight", 0.8)
        _set(p, "Coat Roughness", 0.05)
        bump.inputs["Strength"].default_value = 0.0
    elif kind == "jelly":
        _set(p, "Roughness", 0.1)
        _set(p, "Transmission Weight", 0.55)
        _set(p, "Coat Weight", 0.5)
        bump.inputs["Strength"].default_value = 0.0
    elif kind == "dark":
        _set(p, "Base Color", (0.008, 0.005, 0.009, 1))
        _set(p, "Roughness", 0.18)
        _set(p, "Coat Weight", 1.0)
        _set(p, "Coat Roughness", 0.02)
        bump.inputs["Strength"].default_value = 0.0
    return m


def flat_material(name, rgb, roughness=0.5):
    m = bpy.data.materials.new(name)
    m.use_nodes = True
    p = _principled(m.node_tree)
    _set(p, "Base Color", (*rgb, 1))
    _set(p, "Roughness", roughness)
    return m


# ----------------------------------------------------------------------------- modelling


def _link(o):
    bpy.context.collection.objects.link(o)
    return o


def _finish(o, mat, smooth=True, subsurf=0, bevel=0.0):
    if mat is not None:
        o.data.materials.append(mat)
    if smooth:
        for poly in o.data.polygons:
            poly.use_smooth = True
    if subsurf:
        mod = o.modifiers.new("sub", "SUBSURF")
        mod.levels = subsurf
        mod.render_levels = subsurf
    return o


def mesh_from(name, verts, faces, mat=None, smooth=True, subsurf=0):
    me = bpy.data.meshes.new(name)
    me.from_pydata(verts, [], faces)
    me.update()
    o = bpy.data.objects.new(name, me)
    _link(o)
    return _finish(o, mat, smooth, subsurf)


def ellipsoid(name, center, radii, mat=None, rot=(0, 0, 0), seg=64, rings=32):
    bpy.ops.mesh.primitive_uv_sphere_add(segments=seg, ring_count=rings, radius=1.0, location=center)
    o = bpy.context.active_object
    o.name = name
    o.scale = radii
    o.rotation_euler = rot
    bpy.ops.object.transform_apply(location=False, rotation=False, scale=True)
    return _finish(o, mat)


def torus(name, center, major, minor, mat=None, rot=(math.radians(90), 0, 0), seg=64, minseg=16, scale=(1, 1, 1)):
    bpy.ops.mesh.primitive_torus_add(
        major_segments=seg, minor_segments=minseg, major_radius=major, minor_radius=minor, location=center
    )
    o = bpy.context.active_object
    o.name = name
    o.rotation_euler = rot
    o.scale = scale
    bpy.ops.object.transform_apply(location=False, rotation=True, scale=True)
    return _finish(o, mat)


def box(name, center, size, mat=None, rot=(0, 0, 0), bevel=0.03, subsurf=0):
    bpy.ops.mesh.primitive_cube_add(size=1, location=center)
    o = bpy.context.active_object
    o.name = name
    o.scale = size
    o.rotation_euler = rot
    bpy.ops.object.transform_apply(location=False, rotation=True, scale=True)
    if bevel:
        mod = o.modifiers.new("bev", "BEVEL")
        mod.width = bevel
        mod.segments = 5
        mod.limit_method = "NONE"
    return _finish(o, mat, subsurf=subsurf)


def tube(name, p0, p1, r0, r1=None, mat=None, caps=True, seg=32):
    """Tapered capsule between two points."""
    r1 = r0 if r1 is None else r1
    p0, p1 = Vector(p0), Vector(p1)
    d = p1 - p0
    L = d.length
    me = bpy.data.meshes.new(name)
    bm = bmesh.new()
    steps = 14
    rings = []
    # profile with hemispherical caps
    prof = []
    if caps:
        for i in range(6):
            a = math.pi / 2 * (i / 6.0)
            prof.append((-r0 * math.sin(a) * 1.0, r0 * math.cos(a)))
        prof = [(-(r0) * math.sin(math.pi / 2 * (1 - i / 6.0)) * 1.0, r0 * math.cos(math.pi / 2 * (1 - i / 6.0))) for i in range(6)]
    for i in range(steps + 1):
        t = i / steps
        prof.append((t * L, r0 + (r1 - r0) * t))
    if caps:
        for i in range(1, 7):
            a = math.pi / 2 * (i / 6.0)
            prof.append((L + r1 * math.sin(a), r1 * math.cos(a)))
    prof = [(z, max(r, 1e-4)) for z, r in prof]
    for z, r in prof:
        ring = [bm.verts.new((r * math.cos(2 * math.pi * k / seg), r * math.sin(2 * math.pi * k / seg), z)) for k in range(seg)]
        rings.append(ring)
    for a, b in zip(rings[:-1], rings[1:]):
        for k in range(seg):
            bm.faces.new((a[k], a[(k + 1) % seg], b[(k + 1) % seg], b[k]))
    bm.to_mesh(me)
    bm.free()
    o = bpy.data.objects.new(name, me)
    _link(o)
    up = Vector((0, 0, 1))
    q = up.rotation_difference(d.normalized()) if L > 1e-6 else Matrix.Identity(3).to_quaternion()
    o.rotation_mode = "QUATERNION"
    o.rotation_quaternion = q
    o.location = p0
    return _finish(o, mat)


def lathe(name, profile, a=(0, 0, 0), b=(0, 0, 1), ratio=1.0, mat=None, seg=96, fn=None,
          closed_top=False, closed_bottom=False, thickness=0.0, subsurf=0, side=(1, 0, 0), sy=None):
    """Revolve profile [(t, r)] (t in 0..1 along a->b, r radius) around axis a->b.
    ratio scales the front/back (local y) radius vs the sideways (local x) radius.
    fn(angle, t) -> radius multiplier adds pleats, bumps and so on."""
    a, b = Vector(a), Vector(b)
    axis = b - a
    L = axis.length
    w = axis.normalized()
    u = (Vector(side) - w * Vector(side).dot(w)).normalized()
    v = w.cross(u)  # local front/back; for a vertical axis and side=+X this is +Y (back)
    me = bpy.data.meshes.new(name)
    bm = bmesh.new()
    rings = []
    for t, r in profile:
        ring = []
        for k in range(seg):
            ang = 2 * math.pi * k / seg
            m = fn(ang, t) if fn else 1.0
            p = a + w * (t * L) + u * (r * m * math.cos(ang)) + v * (r * m * ratio * math.sin(ang))
            ring.append(bm.verts.new(p))
        rings.append(ring)
    for r0_, r1_ in zip(rings[:-1], rings[1:]):
        for k in range(seg):
            bm.faces.new((r0_[k], r0_[(k + 1) % seg], r1_[(k + 1) % seg], r1_[k]))
    if closed_bottom:
        bm.faces.new(list(reversed(rings[0])))
    if closed_top:
        bm.faces.new(rings[-1])
    bm.normal_update()
    bm.to_mesh(me)
    bm.free()
    o = bpy.data.objects.new(name, me)
    _link(o)
    if thickness:
        mod = o.modifiers.new("solid", "SOLIDIFY")
        mod.thickness = thickness
        mod.offset = 1
    _finish(o, mat, subsurf=subsurf)
    return o


def fix_normals(o):
    bpy.context.view_layer.objects.active = o
    bpy.ops.object.mode_set(mode="EDIT")
    bpy.ops.mesh.select_all(action="SELECT")
    bpy.ops.mesh.normals_make_consistent(inside=False)
    bpy.ops.object.mode_set(mode="OBJECT")


def disc(name, center, radius, mat, rot=(math.radians(90), 0, 0), scale=(1, 1, 1)):
    bpy.ops.mesh.primitive_circle_add(vertices=48, radius=radius, fill_type="NGON", location=center)
    o = bpy.context.active_object
    o.name = name
    o.rotation_euler = rot
    o.scale = scale
    bpy.ops.object.transform_apply(location=False, rotation=True, scale=True)
    return _finish(o, mat)


def curve_tube(name, points, radius, mat=None, cyclic=False, res=12, taper=None):
    """Bevelled poly/bezier curve through points (use for brows, mouths, straps, drawstrings)."""
    cu = bpy.data.curves.new(name, "CURVE")
    cu.dimensions = "3D"
    cu.resolution_u = res
    cu.bevel_depth = radius
    cu.bevel_resolution = 6
    cu.use_fill_caps = True
    sp = cu.splines.new("BEZIER")
    sp.bezier_points.add(len(points) - 1)
    for i, (bp, p) in enumerate(zip(sp.bezier_points, points)):
        if taper is not None:
            bp.radius = taper[i]
        bp.co = p
        bp.handle_left_type = bp.handle_right_type = "AUTO"
    sp.use_cyclic_u = cyclic
    o = bpy.data.objects.new(name, cu)
    _link(o)
    if mat:
        o.data.materials.append(mat)
    return o


# ----------------------------------------------------------------------------- hair fuzz


FUZZ_ON = os.environ.get("OOTD_FUZZ", "1") == "1"


def fuzz_hair(obj, mat, count=2500, children=40, length=0.05, radius=0.0042, rand=0.5):
    """Add short hair strands to a surface so knit and fur get a fuzzy silhouette."""
    if not FUZZ_ON:
        return None
    bpy.context.view_layer.objects.active = obj
    obj.select_set(True)
    obj.modifiers.new("fuzz", "PARTICLE_SYSTEM")
    ps = obj.particle_systems[-1]
    s = ps.settings
    s.type = "HAIR"
    s.count = count
    s.hair_length = length
    s.child_type = "INTERPOLATED"
    s.child_percent = children
    s.rendered_child_count = children
    s.child_radius = 0.06
    s.roughness_1 = 0.018
    s.roughness_1_size = 0.4
    s.roughness_2 = 0.008
    s.roughness_2_size = 3.0
    s.radius_scale = radius
    s.root_radius = 1.0
    s.tip_radius = 0.35
    s.render_step = 2
    s.display_step = 1
    s.use_hair_bspline = True
    s.material_slot = obj.data.materials[0].name if obj.data.materials else ""
    obj.select_set(False)
    return ps


def fuzz_auto(objs, density=2400, length=0.02, children=25, radius=0.0035):
    """Strand fuzz sized by surface area so every knit piece of an item matches."""
    for o in objs:
        if o.type != "MESH" or not o.data.materials:
            continue
        area = sum(p.area for p in o.data.polygons)
        n = int(max(200, area * density))
        fuzz_hair(o, o.data.materials[0], count=n, children=children, length=length, radius=radius)


# ----------------------------------------------------------------------------- render


def show(objs, hide):
    for o in objs:
        o.hide_render = hide
        o.hide_viewport = hide


def set_holdout(objs, on=True):
    for o in objs:
        o.is_holdout = on
        o.hide_render = False


def render_png(path):
    sc = bpy.context.scene
    sc.render.filepath = path
    bpy.ops.render.render(write_still=True)


def render_layer(path, visible, holdouts=(), shadows=()):
    """Render only `visible` objects; `holdouts` occlude and shadow but are cut out of the image."""
    all_objs = [o for o in bpy.context.scene.objects if o.type in {"MESH", "CURVE"}]
    keep = set(visible) | set(holdouts) | set(shadows)
    for o in all_objs:
        o.is_holdout = False
        o.hide_render = o not in keep
        o.visible_camera = o not in shadows
    for o in holdouts:
        o.is_holdout = True
    render_png(path)
    for o in all_objs:
        o.is_holdout = False
        o.hide_render = False


def loft(name, rows, mat, seg=72, ribs=0, depth=0.0):
    """Smooth sculpture through elliptical sections (z, x, y, half width, half depth)."""
    verts, faces = [], []
    for i, (z, x, y, w, d) in enumerate(rows):
        for j in range(seg):
            a = math.tau * j / seg
            k = 1 + depth * math.cos(a * ribs)
            verts.append((x + w * k * math.cos(a), y + d * k * math.sin(a), z))
            if i:
                b = i * seg + j
                c = i * seg + (j + 1) % seg
                faces.append((b - seg, c - seg, c, b))
    if seg <= 128:
        faces += [tuple(reversed(range(seg))), tuple(range(len(verts) - seg, len(verts)))]
    if rows[0][0] > rows[-1][0]:
        faces = [tuple(reversed(f)) for f in faces]
    return mesh_from(name, verts, faces, mat, subsurf=2)
