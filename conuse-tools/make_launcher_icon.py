"""
Conuse launcher icon (circle look, 2026-12-15): the plane from the icon art is cut out and put,
smaller, in the middle of a round purple field, so no launcher mask cuts its tips.

  mipmap-*/conuse_icon_bg.png          adaptive background: purple radial field + stars (full bleed)
  mipmap-*/conuse_icon_foreground.png  adaptive foreground: the plane + soft shadow, transparent,
                                       inside the 66 dp safe circle
  mipmap-*/ic_launcher(_round).png     legacy icons (Android 7 and older): a circle

Then run make_logo_replacements.py (bitmaps part) so notification/shortcut/icon-picker logos
follow. Usage: python make_launcher_icon.py [path/to/icon-source.png] [preview-folder]
"""
import os
import sys

import numpy as np
from PIL import Image, ImageDraw, ImageFilter
from scipy import ndimage
from scipy.spatial import ConvexHull

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
OUT = os.path.join(ROOT, "TMessagesProj_App", "src", "main", "res")
SOURCE = sys.argv[1] if len(sys.argv) > 1 else os.path.join(ROOT, "..", "assets", "icon-source.png")
PREVIEW = sys.argv[2] if len(sys.argv) > 2 else None

DENS = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}
S = 4 * 108 * 2           # work canvas: 108 dp at 8 px/dp
PX = S / 108.0            # px per dp on the work canvas
PLANE_RADIUS_DP = 22.5    # farthest plane pixel from the centre (safe circle = 33 dp)

CENTER = np.array([74, 58, 150])   # field colour behind the plane
EDGE = np.array([33, 24, 78])      # field colour at the circle's edge (36 dp)
OUTER = np.array([26, 19, 62])     # beyond the circle (only seen on square-ish masks)


def cut_plane():
    """The plane from the art, RGBA, cropped to its pixels (soft edges, no stars)."""
    src = Image.open(SOURCE).convert("RGB")
    a = np.asarray(src).astype(np.float32)
    lum = 0.299 * a[..., 0] + 0.587 * a[..., 1] + 0.114 * a[..., 2]
    # bright paper = the plane's outline; its convex hull keeps the glow around it out
    bright = lum > 105
    lab, n = ndimage.label(bright)
    sizes = ndimage.sum(bright, lab, range(1, n + 1))
    paper = lab == (1 + int(np.argmax(sizes)))
    ys, xs = np.nonzero(paper)
    hull = ConvexHull(np.column_stack([xs, ys]))
    hull_mask = Image.new("L", src.size, 0)
    ImageDraw.Draw(hull_mask).polygon([(float(xs[i]), float(ys[i])) for i in hull.vertices], fill=255)
    inside = ndimage.binary_erosion(np.asarray(hull_mask) > 0, iterations=1)
    # the darker inner fold under the arch is plane too (still bright-ish, connected, inside the hull)
    core = ((lum > 66) & inside) | paper
    lab, n = ndimage.label(core)
    sizes = ndimage.sum(core, lab, range(1, n + 1))
    main = lab == (1 + int(np.argmax(sizes)))
    holes = ndimage.binary_fill_holes(main) & ~main
    hl, hn = ndimage.label(holes)
    for i in range(1, hn + 1):  # only pin-holes; the open notch between the wings stays see-through
        if ndimage.sum(holes, hl, i) < 120:
            main |= hl == i
    near = ndimage.binary_dilation(main, iterations=2)
    ramp = np.clip((lum - 36.0) / (66.0 - 36.0), 0, 1) * ndimage.binary_dilation(inside, iterations=2)
    alpha = np.where(main, 1.0, np.where(near, ramp, 0.0))
    alpha = ndimage.gaussian_filter(alpha, 0.6) * near
    ys, xs = np.nonzero(alpha > 0.02)
    y0, y1, x0, x1 = ys.min(), ys.max() + 1, xs.min(), xs.max() + 1
    rgba = np.dstack([a, alpha * 255.0])[y0:y1, x0:x1]
    return Image.fromarray(np.clip(rgba, 0, 255).astype(np.uint8), "RGBA")


def field():
    """Background layer: radial purple field + a few stars, full bleed."""
    yy, xx = np.mgrid[0:S, 0:S].astype(np.float32)
    r_dp = np.hypot(xx - S / 2, yy - S / 2) / PX
    t = np.clip(r_dp / 36.0, 0, 1) ** 1.35
    col = CENTER[None, None, :] * (1 - t[..., None]) + EDGE[None, None, :] * t[..., None]
    out = np.clip((r_dp - 36.0) / 18.0, 0, 1)[..., None]
    col = col * (1 - out) + OUTER[None, None, :] * out
    im = Image.fromarray(col.astype(np.uint8), "RGB").convert("RGBA")
    rnd = np.random.RandomState(7)
    stars = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(stars)
    placed = 0
    while placed < 26:
        ang = rnd.uniform(0, 2 * np.pi)
        rad = rnd.uniform(15, 33) * PX
        x, y = S / 2 + rad * np.cos(ang), S / 2 + rad * np.sin(ang)
        size = rnd.choice([0.35, 0.45, 0.55, 0.75]) * PX
        alpha = int(rnd.uniform(110, 235))
        d.ellipse((x - size, y - size, x + size, y + size), fill=(236, 232, 255, alpha))
        placed += 1
    stars = stars.filter(ImageFilter.GaussianBlur(0.35 * PX))
    im.alpha_composite(stars)
    return im


def plane_layer(plane):
    """Foreground layer: the plane centred and scaled into the safe circle, with a soft shadow."""
    a = np.asarray(plane)[..., 3] > 40
    ys, xs = np.nonzero(a)
    cx, cy = (xs.min() + xs.max()) / 2.0, (ys.min() + ys.max()) / 2.0
    far = np.max(np.hypot(xs - cx, ys - cy))
    scale = PLANE_RADIUS_DP * PX / far
    w, h = plane.size
    big = plane.convert("RGBa").resize((max(1, round(w * scale)), max(1, round(h * scale))), Image.LANCZOS).convert("RGBA")
    ox = round(S / 2 - cx * scale)
    oy = round(S / 2 - cy * scale)
    layer = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    shadow_a = Image.new("L", (S, S), 0)
    shadow_a.paste(big.split()[3], (ox + round(1.2 * PX), oy + round(2.2 * PX)))
    shadow_a = shadow_a.filter(ImageFilter.GaussianBlur(2.2 * PX)).point(lambda v: int(v * 0.55))
    shadow = Image.new("RGBA", (S, S), (8, 5, 26, 255))
    shadow.putalpha(shadow_a)
    layer.alpha_composite(shadow)
    layer.alpha_composite(big, (ox, oy))
    return layer


def down(im, px):
    return im.convert("RGBa").resize((px, px), Image.LANCZOS).convert("RGBA")


def circle(full, px):
    """Legacy icon: the visible 72 dp in a circle with a 2 dp margin (48 dp icon)."""
    c = full.crop((round(18 * PX), round(18 * PX), round(90 * PX), round(90 * PX)))
    n = c.size[0]
    mask = Image.new("L", (n, n), 0)
    m = round(n * 2 / 48.0)
    ImageDraw.Draw(mask).ellipse((m, m, n - 1 - m, n - 1 - m), fill=255)
    c.putalpha(mask)
    return down(c, px)


def main():
    plane = cut_plane()
    bg = field()
    fg = plane_layer(plane)
    full = bg.copy()
    full.alpha_composite(fg)
    for d, k in DENS.items():
        folder = os.path.join(OUT, "mipmap-" + d)
        os.makedirs(folder, exist_ok=True)
        n = round(108 * k)
        down(bg, n).convert("RGB").save(os.path.join(folder, "conuse_icon_bg.png"), optimize=True)
        down(fg, n).save(os.path.join(folder, "conuse_icon_foreground.png"), optimize=True)
        leg = circle(full, round(48 * k))
        leg.save(os.path.join(folder, "ic_launcher.png"), optimize=True)
        leg.save(os.path.join(folder, "ic_launcher_round.png"), optimize=True)
    print("wrote mipmap-*/conuse_icon_bg.png, conuse_icon_foreground.png, ic_launcher(_round).png")
    if PREVIEW:
        os.makedirs(PREVIEW, exist_ok=True)
        f = down(full, 432)
        f.save(os.path.join(PREVIEW, "full.png"))
        sheet = Image.new("RGBA", (432 * 3 + 40, 432), (245, 245, 245, 255))
        v = f.crop((72, 72, 360, 360)).resize((432, 432), Image.LANCZOS)  # what a launcher shows (72 dp)
        for i, shape in enumerate(("circle", "squircle", "rounded")):
            mask = Image.new("L", (432, 432), 0)
            dr = ImageDraw.Draw(mask)
            if shape == "circle":
                dr.ellipse((0, 0, 431, 431), fill=255)
            elif shape == "squircle":
                dr.rounded_rectangle((0, 0, 431, 431), radius=150, fill=255)
            else:
                dr.rounded_rectangle((0, 0, 431, 431), radius=70, fill=255)
            t = v.copy()
            t.putalpha(mask)
            sheet.alpha_composite(t, (i * (432 + 20), 0))
        sheet.save(os.path.join(PREVIEW, "masks.png"))
        print("preview in", PREVIEW)


if __name__ == "__main__":
    main()
