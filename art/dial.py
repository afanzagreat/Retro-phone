"""Renders the rotary dial as separate layers the app stacks and turns at runtime."""
import math, sys
import numpy as np
import cv2
from common import *

S = 1080
Rb = 500.0                 # red bezel
Rrec = 0.875 * Rb          # ivory number ring (recessed)
Rw = 0.805 * Rb            # chrome finger wheel
Rring = 0.59 * Rb          # hole centres
Rh = 0.121 * Rb            # hole radius
Rhub = 0.40 * Rb           # centre card + chrome ring
STOP = 60.0                # where a hole lands (degrees, clockwise from 3 o'clock)
FIRST, STEP = 35.0, 30.0
OUT = sys.argv[1] if len(sys.argv) > 1 else 'out'

RED = np.array([0.66, 0.035, 0.06])
IVORY = np.array([0.95, 0.91, 0.81])
INK = np.array([0.09, 0.07, 0.06])


def rest(i):
    return STOP - FIRST - STEP * i


def hole_xy(i, turn=0.0):
    a = math.radians(rest(i) + turn)
    return Rring * math.cos(a), Rring * math.sin(a)


x, y, r, th = grid(S, S)

# ---------------- plate (bezel + ivory number ring + shadows) ----------------
t = np.clip((r - Rrec) / (Rb - Rrec), 0, 1)
inside_bezel = (r >= Rrec) & (r <= Rb)
prof = np.where(t < 0.22, np.sin(np.pi / 2 * t / 0.22), np.cos(np.pi / 2 * (t - 0.22) / 0.78) ** 1.3)
h = np.where(inside_bezel, 40 * np.clip(prof, 0, 1), 0.0)
h = blur(h, 1.2)
n = normals(h)

alb = np.where((r >= Rrec - 0.5)[..., None], RED, IVORY)
grain = noise(S, S, 0.6, 3)[..., None]
alb = alb * (1 + 0.025 * grain)
red_lit = plastic(alb, n)
ivory_lit = plastic(alb, n, ks_tight=0.10, shin_tight=60, ks_soft=0.05, shin_soft=6, ambient=0.42)
rgb = np.where((r >= Rrec)[..., None], red_lit, ivory_lit)

# ivory: ambient occlusion at the wall, lip shadow, finger-wheel shadow
ivory = disc(r, Rrec)
ao = blur((r > Rrec - 2).astype(np.float32), 16)
lip = blur((np.hypot(x - 9, y - 13) > Rrec).astype(np.float32), 7)
wheel_sh = blur(disc(np.hypot(x - 9, y - 13), Rw), 9)
dark = np.clip(0.45 * ao + 0.45 * lip + 0.42 * wheel_sh * (r > Rw - 4), 0, 0.85)
rgb = rgb * (1 - dark[..., None] * ivory[..., None])

# printed digits and hairline circles on the ivory ring
ink = np.zeros((S, S), np.float32)
for i in range(10):
    hx, hy = hole_xy(i)
    d = '0' if i == 9 else str(i + 1)
    ink = np.maximum(ink, text_mask(S, S, d, 'Limelight', 74, S / 2 + hx, S / 2 + hy))
    rr = np.hypot(x - hx, y - hy)
    ink = np.maximum(ink, 0.35 * np.clip(1.2 - np.abs(rr - Rh * 0.83), 0, 1))
rgb = rgb * (1 - ink[..., None]) + INK * ink[..., None] * (1 - dark[..., None] * 0.5)

alpha = disc(r, Rb)
# drop shadow of the whole dial onto the wallpaper
drop = blur(disc(np.hypot(x, y - 22), Rb), 20) * 0.62
plate_rgb, plate_a = over(np.zeros_like(rgb), drop, rgb, alpha)
to_image(plate_rgb, plate_a).save(f'{OUT}/dial_plate.png')

# ---------------- finger wheel mask (rotates) ----------------
wheel = disc(r, Rw)
for i in range(10):
    hx, hy = hole_xy(i)
    wheel = wheel * (1 - disc(np.hypot(x - hx, y - hy), Rh))
to_image(np.ones((S, S, 3)) * 0.75, wheel).save(f'{OUT}/dial_wheel.png')

# ---------------- chrome lighting for the wheel (does not rotate) ----------------
hw = -0.36 * r + 0.03 * np.sin(r * 0.9)                         # shallow cone + lathe rings
edge = np.clip((r - (Rw - 24)) / 24, 0, 1)
hw = hw - 26 * (1 - np.sqrt(np.clip(1 - edge ** 2, 0, 1)))       # rolled outer edge
hw = blur(hw, 0.8)
chrome_rgb = chrome(normals(hw))
to_image(chrome_rgb, disc(r, Rw + 1)).save(f'{OUT}/dial_chrome.png')

# ---------------- hole shadow sprite (drawn in every hole, not rotated) ----------------
P = int(Rh + 16)
sx, sy, sr, _ = grid(2 * P, 2 * P)
cres = disc(sr, Rh) * (1 - disc(np.hypot(sx - 11, sy - 15), Rh))
ring = disc(sr, Rh) * (1 - disc(sr, Rh - 9))
hs = np.clip(0.75 * blur(cres, 4) + 0.35 * blur(ring, 3), 0, 0.85) * disc(sr, Rh)
to_image(np.zeros((2 * P, 2 * P, 3)), hs).save(f'{OUT}/dial_hole_shadow.png')

# ---------------- centre hub (chrome ring + ivory card), static ----------------
ring_t = np.clip((r - (Rhub - 22)) / 22, 0, 1)
hh = np.where(r <= Rhub, np.where(r >= Rhub - 22, 14 * np.sin(np.pi * ring_t), -2.0), 0)
hh = blur(hh, 1.0)
nh = normals(hh)
hub_chrome = chrome(nh)
card_alb = IVORY * (1 + 0.03 * noise(S, S, 0.7, 9)[..., None])
card = plastic(card_alb, nh, ks_tight=0.06, shin_tight=40, ks_soft=0.04, shin_soft=5, ambient=0.45)
card *= (1 - 0.35 * blur((r > Rhub - 24).astype(np.float32), 10))[..., None]
REDINK = np.array([0.62, 0.07, 0.08])
pr = np.clip(1.5 - np.abs(r - (Rhub - 46)), 0, 1) + np.clip(1.0 - np.abs(r - (Rhub - 54)), 0, 1)
card = card * (1 - pr[..., None]) + REDINK * pr[..., None]
t1 = text_mask(S, S, 'RETRO', 'Limelight', 66, S / 2, S / 2 - 18)
t2 = text_mask(S, S, 'TELEPHONE  CO.', 'Special Elite', 21, S / 2, S / 2 + 38)
t3 = text_mask(S, S, '★', 'DejaVu Sans', 22, S / 2, S / 2 - 86)
for m, c in ((t1, INK), (t2, REDINK), (t3, REDINK)):
    card = card * (1 - m[..., None]) + c * m[..., None]
hub_rgb = np.where((r >= Rhub - 22)[..., None], hub_chrome, card)
hub_a = disc(r, Rhub)
hsh = blur(disc(np.hypot(x - 6, y - 9), Rhub), 7) * 0.55
hub_rgb, hub_a = over(np.zeros_like(hub_rgb), hsh, hub_rgb, hub_a)
to_image(hub_rgb, hub_a).save(f'{OUT}/dial_hub.png')

# ---------------- finger stop (chrome hook), static ----------------
sa = math.radians(STOP + 15.5)
ux, uy = math.cos(sa), math.sin(sa)
r1, r2 = Rring - 10, Rw + 46
ax_, ay_, bx_, by_ = r1 * ux, r1 * uy, r2 * ux, r2 * uy
px, py = x - ax_, y - ay_
L2 = (bx_ - ax_) ** 2 + (by_ - ay_) ** 2
tt = np.clip((px * (bx_ - ax_) + py * (by_ - ay_)) / L2, 0, 1)
dseg = np.hypot(px - tt * (bx_ - ax_), py - tt * (by_ - ay_))
W = 15.0 - 4.0 * (1 - tt)                     # tapers toward the tip
hs_ = np.sqrt(np.clip(W ** 2 - dseg ** 2, 0, None))
mount = np.hypot(x - bx_, y - by_)
hs_ = np.maximum(hs_, np.where(mount < 30, 10 + np.sqrt(np.clip(30 ** 2 - mount ** 2, 0, None)) * 0.5, 0))
stop_a = np.clip(np.maximum(W - dseg + 0.5, 30 - mount + 0.5), 0, 1)
stop_rgb = chrome(normals(blur(hs_, 0.7)))
slot = (np.abs((x - bx_) * uy - (y - by_) * ux) < 2.2) & (mount < 13)
stop_rgb[slot] *= 0.25
ssh = np.clip(blur(np.clip(np.maximum(W - np.hypot(px - 10 - tt * (bx_ - ax_), py - 14 - tt * (by_ - ay_)), 30 - np.hypot(x - 10 - bx_, y - 14 - by_)), 0, 1), 6), 0, 1) * 0.55
stop_rgb, stop_a = over(np.zeros_like(stop_rgb), ssh, stop_rgb, stop_a)
to_image(stop_rgb, stop_a).save(f'{OUT}/dial_stop.png')
print('dial layers written to', OUT)
