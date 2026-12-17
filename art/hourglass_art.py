"""Black steel hourglass for Retro Clock's stopwatch.

Layers (all 700 x 1100, centre 350,550, neck at y=550):
  hg_back.png   back post seen through the glass + faint back of the glass
  hg_glass.png  front glass: rim light, curved streak highlights
  hg_frame.png  top/bottom steel caps and the two front posts
  sand_grain.png  seamless speckle texture laid over the glowing sand in the app
The glass profile MUST match HourglassView.halfWidth() in the app.
"""
import sys, os, math
import numpy as np, cv2
from PIL import Image
from common import *
import common
common.env.__defaults__ = ((0.16, 0.16, 0.18),)

OUT = sys.argv[1] if len(sys.argv) > 1 else 'out_hg'
os.makedirs(OUT, exist_ok=True)
W, H = 700, 1100
CX, CY = 350, 550
RX, NECK = 215.0, 9.0
GLASS_END = 445.0


def half_width(a):
    """Half-width of the glass at distance a from the neck (same formula as the app):
    a slow funnel out of the neck, widest about 60% of the way up, then a round shoulder."""
    t = np.clip(np.abs(a) / GLASS_END, 0, 1)
    k = 0.6
    rise = np.sin(np.pi / 2 * np.clip(t / k, 0, 1)) ** 1.7
    shoulder = np.sqrt(np.clip(1 - ((t - k) / (1 - k)) ** 2, 0, 1))
    base = RX * np.where(t < k, rise, shoulder)
    return np.sqrt(base ** 2 + NECK ** 2) * (np.abs(a) <= GLASS_END)


def bevel_height(mask, bevel):
    m = (mask > 0.5).astype(np.uint8)
    d = cv2.distanceTransform(m, cv2.DIST_L2, 5)
    t = np.clip(d / bevel, 0, 1)
    return blur(bevel * np.sqrt(1 - (1 - t) ** 2), 1.5)


def black_steel(n, brushed=None):
    c = chrome(n, tint=(0.42, 0.43, 0.46))
    if brushed is not None:
        c = c * (1 + 0.06 * brushed[..., None])
    return np.clip(c, 0, 1)


x, y, _, _ = grid(W, H, 0, 0)
dx = x - CX
a = y - CY
hw = half_width(a)
glass_m = np.clip(hw - np.abs(dx) + 0.5, 0, 1) * (np.abs(a) <= GLASS_END)
u = np.where(hw > 1, dx / np.maximum(hw, 1), 0)


def post(px, r, back=False):
    """A turned steel spindle between the caps: cylinder with rings near each end."""
    ys = y
    prof = np.full_like(ys, r)
    for c0 in (150, 185, 915, 950):
        prof = prof + 7 * np.exp(-((ys - c0) / 9) ** 2)
    prof = prof - 4 * np.exp(-((ys - 550) / 220) ** 2)
    inside = (ys > 100) & (ys < 1000)
    d = np.abs(x - px)
    m = np.clip(prof - d + 0.5, 0, 1) * inside
    h = np.sqrt(np.clip(prof ** 2 - d ** 2, 0, None)) * inside
    col = black_steel(normals(blur(h, 0.8)))
    if back:
        col = col * 0.45
    return col, m


# ---------------- back: rear post + back wall of the glass ----------------
rgb, al = np.zeros((H, W, 3)), np.zeros((H, W))
pc, pm = post(CX, 13, back=True)
rgb, al = over(rgb, al, pc, pm)
back_tint = glass_m * 0.10
rgb, al = over(rgb, al, np.broadcast_to(np.array([0.05, 0.05, 0.06]), (H, W, 3)), back_tint)
inner = np.exp(-((u - 0.45) / 0.10) ** 2) * glass_m * 0.07
rgb, al = over(rgb, al, np.ones((H, W, 3)), inner)
to_image(rgb, al).save(f'{OUT}/hg_back.png')

# ---------------- front glass ----------------
rgb, al = np.zeros((H, W, 3)), np.zeros((H, W))
streak = (np.exp(-((u + 0.56) / 0.09) ** 2) * 0.38 + np.exp(-((u + 0.40) / 0.025) ** 2) * 0.5 +
          np.exp(-((u - 0.74) / 0.05) ** 2) * 0.22)
rim = np.exp(-((np.abs(u) - 0.97) / 0.035) ** 2) * 0.6
neck = np.exp(-(a / 40) ** 2) * 0.35 * glass_m
bulb_top = np.exp(-(((dx + 70) / 70) ** 2 + ((a + 300) / 40) ** 2)) * 0.45
bulb_bot = np.exp(-(((dx + 60) / 70) ** 2 + ((a - 130) / 40) ** 2)) * 0.30
g = np.clip((streak + rim) * glass_m + neck + (bulb_top + bulb_bot) * glass_m, 0, 0.9)
# glass edge line
edge = np.clip(1.6 - np.abs(np.abs(dx) - hw), 0, 1) * (np.abs(a) <= GLASS_END) * 0.55
rgb, al = over(rgb, al, np.ones((H, W, 3)), np.maximum(g, edge))
to_image(rgb, al).save(f'{OUT}/hg_glass.png')

# ---------------- frame: caps + front posts ----------------
rgb, al = np.zeros((H, W, 3)), np.zeros((H, W))
rng = np.random.default_rng(3)
br = cv2.blur(rng.standard_normal((H, W)).astype(np.float32), (121, 1)); br /= br.std()
for px in (72, W - 72):
    sh = blur(np.roll(np.roll(post(px, 17)[1], 10, 0), 8, 1), 7) * 0.5
    rgb, al = over(rgb, al, np.zeros((H, W, 3)), sh)
    pc, pm = post(px, 17)
    rgb, al = over(rgb, al, pc, pm)


def cap(y0, y1):
    def draw(c):
        r = 22
        c.new_sub_path()
        c.arc(W - 22 - r, y0 + r, r, -math.pi / 2, 0)
        c.arc(W - 22 - r, y1 - r, r, 0, math.pi / 2)
        c.arc(22 + r, y1 - r, r, math.pi / 2, math.pi)
        c.arc(22 + r, y0 + r, r, math.pi, 1.5 * math.pi)
        c.close_path(); c.fill()
    return path_mask(W, H, draw)


for (y0, y1) in ((28, 112), (988, 1072)):
    cm = cap(y0, y1)
    sh = blur(np.roll(np.roll(cm, 12, 0), 8, 1), 9) * 0.6
    rgb, al = over(rgb, al, np.zeros((H, W, 3)), sh)
    h = bevel_height(cm, 16)
    # a raised moulding line around the face
    hb = h + 4 * np.exp(-((y - (y0 + y1) / 2) / 3) ** 2) * (np.abs(dx) < W / 2 - 40) * 0
    col = black_steel(normals(hb), br)
    rgb, al = over(rgb, al, col, cm)
    # screws in the cap corners
    for sx in (60, W - 60):
        sy = (y0 + y1) / 2
        r_ = np.hypot(x - sx, y - sy)
        sm = disc(r_, 11)
        sh_ = np.sqrt(np.clip(11 ** 2 - r_ ** 2, 0, None)) * 0.6
        scol = chrome(normals(blur(sh_, 0.5)), tint=(0.8, 0.8, 0.82))
        slot = np.clip(1.8 - np.abs((x - sx) * 0.7 - (y - sy) * 0.7), 0, 1) * (r_ < 9)
        scol = scol * (1 - 0.8 * slot[..., None])
        rgb, al = over(rgb, al, scol, sm)
# small collars where the glass meets the caps
for yc in (CY - GLASS_END - 2, CY + GLASS_END + 2):
    cm = np.clip(1 - ((dx / 46) ** 2 + ((y - yc) / 14) ** 2), 0, 1) > 0
    cm = blur(cm.astype(np.float32), 0.7)
    h = np.sqrt(np.clip(1 - (dx / 46) ** 2 - ((y - yc) / 14) ** 2, 0, None)) * 12
    rgb, al = over(rgb, al, black_steel(normals(blur(h, 0.6))), cm)
to_image(rgb, al).save(f'{OUT}/hg_frame.png')

# ---------------- sand grain (seamless) ----------------
T = 128
g = np.zeros((T, T, 4), np.float32)
for _ in range(900):
    px, py = rng.uniform(0, T, 2)
    rr = rng.uniform(0.5, 1.3)
    dark = rng.random() < 0.6
    col = (0.25, 0.05, 0.0) if dark else (1.0, 0.95, 0.75)
    alpha = rng.uniform(0.25, 0.6)
    for ox in (-T, 0, T):
        for oy in (-T, 0, T):
            yy, xx = np.mgrid[0:T, 0:T]
            d = np.hypot(xx + 0.5 - (px + ox), yy + 0.5 - (py + oy))
            m = np.clip(rr - d + 0.5, 0, 1) * alpha
            g[..., :3] = g[..., :3] * (1 - m[..., None]) + np.array(col) * m[..., None]
            g[..., 3] = np.maximum(g[..., 3], m)
Image.fromarray((np.clip(g, 0, 1) * 255).astype(np.uint8), 'RGBA').save(f'{OUT}/sand_grain.png')
print('hourglass art written to', OUT)
