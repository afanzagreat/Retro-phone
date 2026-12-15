"""Art and sounds for Retro Clock: nixie tubes (back, glowing digits, mesh + glass front),
neon colon bulbs, black steel, a chicken-head selector knob, jewel lamps, slide tiles,
and the alarm sounds."""
import sys, os, math
import numpy as np, cv2
from PIL import Image
from scipy.io import wavfile
from scipy.signal import butter, sosfilt
from common import *

OUT = sys.argv[1] if len(sys.argv) > 1 else 'out_clock'
os.makedirs(OUT, exist_ok=True)
SR = 44100
TW, TH = 240, 470          # one tube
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


def digit_mask(d, size=250, cy=262):
    return text_mask(TW, TH, d, 'Nixie One', size, CX, cy)


def save_add(rgb_add, name):
    """Save light meant to be ADDED on screen: alpha = brightness, colour = hue."""
    a = np.clip(rgb_add.max(-1), 0, 1)
    rgb = rgb_add / np.maximum(a[..., None], 1e-4)
    to_image(np.clip(rgb, 0, 1), a).save(f'{OUT}/{name}.png')


def tube():
    x, y, _, _ = grid(TW, TH, 0, 0)
    R = 104
    top, bottom = 22, 418
    m = tube_mask(TW, TH, CX, top, bottom, R)
    # back: dark interior with a faint back plate glow
    inner = np.stack([0.055 + 0 * x, 0.045 + 0 * x, 0.04 + 0 * x], -1)
    shade = np.clip(1 - (np.abs(x - CX) / R) ** 2, 0, 1)[..., None]
    inner = inner * (0.55 + 0.6 * shade)
    rgb, a = np.zeros((TH, TW, 3)), np.zeros((TH, TW))
    rgb, a = over(rgb, a, inner, m)
    # stacked, unlit cathode wires: every digit, a little blurred by depth
    order = '1694827350'
    for k, d in enumerate(order):
        dm = digit_mask(d)
        dm = blur(dm, 0.4 + k * 0.12)
        col = np.array([0.50, 0.45, 0.40]) * (0.9 - k * 0.05)
        rgb, a = over(rgb, a, np.broadcast_to(col, (TH, TW, 3)), dm * 0.30 * m)
    # support rods and the mica spacer at the bottom
    for rx in (CX - 82, CX + 82):
        rod = np.clip(1.6 - np.abs(x - rx), 0, 1) * (y > 110) * (y < 405)
        rgb, a = over(rgb, a, np.broadcast_to(np.array([0.55, 0.52, 0.5]), (TH, TW, 3)), rod * 0.7)
    mica = np.clip(1 - ((x - CX) / 92) ** 2 - ((y - 398) / 9) ** 2, 0, 1) ** 0.3
    rgb, a = over(rgb, a, np.broadcast_to(np.array([0.75, 0.72, 0.66]), (TH, TW, 3)), mica * 0.55)
    # black socket the tube stands in
    def sock(c):
        c.move_to(CX - R - 8, 410); c.line_to(CX + R + 8, 410)
        c.line_to(CX + R + 2, TH - 4); c.line_to(CX - R - 2, TH - 4); c.close_path(); c.fill()
    sm = path_mask(TW, TH, sock)
    sh = bevel_height(sm, 10)
    rgb, a = over(rgb, a, plastic(np.broadcast_to(np.array([0.03, 0.03, 0.035]), (TH, TW, 3)), normals(sh), ks_soft=0.25, shin_soft=8), sm)
    to_image(rgb, a).save(f'{OUT}/tube_back.png')

    # glowing digits, added on top of the back
    for d in '0123456789':
        dm = digit_mask(d)
        core = blur(dm, 0.8)
        g1 = blur(dm, 5)
        g2 = blur(dm, 18)
        light = (core[..., None] * np.array([1.0, 0.86, 0.62]) * 1.15 +
                 g1[..., None] * np.array([1.0, 0.42, 0.08]) * 1.6 +
                 g2[..., None] * np.array([0.95, 0.28, 0.04]) * 1.6)
        light = light * m[..., None]
        save_add(light, f'nixie_{d}')

    # front: hexagonal anode mesh + glass reflections
    rgb, a = np.zeros((TH, TW, 3)), np.zeros((TH, TW))
    hx = 9.0
    u = x / hx
    v = (y - 0.5 * x) / (hx * 0.866)
    def line_d(t):
        return np.abs(t - np.round(t))
    mesh = np.zeros((TH, TW), np.float32)
    for fx, fy in ((1, 0), (0.5, 0.866), (-0.5, 0.866)):
        t = (x * fx + y * fy) / hx
        mesh = np.maximum(mesh, np.clip(1 - line_d(t) * hx / 0.9, 0, 1))
    mesh_area = (y > 118) & (y < 408) & (np.abs(x - CX) < R - 6)
    mesh = mesh * mesh_area * 0.5
    rgb, a = over(rgb, a, np.broadcast_to(np.array([0.10, 0.09, 0.08]), (TH, TW, 3)), mesh)
    # glass: bright streak on the left, rim light, dome highlight, faint right reflection
    rel = (x - CX) / R
    streak = np.exp(-((rel + 0.62) / 0.07) ** 2) * 0.55 + np.exp(-((rel + 0.42) / 0.03) ** 2) * 0.25
    right = np.exp(-((rel - 0.78) / 0.05) ** 2) * 0.22
    rim = np.clip(np.abs(rel) - 0.9, 0, 0.1) * 6
    dome = np.exp(-(((x - CX + 30) / 40) ** 2 + ((y - 60) / 18) ** 2)) * 0.6
    gl = np.clip((streak + right + rim) * (y > top + 30) + dome, 0, 0.9) * m
    rgb, a = over(rgb, a, np.ones((TH, TW, 3)), gl)
    outline = np.clip(m - blur(m, 1.5) * 0 - tube_mask(TW, TH, CX, top + 2, bottom, R - 2), 0, 1) * 0.5
    rgb, a = over(rgb, a, np.ones((TH, TW, 3)) * 0.8, outline)
    to_image(rgb, a).save(f'{OUT}/tube_front.png')


def neon():
    W, H = 80, TH
    x, y, _, _ = grid(W, H, 0, 0)
    rgb, a = np.zeros((H, W, 3)), np.zeros((H, W))
    glow = np.zeros((H, W, 3))
    for by in (200, 312):
        cap = np.clip(1 - ((x - W / 2) / 15) ** 2 - ((y - by) / 30) ** 2, 0, 1)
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


def knob():
    S = 300
    x, y, r, th = grid(S, S)
    rgb, a = np.zeros((S, S, 3)), np.zeros((S, S))
    skirt = disc(r, 104)
    sh = blur(disc(np.hypot(x - 8, y - 12), 110), 9) * 0.7
    rgb, a = over(rgb, a, np.zeros((S, S, 3)), sh)
    h = bevel_height(skirt, 12) + 1.4 * np.cos(th * 40) * (r > 84) * skirt
    def head(c):
        c.arc(S / 2, S / 2, 70, 0, 2 * math.pi); c.fill()
        c.move_to(S / 2 - 36, S / 2); c.line_to(S / 2 - 15, S / 2 - 135)
        c.curve_to(S / 2 - 8, S / 2 - 145, S / 2 + 8, S / 2 - 145, S / 2 + 15, S / 2 - 135)
        c.line_to(S / 2 + 36, S / 2); c.close_path(); c.fill()
    hm = path_mask(S, S, head)
    hh = bevel_height(hm, 20) + 14
    h = np.where(hm > 0.5, np.maximum(h, hh), h)
    m = np.maximum(skirt, hm)
    col = plastic(np.broadcast_to(np.array([0.035, 0.033, 0.032]), (S, S, 3)), normals(blur(h, 0.8)), ks_tight=0.75, shin_tight=90, ks_soft=0.2, shin_soft=8)
    hsh = blur(np.roll(np.roll(hm, 6, 0), 4, 1), 5) * (1 - hm) * skirt * 0.6
    col = col * (1 - hsh[..., None])
    line = np.clip(3.2 - np.abs(x), 0, 1) * (y < -40) * (y > -128)
    col = col * (1 - line[..., None]) + np.array([0.93, 0.92, 0.88]) * line[..., None]
    rgb, a = over(rgb, a, col, m)
    to_image(rgb, a).save(f'{OUT}/knob.png')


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


if __name__ == '__main__':
    tube(); neon(); black_steel(); knob(); lamps(); slide_tile()
    twin_bell(); rising(); tick()
    print('clock art written to', OUT)
