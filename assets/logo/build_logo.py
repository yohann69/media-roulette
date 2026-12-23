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
from math import cos, sin, pi, radians, asin, degrees, hypot
from pathlib import Path
from random import Random

HERE = Path(__file__).parent
DRAWABLE = HERE.parent.parent / "android/app/src/main/res/drawable"
IOS_LAYERS = HERE.parent.parent / "frontend/components/molecules/logoLayers.ts"

C = 256.0
SEGMENTS = 6
R_IN, R_OUT = 90.0, 200.0   # wedges, before their rounded border
GAP = 11.0                  # straight gap between two wedges
ROUND = 15.0                # corner radius of the wedges

# Flat colours. (colour, its grain) for each wedge pair: photo, video, mix
HUES = [("#FF9A1F", "#E9780A"), ("#F2456F", "#CC2653"), ("#2E7CF0", "#1B5CC9")]
INK, OFF = "#1D1A33", "#FFF8EC"


def pt(r, deg, cx=C, cy=C):
    a = radians(deg - 90)
    return cx + r * cos(a), cy + r * sin(a)


def f(*v):
    return " ".join(f"{x:.2f}".rstrip("0").rstrip(".") for x in v)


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


def poly(points, cx, cy, deg):
    """Closed outline through points drawn around (0, 0), turned and moved to (cx, cy)."""
    a = radians(deg)
    return "M" + "L".join(f(cx + x * cos(a) - y * sin(a), cy + x * sin(a) + y * cos(a)) for x, y in points) + "Z"


def box(x, y, w, h, r, n=7):
    """Points of a rounded rectangle, so that it can be turned."""
    out = []
    for cx, cy, a0 in ((x + w - r, y + r, -90), (x + w - r, y + h - r, 0), (x + r, y + h - r, 90), (x + r, y + r, 180)):
        out += [(cx + r * cos(radians(a0 + 90 * i / n)), cy + r * sin(radians(a0 + 90 * i / n))) for i in range(n + 1)]
    return out


def icon(kind, mid, add, colour):
    """Every icon stands on the wheel's centre, as if it were pulled by it: upright once under the pointer."""
    cx, cy = pt(136, mid)  # Low enough to stay clear of the pointer.
    at = lambda x, y: (cx + x * cos(radians(mid)) - y * sin(radians(mid)), cy + x * sin(radians(mid)) + y * cos(radians(mid)))
    if kind == "photo":
        add(poly(box(-26, -15, 52, 37, 10), cx, cy, mid) + poly(box(-11, -23, 22, 16, 6), cx, cy, mid), fill=OFF)
        add(circle(*at(0, 3.5), 10.5), fill=colour)
        add(circle(*at(0, 3.5), 4.6), fill=OFF)
    elif kind == "video":
        add(poly([(-12, -17), (17, 0), (-12, 17)], cx, cy, mid), fill=OFF, stroke=OFF, width=11)
    else:
        add(poly(box(-23, -23, 46, 46, 12), cx, cy, mid), fill=OFF)
        add("".join(circle(*at(x, y), 4.4) for x, y in ((-10.5, -10.5), (10.5, -10.5), (0, 0), (-10.5, 10.5), (10.5, 10.5))), fill=colour)


def grain(mid, seed, tries=2600):
    """Fine grain in a darker tone of the wedge, gathered towards the bottom right like a soft shadow."""
    rnd, dots = Random(seed), []
    ri, ro = R_IN + 1.5, R_OUT - 1.5
    ox, oy = pt(150, mid)
    for _ in range(tries):
        turn = rnd.uniform(-30, 30)
        r = (ri * ri + (ro * ro - ri * ri) * rnd.random()) ** 0.5
        x, y = pt(r, mid + turn)
        shade = 0.32 + 0.5 * ((x - ox) * 0.5 + (y - oy) * 0.86) / 70
        if rnd.random() > max(0, shade) ** 1.7:
            continue
        # Stay inside the wedge and its rounded corners.
        side, edge = r * sin(radians(30 - abs(turn))) - GAP / 2, min(r - R_IN, R_OUT - r)
        if side < 1.5 or (side < ROUND and edge < ROUND and hypot(ROUND - side, ROUND - edge) > ROUND - 1.5):
            continue
        size, at = rnd.uniform(0.6, 1.35), rnd.uniform(0, 6.28)
        q = [(size * cos(at + 1.2566 * i), size * sin(at + 1.2566 * i)) for i in range(5)]
        dots.append(f"M{x + q[0][0]:.1f} {y + q[0][1]:.1f}l" + " ".join(f"{b[0] - a[0]:.1f} {b[1] - a[1]:.1f}" for a, b in zip(q, q[1:])) + "z")
    # Android refuses very long paths.
    return ["".join(dots[i:i + 500]) for i in range(0, len(dots), 500)]


QUESTION = "M229 237C229 217 241 206 257 206C274 206 286 217 286 233C286 253 258 254 258 275"
DOT = circle(258, 302, 10.8)
POINTER = "M230 34Q230 18 246 18H266Q282 18 282 34Q282 44 277 54L263 80Q256 91 249 80L235 54Q230 44 230 34Z"


# ── Layers: a neutral list both writers understand ─────────────────────────
# dict(d, fill, stroke, width, alpha, evenodd); a paint is "#hex" or ("lin", x1,y1,x2,y2, stops) / ("rad", cx,cy,r, stops)

def layers(*parts):
    """The logo's layers, or only some `parts` of it ("wheel", "hub", "pointer") for the animated wheel."""
    out = []
    want = lambda part: not parts or part in parts
    add = lambda d, fill=None, stroke=None, width=0, alpha=1.0, evenodd=False: out.append(
        dict(d=d, fill=fill, stroke=stroke, width=width, alpha=alpha, evenodd=evenodd))

    if want("wheel"):
        add(circle(C, C, 222), fill=INK)
        for i in range(SEGMENTS):
            d, mid = wedge(i)
            colour, shade = HUES[i % 3]
            add(d, fill=colour, stroke=colour, width=ROUND * 2)
            for dots in grain(mid, i + 5):
                add(dots, fill=shade)
            icon(["photo", "video", "mix"][i % 3], mid, add, colour)

    if want("hub"):
        add(circle(C, C, 76), fill=OFF)
        add(QUESTION, stroke=INK, width=19)
        add(DOT, fill=INK)

    if want("pointer"):
        add(POINTER, fill=INK, stroke=INK, width=13)
        add(POINTER, fill=OFF)
        add(circle(C, 41, 7.5), fill=HUES[1][0])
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


BACKGROUND = "#FFC94D"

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
