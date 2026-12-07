"""
The voice assistant's 3D orb, modelled and rendered in Blender.

A glass sphere with a glowing green core whose surface ripples, and two thin rings that orbit it. One turn of the
scene is a seamless loop: the app plays the frames over and over, faster or slower by what the assistant is doing
(listening, thinking, speaking), and swells them with the voice it hears (`VoiceOrb` in VoiceAssistant.kt).

Run (Blender 4.2 or later, or the `bpy` Python module, `pip install bpy`):

    blender -b -P tools/blender/voice_orb.py              # or: python tools/blender/voice_orb.py
    python3 tools/blender/orb_frames.py                     # PNG frames to app/src/main/res/drawable-nodpi/*.webp

Writes tools/blender/voice_orb.blend (to open and change in Blender) and the PNG frames to tools/blender/out/.
Colours: the app's primary green (#0B6E4F), its light form (#7FD1A8), and a middle green for the rings (#2FA67A),
which shows on a light sheet and on a dark one.
"""
import math
import os
import sys

import bpy

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "out")
FRAMES = 40          # one full turn; the app plays it at 12-30 frames a second
SIZE = 320           # pixels; shown at about 120dp
SAMPLES = 48


def hex_rgba(h, a=1.0):
    h = h.lstrip("#")
    srgb = [int(h[i:i + 2], 16) / 255 for i in (0, 2, 4)]
    lin = [c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4 for c in srgb]
    return (*lin, a)


GREEN = hex_rgba("0B6E4F")
LIGHT = hex_rgba("7FD1A8")
MINT = hex_rgba("CFF5E1")
MID = hex_rgba("2FA67A")

# ---------------------------------------------------------------- scene
bpy.ops.wm.read_factory_settings(use_empty=True)
scene = bpy.context.scene
scene.render.engine = "CYCLES"
scene.cycles.device = "CPU"
scene.cycles.samples = SAMPLES
scene.cycles.use_denoising = True
scene.cycles.film_transparent_glass = True
scene.render.film_transparent = True
scene.render.resolution_x = SIZE
scene.render.resolution_y = SIZE
scene.render.image_settings.file_format = "PNG"
scene.render.image_settings.color_mode = "RGBA"
scene.view_settings.view_transform = "AgX" if "AgX" in [i.identifier for i in scene.view_settings.bl_rna.properties["view_transform"].enum_items] else "Filmic"
scene.frame_start = 1
scene.frame_end = FRAMES

world = bpy.data.worlds.new("World")
scene.world = world
world.use_nodes = True
bg = world.node_tree.nodes["Background"]
bg.inputs["Color"].default_value = hex_rgba("E8F3EC")
bg.inputs["Strength"].default_value = 0.6


def turn_per_loop(obj, turns):
    """Turns [obj] about Z [turns] times over the loop, evenly (a driver on the frame): frame FRAMES + 1 is frame 1,
    so the loop has no seam and no easing."""
    fc = obj.driver_add("rotation_euler", 2)
    fc.driver.type = "SCRIPTED"
    fc.driver.expression = f"{math.tau * turns} * (frame - 1) / {FRAMES}"


# ---------------------------------------------------------------- materials
def emission_material(name, color, strength):
    m = bpy.data.materials.new(name)
    m.use_nodes = True
    nt = m.node_tree
    nt.nodes.clear()
    out = nt.nodes.new("ShaderNodeOutputMaterial")
    em = nt.nodes.new("ShaderNodeEmission")
    em.inputs["Color"].default_value = color
    em.inputs["Strength"].default_value = strength
    nt.links.new(em.outputs[0], out.inputs["Surface"])
    return m


def core_material():
    """Green that glows brighter where the rippled surface faces the camera, with lighter veins from the noise."""
    m = bpy.data.materials.new("Core")
    m.use_nodes = True
    nt = m.node_tree
    nt.nodes.clear()
    out = nt.nodes.new("ShaderNodeOutputMaterial")
    mix = nt.nodes.new("ShaderNodeMixShader")
    em = nt.nodes.new("ShaderNodeEmission")
    bsdf = nt.nodes.new("ShaderNodeBsdfPrincipled")
    bsdf.inputs["Base Color"].default_value = GREEN
    bsdf.inputs["Roughness"].default_value = 0.25
    coord = nt.nodes.new("ShaderNodeTexCoord")
    noise = nt.nodes.new("ShaderNodeTexNoise")
    noise.inputs["Scale"].default_value = 2.2
    noise.inputs["Detail"].default_value = 3.0
    ramp = nt.nodes.new("ShaderNodeValToRGB")
    ramp.color_ramp.elements[0].position = 0.42
    ramp.color_ramp.elements[0].color = GREEN
    ramp.color_ramp.elements[1].position = 0.62
    ramp.color_ramp.elements[1].color = LIGHT
    fres = nt.nodes.new("ShaderNodeLayerWeight")
    fres.inputs["Blend"].default_value = 0.35
    nt.links.new(coord.outputs["Object"], noise.inputs["Vector"])
    nt.links.new(noise.outputs["Fac"], ramp.inputs["Fac"])
    nt.links.new(ramp.outputs["Color"], em.inputs["Color"])
    em.inputs["Strength"].default_value = 2.2
    nt.links.new(fres.outputs["Facing"], mix.inputs["Fac"])
    nt.links.new(em.outputs[0], mix.inputs[1])
    nt.links.new(bsdf.outputs[0], mix.inputs[2])
    nt.links.new(mix.outputs[0], out.inputs["Surface"])
    return m


def glass_material():
    m = bpy.data.materials.new("Shell")
    m.use_nodes = True
    p = m.node_tree.nodes["Principled BSDF"]
    p.inputs["Base Color"].default_value = (1, 1, 1, 1)
    p.inputs["Roughness"].default_value = 0.02
    p.inputs["IOR"].default_value = 1.35
    key = "Transmission Weight" if "Transmission Weight" in p.inputs else "Transmission"
    p.inputs[key].default_value = 1.0
    if "Coat Weight" in p.inputs:
        p.inputs["Coat Weight"].default_value = 0.0
    return m


# ---------------------------------------------------------------- objects
# the pivot turns the core once per loop; the noise is in object space, so its ripples travel with it
bpy.ops.object.empty_add(location=(0, 0, 0))
pivot = bpy.context.object
pivot.name = "Pivot"

bpy.ops.mesh.primitive_uv_sphere_add(segments=96, ring_count=48, radius=0.62)
core = bpy.context.object
core.name = "Core"
core.parent = pivot
bpy.ops.object.shade_smooth()
tex = bpy.data.textures.new("Ripple", type="CLOUDS")
tex.noise_scale = 0.45
disp = core.modifiers.new("Ripple", "DISPLACE")
disp.texture = tex
disp.texture_coords = "OBJECT"
disp.strength = 0.09
disp.mid_level = 0.5
sub = core.modifiers.new("Smooth", "SUBSURF")
sub.levels = 1
sub.render_levels = 1
core.data.materials.append(core_material())

bpy.ops.mesh.primitive_uv_sphere_add(segments=96, ring_count=48, radius=0.86)
shell = bpy.context.object
shell.name = "Shell"
bpy.ops.object.shade_smooth()
shell.data.materials.append(glass_material())

ring_mat = emission_material("Ring", MID, 3.0)
dot_mat = emission_material("Dot", MINT, 6.0)


def ring(name, tilt_x, tilt_y, radius, turns):
    """A thin ring around the orb, tilted, turning [turns] times per loop, with one bead riding on it."""
    bpy.ops.object.empty_add(location=(0, 0, 0))
    holder = bpy.context.object
    holder.name = name + "Tilt"
    holder.rotation_euler = (math.radians(tilt_x), math.radians(tilt_y), 0)
    bpy.ops.object.empty_add(location=(0, 0, 0))
    spin = bpy.context.object
    spin.name = name + "Spin"
    spin.parent = holder
    bpy.ops.mesh.primitive_torus_add(major_radius=radius, minor_radius=0.012, major_segments=128, minor_segments=12)
    torus = bpy.context.object
    torus.name = name
    torus.parent = spin
    torus.data.materials.append(ring_mat)
    bpy.ops.mesh.primitive_uv_sphere_add(segments=24, ring_count=12, radius=0.045, location=(radius, 0, 0))
    bead = bpy.context.object
    bead.name = name + "Bead"
    bead.parent = spin
    bpy.ops.object.shade_smooth()
    bead.data.materials.append(dot_mat)
    turn_per_loop(spin, turns)


ring("RingA", 16, 24, 1.04, 1)
ring("RingB", -20, -30, 1.14, -2)

turn_per_loop(pivot, 1)

# ---------------------------------------------------------------- light and camera
bpy.ops.object.light_add(type="AREA", location=(2.2, -2.4, 3.0))
key = bpy.context.object
key.data.shape = "DISK"
key.data.energy = 160
key.data.size = 0.8
key.rotation_euler = (math.radians(45), 0, math.radians(42))
bpy.ops.object.light_add(type="POINT", location=(-2.5, -1.0, -1.2))
rim = bpy.context.object
rim.data.energy = 90
rim.data.color = LIGHT[:3]

bpy.ops.object.camera_add(location=(0, -4.6, 0.9))
cam = bpy.context.object
cam.data.lens = 50
constraint = cam.constraints.new("TRACK_TO")
constraint.target = pivot
constraint.track_axis = "TRACK_NEGATIVE_Z"
constraint.up_axis = "UP_Y"
scene.camera = cam

# ---------------------------------------------------------------- render
os.makedirs(OUT, exist_ok=True)
bpy.ops.wm.save_as_mainfile(filepath=os.path.join(HERE, "voice_orb.blend"))
if "--no-render" not in sys.argv:
    scene.render.filepath = os.path.join(OUT, "orb_")
    bpy.ops.render.render(animation=True)
