"""
Turns the orb's rendered frames (tools/blender/out/orb_0001.png ...) into the app's images:
app/src/main/res/drawable-nodpi/voice_orb_00.webp ... (WebP with transparency, the size the app shows).

    python3 tools/blender/orb_frames.py          # needs Pillow (pip install pillow)

Run after tools/blender/voice_orb.py. The number of frames is read from the folder, and VoiceOrb.kt lists them
by name, so a different count needs the list there changed too.
"""
import glob
import os

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
RES = os.path.join(HERE, "..", "..", "app", "src", "main", "res", "drawable-nodpi")
SIZE = 256

frames = sorted(glob.glob(os.path.join(HERE, "out", "orb_*.png")))
os.makedirs(RES, exist_ok=True)
for old in glob.glob(os.path.join(RES, "voice_orb_*.webp")):
    os.remove(old)
total = 0
for i, path in enumerate(frames):
    im = Image.open(path).convert("RGBA").resize((SIZE, SIZE), Image.LANCZOS)
    out = os.path.join(RES, f"voice_orb_{i:02d}.webp")
    im.save(out, "WEBP", quality=82, method=6)
    total += os.path.getsize(out)
print(f"{len(frames)} frames, {total // 1024} KB")
