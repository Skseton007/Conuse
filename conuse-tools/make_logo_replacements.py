"""
Conuse: replaces every Telegram logo the app shows with Conuse's own plane mark.

Telegram API Terms of Service 2.4: "You must not use the official Telegram logo for your app."
Writes overrides into TMessagesProj_App/src/main/res (resources there win over the upstream
TMessagesProj ones of the same name), so upstream files stay untouched:

  raw/calls_log.json        login "allow call log" dialog: logo in the call-list animation
  raw/qr_code_logo.json     animated logo in the centre of link / call-link QR codes
  raw/plane_logo_plain.json plane in the centre of the QR share screen and on round videos
  raw/qr_login.json         logo inside the QR code of the "link a device" animation
  raw/qr_logo.svg           logo in the centre of generated QR codes
  drawable/wallet_intro_telegram.xml  wallet intro icon
  drawable-*/book_logo.png  small logo on home-screen chat shortcuts
  drawable-*/ic_launcher_dr.png       icon in conversation notifications and calls
  mipmap-*/icon_*_foreground*.png     the app-icon picker (Settings > Appearance / Premium)

Run from the repo root:  python conuse-tools/make_logo_replacements.py
Needs Pillow. The plane outline was traced from mipmap-xxxhdpi/conuse_icon_monochrome.png.
"""
import copy
import json
import math
import os
import sys

from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, "TMessagesProj", "src", "main", "res")
OUT = os.path.join(ROOT, "TMessagesProj_App", "src", "main", "res")

# Conuse plane silhouette, 0..1 box, y down, nose to the upper right (traced from the launcher icon).
PLANE = [(0.8971, 0.0886), (0.9943, 0.1114), (1.0, 0.2029), (0.7371, 0.9057), (0.6, 0.9114), (0.3543, 0.6314),
         (0.2629, 0.7686), (0.2, 0.7686), (0.1314, 0.54), (0.0, 0.3914), (0.0, 0.3114), (0.0343, 0.2714)]
# The fold, drawn in the background colour.
FOLD = [(0.93, 0.16), (0.40, 0.60)]
# The nose points this many degrees above "right"; rotate by it to point the plane to the right.
NOSE_UP_DEG = 42.0

BG = (0x2F, 0x23, 0x5E)       # @color/conuse_icon_background
PLANE_RGB = (0xE4, 0xDE, 0xFF)  # light lavender


def rgb01(c):
    return [round(c[0] / 255.0, 4), round(c[1] / 255.0, 4), round(c[2] / 255.0, 4), 1]


def fit(points, box, rot_deg=0.0):
    """Centre, rotate (clockwise, y down) and scale points so their larger side matches the box's."""
    cx = sum(p[0] for p in PLANE) / len(PLANE)
    cy = sum(p[1] for p in PLANE) / len(PLANE)
    a = math.radians(rot_deg)
    ca, sa = math.cos(a), math.sin(a)
    rp = [((x - cx) * ca - (y - cy) * sa, (x - cx) * sa + (y - cy) * ca) for x, y in points]
    ref = [((x - cx) * ca - (y - cy) * sa, (x - cx) * sa + (y - cy) * ca) for x, y in PLANE]
    minx, maxx = min(p[0] for p in ref), max(p[0] for p in ref)
    miny, maxy = min(p[1] for p in ref), max(p[1] for p in ref)
    bx0, by0, bx1, by1 = box
    s = max(bx1 - bx0, by1 - by0) / max(maxx - minx, maxy - miny)
    ox = (bx0 + bx1) / 2 - (minx + maxx) / 2 * s
    oy = (by0 + by1) / 2 - (miny + maxy) / 2 * s
    return [(round(x * s + ox, 3), round(y * s + oy, 3)) for x, y in rp]


def bbox(vs):
    xs = [v[0] for v in vs]
    ys = [v[1] for v in vs]
    return min(xs), min(ys), max(xs), max(ys)


def lottie_shape(pts):
    return {"i": [[0, 0] for _ in pts], "o": [[0, 0] for _ in pts], "v": [list(p) for p in pts], "c": True}


def area(vs):
    return sum(vs[i][0] * vs[(i + 1) % len(vs)][1] - vs[(i + 1) % len(vs)][0] * vs[i][1] for i in range(len(vs))) / 2


def replace_path(sh, rot_deg=0.0, scale=1.0, hole_in=None):
    """
    Replaces a lottie 'sh' item (static or animated) with the Conuse plane, in each keyframe's own box.
    hole_in: the shape the plane is cut out of (non-zero fill): the plane then winds the other way.
    """
    k = sh["ks"]["k"]

    def one(shape):
        x0, y0, x1, y1 = bbox(shape["v"])
        cx, cy, w, h = (x0 + x1) / 2, (y0 + y1) / 2, (x1 - x0) * scale, (y1 - y0) * scale
        pts = fit(PLANE, (cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2), rot_deg)
        if hole_in is not None and (area(pts) > 0) == (area(hole_in) > 0):
            pts = pts[::-1]
        return lottie_shape(pts)

    if isinstance(k, dict):
        sh["ks"]["k"] = one(k)
    else:
        for kf in k:
            for key in ("s", "e"):
                if key in kf and kf[key]:
                    kf[key] = [one(kf[key][0])]


def load(name):
    with open(os.path.join(SRC, "raw", name), encoding="utf-8") as f:
        return json.load(f)


def save_json(name, data):
    os.makedirs(os.path.join(OUT, "raw"), exist_ok=True)
    with open(os.path.join(OUT, "raw", name), "w", encoding="utf-8") as f:
        json.dump(data, f, separators=(",", ":"))
    print("wrote raw/" + name)


def items(shapes):
    for s in shapes or []:
        yield s
        if s.get("ty") == "gr":
            yield from items(s.get("it"))


def all_layers(j):
    for l in j.get("layers", []):
        yield l
    for a in j.get("assets", []):
        for l in a.get("layers", []) or []:
            yield l


def make_lotties():
    # login "allow call log" dialog: white circle with the plane cut out (merge paths), Path 2 = plane
    j = load("calls_log.json")
    done = 0
    circle = [it for it in items(j["layers"][1]["shapes"]) if it.get("ty") == "sh" and it.get("nm") == "Path 1"][0]["ks"]["k"]["v"]
    for it in items(j["layers"][1]["shapes"]):
        if it.get("ty") == "sh" and it.get("nm") == "Path 2":
            replace_path(it, 0, 0.92, hole_in=circle)
            done += 1
    assert done == 1, "calls_log: plane path not found"
    save_json("calls_log.json", j)

    # QR centre logos: layer "Plane" (rotated by the layer, path points right) + circle gradient
    for name, circle in (("qr_code_logo.json", True), ("plane_logo_plain.json", False)):
        j = load(name)
        planes = [l for l in all_layers(j) if l.get("nm") == "Plane"]
        assert planes, name + ": no Plane layer"
        for l in planes:
            for it in items(l["shapes"]):
                if it.get("ty") == "sh":
                    replace_path(it, NOSE_UP_DEG)
                if circle and it.get("ty") == "fl":
                    it["c"] = {"a": 0, "k": rgb01(PLANE_RGB)}
        if circle:
            n = 0
            for l in all_layers(j):
                for it in items(l.get("shapes")):
                    if it.get("ty") == "gf":
                        light, dark = (0x4A, 0x3A, 0x8E), BG
                        mid = tuple((a + b) // 2 for a, b in zip(light, dark))
                        stops = []
                        for pos, c in ((0, light), (0.5, mid), (1, dark)):
                            stops += [pos] + rgb01(c)[:3]
                        it["g"]["k"] = {"a": 0, "k": stops}
                        n += 1
            assert n, name + ": no circle gradient"
        save_json(name, j)

    # "link a device" animation: a tiny logo in the QR code (layer "Logo" + "Oval for Logo")
    j = load("qr_login.json")
    logos = 0
    for l in all_layers(j):
        if l.get("nm") == "Logo":
            for it in items(l.get("shapes")):
                if it.get("ty") == "sh":
                    replace_path(it, 0, 1.15)
                    logos += 1
                if it.get("ty") == "fl":
                    it["c"] = {"a": 0, "k": rgb01(PLANE_RGB)}
        elif l.get("nm") == "Oval for Logo":
            for it in items(l.get("shapes")):
                if it.get("ty") == "fl":
                    it["c"] = {"a": 0, "k": rgb01(BG)}
    assert logos, "qr_login: no Logo layer"
    save_json("qr_login.json", j)


def svg_points(pts):
    return " ".join("%.2f,%.2f" % p for p in pts)


def make_vectors():
    # QR code centre logo (150x150): circle + plane + fold
    plane = fit(PLANE, (30, 30, 120, 120))
    fold = fit(FOLD, (30, 30, 120, 120))
    svg = ('<?xml version="1.0" encoding="UTF-8"?><svg width="150px" height="150px" viewBox="0 0 150 150" version="1.1" '
           'xmlns="http://www.w3.org/2000/svg"><circle id="Oval" fill="#%02X%02X%02X" cx="75" cy="75" r="75" />'
           '<polygon id="Plane" fill="#%02X%02X%02X" points="%s" />'
           '<polyline id="Fold" fill="none" stroke="#%02X%02X%02X" stroke-width="4" stroke-linecap="round" points="%s" /></svg>'
           % (BG + PLANE_RGB + (svg_points(plane),) + BG + (svg_points(fold),)))
    with open(os.path.join(OUT, "raw", "qr_logo.svg"), "w", encoding="utf-8") as f:
        f.write(svg)
    print("wrote raw/qr_logo.svg")

    # wallet intro icon: white outline, 28x28 like the original
    plane = fit(PLANE, (4.5, 4.5, 23.5, 23.5))
    fold = fit(FOLD, (4.5, 4.5, 23.5, 23.5))
    d = "M" + " L".join("%.3f %.3f" % p for p in plane) + " Z"
    df = "M%.3f %.3f L%.3f %.3f" % (fold[0] + fold[1])
    xml = """<?xml version="1.0" encoding="utf-8"?>
<!-- Conuse: plane mark in place of Telegram's logo (generated by conuse-tools/make_logo_replacements.py). -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="28dp"
    android:height="28dp"
    android:viewportWidth="28"
    android:viewportHeight="28">

    <path
        android:fillColor="#00000000"
        android:strokeColor="#ffffff"
        android:strokeWidth="1.5"
        android:strokeLineJoin="round"
        android:pathData="%s" />

    <path
        android:fillColor="#00000000"
        android:strokeColor="#ffffff"
        android:strokeWidth="1.5"
        android:strokeLineCap="round"
        android:pathData="%s" />
</vector>
""" % (d, df)
    os.makedirs(os.path.join(OUT, "drawable"), exist_ok=True)
    with open(os.path.join(OUT, "drawable", "wallet_intro_telegram.xml"), "w", encoding="utf-8") as f:
        f.write(xml)
    print("wrote drawable/wallet_intro_telegram.xml")


DENSITIES = ["mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi"]


def full_art(d):
    """The launcher icon's two layers (make_launcher_icon.py) in one opaque 108 dp image."""
    im = Image.open(os.path.join(OUT, "mipmap-" + d, "conuse_icon_bg.png")).convert("RGBA")
    im.alpha_composite(Image.open(os.path.join(OUT, "mipmap-" + d, "conuse_icon_foreground.png")).convert("RGBA"))
    return im


def round_icon(size):
    """Conuse launcher look in a circle: what a launcher shows (the middle 72 dp of the 108 dp art)."""
    big = size * 4
    fg = full_art("xxxhdpi")
    w = fg.size[0]
    cut = int(w * 18 / 108)
    fg = fg.crop((cut, cut, w - cut, w - cut)).resize((big, big), Image.LANCZOS)
    im = Image.new("RGBA", (big, big), BG + (255,))
    im.alpha_composite(fg)
    mask = Image.new("L", (big, big), 0)
    ImageDraw.Draw(mask).ellipse((0, 0, big - 1, big - 1), fill=255)
    im.putalpha(mask)
    return im.resize((size, size), Image.LANCZOS)


def make_bitmaps():
    for name in ("book_logo", "ic_launcher_dr"):
        for d in DENSITIES:
            src = [f for f in os.listdir(os.path.join(SRC, "drawable-" + d)) if f.startswith(name + ".")]
            if not src:
                continue
            size = Image.open(os.path.join(SRC, "drawable-" + d, src[0])).size[0]
            os.makedirs(os.path.join(OUT, "drawable-" + d), exist_ok=True)
            round_icon(size).save(os.path.join(OUT, "drawable-" + d, name + ".png"), optimize=True)
        print("wrote drawable-*/%s.png" % name)

    names = []
    for base in ("icon", "icon_3", "icon_5", "icon_6"):
        for suffix in ("_foreground", "_foreground_round", "_foreground_sa"):
            names.append(base + suffix)
    for d in DENSITIES:
        folder = os.path.join(SRC, "mipmap-" + d)
        fg = full_art(d)  # icon picker alternates: opaque art (their XML backgrounds differ)
        for n in names:
            p = os.path.join(folder, n + ".png")
            if not os.path.exists(p):
                continue
            size = Image.open(p).size
            fg.resize(size, Image.LANCZOS).save(os.path.join(OUT, "mipmap-" + d, n + ".png"), optimize=True)
    print("wrote mipmap-*/%s" % ", ".join(names))


if __name__ == "__main__":
    make_lotties()
    make_vectors()
    make_bitmaps()
    sys.exit(0)
