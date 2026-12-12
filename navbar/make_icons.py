#!/usr/bin/env python3
"""Draws Samsung Experience style navigation buttons as PNGs for Good Lock -> NavStar.

Shapes traced from a Galaxy S8 (Samsung Experience) screenshot: recents = two
offset hooked lines, home = a square of two L shapes open at two corners,
back = a left arrow whose lower arm stops short of the shaft. Output: navbar/out/{white,black}/{recents,home,back}.png
"""
import math
import os
from PIL import Image, ImageDraw

S = 4            # supersampling factor
SIZE = 192       # final size in px
HERE = os.path.dirname(os.path.abspath(__file__))


def canvas():
    img = Image.new("RGBA", (SIZE * S, SIZE * S), (0, 0, 0, 0))
    return img, ImageDraw.Draw(img)


def u(v):
    return v * SIZE * S / 100.0


def finish(img):
    return img.resize((SIZE, SIZE), Image.LANCZOS)


K = 9.0       # px of the 192 px icon per pixel of the 220 px-wide S8 screenshot
C = SIZE / 2


def poly(d, pts, color):
    """Polyline with round joins and caps, coordinates in screenshot pixels from the centre."""
    w = int(0.8 * K * S)
    xy = [((C + x * K) * S, (C + y * K) * S) for x, y in pts]
    d.line(xy, fill=color, width=w, joint="curve")
    for x, y in (xy[0], xy[-1]):
        d.ellipse([x - w / 2, y - w / 2, x + w / 2, y + w / 2], fill=color)


def recents(color):
    """Two offset lines: the upper one hooks up at its right end, the lower one down at its left end."""
    img, d = canvas()
    poly(d, [(-4, -1.6), (4, -1.6), (4, -4.6)], color)
    poly(d, [(4, 1.4), (-4, 1.4), (-4, 4.6)], color)
    return finish(img)


def home(color):
    """A square drawn as two L shapes, open at the top-right and bottom-left corners."""
    img, d = canvas()
    poly(d, [(4.3, -4.4), (-4.3, -4.4), (-4.3, 4.4)], color)
    poly(d, [(4.3, -2.0), (4.3, 4.4), (-2.5, 4.4)], color)
    return finish(img)


def back(color):
    """Left arrow; the lower arm stops short of the shaft."""
    img, d = canvas()
    poly(d, [(-0.4, -4.5), (-4.6, -0.3), (4.6, -0.3)], color)
    poly(d, [(-2.9, 1.8), (-0.2, 4.5)], color)
    return finish(img)


for name, col in [("white", (255, 255, 255, 255)), ("black", (34, 34, 34, 255))]:
    out = os.path.join(HERE, "out", name)
    os.makedirs(out, exist_ok=True)
    for fn, draw in [("recents", recents), ("home", home), ("back", back)]:
        draw(col).save(os.path.join(out, f"{fn}.png"))

# Preview strip, as it would look on a dark and a light nav bar
prev = Image.new("RGBA", (SIZE * 3, SIZE * 2), (0, 0, 0, 255))
light = Image.new("RGBA", (SIZE * 3, SIZE), (245, 245, 245, 255))
prev.paste(light, (0, SIZE))
for row, name in enumerate(["white", "black"]):
    for i, fn in enumerate(["recents", "home", "back"]):
        icon = Image.open(os.path.join(HERE, "out", name, f"{fn}.png"))
        prev.alpha_composite(icon, (i * SIZE, row * SIZE))
prev.save(os.path.join(HERE, "out", "preview.png"))
print("written to", os.path.join(HERE, "out"))
