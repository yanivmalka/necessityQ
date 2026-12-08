"""
The voice assistant's 3D shopping cart, modelled and rendered in Blender.

A wire shopping cart on four wheels, holding groceries that rise above its rim (a baguette, a bottle, a milk carton, apples and
bananas), each with a darker outline so it stands apart. It sways and bobs in a seamless loop; the app plays the frames over and over, faster while the assistant
thinks, and swells them with the voice it hears (`VoiceCart` in the app).

The cart takes the app's theme colour; the groceries keep their own (yellow bananas, red apples, a golden baguette,
a white carton with a blue band, a green bottle with a label and a red cap). Every frame is rendered twice, each
time showing one part only (the other held out, so where one hides the other it is left empty):
    cart_0001.png  the cart in grey: the app colours it from the theme (primary), light and dark
    food_0001.png  the groceries in colour, drawn over the cart as they are
tools/blender/cart_frames.py makes them into the app's images.

Run (Blender 4.2 or later, or the `bpy` Python module: pip install bpy):

    blender -b -P tools/blender/voice_cart.py      # or: python tools/blender/voice_cart.py
    python3 tools/blender/cart_frames.py             # into app/src/main/res/drawable-nodpi/voice_cart_*.webp

Writes tools/blender/voice_cart.blend (to open and change in Blender) and the grey layers to tools/blender/out/.
"""
import math
import os
import sys

import bpy
import bmesh

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "out")
FRAMES = 28          # one loop
SIZE = 1024          # pixels; shown at up to 360dp, about 1000 pixels on a phone
SAMPLES = 40

bpy.ops.wm.read_factory_settings(use_empty=True)
scene = bpy.context.scene
scene.render.engine = "CYCLES"
scene.cycles.device = "CPU"
scene.cycles.samples = SAMPLES
scene.cycles.use_denoising = True
scene.render.film_transparent = True
scene.render.resolution_x = SIZE
scene.render.resolution_y = SIZE
scene.render.image_settings.file_format = "PNG"
scene.render.image_settings.color_mode = "RGBA"
scene.render.image_settings.color_depth = "16"
# plain values: the grey is a shading amount for the app to colour, not a picture to tone-map
scene.view_settings.view_transform = "Standard"
scene.frame_start = 1
scene.frame_end = FRAMES

world = bpy.data.worlds.new("World")
scene.world = world
world.use_nodes = True
world.node_tree.nodes["Background"].inputs["Color"].default_value = (1, 1, 1, 1)
world.node_tree.nodes["Background"].inputs["Strength"].default_value = 0.42


def hex_rgba(h):
    h = h.lstrip("#")
    srgb = [int(h[i:i + 2], 16) / 255 for i in (0, 2, 4)]
    return (*[c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4 for c in srgb], 1.0)


def grey(name, roughness, edge, color="#D9D9D9"):
    """[color] (light grey for the cart, whose colour the app gives) that darkens toward the outline ([edge]: how
    dark the rim gets), so each item stands apart from the one behind it."""
    m = bpy.data.materials.new(name)
    m.use_nodes = True
    nt = m.node_tree
    p = nt.nodes["Principled BSDF"]
    p.inputs["Roughness"].default_value = roughness
    weight = nt.nodes.new("ShaderNodeLayerWeight")
    weight.inputs["Blend"].default_value = 0.5
    ramp = nt.nodes.new("ShaderNodeValToRGB")
    ramp.color_ramp.elements[0].position = 0.55
    c = hex_rgba(color)
    ramp.color_ramp.elements[0].color = c
    ramp.color_ramp.elements[1].position = 0.95
    ramp.color_ramp.elements[1].color = (c[0] * edge, c[1] * edge, c[2] * edge, 1)
    nt.links.new(weight.outputs["Facing"], ramp.inputs["Fac"])
    nt.links.new(ramp.outputs["Color"], p.inputs["Base Color"])
    return m


METAL = grey("Cart", 0.3, 0.5)

# the groceries in their own colours, as in a shop
COLORS = {
    "crust": "#D08A3C",     # baguette
    "banana": "#F4C430", "banana_tip": "#6B4A1E",
    "apple": "#C62828", "stem": "#5D4037", "leaf": "#43A047",
    "carton": "#F7F7F2", "milk_blue": "#1E63C4",
    "bottle": "#2E8B57", "label": "#FFF3D6", "cap": "#D32F2F",
}
_food_materials = {}


def food_material(key):
    if key not in _food_materials:
        _food_materials[key] = grey(key, 0.45, 0.35, COLORS[key])
    return _food_materials[key]


# the two layers: the cart (grey, coloured by the app) and the groceries (in colour)
LAYERS = {"cart": [], "food": []}


def put(obj, layer, material):
    if layer != "cart":
        material, layer = food_material(layer), "food"
    obj.data.materials.clear()
    obj.data.materials.append(material)
    LAYERS[layer].append(obj)
    obj.parent = root
    return obj


def smooth(obj):
    for poly in obj.data.polygons:
        poly.use_smooth = True


def tube(name, points, radius, layer="cart", closed=False):
    """A round bar along [points]."""
    curve = bpy.data.curves.new(name, "CURVE")
    curve.dimensions = "3D"
    curve.bevel_depth = radius
    curve.bevel_resolution = 4
    spline = curve.splines.new("POLY")
    spline.points.add(len(points) - 1)
    for p, (x, y, z) in zip(spline.points, points):
        p.co = (x, y, z, 1)
    spline.use_cyclic_u = closed
    obj = bpy.data.objects.new(name, curve)
    scene.collection.objects.link(obj)
    bpy.context.view_layer.objects.active = obj
    obj.select_set(True)
    bpy.ops.object.convert(target="MESH")
    obj.select_set(False)
    return put(obj, layer, METAL)


# ---------------------------------------------------------------- the cart
bpy.ops.object.empty_add(location=(0, 0, 0))
root = bpy.context.object
root.name = "Cart"

# the basket: an open box, wider at the top, made of wire (a grid of its faces' edges)
bottom = [(-0.55, -0.30, 0.55), (0.42, -0.30, 0.55), (0.42, 0.30, 0.55), (-0.55, 0.30, 0.55)]
top = [(-0.72, -0.40, 1.12), (0.62, -0.40, 1.12), (0.62, 0.40, 1.12), (-0.72, 0.40, 1.12)]
mesh = bpy.data.meshes.new("Basket")
bm = bmesh.new()
vb = [bm.verts.new(v) for v in bottom]
vt = [bm.verts.new(v) for v in top]
bm.faces.new(vb[::-1])
for i in range(4):
    j = (i + 1) % 4
    bm.faces.new((vb[i], vb[j], vt[j], vt[i]))
bmesh.ops.subdivide_edges(bm, edges=bm.edges[:], cuts=4, use_grid_fill=True)
bm.to_mesh(mesh)
bm.free()
basket = bpy.data.objects.new("Basket", mesh)
scene.collection.objects.link(basket)
wire = basket.modifiers.new("Wire", "WIREFRAME")
wire.thickness = 0.018
wire.use_even_offset = True
put(basket, "cart", METAL)
# a thick rim around the top, and the handle at the back
tube("Rim", top, 0.03, closed=True)
tube("HandleL", [(-0.72, -0.40, 1.12), (-0.92, -0.40, 1.28)], 0.026)
tube("HandleR", [(-0.72, 0.40, 1.12), (-0.92, 0.40, 1.28)], 0.026)
tube("Grip", [(-0.92, -0.46, 1.28), (-0.92, 0.46, 1.28)], 0.045)
# the frame under the basket, down to the wheels
base = [(-0.62, -0.27, 0.16), (0.48, -0.27, 0.16), (0.48, 0.27, 0.16), (-0.62, 0.27, 0.16)]
tube("Base", base, 0.026, closed=True)
for y in (-0.27, 0.27):
    tube(f"LegBack{y}", [(-0.62, y, 0.16), (-0.55, y * 1.1, 0.55)], 0.024)
    tube(f"LegFront{y}", [(0.48, y, 0.16), (0.42, y * 1.1, 0.55)], 0.024)
for i, (x, y) in enumerate([(-0.58, -0.27), (0.44, -0.27), (-0.58, 0.27), (0.44, 0.27)]):
    bpy.ops.mesh.primitive_cylinder_add(vertices=32, radius=0.085, depth=0.05, location=(x, y, 0.085), rotation=(math.pi / 2, 0, 0))
    w = bpy.context.object
    w.name = f"Wheel{i}"
    smooth(w)
    w.modifiers.new("Bevel", "BEVEL").width = 0.015
    put(w, "cart", METAL)

# ---------------------------------------------------------------- groceries
# few and large, each with a shape that says what it is, and warm and light ones side by side
FOOD_LIFT = []


def food(obj, layer, name, smooth_it=True):
    """[obj] as a grocery, in the colour named [layer] (a key of COLORS)."""
    obj.name = name
    if smooth_it:
        smooth(obj)
    put(obj, layer, None)
    FOOD_LIFT.append(obj)
    return obj


def lathe(name, profile, location, layer, tilt=(0, 0, 0)):
    """A round object turned from its outline: [profile] is (radius, height) pairs from the bottom up."""
    mesh = bpy.data.meshes.new(name)
    bm = bmesh.new()
    verts = [bm.verts.new((r, 0, z)) for r, z in profile]
    for a, b in zip(verts, verts[1:]):
        bm.edges.new((a, b))
    bm.to_mesh(mesh)
    bm.free()
    obj = bpy.data.objects.new(name, mesh)
    scene.collection.objects.link(obj)
    screw = obj.modifiers.new("Turn", "SCREW")
    screw.steps = 48
    screw.render_steps = 48
    screw.use_merge_vertices = True
    obj.location = location
    obj.rotation_euler = tilt
    return food(obj, layer, name)


# a bottle at the back: body, shoulder, neck and cap
lathe("Bottle", [(0.0, 0.0), (0.085, 0.0), (0.095, 0.02), (0.095, 0.26), (0.08, 0.31), (0.04, 0.37), (0.034, 0.45),
                 (0.042, 0.46), (0.042, 0.51), (0.0, 0.51)], (-0.46, 0.20, 0.86), "bottle", tilt=(0.06, -0.12, 0))

bottle = bpy.data.objects["Bottle"]
for name, radius, depth, z, color in (("BottleLabel", 0.099, 0.12, 0.13, "label"), ("BottleCap", 0.046, 0.06, 0.49, "cap")):
    bpy.ops.mesh.primitive_cylinder_add(vertices=48, radius=radius, depth=depth, location=(0, 0, 0))
    part = bpy.context.object
    food(part, color, name)
    part.parent = bottle
    part.location = (0, 0, z)
    FOOD_LIFT.remove(part)

# a milk carton with a gable top and its fin
mesh = bpy.data.meshes.new("Carton")
bm = bmesh.new()
w, d, h, roof = 0.11, 0.11, 0.34, 0.09
v = [bm.verts.new(c) for c in [(-w, -d, 0), (w, -d, 0), (w, d, 0), (-w, d, 0), (-w, -d, h), (w, -d, h), (w, d, h), (-w, d, h),
                               (-w, 0, h + roof), (w, 0, h + roof)]]
for f in [(0, 3, 2, 1), (0, 1, 5, 4), (2, 3, 7, 6), (1, 2, 6, 5), (3, 0, 4, 7), (4, 5, 9, 8), (6, 7, 8, 9), (4, 8, 7), (5, 6, 9)]:
    bm.faces.new([v[i] for i in f])
bm.to_mesh(mesh)
bm.free()
carton = bpy.data.objects.new("Carton", mesh)
scene.collection.objects.link(carton)
carton.location = (-0.12, 0.08, 0.84)
carton.rotation_euler = (0, 0.08, 0.35)
carton.modifiers.new("Bevel", "BEVEL").width = 0.008
food(carton, "carton", "Carton", smooth_it=False)
bpy.ops.mesh.primitive_cube_add(size=1, location=(0, 0, h + roof + 0.025))
fin = bpy.context.object
fin.scale = (2 * w, 0.012, 0.05)
fin.parent = None
food(fin, "milk_blue", "CartonFin", smooth_it=False)
fin.parent = carton
fin.matrix_parent_inverse.identity()
FOOD_LIFT.remove(fin)
# the carton's blue band
bpy.ops.mesh.primitive_cube_add(size=1, location=(0, 0, 0))
band = bpy.context.object
food(band, "milk_blue", "CartonBand", smooth_it=False)
band.parent = carton
band.location = (0, 0, 0.17)
band.scale = (2 * w + 0.006, 2 * d + 0.006, 0.1)
FOOD_LIFT.remove(band)

# a baguette standing up at the near left corner, leaning back toward the handle
bpy.ops.mesh.primitive_uv_sphere_add(segments=40, ring_count=24, radius=1, location=(-0.46, -0.20, 1.12))
baguette = food(bpy.context.object, "crust", "Baguette")
baguette.scale = (0.08, 0.085, 0.44)
baguette.rotation_euler = (0.18, -0.45, 0)

# a bunch of bananas lying on top at the far right, curved up like a smile and fanned from their stem
bpy.ops.object.empty_add(location=(0.30, 0.18, 1.12))
bunch = bpy.context.object
bunch.name = "Bananas"
bunch.parent = root
# turned so the curve faces the camera (the cart itself is turned about 38 degrees away)
bunch.rotation_euler = (0.0, 0.0, 0.62)
FOOD_LIFT.append(bunch)
for i, spread in enumerate((-0.38, 0.0, 0.38)):
    pts = []
    for k in range(11):
        t = k / 10
        x = -0.26 + 0.52 * t
        pts.append((x, 0.0, 0.26 * ((x + 0.26) / 0.52) ** 1.7, 0.45 + 0.75 * math.sin(math.pi * min(1, t * 1.15)) ** 0.5))
    curve = bpy.data.curves.new(f"Banana{i}", "CURVE")
    curve.dimensions = "3D"
    curve.bevel_depth = 0.055
    curve.bevel_resolution = 1
    curve.use_fill_caps = True
    sp = curve.splines.new("POLY")
    sp.points.add(len(pts) - 1)
    for pt, (x, y, z, r) in zip(sp.points, pts):
        pt.co = (x, y, z, 1)
        pt.radius = r
    obj = bpy.data.objects.new(f"Banana{i}", curve)
    scene.collection.objects.link(obj)
    bpy.context.view_layer.objects.active = obj
    obj.select_set(True)
    bpy.ops.object.convert(target="MESH")
    obj.select_set(False)
    smooth(obj)
    put(obj, "banana", None)
    obj.parent = bunch
    # fanned about the stem end, each a little lower than the one before
    obj.location = (0, 0.07 * (i - 1), 0.02 * (1 - abs(i - 1)))
    obj.rotation_euler = (0, spread * 0.45, 0)
    tip = pts[-1]
    bpy.ops.mesh.primitive_uv_sphere_add(segments=12, ring_count=6, radius=0.022, location=(0, 0, 0))
    end = bpy.context.object
    put(end, "banana_tip", None)
    end.parent = obj
    end.location = tip[:3]
bpy.ops.mesh.primitive_cylinder_add(vertices=12, radius=0.03, depth=0.09, location=(0, 0, 0), rotation=(0, math.pi / 2, 0))
stem = bpy.context.object
put(stem, "banana_tip", None)
stem.parent = bunch
stem.location = (-0.29, 0, 0.0)

# two apples, each with a stem and a leaf
for i, (x, y, z) in enumerate([(0.30, -0.20, 1.02), (0.12, -0.26, 0.98)]):
    bpy.ops.mesh.primitive_uv_sphere_add(segments=32, ring_count=16, radius=0.11, location=(x, y, z))
    apple = food(bpy.context.object, "apple", f"Apple{i}")
    apple.scale = (1, 1, 0.88)
    dent = apple.modifiers.new("Dimple", "SIMPLE_DEFORM")
    dent.deform_method = "TAPER"
    dent.factor = -0.25
    bpy.ops.mesh.primitive_cylinder_add(vertices=8, radius=0.008, depth=0.07, location=(x, y, z + 0.11), rotation=(0.3, 0, 0))
    food(bpy.context.object, "stem", f"AppleStem{i}", smooth_it=False)
    bpy.ops.mesh.primitive_uv_sphere_add(segments=16, ring_count=8, radius=1, location=(x + 0.04, y, z + 0.12))
    leaf = food(bpy.context.object, "leaf", f"AppleLeaf{i}")
    leaf.scale = (0.055, 0.025, 0.008)
    leaf.rotation_euler = (0, -0.5, 0.4)


# ---------------------------------------------------------------- motion: a sway and a bob, one loop
def drive(obj, path, index, expression):
    fc = obj.driver_add(path, index)
    fc.driver.type = "SCRIPTED"
    fc.driver.expression = expression


T = f"(2 * pi * (frame - 1) / {FRAMES})"
drive(root, "rotation_euler", 2, f"radians(-38) + radians(16) * sin({T})")
drive(root, "rotation_euler", 1, f"radians(2.5) * sin(2 * {T})")
drive(root, "location", 2, f"0.03 * sin(2 * {T} + 1)")
# the groceries bounce a little, each at its own moment
for i, obj in enumerate(FOOD_LIFT):
    z = obj.location.z
    drive(obj, "location", 2, f"{z} + 0.018 * max(0, sin(2 * {T} + {i * 0.9}))")

# ---------------------------------------------------------------- light and camera
bpy.ops.object.light_add(type="AREA", location=(1.6, -2.6, 3.0))
key = bpy.context.object
key.data.energy = 260
key.data.size = 2.0
key.rotation_euler = (math.radians(42), 0, math.radians(30))
bpy.ops.object.light_add(type="AREA", location=(-2.0, 2.2, 2.2))
rim = bpy.context.object
rim.data.energy = 140
rim.data.size = 1.5
rim.rotation_euler = (math.radians(-50), 0, math.radians(215))

bpy.ops.object.empty_add(location=(-0.05, 0, 0.72))
aim = bpy.context.object
aim.name = "Aim"
bpy.ops.object.camera_add(location=(0, -4.0, 2.7))
cam = bpy.context.object
cam.data.lens = 60
c = cam.constraints.new("TRACK_TO")
c.target = aim
c.track_axis = "TRACK_NEGATIVE_Z"
c.up_axis = "UP_Y"
scene.camera = cam

os.makedirs(OUT, exist_ok=True)
bpy.ops.wm.save_as_mainfile(filepath=os.path.join(HERE, "voice_cart.blend"))


# ---------------------------------------------------------------- render: three grey layers per frame
def show_only(layer):
    for name, objs in LAYERS.items():
        for obj in objs:
            obj.is_holdout = name != layer


if "--no-render" not in sys.argv:
    frames = range(1, FRAMES + 1)
    if "--frame" in sys.argv:
        frames = [int(sys.argv[sys.argv.index("--frame") + 1])]
    for layer in LAYERS:
        show_only(layer)
        for f in frames:
            scene.frame_set(f)
            scene.render.filepath = os.path.join(OUT, f"{layer}_{f:04d}.png")
            bpy.ops.render.render(write_still=True)
    show_only(None)
    for objs in LAYERS.values():
        for obj in objs:
            obj.is_holdout = False
