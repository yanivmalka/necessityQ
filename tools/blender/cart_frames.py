"""
Makes the cart's rendered layers (tools/blender/out/cart_0001.png, food_0001.png ...) into the app's images in
app/src/main/res/drawable-nodpi/:
    voice_cart_00.webp ...  the cart's grey shading (and its outline in alpha): the app colours it from the theme
    voice_food_00.webp ...  the groceries in colour, drawn over it
Run after voice_cart.py:

    python3 tools/blender/cart_frames.py      # needs Pillow and numpy

Also writes tools/blender/out/preview.gif, with the cart in the Market palette, to look at.
"""
import glob
import os

import numpy as np
from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "out")
RES = os.path.join(HERE, "..", "..", "app", "src", "main", "res", "drawable-nodpi")
SIZE = 1024  # as SIZE in voice_cart.py: sharp at the full 360dp
GAIN = 1.3  # as GAIN in VoiceCart.kt


def load(path):
    return np.asarray(Image.open(path).convert("RGBA").resize((SIZE, SIZE), Image.LANCZOS), dtype=np.float32) / 255


def save(array, path, quality):
    Image.fromarray((np.clip(array, 0, 1) * 255 + 0.5).astype(np.uint8), "RGBA").save(path, "WEBP", quality=quality, method=6, exact=True)
    return os.path.getsize(path)


names = sorted(glob.glob(os.path.join(OUT, "cart_*.png")))
os.makedirs(RES, exist_ok=True)
for old in glob.glob(os.path.join(RES, "voice_cart_*.webp")) + glob.glob(os.path.join(RES, "voice_food_*.webp")):
    os.remove(old)
total, preview = 0, []
for i, cart_path in enumerate(names):
    n = os.path.basename(cart_path)[len("cart_"):]
    cart = load(cart_path)
    food = load(os.path.join(OUT, f"food_{n}"))
    lum = cart[..., :3] @ np.array([0.2126, 0.7152, 0.0722], dtype=np.float32)
    grey = np.dstack([lum, lum, lum, cart[..., 3]])
    total += save(grey, os.path.join(RES, f"voice_cart_{i:02d}.webp"), 88)
    total += save(food, os.path.join(RES, f"voice_food_{i:02d}.webp"), 88)
    # the preview: the cart tinted green, the groceries over it, on grey
    green = np.array([0x0B, 0x6E, 0x4F], dtype=np.float32) / 255
    frame = np.ones((SIZE, SIZE, 3), dtype=np.float32) * 0.45
    tinted = np.clip(lum[..., None] * green * GAIN, 0, 1)
    frame = tinted * cart[..., 3:] + frame * (1 - cart[..., 3:])
    frame = food[..., :3] * food[..., 3:] + frame * (1 - food[..., 3:])
    preview.append(Image.fromarray((frame * 255).astype(np.uint8)).convert("P", palette=Image.ADAPTIVE))
if preview:
    preview[0].save(os.path.join(OUT, "preview.gif"), save_all=True, append_images=preview[1:], duration=60, loop=0)
print(f"{len(names)} frames, {total // 1024} KB")
