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
    """Upscale the artwork and extend the tile out over the white JPG page.

    The supplied picture is an orange tile on a white page. Any launcher mask
    must end up on clean orange, so the page (and the JPEG's pale anti-aliased
    ring around the tile) is replaced by the tile colour *of that row*. Filling
    with one flat colour instead would leave a visible arc where the artwork has
    a slight vertical gradient.
    """
    im = Image.open(SRC).convert("RGB")
    w, h = im.size
    px = im.load()

    from collections import deque

    mark = [[False] * h for _ in range(w)]
    queue = deque()

    def page(x: int, y: int) -> bool:
        return min(px[x, y]) > 232

    for cx, cy in ((0, 0), (w - 1, 0), (0, h - 1), (w - 1, h - 1)):
        if page(cx, cy) and not mark[cx][cy]:
            mark[cx][cy] = True
            queue.append((cx, cy))

    # Flood fill from the corners only — the white speech bubble must stay!
    while queue:
        x, y = queue.popleft()
        for nx, ny in ((x + 1, y), (x - 1, y), (x, y + 1), (x, y - 1)):
            if 0 <= nx < w and 0 <= ny < h and not mark[nx][ny] and page(nx, ny):
                mark[nx][ny] = True
                queue.append((nx, ny))

    # The flood fill stops on the JPEG's anti-aliased ring, which leaves a pale
    # hairline around the tile — mark that too (only in the outer frame; the
    # bubble never reaches this far out).
    frame = int(w * 0.16)
    for y in range(h):
        for x in range(w):
            if (x < frame or x >= w - frame or y < frame or y >= h - frame) and min(
                px[x, y]
            ) > 120:
                mark[x][y] = True

    # Extend each row's tile colour outwards, so gradients survive.
    for y in range(h):
        keep = [x for x in range(w) if not mark[x][y]]
        if not keep:
            continue
        for x in range(w):
            if mark[x][y]:
                near = min(keep, key=lambda k: abs(k - x))
                px[x, y] = px[near, y]

    return im.resize((MASTER, MASTER), Image.LANCZOS)


def _fit(im: Image.Image, side: int | None) -> Image.Image:
    """Scale down *before* masking: resizing RGBA later would blend the
    transparent corners with black and leave a dark fringe."""
    if side is None:
        return im.convert("RGBA")
    return im.convert("RGB").resize((side, side), Image.LANCZOS)


def rounded(im: Image.Image, radius_ratio: float, side: int | None = None) -> Image.Image:
    im = _fit(im, side)
    size = im.size[0]
    mask = Image.new("L", (size, size), 0)
    ImageDraw.Draw(mask).rounded_rectangle(
        [0, 0, size - 1, size - 1], radius=max(1, int(size * radius_ratio)), fill=255
    )
    out = im.convert("RGBA")
    out.putalpha(mask)
    return out


def circled(im: Image.Image, side: int | None = None) -> Image.Image:
    im = _fit(im, side)
    size = im.size[0]
    mask = Image.new("L", (size, size), 0)
    ImageDraw.Draw(mask).ellipse([0, 0, size - 1, size - 1], fill=255)
    out = im.convert("RGBA")
    out.putalpha(mask)
    return out


# The launcher crops an adaptive icon to the middle 72/108 of the canvas, so the
# whole artwork tile is scaled into that safe zone instead of being drawn
# full-bleed (full-bleed zoomed into the light-orange circle and made the icon
# look washed out). The solid background layer supplies the vivid orange ring.
CONTENT_SCALE = 0.5625


def _content(master: Image.Image) -> Image.Image:
    return rounded(master, 0.10, int(ADAPTIVE * CONTENT_SCALE))


def _centered(layer: Image.Image) -> Image.Image:
    canvas = Image.new("RGBA", (ADAPTIVE, ADAPTIVE), (0, 0, 0, 0))
    side = layer.size[0]
    canvas.paste(layer, ((ADAPTIVE - side) // 2, (ADAPTIVE - side) // 2), layer)
    return canvas


def emblem(master: Image.Image) -> Image.Image:
    """Adaptive foreground: the artwork tile inside the safe zone."""
    return _centered(_content(master))


def monochrome(master: Image.Image) -> Image.Image:
    """White glyph on transparency — themed icons and the notification icon."""
    crop = _content(master).convert("RGB")
    out = Image.new("RGBA", crop.size, (255, 255, 255, 0))
    px = crop.load()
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


def status_icon(master: Image.Image) -> Image.Image:
    """Status-bar icon: the bubble alone, filling the drawable (no adaptive-icon
    safe zone here), because 24dp is too small for a thin outline on a tile."""
    size = 192  # 24dp @ xxxhdpi, but nodpi: notification icons are scaled by dp
    src = master.convert("RGB")
    mask = Image.new("L", src.size, 0)
    px, mp = src.load(), mask.load()
    for y in range(src.size[1]):
        for x in range(src.size[0]):
            if min(px[x, y]) > 175:
                mp[x, y] = 255
    box = mask.getbbox()
    if not box:
        raise SystemExit("could not find the speech bubble in the artwork")
    glyph = mask.crop(box).filter(ImageFilter.SMOOTH)
    side = int(size * 0.92)
    scale = side / max(glyph.size)
    glyph = glyph.resize(
        (max(1, int(glyph.size[0] * scale)), max(1, int(glyph.size[1] * scale))),
        Image.LANCZOS,
    )
    out = Image.new("RGBA", (size, size), (255, 255, 255, 0))
    w, h = glyph.size
    out.paste(
        Image.new("RGBA", (w, h), (255, 255, 255, 255)),
        ((size - w) // 2, (size - h) // 2),
        glyph,
    )
    return out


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

    for bucket, size in LEGACY.items():
        folder = os.path.join(RES, f"mipmap-{bucket}")
        os.makedirs(folder, exist_ok=True)
        rounded(master, 0.10, size).save(os.path.join(folder, "ic_launcher.png"))
        circled(master, size).save(os.path.join(folder, "ic_launcher_round.png"))
        print(f"  mipmap-{bucket}: {size}x{size}")

    nodpi = os.path.join(RES, "drawable-nodpi")
    os.makedirs(nodpi, exist_ok=True)
    emblem(master).save(os.path.join(nodpi, "ic_launcher_foreground.png"))
    monochrome(master).save(os.path.join(nodpi, "ic_launcher_monochrome.png"))
    status_icon(master).save(os.path.join(nodpi, "ic_stat_balaspeak.png"))
    print("  adaptive foreground + monochrome layer + status-bar icon")

    # In-app logo (header, welcome sheet) — app-icon style rounded tile.
    rounded(master, 0.22, 512).save(os.path.join(nodpi, "balaspeak_logo.png"))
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
