#!/usr/bin/env python3
"""Draws Samsung Experience style navigation buttons as PNGs for Good Lock -> NavStar.

Original drawings in the style of the Samsung Experience 8/9 nav bar:
recents = two overlapping rounded squares, home = rounded-rectangle outline,
back = curved return arrow. Output: navbar/out/{white,black}/{recents,home,back}.png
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


def recents(color):
    img, d = canvas()
    w = u(6.5)
    d.rounded_rectangle([u(40), u(25), u(73), u(58)], radius=u(5), outline=color, width=int(w))
    # clear a margin around the front square so the two outlines don't touch
    d.rounded_rectangle([u(27) - 1.6 * w, u(38) - 1.6 * w, u(60) + 1.6 * w, u(71) + 1.6 * w],
                        radius=u(8), fill=(0, 0, 0, 0))
    d.rounded_rectangle([u(27), u(38), u(60), u(71)], radius=u(5), outline=color, width=int(w))
    return finish(img)


def home(color):
    img, d = canvas()
    d.rounded_rectangle([u(27), u(36), u(73), u(64)], radius=u(9), outline=color, width=int(u(6.5)))
    return finish(img)


def back(color):
    """U-turn arrow: arrow head on the left, line to the right, curving down and back."""
    img, d = canvas()
    w = int(u(6.5))
    top, bottom = u(34), u(66)
    r = (bottom - top) / 2
    cx = u(60)
    d.line([u(29), top, cx, top], fill=color, width=w)
    d.arc([cx - r - w / 2, top - w / 2, cx + r + w / 2, bottom + w / 2], start=270, end=90, fill=color, width=w)
    d.line([cx, bottom, u(42), bottom], fill=color, width=w)
    head = u(10)
    ax, ay = u(29), top
    d.line([ax, ay, ax + head, ay - head], fill=color, width=w)
    d.line([ax, ay, ax + head, ay + head], fill=color, width=w)
    for x, y in [(ax, ay), (ax + head, ay - head), (ax + head, ay + head), (u(42), bottom), (cx, top), (cx, bottom)]:
        d.ellipse([x - w / 2, y - w / 2, x + w / 2, y + w / 2], fill=color)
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
