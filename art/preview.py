"""Composites the dial layers the same way the app does, to check the look."""
import math, sys
import numpy as np, cv2
from PIL import Image
from dial import Rring, Rh, rest, S
from common import over, disc, grid, to_image

D = sys.argv[1]
turn = float(sys.argv[2]) if len(sys.argv) > 2 else 0.0
outp = sys.argv[3] if len(sys.argv) > 3 else '/tmp/preview.png'
bg = sys.argv[4] if len(sys.argv) > 4 else None


def load(n):
    a = np.asarray(Image.open(f'{D}/{n}.png').convert('RGBA')).astype(np.float32) / 255
    return a[..., :3], a[..., 3]


if bg == 'none':
    rgb = np.zeros((S, S, 3)); a0 = np.zeros((S, S))
elif bg:
    tile = np.asarray(Image.open(bg).convert('RGB')).astype(np.float32) / 255
    reps = (S // tile.shape[0] + 1, S // tile.shape[1] + 1, 1)
    rgb = np.tile(tile, reps)[:S, :S]
else:
    rgb = np.ones((S, S, 3)) * np.array([0.16, 0.37, 0.37])
a = np.ones((S, S)) if bg != 'none' else a0

prgb, pa = load('dial_plate')
rgb, a = over(rgb, a, prgb, pa)

hsr, hsa = load('dial_hole_shadow')
P = hsa.shape[0] // 2
for i in range(10):
    ang = math.radians(rest(i) + turn)
    cx, cy = int(round(S / 2 + Rring * math.cos(ang))), int(round(S / 2 + Rring * math.sin(ang)))
    sl = (slice(cy - P, cy + P), slice(cx - P, cx + P))
    rgb[sl], a[sl] = over(rgb[sl], a[sl], hsr, hsa)

wr, wa = load('dial_wheel')
M = cv2.getRotationMatrix2D((S / 2, S / 2), -turn, 1.0)
wa = cv2.warpAffine(wa, M, (S, S))
cr, ca = load('dial_chrome')
rgb, a = over(rgb, a, cr, wa * ca)

x, y, r, _ = grid(S, S)
for i in range(10):
    ang = math.radians(rest(i) + turn)
    hx, hy = Rring * math.cos(ang), Rring * math.sin(ang)
    rr = np.hypot(x - hx, y - hy)
    ring = np.clip(Rh + 0.5 - rr, 0, 1) * np.clip(rr - (Rh - 7) + 0.5, 0, 1)
    g = np.clip(((x - hx) + (y - hy)) / (2 * Rh * 0.7071) * 0.5 + 0.5, 0, 1)
    shade = (0.18 + 0.85 * g ** 1.4)[..., None] * np.array([0.95, 0.97, 1.0])
    rgb, a = over(rgb, a, shade, ring)
    edge = np.clip(1.2 - np.abs(rr - (Rh + 0.5)), 0, 1) * 0.6
    rgb, a = over(rgb, a, np.zeros_like(rgb), edge)

for n in ('dial_stop', 'dial_hub'):
    lr, la = load(n)
    rgb, a = over(rgb, a, lr, la)

if bg == 'none':
    to_image(rgb, a).save(outp)
else:
    Image.fromarray((np.clip(rgb, 0, 1) * 255).astype(np.uint8)).save(outp)
print(outp)
