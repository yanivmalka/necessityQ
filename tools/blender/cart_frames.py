"""
Packs the cart's grey layers (tools/blender/out/{cart,warm,light}_0001.png ...) into the app's images,
app/src/main/res/drawable-nodpi/voice_cart_00.webp ...: red = the cart, green = the warm groceries, blue = the
light ones, alpha = all. The app colours them from the theme (VoiceCart.kt). Run after voice_cart.py:

    python3 tools/blender/cart_frames.py      # needs Pillow and numpy

Also writes tools/blender/out/preview.gif, coloured in the Market palette, to look at.
"""
import glob
import os

import numpy as np
from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "out")
RES = os.path.join(HERE, "..", "..", "app", "src", "main", "res", "drawable-nodpi")
SIZE = 320


def load(path):
    a = np.asarray(Image.open(path).convert("RGBA").resize((SIZE, SIZE), Image.LANCZOS), dtype=np.float32) / 255
    lum = a[..., :3] @ np.array([0.2126, 0.7152, 0.0722], dtype=np.float32)
    return lum, a[..., 3]


def tint(packed, colors):
    """The packed image coloured as the app does it (for the preview)."""
    c = packed[..., :3] @ np.array(colors, dtype=np.float32)
    return np.dstack([np.clip(c, 0, 1), packed[..., 3]])


names = sorted(glob.glob(os.path.join(OUT, "cart_*.png")))
os.makedirs(RES, exist_ok=True)
for old in glob.glob(os.path.join(RES, "voice_cart_*.webp")):
    os.remove(old)
total, preview = 0, []
for i, cart_path in enumerate(names):
    n = os.path.basename(cart_path)[len("cart_"):]
    layers = [load(os.path.join(OUT, f"{layer}_{n}")) for layer in ("cart", "warm", "light")]
    alpha = np.clip(sum(a for _, a in layers), 0, 1)
    safe = np.maximum(alpha, 1e-4)
    # each channel: that layer's shading, unpremultiplied over the whole coverage
    rgb = [np.clip(lum * a / safe, 0, 1) for lum, a in layers]
    packed = np.dstack(rgb + [alpha])
    out = os.path.join(RES, f"voice_cart_{i:02d}.webp")
    Image.fromarray((packed * 255 + 0.5).astype(np.uint8), "RGBA").save(out, "WEBP", quality=90, method=6, exact=True)
    total += os.path.getsize(out)
    green, amber, light = (0x0B, 0x6E, 0x4F), (0xB4, 0x53, 0x09), (0x8F, 0xC8, 0xB2)
    col = tint(packed, [[c / 255 * 1.25 for c in green], [c / 255 * 1.25 for c in amber], [c / 255 * 1.25 for c in light]])
    frame = Image.new("RGBA", (SIZE, SIZE), (90, 90, 90, 255))
    frame.alpha_composite(Image.fromarray((col * 255).astype(np.uint8), "RGBA"))
    preview.append(frame.convert("P", palette=Image.ADAPTIVE))
if preview:
    preview[0].save(os.path.join(OUT, "preview.gif"), save_all=True, append_images=preview[1:], duration=60, loop=0)
print(f"{len(names)} frames, {total // 1024} KB")
