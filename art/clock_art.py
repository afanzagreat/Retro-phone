"""Art and sounds for Retro Clock: nixie tubes (back, glowing digits, mesh + glass front),
neon colon bulbs, black steel, a chicken-head selector knob, jewel lamps, slide tiles,
and the alarm sounds."""
import sys, os, math
import numpy as np, cv2
from PIL import Image
from scipy.io import wavfile
from scipy.signal import butter, sosfilt
from common import *
import common
# no red phone to reflect here: neutral dark floor for all chrome
common.env.__defaults__ = ((0.16, 0.16, 0.18),)

OUT = sys.argv[1] if len(sys.argv) > 1 else 'out_clock'
os.makedirs(OUT, exist_ok=True)
SR = 44100
TW, TH = 360, 700          # one tube
CX = TW / 2


def bevel_height(mask, bevel):
    m = (mask > 0.5).astype(np.uint8)
    d = cv2.distanceTransform(m, cv2.DIST_L2, 5)
    t = np.clip(d / bevel, 0, 1)
    return blur(bevel * np.sqrt(1 - (1 - t) ** 2), 2.0)


def tube_mask(w, h, cx, top, bottom, rad):
    x, y, _, _ = grid(w, h, 0, 0)
    inside = (np.abs(x - cx) <= rad) & (y >= top + rad) & (y <= bottom)
    dome = np.hypot(x - cx, y - (top + rad)) <= rad
    m = (inside | (dome & (y < top + rad))).astype(np.float32)
    return blur(m, 0.7)


def save_add(rgb_add, name):
    """Save light meant to be ADDED on screen: alpha = brightness, colour = hue."""
    a = np.clip(rgb_add.max(-1), 0, 1)
    rgb = rgb_add / np.maximum(a[..., None], 1e-4)
    to_image(np.clip(rgb, 0, 1), a).save(f'{OUT}/{name}.png')


def digit_mask(d, size=420, cy=380):
    m = text_mask(TW, TH, d, 'Nixie One', size, CX, cy)
    # real cathodes are round wires: thicken the thin font strokes a little
    return np.clip(cv2.dilate(m, np.ones((3, 3), np.uint8)), 0, 1)


R_T = 152
TOP, BOTTOM = 26, 612


def tube():
    x, y, _, _ = grid(TW, TH, 0, 0)
    R = R_T
    m = tube_mask(TW, TH, CX, TOP, BOTTOM, R)
    rel = (x - CX) / R
    inner = np.stack([0.05 + 0 * x, 0.038 + 0 * x, 0.032 + 0 * x], -1)
    cyl = np.clip(1 - rel ** 2, 0, 1)[..., None]
    inner = inner * (0.45 + 0.8 * cyl)
    rgb, a = np.zeros((TH, TW, 3)), np.zeros((TH, TW))
    rgb, a = over(rgb, a, inner, m)
    # the other nine cathodes, stacked behind, barely visible
    for k, d in enumerate('1694827350'):
        dm = blur(digit_mask(d), 0.9 + k * 0.28)
        rgb, a = over(rgb, a, np.broadcast_to(np.array([0.36, 0.31, 0.27]) * (1 - k * 0.04), (TH, TW, 3)), dm * 0.12 * m)
    for rx in (CX - 0.8 * R, CX + 0.8 * R):
        rod = np.clip(1.8 - np.abs(x - rx), 0, 1) * (y > 150) * (y < 595)
        rgb, a = over(rgb, a, np.broadcast_to(np.array([0.42, 0.40, 0.38]), (TH, TW, 3)), rod * 0.6)
    mica = np.clip(1 - ((x - CX) / (R * 0.9)) ** 2 - ((y - 588) / 12) ** 2, 0, 1) ** 0.3
    rgb, a = over(rgb, a, np.broadcast_to(np.array([0.62, 0.58, 0.52]), (TH, TW, 3)), mica * 0.4)
    # socket
    def sock(c):
        c.move_to(CX - R - 10, 600); c.line_to(CX + R + 10, 600)
        c.line_to(CX + R + 2, TH - 6); c.line_to(CX - R - 2, TH - 6); c.close_path(); c.fill()
    sm = path_mask(TW, TH, sock)
    sh = bevel_height(sm, 14)
    rgb, a = over(rgb, a, plastic(np.broadcast_to(np.array([0.03, 0.03, 0.035]), (TH, TW, 3)), normals(sh), ks_tight=0.6, shin_tight=80, ks_soft=0.25, shin_soft=8), sm)
    to_image(rgb, a).save(f'{OUT}/tube_back.png')

    # glowing digits (added on screen): hot core, orange glow, and a haze that lights the whole tube
    for d in '0123456789':
        dm = digit_mask(d)
        core = blur(dm, 1.0)
        g1 = blur(dm, 7)
        g2 = blur(dm, 26)
        haze = blur(dm, 80); haze = haze / (haze.max() + 1e-6)
        light = (core[..., None] * np.array([1.0, 0.88, 0.66]) * 1.25 +
                 g1[..., None] * np.array([1.0, 0.44, 0.07]) * 2.2 +
                 g2[..., None] * np.array([1.0, 0.30, 0.04]) * 2.2 +
                 haze[..., None] * np.array([0.85, 0.22, 0.02]) * 0.22)
        # the glow catches the glass edges and the mica at the bottom
        rim = np.exp(-((np.abs(rel) - 0.94) / 0.04) ** 2) * (y > 120)
        light += rim[..., None] * np.array([1.0, 0.4, 0.06]) * 0.14
        light += (mica * 0.18)[..., None] * np.array([1.0, 0.45, 0.1])
        save_add(light * m[..., None], f'nixie_{d}')

    # front: fine dark anode mesh + curved glass reflections
    rgb, a = np.zeros((TH, TW, 3)), np.zeros((TH, TW))
    hx = 15.0
    mesh = np.zeros((TH, TW), np.float32)
    for fx, fy in ((1, 0), (0.5, 0.866), (-0.5, 0.866)):
        t = (x * fx + y * fy) / hx
        mesh = np.maximum(mesh, np.clip(1 - np.abs(t - np.round(t)) * hx / 0.75, 0, 1))
    area = (y > 150) & (y < 598) & (np.abs(x - CX) < R - 8)
    rgb, a = over(rgb, a, np.broadcast_to(np.array([0.04, 0.035, 0.03]), (TH, TW, 3)), mesh * area * 0.38)
    streak = np.exp(-((rel + 0.62) / 0.09) ** 2) * 0.30 + np.exp(-((rel + 0.44) / 0.025) ** 2) * 0.45
    right = np.exp(-((rel - 0.74) / 0.06) ** 2) * 0.16
    body = (y > TOP + R * 0.6)
    dome = np.exp(-(((x - CX + R * 0.3) / (R * 0.38)) ** 2 + ((y - TOP - R * 0.35) / (R * 0.18)) ** 2)) * 0.55
    gl = np.clip((streak + right) * body + dome, 0, 0.85) * m
    rgb, a = over(rgb, a, np.ones((TH, TW, 3)), gl)
    edge = np.clip(m - tube_mask(TW, TH, CX, TOP + 3, BOTTOM, R - 3), 0, 1)
    rgb, a = over(rgb, a, np.ones((TH, TW, 3)) * 0.85, edge * 0.55)
    inner_edge = np.clip(tube_mask(TW, TH, CX, TOP + 3, BOTTOM, R - 3) - tube_mask(TW, TH, CX, TOP + 9, BOTTOM, R - 9), 0, 1)
    rgb, a = over(rgb, a, np.zeros((TH, TW, 3)), inner_edge * 0.35)
    to_image(rgb, a).save(f'{OUT}/tube_front.png')


def neon():
    W, H = 90, 300
    x, y, _, _ = grid(W, H, 0, 0)
    rgb, a = np.zeros((H, W, 3)), np.zeros((H, W))
    glow = np.zeros((H, W, 3))
    for by in (90, 210):
        cap = np.clip(1 - ((x - W / 2) / 17) ** 2 - ((y - by) / 34) ** 2, 0, 1)
        capm = (cap > 0).astype(np.float32)
        capm = blur(capm, 0.7)
        body = np.broadcast_to(np.array([0.08, 0.07, 0.07]), (H, W, 3))
        rgb, a = over(rgb, a, body, capm * 0.85)
        for ex in (W / 2 - 4, W / 2 + 4):
            el = np.clip(1.4 - np.abs(x - ex), 0, 1) * (np.abs(y - by) < 14)
            rgb, a = over(rgb, a, np.broadcast_to(np.array([0.45, 0.42, 0.4]), (H, W, 3)), el)
        hl = np.exp(-(((x - W / 2 + 7) / 3) ** 2 + ((y - by + 6) / 14) ** 2)) * 0.6
        rgb, a = over(rgb, a, np.ones((H, W, 3)), hl * capm)
        g = blur((np.abs(y - by) < 12) * (np.abs(x - W / 2) < 6) * 1.0, 3)
        g2 = blur(capm, 10)
        glow += g[..., None] * np.array([1.0, 0.55, 0.15]) * 1.6 + g2[..., None] * np.array([0.9, 0.28, 0.04]) * 0.8
    to_image(rgb, a).save(f'{OUT}/neon_back.png')
    save_add(glow, 'neon_glow')


def black_steel():
    T = 512
    rng = np.random.default_rng(13)
    def wb(n, kx):
        t = np.tile(n, (3, 3)); t = cv2.blur(t, (kx, 1)); return t[T:2 * T, T:2 * T]
    n1 = wb(rng.standard_normal((T, T)).astype(np.float32), 181); n1 /= n1.std()
    n2 = wb(rng.standard_normal((T, T)).astype(np.float32), 21); n2 /= n2.std()
    v = 0.135 + 0.012 * n1 + 0.010 * n2
    rgb = np.stack([v * 0.97, v * 0.99, v * 1.05], -1)
    Image.fromarray((np.clip(rgb, 0, 1) * 255).astype(np.uint8)).save(f'{OUT}/black_steel.png')


def lamps():
    S = 160
    x, y, r, th = grid(S, S)
    for lit in (False, True):
        rgb, a = np.zeros((S, S, 3)), np.zeros((S, S))
        if lit:
            halo = blur(disc(r, 60), 14) * 0.9
            rgb, a = over(rgb, a, np.broadcast_to(np.array([1.0, 0.45, 0.08]), (S, S, 3)), halo * 0.6)
        bez = disc(r, 66) * (1 - disc(r, 52))
        bh = 9 * np.sin(np.pi * np.clip((r - 52) / 14, 0, 1))
        rgb, a = over(rgb, a, chrome(normals(blur(bh, 0.8))), bez)
        jm = disc(r, 53)
        facets = 8
        ang = (th / (2 * math.pi) * facets) % 1.0
        hj = 16 * np.clip(1 - r / 53, 0, 1) + 2.5 * np.abs(ang - 0.5) * (r > 22)
        n = normals(blur(hj, 0.6))
        if lit:
            base = np.array([1.0, 0.55, 0.12])
            col = plastic(np.broadcast_to(base, (S, S, 3)) * 0.85, n, ks_tight=0.9, shin_tight=120, ambient=0.9)
            core = np.exp(-(r / 22) ** 2)[..., None] * np.array([1.0, 0.92, 0.7])
            col = np.clip(col + core * 0.8, 0, 1)
        else:
            col = plastic(np.broadcast_to(np.array([0.32, 0.12, 0.03]), (S, S, 3)), n, ks_tight=0.9, shin_tight=120, ambient=0.45)
        rgb, a = over(rgb, a, col, jm)
        to_image(rgb, a).save(f'{OUT}/lamp_{"on" if lit else "off"}.png')


def slide_tile():
    S = 300
    m = path_mask(S, S, lambda c: (c.new_sub_path(), c.arc(S - 34, 34, 26, -math.pi / 2, 0), c.arc(S - 34, S - 34, 26, 0, math.pi / 2),
                                   c.arc(34, S - 34, 26, math.pi / 2, math.pi), c.arc(34, 34, 26, math.pi, 1.5 * math.pi), c.close_path(), c.fill()))
    h = bevel_height(m, 22)
    n = normals(h)
    rng = np.random.default_rng(5)
    br = cv2.blur(rng.standard_normal((S, S)).astype(np.float32), (61, 1)); br /= br.std()
    base = chrome(n, tint=(0.36, 0.37, 0.39)) * (1 + 0.05 * br[..., None])
    sh = blur(np.roll(np.roll(m, 10, 0), 6, 1), 7) * 0.6
    rgb, a = over(np.zeros((S, S, 3)), sh, base, m)
    to_image(rgb, a).save(f'{OUT}/slide_tile.png')


# ---------------- sounds ----------------

def band(sig, lo, hi):
    return sosfilt(butter(4, [lo, hi], btype='band', fs=SR, output='sos'), sig)


def write(name, sig, peak):
    sig = sig / (np.max(np.abs(sig)) + 1e-9) * peak
    wavfile.write(f'{OUT}/{name}.wav', SR, (sig * 32767).astype(np.int16))


def twin_bell():
    """Wind-up twin-bell alarm clock: hammer between two bells ~24x a second. Seamless 2 s loop."""
    L = 2.0
    n = int(L * SR)
    t = np.arange(3 * n) / SR
    s = np.zeros_like(t)
    rng = np.random.default_rng(2)
    bells = [2310.0, 2780.0]
    parts = [(1.0, 1.0, 0.7), (2.41, 0.5, 0.35), (4.1, 0.25, 0.15), (5.9, 0.12, 0.08)]
    k = 0
    for st in np.arange(0, 3 * L, 1 / 24.0):
        i0 = int(st * SR)
        tt = t[i0:] - t[i0]
        g = bells[k % 2]
        hit = 0.8 + 0.2 * rng.random()
        for ratio, amp, tau in parts:
            s[i0:] += hit * amp * np.exp(-tt / tau) * np.sin(2 * np.pi * g * ratio * tt)
        m = min(len(tt), 120)
        s[i0:i0 + m] += 0.6 * hit * rng.standard_normal(m) * np.exp(-tt[:m] / 0.0007)
        k += 1
    s = band(s, 300, 12000)
    write('alarm_bell', s[n:2 * n], 0.95)


def rising():
    """A calm four-note chime phrase; the app makes it louder over time. Seamless 4 s loop."""
    L = 4.0
    n = int(L * SR)
    t = np.arange(3 * n) / SR
    s = np.zeros_like(t)
    notes = [523.25, 659.25, 783.99, 1046.5, 783.99, 659.25]
    step = L / len(notes)
    for rep in range(3):
        for i, f in enumerate(notes):
            st = rep * L + i * step
            i0 = int(st * SR)
            tt = t[i0:] - t[i0]
            env = np.exp(-tt / 1.1) * np.minimum(1, tt / 0.004)
            s[i0:] += env * (np.sin(2 * np.pi * f * tt) + 0.35 * np.sin(2 * np.pi * 2 * f * tt) + 0.12 * np.sin(2 * np.pi * 3.01 * f * tt))
    write('alarm_rising', s[n:2 * n], 0.8)


def tick():
    t = np.arange(int(0.03 * SR)) / SR
    rng = np.random.default_rng(4)
    s = np.exp(-t / 0.002) * rng.standard_normal(len(t)) * 0.5 + np.exp(-t / 0.004) * np.sin(2 * np.pi * 1900 * t)
    write('tick', band(s, 500, 8000), 0.4)


def toggle(up):
    W, H = 280, 440
    cx, cy = W / 2, H / 2
    x, y, r, th = grid(W, H, cx, cy)
    rgb, a = np.zeros((H, W, 3)), np.zeros((H, W))
    washer = disc(r, 92)
    rgb, a = over(rgb, a, np.zeros((H, W, 3)), blur(disc(np.hypot(x - 8, y - 12), 94), 8) * 0.7)
    wh = 6 * np.sqrt(np.clip(1 - (r / 92) ** 2, 0, 1)) + 1.5 * np.cos(r * 0.9) * (r < 92)
    rgb, a = over(rgb, a, chrome(normals(blur(wh, 0.8)), tint=(0.55, 0.56, 0.58)), washer)
    def hexp(c):
        for k in range(6):
            ang = math.pi / 6 + k * math.pi / 3
            (c.move_to if k == 0 else c.line_to)(cx + 74 * math.cos(ang), cy + 74 * math.sin(ang))
        c.close_path(); c.fill()
    hm = path_mask(W, H, hexp)
    rgb, a = over(rgb, a, np.zeros((H, W, 3)), blur(np.roll(np.roll(hm, 8, 0), 5, 1), 5) * 0.6)
    nut_h = np.minimum(bevel_height(hm, 16), 16)
    rgb, a = over(rgb, a, chrome(normals(nut_h)), hm)
    bm = disc(r, 42)
    bh = np.sqrt(np.clip(42 ** 2 - r ** 2, 0, None)) * 0.55 + 0.6 * np.sin(r * 1.1) * (r > 26)
    rgb, a = over(rgb, a, chrome(normals(blur(bh, 0.8))), bm)
    rgb, a = over(rgb, a, np.zeros((H, W, 3)), disc(r, 24) * 0.85)
    sgn = -1 if up else 1
    LEN = 158.0
    along = y * sgn
    tt = np.clip(along / LEN, 0, 1)
    wid = 21 - 7 * tt
    inrod = (along >= 0) & (along <= LEN)
    d = np.abs(x)
    rod_h = np.where(inrod, np.sqrt(np.clip(wid ** 2 - d ** 2, 0, None)) + 30 * tt, 0)
    rod_m = np.clip(wid - d + 0.5, 0, 1) * inrod
    br = np.hypot(x, y - sgn * LEN)
    ball_h = np.sqrt(np.clip(30 ** 2 - br ** 2, 0, None)) + 30
    lev_h = np.maximum(rod_h, ball_h * (br < 30))
    lev_m = np.maximum(rod_m, disc(br, 30))
    lsh = blur(np.roll(np.roll(lev_m, 30, 0), 20, 1), 11) * 0.65
    rgb, a = over(rgb, a, np.zeros((H, W, 3)), lsh)
    lev = chrome(normals(blur(lev_h, 0.9)))
    ao = np.clip(1 - tt * 3, 0, 1) * 0.45 * inrod
    lev = lev * (1 - ao[..., None])
    rgb, a = over(rgb, a, lev, lev_m)
    to_image(rgb, a).save(f'{OUT}/toggle_{"up" if up else "down"}.png')


def knob():
    S = 360
    x, y, r, th = grid(S, S)
    rgb, a = np.zeros((S, S, 3)), np.zeros((S, S))
    rgb, a = over(rgb, a, np.zeros((S, S, 3)), blur(disc(np.hypot(x - 10, y - 14), 150), 12) * 0.75)
    sk = disc(r, 150)
    sk_h = 22 * np.sqrt(np.clip(1 - ((r - 110) / 40) ** 2, 0, 1)) * (r > 70) + 3 * np.cos(th * 60) * (r > 128)
    rgb, a = over(rgb, a, chrome(normals(blur(sk_h, 0.8))), sk)
    def head(c):
        c.arc(S / 2, S / 2, 92, 0, 2 * math.pi); c.fill()
        c.move_to(S / 2 - 46, S / 2); c.line_to(S / 2 - 18, S / 2 - 160)
        c.curve_to(S / 2 - 10, S / 2 - 174, S / 2 + 10, S / 2 - 174, S / 2 + 18, S / 2 - 160)
        c.line_to(S / 2 + 46, S / 2); c.close_path(); c.fill()
    hm = path_mask(S, S, head)
    rgb, a = over(rgb, a, np.zeros((S, S, 3)), blur(np.roll(np.roll(hm, 12, 0), 8, 1), 8) * 0.7)
    hh = bevel_height(hm, 34) + 10 * blur(hm, 30)
    col = plastic(np.broadcast_to(np.array([0.045, 0.042, 0.04]), (S, S, 3)), normals(blur(hh, 1.2)),
                  ks_tight=0.95, shin_tight=110, ks_soft=0.35, shin_soft=7, ambient=0.6)
    line = np.clip(4.2 - np.abs(x), 0, 1) * (y < -50) * (y > -150)
    col = col * (1 - line[..., None]) + np.array([0.95, 0.94, 0.9]) * line[..., None]
    rgb, a = over(rgb, a, col, hm)
    to_image(rgb, a).save(f'{OUT}/knob.png')


if __name__ == '__main__':
    tube(); neon(); black_steel(); knob(); lamps(); slide_tile(); toggle(True); toggle(False)
    twin_bell(); rising(); tick()
    print('clock art written to', OUT)
