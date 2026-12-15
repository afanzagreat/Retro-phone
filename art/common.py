"""Shared helpers for rendering the Retro Phone art with simple physically-lit height maps."""
import numpy as np
import cairocffi as cairo
from PIL import Image, ImageFilter

L = np.array([-0.42, -0.62, 0.66]); L = L / np.linalg.norm(L)   # light from top-left, in front
V = np.array([0.0, 0.0, 1.0])
H = (L + V) / np.linalg.norm(L + V)


def grid(w, h, cx=None, cy=None):
    cx = w / 2 if cx is None else cx
    cy = h / 2 if cy is None else cy
    y, x = np.mgrid[0:h, 0:w].astype(np.float32)
    x = x + 0.5 - cx
    y = y + 0.5 - cy
    return x, y, np.hypot(x, y), np.arctan2(y, x)


def disc(r, R):
    """Antialiased mask of r <= R."""
    return np.clip(R - r + 0.5, 0, 1)


def blur(a, radius):
    """Gaussian blur of a float array in [0,1] (or any range, rescaled)."""
    import cv2
    return cv2.GaussianBlur(a.astype(np.float32), (0, 0), radius, borderType=cv2.BORDER_REFLECT)


def normals(h):
    gy, gx = np.gradient(h)
    n = np.stack([-gx, -gy, np.ones_like(h)], -1)
    return n / np.linalg.norm(n, axis=-1, keepdims=True)


def plastic(albedo, n, ks_tight=0.85, shin_tight=140, ks_soft=0.14, shin_soft=10, ambient=0.30):
    diff = np.clip(n @ L, 0, 1)[..., None]
    nh = np.clip(n @ H, 0, 1)
    spec = (ks_tight * nh ** shin_tight + ks_soft * nh ** shin_soft)[..., None]
    nz = np.clip(n[..., 2], 0, 1)
    fres = (0.10 * (1 - nz) ** 3)[..., None]
    return np.clip(albedo * (ambient + 0.80 * diff) + spec + fres, 0, 1)


def env(rv, warm_floor=(0.62, 0.14, 0.13)):
    """Studio environment seen by chrome, rv = reflected view vector (screen coords, y down)."""
    rx, ry, rz = rv[..., 0], rv[..., 1], rv[..., 2]
    up = np.clip(-ry, -1, 1)
    base = 0.55 + 0.33 * up                       # bright ceiling, dark floor
    sb = np.array([-0.55, -0.55, 0.63]); sb /= np.linalg.norm(sb)
    cosang = np.clip(rv @ sb, -1, 1)
    softbox = 1.1 * np.exp(-((1 - cosang) / 0.06))
    sb2 = np.array([0.75, -0.25, 0.6]); sb2 /= np.linalg.norm(sb2)
    rim = 0.45 * np.exp(-((1 - np.clip(rv @ sb2, -1, 1)) / 0.02))
    horizon = -0.25 * np.exp(-(rz / 0.12) ** 2)   # dark band at grazing angles
    v = base + softbox + rim + horizon
    col = np.stack([v, v * 1.01, v * 1.04], -1)
    floor = np.clip(ry - 0.15, 0, 1)[..., None] * 1.3   # red phone body reflected below
    col = col * (1 - floor) + np.array(warm_floor) * floor * (0.5 + 0.5 * v[..., None])
    return np.clip(col, 0, 1.4)


def chrome(n, tint=(0.93, 0.95, 0.98)):
    d = -V
    rv = d - 2 * (n @ d)[..., None] * n
    c = env(rv) * np.array(tint)
    return np.clip(c, 0, 1)


def to_image(rgb, a):
    rgba = np.concatenate([np.clip(rgb, 0, 1), np.clip(a, 0, 1)[..., None]], -1)
    return Image.fromarray((rgba * 255 + 0.5).astype(np.uint8), 'RGBA')


def over(dst_rgb, dst_a, src_rgb, src_a):
    sa = src_a[..., None]
    da = dst_a[..., None]
    out_a = sa + da * (1 - sa)
    out_rgb = (src_rgb * sa + dst_rgb * da * (1 - sa)) / np.maximum(out_a, 1e-6)
    return out_rgb, out_a[..., 0]


def text_mask(w, h, text, font, size, cx, cy, angle=0.0, slant=cairo.FONT_SLANT_NORMAL):
    """Antialiased mask of centred text drawn with cairo."""
    s = cairo.ImageSurface(cairo.FORMAT_A8, w, h)
    c = cairo.Context(s)
    c.select_font_face(font, slant, cairo.FONT_WEIGHT_NORMAL)
    c.set_font_size(size)
    xb, yb, tw, th, xa, ya = c.text_extents(text)
    c.translate(cx, cy)
    c.rotate(angle)
    c.move_to(-tw / 2 - xb, -th / 2 - yb)
    c.show_text(text)
    s.flush()
    stride = s.get_stride()
    a = np.frombuffer(s.get_data(), np.uint8).reshape(h, stride)[:, :w].astype(np.float32) / 255
    return a


def path_mask(w, h, draw):
    """Antialiased mask from a cairo drawing callback draw(ctx)."""
    s = cairo.ImageSurface(cairo.FORMAT_A8, w, h)
    c = cairo.Context(s)
    draw(c)
    s.flush()
    stride = s.get_stride()
    return np.frombuffer(s.get_data(), np.uint8).reshape(h, stride)[:, :w].astype(np.float32) / 255


def noise(w, h, scale=1.0, seed=1):
    rng = np.random.default_rng(seed)
    n = rng.standard_normal((h, w)).astype(np.float32)
    if scale > 0:
        n = blur(n, scale)
    n = (n - n.mean()) / (n.std() + 1e-6)
    return n
