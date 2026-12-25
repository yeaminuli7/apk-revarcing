#!/usr/bin/env python3
"""
BalaSpeak mark — single source of truth for every icon size.

The mark is pure geometry (speech bubble + waveform bars), so instead of
shipping one 1024 px bitmap and scaling it, this script emits vectors and
renders the legacy bitmaps from the same geometry:

  design/balaspeak-logo.svg                    vector source (white glyph)
  design/balaspeak-logo-tile.svg               vector source (glyph on navy tile)

  app/src/main/res/drawable/balaspeak_logo.xml            VectorDrawable, tiled (UI)
  app/src/main/res/drawable/balaspeak_logo_white.xml      VectorDrawable, glyph only
  app/src/main/res/drawable/ic_launcher_foreground.xml    adaptive icon foreground
  app/src/main/res/drawable/ic_launcher_monochrome.xml    themed icon layer
  app/src/main/res/drawable/ic_launcher_background.xml    adaptive icon background
  app/src/main/res/mipmap-*/ic_launcher{,_round}.png      legacy launcher bitmaps

Run:  python3 tools/make_icons.py      (needs pillow)
"""

import os
from xml.sax.saxutils import escape

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "app", "src", "main", "res")
DESIGN = os.path.join(ROOT, "design")

# --------------------------------------------------------------------------
# Geometry, measured from the original 1024x1024 logo
# --------------------------------------------------------------------------
VB = 1024                      # design viewBox
BUBBLE = (216, 293, 591, 373)  # x, y, w, h  (outer rounded rect)
RADIUS_OUTER = 64
STROKE = 30
TAIL_LEFT = 311
TAIL_TIP = (330, 759)
TAIL_RIGHT = (442, 630)

# (center x, height) — 14 bars, all centred on y = 480
BARS = [
    (291.5, 34), (325.0, 49), (359.0, 94), (392.5, 147), (426.5, 83),
    (460.0, 130), (494.5, 203), (528.0, 251), (562.0, 149), (596.0, 83),
    (630.0, 181), (664.0, 113), (698.0, 58), (732.0, 34),
]
BAR_W = 19.0
BAR_CY = 480.0

BG_TOP = "#3E4B5B"
BG_BOTTOM = "#232B38"
BG_SOLID = "#2F3B4A"   # flat fallback for API < 24 (vector gradients need 24)
TILE_RADIUS = 200              # rounded-square tile corner
FG = "#FFFFFF"


def num(v):
    return ("%.2f" % v).rstrip("0").rstrip(".")


def rrect(x, y, w, h, r):
    """Rounded rectangle as an SVG / vector-drawable path (arc corners)."""
    r = min(r, w / 2.0, h / 2.0)
    return (
        "M%s,%s H%s A%s,%s 0 0 1 %s,%s V%s A%s,%s 0 0 1 %s,%s H%s "
        "A%s,%s 0 0 1 %s,%s V%s A%s,%s 0 0 1 %s,%s Z"
        % (
            num(x + r), num(y),
            num(x + w - r),
            num(r), num(r), num(x + w), num(y + r),
            num(y + h - r),
            num(r), num(r), num(x + w - r), num(y + h),
            num(x + r),
            num(r), num(r), num(x), num(y + h - r),
            num(y + r),
            num(r), num(r), num(x + r), num(y),
        )
    )


def bubble_path():
    x, y, w, h = BUBBLE
    outer = rrect(x, y, w, h, RADIUS_OUTER)
    # same winding is fine: every consumer uses the even-odd fill rule
    inner = rrect(x + STROKE, y + STROKE, w - 2 * STROKE, h - 2 * STROKE,
                  RADIUS_OUTER - STROKE)
    return outer + " " + inner


def tail_path():
    tipx, tipy = TAIL_TIP
    rx, ry = TAIL_RIGHT
    return "M%d,630 L%d,734 Q%d,757 %d,%d L%d,%d Z" % (
        TAIL_LEFT, TAIL_LEFT, TAIL_LEFT, tipx, tipy, rx, ry)


def bar_paths():
    return [
        rrect(cx - BAR_W / 2, BAR_CY - h / 2, BAR_W, h, BAR_W / 2)
        for cx, h in BARS
    ]


def glyph_paths():
    """All filled paths of the white mark, in 1024-space."""
    return [bubble_path() + " " + tail_path()] + bar_paths()


GLYPH_BBOX = (BUBBLE[0], BUBBLE[1],
              BUBBLE[0] + BUBBLE[2] - BUBBLE[0],
              TAIL_TIP[1] - BUBBLE[1])   # x, y, w, h  (bubble + tail)


# --------------------------------------------------------------------------
# SVG sources
# --------------------------------------------------------------------------
def svg_paths():
    return "\n".join(
        '  <path d="%s" fill="%s" fill-rule="evenodd"/>' % (escape(p), FG)
        for p in glyph_paths()
    )


def svg_glyph():
    return (
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 %d %d" '
        'width="%d" height="%d" role="img" aria-label="BalaSpeak">\n'
        "  <title>BalaSpeak</title>\n%s\n</svg>\n"
        % (VB, VB, VB, VB, svg_paths())
    )


def svg_tile():
    return (
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 %d %d" '
        'width="%d" height="%d" role="img" aria-label="BalaSpeak">\n'
        "  <title>BalaSpeak</title>\n"
        "  <defs>\n"
        '    <linearGradient id="bg" x1="0" y1="0" x2="1" y2="1">\n'
        '      <stop offset="0" stop-color="%s"/>\n'
        '      <stop offset="1" stop-color="%s"/>\n'
        "    </linearGradient>\n"
        "  </defs>\n"
        '  <rect width="%d" height="%d" rx="%d" fill="url(#bg)"/>\n'
        "%s\n</svg>\n"
        % (VB, VB, VB, VB, BG_TOP, BG_BOTTOM, VB, VB, TILE_RADIUS, svg_paths())
    )


# --------------------------------------------------------------------------
# Android VectorDrawable
# --------------------------------------------------------------------------
def vector_head(w, h, vw, vh, extra=""):
    return (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        "<!-- Generated by tools/make_icons.py — edit the script, not this file. -->\n"
        '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
        "%s"
        '    android:width="%sdp"\n'
        '    android:height="%sdp"\n'
        '    android:viewportWidth="%s"\n'
        '    android:viewportHeight="%s">\n' % (extra, w, h, vw, vh)
    )


def vd_paths(paths, color, indent="    "):
    return "".join(
        '%s<path\n%s    android:fillColor="%s"\n%s    android:fillType="evenOdd"\n'
        '%s    android:pathData="%s" />\n'
        % (indent, indent, color, indent, indent, escape(p))
        for p in paths
    )


def vector_logo_tile(dp=108, gradient=True):
    return (
        vector_head(dp, dp, VB, VB, '    xmlns:aapt="http://schemas.android.com/aapt"\n')
        + '    <path android:pathData="%s">\n' % rrect(0, 0, VB, VB, TILE_RADIUS)
        + '        <aapt:attr name="android:fillColor">\n'
          '            <gradient\n'
          '                android:type="linear"\n'
          '                android:startX="0" android:startY="0"\n'
          '                android:endX="%d" android:endY="%d">\n'
          '                <item android:offset="0" android:color="%s" />\n'
          '                <item android:offset="1" android:color="%s" />\n'
          '            </gradient>\n'
          '        </aapt:attr>\n'
          '    </path>\n' % (VB, VB, BG_TOP, BG_BOTTOM)
        + vd_paths(glyph_paths(), FG)
        + "</vector>\n"
    )


def vector_logo_tile_solid(dp=108):
    """API 23 fallback: vector gradients need API 24, so the plain variant is solid."""
    return (
        vector_head(dp, dp, VB, VB)
        + '    <path\n'
          '        android:fillColor="%s"\n'
          '        android:pathData="%s" />\n' % (BG_SOLID, rrect(0, 0, VB, VB, TILE_RADIUS))
        + vd_paths(glyph_paths(), FG)
        + "</vector>\n"
    )


def vector_glyph_white(dp=64):
    return (
        vector_head(dp, dp, VB, VB)
        + vd_paths(glyph_paths(), FG)
        + "</vector>\n"
    )


def vector_adaptive_foreground(color=FG):
    """Glyph scaled into the 108dp adaptive-icon viewport (inside safe zone)."""
    bx, by, bw, bh = GLYPH_BBOX
    target_w = 62.0                      # dp — adaptive safe zone is 72dp
    s = target_w / bw
    tx = 54 - s * (bx + bw / 2.0)
    ty = 54 - s * (by + bh / 2.0)
    body = "".join(
        '        <path\n'
        '            android:fillColor="%s"\n'
        '            android:fillType="evenOdd"\n'
        '            android:pathData="%s" />\n' % (color, escape(p))
        for p in glyph_paths()
    )
    return (
        vector_head(108, 108, 108, 108)
        + '    <group android:translateX="%s" android:translateY="%s"\n'
          '        android:scaleX="%s" android:scaleY="%s">\n'
        % (num(tx), num(ty), "%.5f" % s, "%.5f" % s)
        + body
        + "    </group>\n</vector>\n"
    )


def vector_background():
    return (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        "<!-- Generated by tools/make_icons.py — edit the script, not this file. -->\n"
        '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
        '    xmlns:aapt="http://schemas.android.com/aapt"\n'
        '    android:width="108dp"\n'
        '    android:height="108dp"\n'
        '    android:viewportWidth="108"\n'
        '    android:viewportHeight="108">\n'
        '    <path android:pathData="M0,0h108v108h-108z">\n'
        '        <aapt:attr name="android:fillColor">\n'
        '            <gradient\n'
        '                android:type="linear"\n'
        '                android:startX="0" android:startY="0"\n'
        '                android:endX="108" android:endY="108">\n'
        '                <item android:offset="0" android:color="%s" />\n'
        '                <item android:offset="1" android:color="%s" />\n'
        '            </gradient>\n'
        '        </aapt:attr>\n'
        '    </path>\n'
        "</vector>\n" % (BG_TOP, BG_BOTTOM)
    )


# --------------------------------------------------------------------------
# legacy bitmap mipmaps, rendered from the same geometry
# --------------------------------------------------------------------------
MIPMAPS = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}


def render_mipmaps():
    from PIL import Image, ImageDraw

    base = 4096
    k = base / VB

    def glyph_mask():
        """White mark as an alpha mask — no holes, blends over the tile."""
        m = Image.new("L", (base, base), 0)
        dr = ImageDraw.Draw(m)
        x, y, w, h = [v * k for v in BUBBLE]
        ro, si = RADIUS_OUTER * k, STROKE * k
        dr.rounded_rectangle([x, y, x + w, y + h], radius=ro, fill=255)
        dr.rounded_rectangle([x + si, y + si, x + w - si, y + h - si],
                             radius=ro - si, fill=0)
        dr.polygon([(TAIL_LEFT * k, 630 * k), (TAIL_LEFT * k, 738 * k),
                    (TAIL_TIP[0] * k, TAIL_TIP[1] * k),
                    (TAIL_RIGHT[0] * k, TAIL_RIGHT[1] * k)], fill=255)
        bw = BAR_W * k
        for cx, bh in BARS:
            x0, y0 = cx * k - bw / 2, BAR_CY * k - bh * k / 2
            dr.rounded_rectangle([x0, y0, x0 + bw, y0 + bh * k],
                                 radius=bw / 2, fill=255)
        return m

    def rgb(hexstr):
        return tuple(int(hexstr[i:i + 2], 16) for i in (1, 3, 5))

    grad = Image.new("RGBA", (base, base))
    gd = ImageDraw.Draw(grad)
    top, bot = rgb(BG_TOP), rgb(BG_BOTTOM)
    for i in range(base):
        t = i / (base - 1)
        gd.line([(0, i), (base, i)],
                fill=tuple(int(top[c] * (1 - t) + bot[c] * t) for c in range(3)) + (255,))

    tile = Image.new("RGBA", (base, base), (0, 0, 0, 0))
    mask = Image.new("L", (base, base), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, base - 1, base - 1],
                                           radius=TILE_RADIUS * k, fill=255)
    tile.paste(grad, (0, 0), mask)
    white = Image.new("RGBA", (base, base), (255, 255, 255, 255))
    tile.paste(white, (0, 0), glyph_mask())

    round_img = Image.new("RGBA", (base, base), (0, 0, 0, 0))
    circle = Image.new("L", (base, base), 0)
    ImageDraw.Draw(circle).ellipse([0, 0, base - 1, base - 1], fill=255)
    round_img.paste(tile, (0, 0), circle)

    for bucket, size in MIPMAPS.items():
        d = os.path.join(RES, "mipmap-" + bucket)
        os.makedirs(d, exist_ok=True)
        tile.resize((size, size), Image.LANCZOS).save(
            os.path.join(d, "ic_launcher.png"), optimize=True)
        round_img.resize((size, size), Image.LANCZOS).save(
            os.path.join(d, "ic_launcher_round.png"), optimize=True)
        print("rendered mipmap-%s @ %dpx" % (bucket, size))


# --------------------------------------------------------------------------
def write(path, text):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        f.write(text)
    print("wrote", os.path.relpath(path, ROOT))


def main():
    write(os.path.join(DESIGN, "balaspeak-logo.svg"), svg_glyph())
    write(os.path.join(DESIGN, "balaspeak-logo-tile.svg"), svg_tile())
    write(os.path.join(RES, "drawable", "balaspeak_logo.xml"), vector_logo_tile_solid())
    write(os.path.join(RES, "drawable-v24", "balaspeak_logo.xml"), vector_logo_tile())
    write(os.path.join(RES, "drawable", "balaspeak_logo_white.xml"), vector_glyph_white())
    write(os.path.join(RES, "drawable", "ic_launcher_foreground.xml"), vector_adaptive_foreground())
    write(os.path.join(RES, "drawable", "ic_launcher_monochrome.xml"), vector_adaptive_foreground())
    write(os.path.join(RES, "drawable", "ic_launcher_background.xml"), vector_background())
    render_mipmaps()


if __name__ == "__main__":
    main()
