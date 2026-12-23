#!/usr/bin/env python3
"""
Media Roulette logo: one geometry, every format.

    python3 assets/logo/build_logo.py

Writes, next to this file:
  logo.svg                 the full logo (transparent background)
  icon.svg                 square app icon (iOS, stores): logo on its background
  icon-foreground.svg      Android adaptive icon foreground
  icon-monochrome.svg      themed icon / notifications / single-colour prints
plus the Android vector drawables (android/app/src/main/res/drawable/) and the layers
of the iOS app's animated wheel (frontend/components/molecules/logoLayers.ts).
"""
from math import cos, sin, pi, radians, asin, degrees
from pathlib import Path

HERE = Path(__file__).parent
DRAWABLE = HERE.parent.parent / "android/app/src/main/res/drawable"
IOS_LAYERS = HERE.parent.parent / "frontend/components/molecules/logoLayers.ts"

C = 256.0
SEGMENTS = 6
R_IN, R_OUT = 92.0, 190.0   # wedges, before their rounded border
GAP = 13.0                  # straight gap between two wedges
ROUND = 17.0                # corner radius of the wedges

# (light, dark) for each wedge pair: photo, video, mix
HUES = [("#FFC53D", "#FF6B1A"), ("#FF5FA8", "#8B2BFF"), ("#3DDCFF", "#1F5BFF")]
INK_TOP, INK_BOTTOM = "#3B2A8F", "#150B3D"


def pt(r, deg, cx=C, cy=C):
    a = radians(deg - 90)
    return cx + r * cos(a), cy + r * sin(a)


def f(*v):
    return " ".join(f"{x:.2f}".rstrip("0").rstrip(".") for x in v)


def cookie(r, lobes=12, depth=0.055, cx=C, cy=C):
    """Soft scalloped disc: the Material "cookie" silhouette of the wheel."""
    n = lobes * 2
    pts = [pt(r * (1 if i % 2 == 0 else 1 - depth * 2), 360 / n * i, cx, cy) for i in range(n)]
    mids = [((pts[i][0] + pts[(i + 1) % n][0]) / 2, (pts[i][1] + pts[(i + 1) % n][1]) / 2) for i in range(n)]
    d = f"M{f(*mids[-1])}"
    for i in range(n):
        d += f"Q{f(*pts[i])} {f(*mids[i])}"
    return d + "Z"


def wedge(i, r_in=R_IN, r_out=R_OUT, inset=ROUND, gap=GAP):
    """Ring segment with parallel gaps, shrunk by `inset` (its rounded stroke grows it back)."""
    half = 180 / SEGMENTS
    mid = i * 2 * half + half
    ri, ro, g = r_in + inset, r_out - inset, gap / 2 + inset
    ai, ao = half - degrees(asin(g / ri)), half - degrees(asin(g / ro))
    p = [pt(ri, mid - ai), pt(ro, mid - ao), pt(ro, mid + ao), pt(ri, mid + ai)]
    return (f"M{f(*p[0])}L{f(*p[1])}A{f(ro, ro)} 0 0 1 {f(*p[2])}L{f(*p[3])}A{f(ri, ri)} 0 0 0 {f(*p[0])}Z", mid)


def circle(cx, cy, r):
    return f"M{f(cx - r, cy)}A{f(r, r)} 0 1 1 {f(cx + r, cy)}A{f(r, r)} 0 1 1 {f(cx - r, cy)}Z"


def rrect(x, y, w, h, r):
    return (f"M{f(x + r, y)}H{f(x + w - r)}A{f(r, r)} 0 0 1 {f(x + w, y + r)}V{f(y + h - r)}"
            f"A{f(r, r)} 0 0 1 {f(x + w - r, y + h)}H{f(x + r)}A{f(r, r)} 0 0 1 {f(x, y + h - r)}V{f(y + r)}"
            f"A{f(r, r)} 0 0 1 {f(x + r, y)}Z")


def icon(kind, cx, cy):
    """White glyphs, about 46 units wide, holes cut with even-odd."""
    if kind == "photo":
        return (rrect(cx - 24, cy - 14, 48, 34, 10) + rrect(cx - 10, cy - 21, 20, 14, 6) + "", circle(cx, cy + 3, 9.5))
    if kind == "video":
        x, y = cx - 13, cy
        return (f"M{f(x, y - 17)}Q{f(x, y - 24)} {f(x + 6, y - 20.5)}L{f(x + 31, y - 4)}Q{f(x + 36, y)} {f(x + 31, y + 4)}"
                f"L{f(x + 6, y + 20.5)}Q{f(x, y + 24)} {f(x, y + 17)}Z", "")
    # mix: a four-point sparkle
    s, k = 25, 5
    return (f"M{f(cx, cy - s)}Q{f(cx + k, cy - k)} {f(cx + s, cy)}Q{f(cx + k, cy + k)} {f(cx, cy + s)}"
            f"Q{f(cx - k, cy + k)} {f(cx - s, cy)}Q{f(cx - k, cy - k)} {f(cx, cy - s)}Z", "")


QUESTION = "M231 238C231 221 242 211 257 211C273 211 284 221 284 235C284 254 258 254 258 274"
DOT = circle(258, 300, 9.2)


def pointer(top=16.0, w=30.0, tip=82.0):
    """Rounded marker pointing into the wheel."""
    return (f"M{f(C - w, top + 22)}Q{f(C - w, top)} {f(C - w + 22, top)}H{f(C + w - 22)}Q{f(C + w, top)} {f(C + w, top + 22)}"
            f"Q{f(C + w, top + 32)} {f(C + w - 7, top + 42)}L{f(C + 11, tip - 8)}Q{f(C, tip + 7)} {f(C - 11, tip - 8)}"
            f"L{f(C - w + 7, top + 42)}Q{f(C - w, top + 32)} {f(C - w, top + 22)}Z")


# ── Layers: a neutral list both writers understand ─────────────────────────
# dict(d, fill, stroke, width, alpha, evenodd); a paint is "#hex" or ("lin", x1,y1,x2,y2, stops) / ("rad", cx,cy,r, stops)

def layers(*parts):
    """The logo's layers, or only some `parts` of it ("wheel", "hub", "pointer") for the animated wheel."""
    out = []
    want = lambda part: not parts or part in parts
    add = lambda d, fill=None, stroke=None, width=0, alpha=1.0, evenodd=False: out.append(
        dict(d=d, fill=fill, stroke=stroke, width=width, alpha=alpha, evenodd=evenodd))

    if want("wheel"):
        # Wheel body: depth comes from two offset cookies and a lit rim.
        add(cookie(232, cy=C + 9), fill="#0C0527", alpha=0.55)
        add(cookie(232), fill=("lin", 256, 24, 256, 488, [(0, "#6A4DFF"), (0.45, INK_TOP), (1, INK_BOTTOM)]))
        add(cookie(220), fill=("lin", 256, 36, 256, 476, [(0, "#2A1A73"), (1, "#0F0730")]))

        for i in range(SEGMENTS):
            d, mid = wedge(i)
            light, dark = HUES[i % 3]
            a, b = pt(R_OUT, mid), pt(R_IN, mid)
            paint = ("lin", *a, *b, [(0, light), (1, dark)])
            add(d, fill=paint, stroke=paint, width=ROUND * 2)
            # Gloss: a soft light along the outer edge of each wedge.
            half = 180 / SEGMENTS - 9.5
            r = R_OUT - 11
            p, q = pt(r, mid - half), pt(r, mid + half)
            add(f"M{f(*p)}A{f(r, r)} 0 0 1 {f(*q)}", stroke="#FFFFFF", width=6, alpha=0.38)

        for i in range(SEGMENTS):
            _, mid = wedge(i)
            x, y = pt((R_IN + R_OUT) / 2 + 3, mid)
            body, hole = icon(["photo", "video", "mix"][i % 3], x, y)
            add(body, fill="#FFFFFF")
            if hole:
                add(hole, fill=HUES[i % 3][1])
                add(circle(x, y + 3, 4), fill="#FFFFFF")

    if want("hub"):
        # Hub: a camera lens with the question at its heart.
        add(circle(C, C + 5, 80), fill="#0C0527", alpha=0.5)
        add(circle(C, C, 79), fill=("lin", 256, 177, 256, 335, [(0, "#FFFFFF"), (1, "#D9D0FF")]))
        add(circle(C, C, 66), fill=("rad", 240, 226, 104, [(0, "#7C5CFF"), (0.55, "#3B1FA8"), (1, "#150B3D")]))
        add(circle(C, C, 60), stroke=("lin", 256, 196, 256, 316, [(0, "#8FE9FF"), (0.6, "#4A2BD8"), (1, "#FF5FA8")]), width=3.5, alpha=0.85)
        add(QUESTION, stroke="#FFFFFF", width=17)
        add(DOT, fill="#FFFFFF")
        add("M211 246A46 46 0 0 1 229 216", stroke="#FFFFFF", width=7, alpha=0.55)

    if want("pointer"):
        add(pointer(top=21, tip=87), fill="#0C0527", alpha=0.45)
        add(pointer(), fill=INK_TOP, stroke=INK_TOP, width=9)  # Keeps the white pointer visible on white.
        add(pointer(), fill=("lin", 256, 16, 256, 86, [(0, "#FFFFFF"), (1, "#E3DBFF")]))
        add(circle(C, 50, 11), fill=("lin", 256, 39, 256, 61, [(0, HUES[0][0]), (1, HUES[0][1])]))
    return out


def mono_layers():
    """One colour, no gradients: bold enough at 24 px."""
    out = []
    for i in range(SEGMENTS):
        d, _ = wedge(i, r_in=104, r_out=212, inset=16, gap=20)
        out.append(dict(d=d, fill="#FFFFFF", stroke="#FFFFFF", width=32, alpha=1, evenodd=False))
    out.append(dict(d="M226 236C226 217 239 205 257 205C275 205 288 217 288 234C288 256 258 256 258 280", fill=None, stroke="#FFFFFF", width=22, alpha=1, evenodd=False))
    out.append(dict(d=circle(258, 310, 12), fill="#FFFFFF", stroke=None, width=0, alpha=1, evenodd=False))
    return out


# ── SVG ────────────────────────────────────────────────────────────────────

def svg(items, scale=1.0, background=None, title="Media Roulette"):
    defs, body, ids = [], [], {}

    def paint(p):
        if p is None:
            return "none"
        if isinstance(p, str):
            return p
        key = repr(p)
        if key not in ids:
            ids[key] = f"g{len(ids)}"
            stops = "".join(f'<stop offset="{o}" stop-color="{c}"/>' for o, c in p[-1])
            if p[0] == "lin":
                defs.append(f'<linearGradient id="{ids[key]}" gradientUnits="userSpaceOnUse" x1="{f(p[1])}" y1="{f(p[2])}" x2="{f(p[3])}" y2="{f(p[4])}">{stops}</linearGradient>')
            else:
                defs.append(f'<radialGradient id="{ids[key]}" gradientUnits="userSpaceOnUse" cx="{f(p[1])}" cy="{f(p[2])}" r="{f(p[3])}">{stops}</radialGradient>')
        return f"url(#{ids[key]})"

    for l in items:
        attrs = f'd="{l["d"]}" fill="{paint(l["fill"])}"'
        if l["stroke"]:
            attrs += f' stroke="{paint(l["stroke"])}" stroke-width="{f(l["width"])}" stroke-linecap="round" stroke-linejoin="round"'
        if l["alpha"] < 1:
            attrs += f' opacity="{l["alpha"]}"'
        body.append(f"<path {attrs}/>")
    bg = ""
    if background:
        bg = f'<rect width="512" height="512" fill="{paint(background)}"/>'
    t = 256 * (1 - scale)
    group = f'<g transform="translate({f(t, t)}) scale({scale})">' if scale != 1 else "<g>"
    return (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 512 512">'
            f"{f'<title>{title}</title>' if title else ''}<defs>{''.join(defs)}</defs>{bg}{group}{''.join(body)}</g></svg>\n")


# ── Android vector drawables ───────────────────────────────────────────────

def vector(items, scale=1.0, size=108):
    def grad(name, p):
        stops = "".join(f'<item android:offset="{o}" android:color="{c}"/>' for o, c in p[-1])
        if p[0] == "lin":
            geo = f'android:type="linear" android:startX="{f(p[1])}" android:startY="{f(p[2])}" android:endX="{f(p[3])}" android:endY="{f(p[4])}"'
        else:
            geo = f'android:type="radial" android:centerX="{f(p[1])}" android:centerY="{f(p[2])}" android:gradientRadius="{f(p[3])}"'
        return f'<aapt:attr name="android:{name}"><gradient {geo}>{stops}</gradient></aapt:attr>'

    paths = []
    for l in items:
        attrs, kids = f'android:pathData="{l["d"]}"', ""
        for name, p in (("fillColor", l["fill"]), ("strokeColor", l["stroke"])):
            if isinstance(p, str):
                attrs += f' android:{name}="{p}"'
            elif p:
                kids += grad(name, p)
        if l["fill"] and l["alpha"] < 1:
            attrs += f' android:fillAlpha="{l["alpha"]}"'
        if l["stroke"]:
            attrs += f' android:strokeWidth="{f(l["width"])}" android:strokeLineCap="round" android:strokeLineJoin="round"'
            if l["alpha"] < 1:
                attrs += f' android:strokeAlpha="{l["alpha"]}"'
        paths.append(f"<path {attrs}>{kids}</path>" if kids else f"<path {attrs}/>")
    return ('<?xml version="1.0" encoding="utf-8"?>\n<!-- Generated by assets/logo/build_logo.py -->\n'
            f'<vector xmlns:android="http://schemas.android.com/apk/res/android" xmlns:aapt="http://schemas.android.com/aapt" '
            f'android:width="{size}dp" android:height="{size}dp" android:viewportWidth="512" android:viewportHeight="512">\n'
            f'<group android:pivotX="256" android:pivotY="256" android:scaleX="{scale}" android:scaleY="{scale}">\n'
            + "\n".join(paths) + "\n</group>\n</vector>\n")


BACKGROUND = ("rad", 256, 180, 400, [(0, "#FFF1DE"), (0.55, "#FFD9C2"), (1, "#F3B8E6")])

if __name__ == "__main__":
    (HERE / "logo.svg").write_text(svg(layers()))
    (HERE / "icon.svg").write_text(svg(layers(), 0.84, BACKGROUND))
    (HERE / "icon-foreground.svg").write_text(svg(layers(), 0.60))
    (HERE / "icon-monochrome.svg").write_text(svg(mono_layers(), 0.60))
    DRAWABLE.mkdir(parents=True, exist_ok=True)
    (DRAWABLE / "ic_logo.xml").write_text(vector(layers(), 1, 240))
    for part in ("wheel", "hub", "pointer"):
        (DRAWABLE / f"ic_wheel_{part}.xml").write_text(vector(layers(part), 1, 320))
    (DRAWABLE / "ic_launcher_foreground.xml").write_text(vector(layers(), 0.60))
    (DRAWABLE / "ic_launcher_monochrome.xml").write_text(vector(mono_layers(), 0.60))
    bg = dict(d="M0 0H512V512H0Z", fill=BACKGROUND, stroke=None, width=0, alpha=1, evenodd=False)
    (DRAWABLE / "ic_launcher_background.xml").write_text(vector([bg]))
    lines = "\n".join(f"export const {part.upper()} = `{svg(layers(part), title=None).strip()}`;" for part in ("wheel", "hub", "pointer"))
    IOS_LAYERS.write_text("// Generated by assets/logo/build_logo.py\n" + lines + "\n")
    print("ok")
