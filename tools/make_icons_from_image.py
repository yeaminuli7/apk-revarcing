#!/usr/bin/env python3
"""
BalaSpeak icons — generated from the artwork the user supplied.

Source of truth: design/balaspeak-icon-source.jpg  (the orange app icon)

Everything the phone can show is derived from that one picture:

  app/src/main/res/mipmap-*/ic_launcher.png              legacy launcher bitmap
  app/src/main/res/mipmap-*/ic_launcher_round.png        legacy round bitmap
  app/src/main/res/drawable-nodpi/ic_launcher_foreground.png   adaptive foreground
  app/src/main/res/drawable-nodpi/ic_launcher_monochrome.png   themed (white) layer
  app/src/main/res/drawable/ic_launcher_background.xml   adaptive background colour
  app/src/main/res/drawable-nodpi/balaspeak_logo.png     in-app logo (header/welcome)

Run:  python3 tools/make_icons_from_image.py      (needs pillow)
"""

import os
from PIL import Image, ImageDraw, ImageChops, ImageFilter

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "app", "src", "main", "res")
DESIGN = os.path.join(ROOT, "design")

SRC = os.path.join(DESIGN, "balaspeak-icon-source.jpg")

LEGACY = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
MASTER = 1024
# Adaptive icon: 108dp canvas, the middle 72dp is always visible.
ADAPTIVE = 432  # 108dp @ xxxhdpi


def load_master() -> Image.Image:
    """Upscale the artwork and fill the white JPG page in its corners with orange."""
    im = Image.open(SRC).convert("RGB")
    w, h = im.size
    px = im.load()
    bg = px[w // 2, 4]  # top edge: on the orange tile, outside the light circle

    # The supplied file sits on a white page, so the four corners are white. Fill
    # them (flood fill from the corners only — the white speech bubble must stay!)
    # so any launcher mask ends up on a clean orange tile.
    from collections import deque

    seen = [[False] * h for _ in range(w)]
    queue = deque()

    def is_white(x: int, y: int) -> bool:
        r, g, b = px[x, y]
        return min(r, g, b) > 232

    for cx, cy in ((0, 0), (w - 1, 0), (0, h - 1), (w - 1, h - 1)):
        if is_white(cx, cy):
            queue.append((cx, cy))
            seen[cx][cy] = True

    while queue:
        x, y = queue.popleft()
        px[x, y] = bg
        for nx, ny in ((x + 1, y), (x - 1, y), (x, y + 1), (x, y - 1)):
            if 0 <= nx < w and 0 <= ny < h and not seen[nx][ny] and is_white(nx, ny):
                seen[nx][ny] = True
                queue.append((nx, ny))

    # The flood fill stops on the JPEG's anti-aliased ring, which leaves a faint
    # white hairline along the corners — clean the outer frame too.
    frame = int(w * 0.16)
    for y in range(h):
        for x in range(w):
            if x < frame or x >= w - frame or y < frame or y >= h - frame:
                r, g, b = px[x, y]
                if min(r, g, b) > 200:
                    px[x, y] = bg

    return im.resize((MASTER, MASTER), Image.LANCZOS)


def rounded(im: Image.Image, radius_ratio: float) -> Image.Image:
    size = im.size[0]
    mask = Image.new("L", (size, size), 0)
    ImageDraw.Draw(mask).rounded_rectangle(
        [0, 0, size - 1, size - 1], radius=int(size * radius_ratio), fill=255
    )
    out = im.convert("RGBA")
    out.putalpha(mask)
    return out


def circled(im: Image.Image) -> Image.Image:
    size = im.size[0]
    mask = Image.new("L", (size, size), 0)
    ImageDraw.Draw(mask).ellipse([0, 0, size - 1, size - 1], fill=255)
    out = im.convert("RGBA")
    out.putalpha(mask)
    return out


# The emblem occupies the middle of the 108dp adaptive canvas so the launcher's
# mask never cuts into the artwork.
EMBLEM_SCALE = 0.64


def _emblem_crop(master: Image.Image) -> Image.Image:
    size = master.size[0]
    # The lighter circle sits slightly above centre in the artwork.
    box = (int(size * 0.205), int(size * 0.175), int(size * 0.795), int(size * 0.765))
    side = int(ADAPTIVE * EMBLEM_SCALE)
    return master.crop(box).resize((side, side), Image.LANCZOS)


def _centered(layer: Image.Image) -> Image.Image:
    canvas = Image.new("RGBA", (ADAPTIVE, ADAPTIVE), (0, 0, 0, 0))
    side = layer.size[0]
    canvas.paste(layer, ((ADAPTIVE - side) // 2, (ADAPTIVE - side) // 2), layer)
    return canvas


def emblem(master: Image.Image) -> Image.Image:
    """Adaptive foreground: the artwork full-bleed, so the launcher's own mask
    (circle, squircle, rounded square) is the only shape applied to it."""
    return master.convert("RGBA").resize((ADAPTIVE, ADAPTIVE), Image.LANCZOS)


def monochrome(master: Image.Image) -> Image.Image:
    """White glyph on transparency — used for themed icons and notifications."""
    crop = _emblem_crop(master).convert("RGB")
    px = crop.load()
    out = Image.new("RGBA", crop.size, (255, 255, 255, 0))
    opx = out.load()
    for y in range(crop.size[1]):
        for x in range(crop.size[0]):
            r, g, b = px[x, y]
            m = min(r, g, b)
            if m > 175:  # white glyph only; the orange/light-orange stay transparent
                alpha = int(min(255, (m - 175) * 255 / 45))
                opx[x, y] = (255, 255, 255, alpha)
    # Soften the stair-steps from the upscale, then centre it on the canvas.
    return _centered(out.filter(ImageFilter.SMOOTH))


def write_background_xml(master: Image.Image) -> None:
    r, g, b = master.getpixel((20, master.size[1] // 2))
    color = "#FF%02X%02X%02X" % (r, g, b)
    path = os.path.join(RES, "drawable", "ic_launcher_background.xml")
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as fh:
        fh.write(
            '<?xml version="1.0" encoding="utf-8"?>\n'
            "<!-- Generated by tools/make_icons_from_image.py — adaptive icon background. -->\n"
            '<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">\n'
            f'    <solid android:color="{color}" />\n'
            "</shape>\n"
        )
    return color


def main() -> None:
    master = load_master()

    tile = rounded(master, 0.10)      # legacy square-ish icon
    circle = circled(master)          # legacy round icon

    for bucket, size in LEGACY.items():
        folder = os.path.join(RES, f"mipmap-{bucket}")
        os.makedirs(folder, exist_ok=True)
        tile.resize((size, size), Image.LANCZOS).save(
            os.path.join(folder, "ic_launcher.png")
        )
        circle.resize((size, size), Image.LANCZOS).save(
            os.path.join(folder, "ic_launcher_round.png")
        )
        print(f"  mipmap-{bucket}: {size}x{size}")

    nodpi = os.path.join(RES, "drawable-nodpi")
    os.makedirs(nodpi, exist_ok=True)
    emblem(master).save(os.path.join(nodpi, "ic_launcher_foreground.png"))
    monochrome(master).save(os.path.join(nodpi, "ic_launcher_monochrome.png"))
    print("  adaptive foreground + monochrome layer")

    # In-app logo (header, welcome sheet) — app-icon style rounded tile.
    rounded(master, 0.22).resize((512, 512), Image.LANCZOS).save(
        os.path.join(nodpi, "balaspeak_logo.png")
    )
    print("  drawable-nodpi/balaspeak_logo.png (512)")

    color = write_background_xml(master)
    print(f"  adaptive background colour {color}")

    # Old vector versions of these names would shadow the new bitmaps.
    for stale in (
        "drawable/balaspeak_logo.xml",
        "drawable-v24/balaspeak_logo.xml",
        "drawable/balaspeak_logo_white.xml",
        "drawable/ic_launcher_foreground.xml",
        "drawable/ic_launcher_monochrome.xml",
    ):
        path = os.path.join(RES, stale)
        if os.path.exists(path):
            os.remove(path)
            print(f"  removed {stale}")

    print("done")


if __name__ == "__main__":
    main()
