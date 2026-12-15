"""Renders the rest of the art: wallpaper, brass plate/buttons, gear, steel panel,
toggle switches, red push button, the phone body and its handset."""
import math, sys
import numpy as np, cv2
import cairocffi as cairo
from PIL import Image
from common import *

OUT = sys.argv[1] if len(sys.argv) > 1 else 'out'
BRASS_T = np.array([1.0, 0.78, 0.42])
RED = np.array([0.66, 0.035, 0.06])


def bevel_height(mask, bevel, dome=0.0):
    m = (mask > 0.5).astype(np.uint8)
    d = cv2.distanceTransform(m, cv2.DIST_L2, 5)
    t = np.clip(d / bevel, 0, 1)
    h = bevel * np.sqrt(1 - (1 - t) ** 2)
    if dome:
        h = h + dome * np.sqrt(np.clip(d / (d.max() + 1e-6), 0, 1))
    return blur(h, 1.0)


def brass(n, brushed=None):
    c = chrome(n, tint=(1, 1, 1)) * BRASS_T
    diff = np.clip(n @ L, 0, 1)[..., None]
    c = 0.75 * c + 0.25 * BRASS_T * (0.35 + 0.65 * diff)
    if brushed is not None:
        c = c * (1 + 0.07 * brushed[..., None])
    return np.clip(c, 0, 1)


def brushed_noise(w, h, seed, length=81, wrap=False):
    rng = np.random.default_rng(seed)
    n = rng.standard_normal((h, w)).astype(np.float32)
    border = cv2.BORDER_WRAP if wrap else cv2.BORDER_REFLECT
    if wrap:
        n = np.tile(n, (3, 3))
        n = cv2.blur(n, (length, 1))
        n = n[h:2 * h, w:2 * w]
    else:
        n = cv2.blur(n, (length, 1), borderType=border)
    return (n - n.mean()) / (n.std() + 1e-6)


def screw(rgb, a, cx, cy, rad, angle, metal=brass):
    hgt, wid = a.shape
    x, y, r, _ = grid(wid, hgt, cx, cy)
    m = disc(r, rad)
    h = np.sqrt(np.clip(rad ** 2 - r ** 2, 0, None)) * 0.6
    c = metal(normals(blur(h, 0.6)))
    slot = np.clip(2.6 - np.abs(x * math.sin(angle) - y * math.cos(angle)), 0, 1) * (r < rad - 2)
    c = c * (1 - 0.8 * slot[..., None])
    sh = blur(disc(np.hypot(x - 2, y - 3), rad), 2) * 0.5
    rgb, a = over(rgb, a, np.zeros_like(rgb), sh * (r > rad - 1))
    return over(rgb, a, c, m)


def rounded_rect(c, x0, y0, w, h, rad):
    c.new_sub_path()
    c.arc(x0 + w - rad, y0 + rad, rad, -math.pi / 2, 0)
    c.arc(x0 + w - rad, y0 + h - rad, rad, 0, math.pi / 2)
    c.arc(x0 + rad, y0 + h - rad, rad, math.pi / 2, math.pi)
    c.arc(x0 + rad, y0 + rad, rad, math.pi, 1.5 * math.pi)
    c.close_path()


def wblur(a, sigma):
    h, w = a.shape[:2]
    reps = (3, 3) + (1,) * (a.ndim - 2)
    t = cv2.GaussianBlur(np.tile(a, reps).astype(np.float32), (0, 0), sigma)
    return t[h:2 * h, w:2 * w]


def save(rgb, a, name):
    to_image(rgb, a).save(f'{OUT}/{name}.png')


# ---------------- 1950s "atomic" wallpaper tile ----------------
def wallpaper():
    T = 600
    s = cairo.ImageSurface(cairo.FORMAT_RGB24, T, T)
    c = cairo.Context(s)
    c.set_source_rgb(0.17, 0.40, 0.39)
    c.paint()
    rng = np.random.default_rng(50)

    def wrap(fn, px, py):
        for ox in (-T, 0, T):
            for oy in (-T, 0, T):
                c.save(); c.translate(px + ox, py + oy); fn(); c.restore()

    def boomerang(rot, col, sc=1.0):
        def f():
            c.rotate(rot); c.scale(sc, sc)
            c.move_to(-46, 10)
            c.curve_to(-30, -30, -6, -26, 0, -8)
            c.curve_to(6, -26, 30, -30, 46, 10)
            c.curve_to(30, -8, 8, -2, 0, 14)
            c.curve_to(-8, -2, -30, -8, -46, 10)
            c.close_path()
            c.set_source_rgb(*col); c.fill()
        return f

    def starburst(rays, rad, col, lw=2.2):
        def f():
            c.set_source_rgb(*col); c.set_line_width(lw); c.set_line_cap(cairo.LINE_CAP_ROUND)
            for k in range(rays):
                a = 2 * math.pi * k / rays
                l = rad * (1.0 if k % 2 == 0 else 0.62)
                c.move_to(0, 0); c.line_to(l * math.cos(a), l * math.sin(a)); c.stroke()
                c.arc(l * math.cos(a), l * math.sin(a), lw * 1.3, 0, 2 * math.pi); c.fill()
            c.arc(0, 0, 4, 0, 2 * math.pi); c.fill()
        return f

    def dot(rad, col):
        def f():
            c.set_source_rgb(*col); c.arc(0, 0, rad, 0, 2 * math.pi); c.fill()
        return f

    CREAM = (0.93, 0.87, 0.72); MUST = (0.86, 0.64, 0.22); DARK = (0.08, 0.16, 0.16); CORAL = (0.86, 0.42, 0.33)
    # place motifs on a jittered grid so the tile repeats without obvious rows
    cells = 5
    for gy in range(cells):
        for gx in range(cells):
            px = (gx + 0.5 + rng.uniform(-0.25, 0.25)) * T / cells
            py = (gy + 0.5 + rng.uniform(-0.25, 0.25)) * T / cells
            kind = (gx + 2 * gy) % 4
            if kind == 0:
                wrap(boomerang(rng.uniform(0, 6.28), CREAM, 1.25), px, py)
            elif kind == 1:
                wrap(starburst(12, 40, MUST), px, py)
            elif kind == 2:
                wrap(boomerang(rng.uniform(0, 6.28), CORAL, 1.0), px, py)
            else:
                wrap(starburst(8, 22, CREAM, 1.8), px, py)
    for k in range(40):
        px, py = rng.uniform(0, T, 2)
        wrap(dot(rng.uniform(2.5, 4.5), DARK if k % 3 else CREAM), px, py)
    s.flush()
    arr = np.frombuffer(s.get_data(), np.uint8).reshape(T, s.get_stride() // 4, 4)[:, :T, :3][..., ::-1].astype(np.float32) / 255
    # printed-paper texture: slight mis-registration softness + grain, seamless
    arr = wblur(arr, 0.7)
    g = np.random.default_rng(7).standard_normal((T, T)).astype(np.float32)
    g = wblur(g, 1.2)
    g2 = wblur(np.random.default_rng(8).standard_normal((T, T)).astype(np.float32), 25)
    arr = arr * (1 + 0.05 * g[..., None] / g.std() + 0.03 * g2[..., None] / g2.std())
    arr = arr * np.array([1.0, 0.98, 0.93])
    Image.fromarray((np.clip(arr, 0, 1) * 255).astype(np.uint8)).save(f'{OUT}/wallpaper.png')


# ---------------- brass name plate ----------------
def plate():
    W, Hh = 1000, 210
    m = path_mask(W, Hh, lambda c: (rounded_rect(c, 6, 6, W - 12, Hh - 12, 26), c.fill()))
    h = bevel_height(m, 14)
    n = normals(h)
    rgb = brass(n, brushed_noise(W, Hh, 4))
    a = m
    sh = blur(path_mask(W, Hh, lambda c: (rounded_rect(c, 10, 14, W - 14, Hh - 16, 26), c.fill())), 4) * 0.55
    rgb, a = over(np.zeros_like(rgb), sh, rgb, a)
    for cx in (48, W - 48):
        rgb, a = screw(rgb, a, cx, Hh / 2, 15, 0.6 if cx < 100 else -0.3)
    save(rgb, a, 'brass_plate')


# ---------------- brass push buttons ----------------
def button(pressed):
    W, Hh = 360, 170
    m = path_mask(W, Hh, lambda c: (rounded_rect(c, 14, 10, W - 28, Hh - 34, 30), c.fill()))
    off = 8 if pressed else 0
    if pressed:
        m = np.roll(m, off, 0)
    h = bevel_height(m, 22 if not pressed else 12, dome=6 if not pressed else 2)
    n = normals(h)
    rgb = brass(n, brushed_noise(W, Hh, 5, 41))
    if pressed:
        rgb = rgb * 0.82
    sh_off = 4 if pressed else 14
    sh = blur(path_mask(W, Hh, lambda c: (rounded_rect(c, 16, 10 + sh_off, W - 30, Hh - 34, 30), c.fill())), 5 if not pressed else 3) * 0.6
    rgb, a = over(np.zeros_like(rgb), sh, rgb, m)
    save(rgb, a, 'brass_button_down' if pressed else 'brass_button')


# ---------------- brass gear (settings) ----------------
def gear():
    S = 200

    def draw(c):
        c.translate(S / 2, S / 2)
        teeth = 9
        for k in range(teeth * 2):
            a0 = math.pi * k / teeth
            rad = 78 if k % 2 == 0 else 62
            a1 = a0 + math.pi / teeth
            c.arc(0, 0, rad, a0 + 0.06, a1 - 0.06)
        c.close_path()
        c.new_sub_path(); c.arc_negative(0, 0, 24, 2 * math.pi, 0)
        c.fill()
    m = path_mask(S, S, draw)
    h = bevel_height(m, 10, dome=4)
    rgb = brass(normals(h))
    sh = blur(np.roll(np.roll(m, 6, 0), 4, 1), 4) * 0.55
    rgb, a = over(np.zeros_like(rgb), sh, rgb, m)
    save(rgb, a, 'brass_gear')


# ---------------- brushed steel panel (tile) + steel screw ----------------
def steel():
    T = 512
    b = brushed_noise(T, T, 11, 151, wrap=True)
    b2 = brushed_noise(T, T, 12, 15, wrap=True)
    base = 0.60 + 0.035 * b + 0.02 * b2
    rgb = np.stack([base * 0.97, base * 0.99, base * 1.02], -1)
    Image.fromarray((np.clip(rgb, 0, 1) * 255).astype(np.uint8)).save(f'{OUT}/steel.png')
    S = 64
    rgb, a = np.zeros((S, S, 3)), np.zeros((S, S))
    rgb, a = screw(rgb, a, S / 2 - 2, S / 2 - 2, 20, 0.8, metal=lambda n: chrome(n))
    save(rgb, a, 'steel_screw')


# ---------------- toggle switch (bat handle), up and down ----------------
def toggle(up):
    W, Hh = 220, 340
    cx, cy = W / 2, Hh / 2
    x, y, r, _ = grid(W, Hh, cx, cy)
    rgb, a = np.zeros((Hh, W, 3)), np.zeros((Hh, W))
    # hex nut
    def hexp(c):
        for k in range(6):
            ang = math.pi / 6 + k * math.pi / 3
            (c.move_to if k == 0 else c.line_to)(cx + 62 * math.cos(ang), cy + 62 * math.sin(ang))
        c.close_path(); c.fill()
    hm = path_mask(W, Hh, hexp)
    sh = blur(np.roll(np.roll(hm, 9, 0), 6, 1), 6) * 0.55
    rgb, a = over(rgb, a, np.zeros_like(rgb), sh)
    nut_h = bevel_height(hm, 9)
    rgb, a = over(rgb, a, chrome(normals(nut_h)), hm)
    # threaded bushing
    bm = disc(r, 34)
    bh = np.sqrt(np.clip(34 ** 2 - r ** 2, 0, None)) * 0.35
    rgb, a = over(rgb, a, chrome(normals(blur(bh, 0.6))) * 0.92, bm)
    # lever: tapered rod from the bushing to a ball tip
    sgn = -1 if up else 1
    LEN = 128.0
    along = y * sgn
    tt = np.clip(along / LEN, 0, 1)
    wid = 20 - 8 * tt
    inrod = (along >= 0) & (along <= LEN)
    d = np.abs(x)
    rod_h = np.where(inrod, np.sqrt(np.clip(wid ** 2 - d ** 2, 0, None)), 0)
    rod_m = np.clip(wid - d + 0.5, 0, 1) * inrod
    ball_r = np.hypot(x, y - sgn * LEN)
    ball_h = np.sqrt(np.clip(25 ** 2 - ball_r ** 2, 0, None))
    lev_h = np.maximum(rod_h, ball_h)
    lev_m = np.maximum(rod_m, disc(ball_r, 25))
    lsh = blur(np.roll(np.roll(lev_m, 16, 0), 12, 1), 7) * 0.6
    rgb, a = over(rgb, a, np.zeros_like(rgb), lsh)
    rgb, a = over(rgb, a, chrome(normals(blur(lev_h, 0.6))), lev_m)
    save(rgb, a, 'toggle_up' if up else 'toggle_down')


# ---------------- big red push button (hang up) ----------------
def red_button(pressed):
    S = 300
    x, y, r, _ = grid(S, S)
    rgb, a = np.zeros((S, S, 3)), np.zeros((S, S))
    sh = blur(disc(np.hypot(x - 8, y - 12), 132), 9) * 0.6
    rgb, a = over(rgb, a, np.zeros_like(rgb), sh)
    t = np.clip((r - 104) / 28, 0, 1)
    bez_h = 14 * np.sin(np.pi * t) * (r <= 132)
    rgb, a = over(rgb, a, chrome(normals(blur(bez_h, 0.8))), disc(r, 132))
    capr = 104
    dome = 30 if not pressed else 14
    cap_h = dome * np.sqrt(np.clip(1 - (r / capr) ** 2, 0, None)) + 4 * np.sqrt(np.clip(1 - (r / capr) ** 8, 0, None))
    alb = RED * (0.82 if pressed else 1.0)
    cap = plastic(np.broadcast_to(alb, (S, S, 3)), normals(blur(cap_h, 0.8)))
    rgb = rgb * (1 - 0.5 * blur((r > capr - 2).astype(np.float32), 5)[..., None] * disc(r, capr + 6)[..., None])
    rgb, a = over(rgb, a, cap, disc(r, capr))
    save(rgb, a, 'red_button_down' if pressed else 'red_button')


# ---------------- phone body (front view) and handset ----------------
def body():
    W, Hh = 1080, 820

    def sil(c):
        c.move_to(70, 780)
        c.curve_to(70, 700, 120, 420, 210, 300)
        c.curve_to(250, 250, 330, 236, 540, 232)
        c.curve_to(750, 236, 830, 250, 870, 300)
        c.curve_to(960, 420, 1010, 700, 1010, 780)
        c.curve_to(1010, 800, 990, 806, 960, 806)
        c.line_to(120, 806)
        c.curve_to(90, 806, 70, 800, 70, 780)
        c.close_path(); c.fill()
    m = path_mask(W, Hh, sil)
    x, y, r, _ = grid(W, Hh, 540, 560)
    h = blur(bevel_height(m, 70, dome=40), 7)
    rgb = plastic(np.broadcast_to(RED, (Hh, W, 3)) * (1 + 0.02 * noise(W, Hh, 0.6, 21)[..., None]), normals(h))
    a = m
    # cradle forks: two saddles rising from the top
    for fx in (305, 775):
        def fork(c, fx=fx):
            c.move_to(fx - 70, 300)
            c.curve_to(fx - 72, 200, fx - 66, 150, fx - 56, 130)
            c.curve_to(fx - 40, 120, fx - 34, 160, fx - 20, 180)
            c.curve_to(fx - 8, 192, fx + 8, 192, fx + 20, 180)
            c.curve_to(fx + 34, 160, fx + 40, 120, fx + 56, 130)
            c.curve_to(fx + 66, 150, fx + 72, 200, fx + 70, 300)
            c.close_path(); c.fill()
        fm = path_mask(W, Hh, fork)
        fh = blur(bevel_height(fm, 22), 3)
        fc = plastic(np.broadcast_to(RED, (Hh, W, 3)), normals(fh))
        rgb, a = over(rgb, a, fc, fm)
    # cradle plungers (the hook-switch buttons)
    for fx in (305, 775):
        def plg(c, fx=fx):
            rounded_rect(c, fx - 26, 196, 52, 40, 8); c.fill()
        pm = path_mask(W, Hh, plg)
        rgb, a = over(rgb, a, plastic(np.broadcast_to(RED * 0.8, (Hh, W, 3)), normals(bevel_height(pm, 8))), pm)
    # dial on the front face
    dial = np.asarray(Image.open('/tmp/p0_alpha.png').convert('RGBA')).astype(np.float32) / 255
    ds = 430
    dial = cv2.resize(dial, (ds, ds), interpolation=cv2.INTER_AREA)
    oy, ox = 330, 540 - ds // 2
    rgb[oy:oy + ds, ox:ox + ds], a[oy:oy + ds, ox:ox + ds] = over(
        rgb[oy:oy + ds, ox:ox + ds], a[oy:oy + ds, ox:ox + ds], dial[..., :3], dial[..., 3])
    # contact shadow under the body
    sh = blur(path_mask(W, Hh, lambda c: (c.save(), c.translate(540, 806), c.scale(500, 18), c.arc(0, 0, 1, 0, 2 * math.pi), c.restore(), c.fill())), 10) * 0.7
    rgb, a = over(np.zeros_like(rgb), sh, rgb, a)
    save(rgb, a, 'phone_body')


def handset():
    W, Hh = 1000, 300

    def sil(c):
        # grip: arched bar
        c.set_line_width(84)
        c.set_line_cap(cairo.LINE_CAP_ROUND)
        c.move_to(150, 140)
        c.curve_to(330, 70, 670, 70, 850, 140)
        c.stroke()
        # ear and mouth cups
        for cx in (150, 850):
            c.move_to(cx - 62, 120)
            c.curve_to(cx - 70, 170, cx - 100, 230, cx - 102, 262)
            c.curve_to(cx - 60, 280, cx + 60, 280, cx + 102, 262)
            c.curve_to(cx + 100, 230, cx + 70, 170, cx + 62, 120)
            c.close_path(); c.fill()
    m = path_mask(W, Hh, sil)
    h = blur(bevel_height(m, 44, dome=10), 6)
    rgb = plastic(np.broadcast_to(RED, (Hh, W, 3)) * (1 + 0.02 * noise(W, Hh, 0.6, 31)[..., None]), normals(h))
    a = m
    sh = blur(np.roll(np.roll(m, 22, 0), 12, 1), 10) * 0.55
    rgb, a = over(np.zeros_like(rgb), sh, rgb, a)
    save(rgb, a, 'handset')


if __name__ == '__main__':
    wallpaper(); plate(); button(False); button(True); gear(); steel()
    toggle(True); toggle(False); red_button(False); red_button(True); handset(); body()
    print('assets written to', OUT)


def paper():
    T = 512
    rng = np.random.default_rng(77)
    fib = rng.standard_normal((T, T)).astype(np.float32)
    f1 = wblur(fib, 0.6)
    t3 = np.tile(fib, (3, 3))
    k = np.zeros((9, 9), np.float32); k[4, :] = 1; k = k / k.sum()
    streak = cv2.filter2D(t3, -1, k)[T:2 * T, T:2 * T]
    mott = wblur(rng.standard_normal((T, T)).astype(np.float32), 40)
    v = 1 + 0.018 * f1 / f1.std() + 0.012 * streak / streak.std() + 0.025 * mott / mott.std()
    rgb = np.stack([0.965 * v, 0.935 * v, 0.845 * v], -1)
    Image.fromarray((np.clip(rgb, 0, 1) * 255).astype(np.uint8)).save(f'{OUT}/paper.png')


paper()
