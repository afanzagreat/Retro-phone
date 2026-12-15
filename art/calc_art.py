"""Art and sounds for Retro Calc: soft black rubber keys, brushed aluminium, and the
key thock / tape printer / paper tear sounds."""
import sys
import numpy as np, cv2
from PIL import Image
from scipy.io import wavfile
from scipy.signal import butter, sosfilt
from common import *

OUT = sys.argv[1] if len(sys.argv) > 1 else 'out_calc'
SR = 44100


def bevel_height(mask, bevel, dome=0.0):
    m = (mask > 0.5).astype(np.uint8)
    d = cv2.distanceTransform(m, cv2.DIST_L2, 5)
    t = np.clip(d / bevel, 0, 1)
    h = bevel * np.sqrt(1 - (1 - t) ** 2)
    if dome:
        h = h + dome * np.sqrt(np.clip(d / (d.max() + 1e-6), 0, 1))
    return blur(h, 1.5)


def rrect(x0, y0, w, h, r):
    import math

    def draw(c):
        c.new_sub_path()
        c.arc(x0 + w - r, y0 + r, r, -math.pi / 2, 0)
        c.arc(x0 + w - r, y0 + h - r, r, 0, math.pi / 2)
        c.arc(x0 + r, y0 + h - r, r, math.pi / 2, math.pi)
        c.arc(x0 + r, y0 + r, r, math.pi, 1.5 * math.pi)
        c.close_path()
        c.fill()
    return draw


def key(pressed):
    W, H = 240, 200
    rgb, a = np.zeros((H, W, 3)), np.zeros((H, W))
    # the well cut into the aluminium face
    well = path_mask(W, H, rrect(8, 8, W - 16, H - 16, 34))
    well_col = np.broadcast_to(np.array([0.035, 0.035, 0.04]), (H, W, 3)).copy()
    lip = blur(path_mask(W, H, rrect(8, 8, W - 16, H - 16, 34)) - path_mask(W, H, rrect(11, 12, W - 22, H - 22, 31)), 1.2)
    rgb, a = over(rgb, a, well_col, well)
    # thin bright edge where the aluminium is cut (lower lip catches light)
    yy = np.mgrid[0:H, 0:W][0] / H
    rgb, a = over(rgb, a, np.ones((H, W, 3)) * 0.85, np.clip(lip, 0, 1) * (0.15 + 0.6 * yy))
    # the rubber key
    off = 5 if pressed else 0
    km = path_mask(W, H, rrect(18, 14 + off, W - 36, H - 40, 28))
    ks = blur(path_mask(W, H, rrect(20, 22 + off * 0.4, W - 38, H - 36, 28)), 6 if not pressed else 3) * (0.85 if not pressed else 0.6)
    rgb, a = over(rgb, a, np.zeros((H, W, 3)), ks * well)
    h = blur(bevel_height(km, 26 if not pressed else 18), 2.5) + (9 if not pressed else 4) * blur(km, 28) * km
    n = normals(h)
    tex = 1 + 0.06 * noise(W, H, 0.6, 41)[..., None] + 0.03 * noise(W, H, 3, 42)[..., None]
    alb = np.array([0.085, 0.085, 0.09]) * tex * (0.88 if pressed else 1.0)
    col = plastic(alb, n, ks_tight=0.05, shin_tight=28, ks_soft=0.20, shin_soft=4, ambient=0.55)
    rgb, a = over(rgb, a, col, km)
    to_image(rgb, a).save(f'{OUT}/rubber_key{"_down" if pressed else ""}.png')


def aluminium():
    T = 512
    rng = np.random.default_rng(91)
    def wrapblur(n, kx):
        t = np.tile(n, (3, 3))
        t = cv2.blur(t, (kx, 1))
        return t[T:2 * T, T:2 * T]
    n1 = wrapblur(rng.standard_normal((T, T)).astype(np.float32), 201)
    n2 = wrapblur(rng.standard_normal((T, T)).astype(np.float32), 25)
    n1 /= n1.std(); n2 /= n2.std()
    v = 0.80 + 0.025 * n1 + 0.018 * n2
    rgb = np.stack([v * 0.985, v * 0.99, v * 1.0], -1)
    Image.fromarray((np.clip(rgb, 0, 1) * 255).astype(np.uint8)).save(f'{OUT}/aluminium.png')


def band(sig, lo, hi):
    return sosfilt(butter(4, [lo, hi], btype='band', fs=SR, output='sos'), sig)


def write(name, sig, peak):
    sig = sig / (np.max(np.abs(sig)) + 1e-9) * peak
    wavfile.write(f'{OUT}/{name}.wav', SR, (sig * 32767).astype(np.int16))


def sounds():
    rng = np.random.default_rng(3)
    # soft rubber key: muffled thud with a tiny contact tick
    t = np.arange(int(0.07 * SR)) / SR
    s = 0.9 * np.exp(-t / 0.012) * np.sin(2 * np.pi * 170 * t) + 0.5 * np.exp(-t / 0.006) * np.sin(2 * np.pi * 420 * t)
    s += 0.25 * np.exp(-t / 0.0012) * rng.standard_normal(len(t))
    s = band(s, 60, 4000) * np.minimum(1, t / 0.0006)
    write('key_thock', s, 0.6)
    # receipt printer: a burst of needle strikes and a paper advance
    t = np.arange(int(0.34 * SR)) / SR
    s = np.zeros_like(t)
    for k in range(26):
        t0 = 0.012 * k + rng.uniform(0, 0.002)
        i0 = int(t0 * SR)
        tt = t[i0:] - t[i0]
        s[i0:] += np.exp(-tt / 0.0016) * np.sin(2 * np.pi * rng.uniform(2600, 3400) * tt) * rng.uniform(0.6, 1)
    adv = (t > 0.31) * np.exp(-(t - 0.31) / 0.01) * rng.standard_normal(len(t)) * 0.5
    s = band(s + adv, 400, 9000)
    write('tape_print', s, 0.35)
    # paper tear: crackly band-passed noise rising then stopping
    t = np.arange(int(0.42 * SR)) / SR
    env = np.clip(t / 0.05, 0, 1) * np.clip((0.42 - t) / 0.06, 0, 1)
    crackle = (rng.random(len(t)) < 0.02) * rng.standard_normal(len(t)) * 4
    s = band(rng.standard_normal(len(t)) * (0.5 + 0.5 * np.sin(2 * np.pi * 37 * t) ** 2) + crackle, 900, 7000) * env
    write('tape_tear', s, 0.5)


if __name__ == '__main__':
    import os
    os.makedirs(OUT, exist_ok=True)
    key(False); key(True); aluminium(); sounds()
    print('calc art written to', OUT)
