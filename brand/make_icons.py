"""Draws the DeenBites launcher icon and the Orbit wordmark.

    pip install cairosvg pillow
    python3 brand/make_icons.py

The launcher, splash, legacy mipmaps and Play Store icon all come from the star
geometry below. The in-app wordmark is still the Orbit letters. Change a shape
here and run this script; never edit a generated file. OrbitIconTest checks they
still match.
"""
import io
import math
from pathlib import Path

import cairosvg
from PIL import Image

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "app/src/main/res"

# Deep green field chosen for the DeenBites icon, with the gold stroke kept.
GREEN, GOLD = "#133924", "#DAAF51"
VOID, BONE, SIGNAL = "#0B0B0C", "#F2EFE9", "#D9FF3D"

# The wordmark, in the coordinates of the original mark. "it" is one shape because the letters join.
LETTERS = [
    "M32.78 52.06C37.152 52.06 40.45 54.818 40.45 59.72C40.45 64.622 37.152 67.38 32.78 67.38C28.408 67.38 25.11 64.622 25.11 59.72C25.11 54.818 28.408 52.06 32.78 52.06ZM32.8 56.04C31.328 56.04 30.57 57.696 30.57 59.72C30.57 61.744 31.328 63.4 32.8 63.4C34.272 63.4 35.03 61.744 35.03 59.72C35.03 57.696 34.272 56.04 32.8 56.04Z",  # o
    "M40.93 52.24H46.15V55C46.8 53.15 48.05 52.06 49.8 52.06C50.25 52.06 50.68 52.11 51.03 52.22V56.68C50.6 56.58 50.05 56.54 49.5 56.54C47.4 56.54 46.27 57.75 46.27 60.05V67.04H40.93Z",  # r
    "M51.6 47.29H56.95V54.66C57.85 53 59.3 52.06 61.15 52.06C64.75 52.06 66.92 55 66.92 59.65C66.92 64.3 64.75 67.24 61.15 67.24C59.2 67.24 57.65 66.3 56.75 64.66V67.04H51.6ZM59.07 56.15C57.526 56.15 56.73 57.711 56.73 59.62C56.73 61.529 57.526 63.09 59.07 63.09C60.614 63.09 61.41 61.529 61.41 59.62C61.41 57.711 60.614 56.15 59.07 56.15Z",  # b
    "M67.4 52.24H74.66V48.79H79.94V52.24H82.57V56.2H79.94V61.95C79.94 62.83 80.36 63.24 81.15 63.24C81.6 63.24 82.02 63.2 82.37 63.13L82.93 66.88C82 67.21 80.9 67.38 79.7 67.38C76.45 67.38 74.66 65.6 74.66 62.35V56.2H72.8V67.04H67.4Z",  # it
]
DOT = "M69.901 40.63A4.154 4.154 0 1 1 69.901 48.938A4.154 4.154 0 1 1 69.901 40.63Z"
X, Y, W, H = 24.542, 40.030, 58.971, 27.940  # the box around the wordmark

# An adaptive icon is 108 wide and the phone shows the middle 72. The word keeps its original size:
# 80% of the width that shows, 37% of the height, centred. Don't shrink it.
SCALE = 1
TX = 54 - (X + W / 2) * SCALE
TY = 54 - (Y + H / 2) * SCALE

# Star proportions fitted to the reference drawing. Radii are centre-line radii.
# Tip, valley, and the diamond/square that sits on the diamond vertices.
R_TIP, R_VALLEY, R_DIAMOND = 427.0, 265.0, 137.9
# 1.9 times the previous launcher stroke, so the lines still read at 48dp.
STROKE_WIDTH = 1.740
# Outer tip, including the miter. 60dp across leaves a margin inside the tile,
# and a round mask still clears the points. Stroke stays 1.740dp.
SAFE_OUTER = 30.0


def _miter_reach(radius, valley, stroke):
    """How far a mitered tip extends past the centre-line vertex."""
    tip = (0.0, -radius)
    left = (-valley * math.sin(math.radians(22.5)), -valley * math.cos(math.radians(22.5)))
    right = (valley * math.sin(math.radians(22.5)), -valley * math.cos(math.radians(22.5)))

    def unit(p, q):
        dx, dy = q[0] - p[0], q[1] - p[1]
        length = math.hypot(dx, dy)
        return dx / length, dy / length

    ax, ay = unit(tip, left)
    bx, by = unit(tip, right)
    # Interior angle at the tip, then the miter length past the vertex.
    dot = max(-1.0, min(1.0, ax * bx + ay * by))
    half = math.acos(dot) / 2
    return (stroke / 2) / math.sin(half)


def star_scale():
    """Scale the centre-line so the mitered tips land on SAFE_OUTER."""
    lo, hi = 0.01, 0.2
    for _ in range(40):
        scale = (lo + hi) / 2
        reach = _miter_reach(R_TIP * scale, R_VALLEY * scale, STROKE_WIDTH)
        if R_TIP * scale + reach < SAFE_OUTER:
            lo = scale
        else:
            hi = scale
    return (lo + hi) / 2


def star_paths():
    """Centre-line paths of the eight-point star, diamond, square and facet lines."""
    scale = star_scale()
    r, rv, rd = R_TIP * scale, R_VALLEY * scale, R_DIAMOND * scale
    cx = cy = 54.0

    def pol(radius, angle):
        a = math.radians(angle)
        return (cx + radius * math.cos(a), cy + radius * math.sin(a))

    tips = [pol(r, 270 + 45 * k) for k in range(8)]
    valleys = [pol(rv, 270 + 22.5 + 45 * k) for k in range(8)]
    diamond = [(cx, cy - rd), (cx + rd, cy), (cx, cy + rd), (cx - rd, cy)]
    square = [(cx + rd, cy - rd), (cx + rd, cy + rd), (cx - rd, cy + rd), (cx - rd, cy - rd)]

    def fmt(points, close=False):
        body = "M" + "L".join(f"{x:.3f},{y:.3f}" for x, y in points)
        return body + ("Z" if close else "")

    star = []
    for k in range(8):
        star.extend((tips[k], valleys[k]))
    paths = [fmt(star, True), fmt(diamond, True), fmt(square, True)]
    for k in range(4):
        paths.append(fmt([tips[2 * k], diamond[k]]))
        paths.append(fmt([tips[2 * k + 1], square[k]]))
    for k in range(8):
        if k % 2 == 0:
            paths.append(fmt([valleys[k], diamond[k // 2]]))
            paths.append(fmt([valleys[k], square[k // 2]]))
        else:
            paths.append(fmt([valleys[k], square[k // 2]]))
            paths.append(fmt([valleys[k], diamond[(k // 2 + 1) % 4]]))
    return paths, STROKE_WIDTH


def wordmark_vector(note, letter, icon):
    size = (108, 108) if icon else (W, H)
    if icon:
        move = [("scaleX", f"{SCALE:.6f}"), ("scaleY", f"{SCALE:.6f}"), ("translateX", f"{TX:.4f}"), ("translateY", f"{TY:.4f}")]
    else:
        move = [("translateX", f"{-X:.3f}"), ("translateY", f"{-Y:.3f}")]
    w, h = (f"{v:g}" if icon else f"{v:.3f}" for v in size)
    group = "\n".join(f'        android:{k}="{v}"' for k, v in move)
    paths = "\n".join(
        f'        <path\n            android:fillColor="{colour}"\n            android:pathData="{d}" />'
        for colour, d in [(letter, d) for d in LETTERS] + [(SIGNAL, DOT)]
    )
    return f"""<?xml version="1.0" encoding="utf-8"?>
<!-- {note} Generated by brand/make_icons.py. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="{w}dp"
    android:height="{h}dp"
    android:viewportWidth="{w}"
    android:viewportHeight="{h}">
    <group
{group}>
{paths}
    </group>
</vector>
"""


def star_vector(note, colour):
    paths, stroke = star_paths()
    body = "\n".join(
        f'    <path\n        android:fillColor="#00000000"\n        android:strokeColor="{colour}"\n'
        f'        android:strokeWidth="{stroke:.3f}"\n        android:strokeLineJoin="miter"\n'
        f'        android:strokeMiterLimit="8"\n        android:strokeLineCap="butt"\n'
        f'        android:pathData="{d}" />'
        for d in paths
    )
    return f"""<?xml version="1.0" encoding="utf-8"?>
<!-- {note} Generated by brand/make_icons.py. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
{body}
</vector>
"""


def star_svg(shape=""):
    """The part of the icon a phone shows. `shape` clips it for old phones."""
    paths, stroke = star_paths()
    drawn = "".join(
        f'<path d="{d}" fill="none" stroke="{GOLD}" stroke-width="{stroke:.3f}" '
        f'stroke-linejoin="miter" stroke-miterlimit="8" stroke-linecap="butt"/>'
        for d in paths
    )
    clip = f'<clipPath id="c">{shape}</clipPath>' if shape else ""
    use = ' clip-path="url(#c)"' if shape else ""
    return (
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="18 18 72 72">{clip}<g{use}>'
        f'<rect x="18" y="18" width="72" height="72" fill="{GREEN}"/>{drawn}</g></svg>\n'
    )


def png(source, px, path):
    """Drawn 8 times too big, then reduced, so small sizes get smooth edges."""
    big = Image.open(io.BytesIO(cairosvg.svg2png(source.encode(), output_width=px * 8, output_height=px * 8))).convert("RGBA")
    big.resize((px, px), Image.Resampling.BOX).save(path, optimize=True)


def main():
    draw = RES / "drawable"
    (draw / "ic_launcher_foreground.xml").write_text(
        star_vector("The app icon: the DeenBites star, kept inside the adaptive safe zone.", GOLD)
    )
    (draw / "ic_launcher_monochrome.xml").write_text(
        star_vector("Themed-icon layer. The system tints this star.", "#FFFFFFFF")
    )
    (draw / "ic_splash_icon.xml").write_text(
        star_vector("The launch screen mark. Same star and place as the app icon.", GOLD)
    )
    (draw / "ic_orbit_wordmark.xml").write_text(wordmark_vector("The Orbit wordmark for dark surfaces.", BONE, False))
    (draw / "ic_orbit_wordmark_ink.xml").write_text(wordmark_vector("The Orbit wordmark for light surfaces.", VOID, False))
    (RES / "values/ic_launcher_background.xml").write_text(
        '<?xml version="1.0" encoding="utf-8"?>\n<resources>\n    <color name="ic_launcher_background">#133924</color>\n</resources>\n'
    )

    # Android 7 only. Newer phones draw the vector above.
    for density, px in {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}.items():
        folder = RES / f"mipmap-{density}"
        png(star_svg('<rect x="18" y="18" width="72" height="72" rx="16"/>'), px, folder / "ic_launcher.png")
        png(star_svg('<circle cx="54" cy="54" r="36"/>'), px, folder / "ic_launcher_round.png")

    # Google Play rounds the corners itself, so this one is a full square.
    (ROOT / "brand/orbit-icon.svg").write_text(star_svg())
    png(star_svg(), 512, ROOT / "brand/play-store-icon-512.png")


if __name__ == "__main__":
    main()
