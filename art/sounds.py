"""Synthesises the phone's sounds: dial click, dial tone and a mechanical bell ring."""
import sys
import numpy as np
from scipy.io import wavfile
from scipy.signal import butter, sosfilt

SR = 44100
OUT = sys.argv[1] if len(sys.argv) > 1 else 'out'
rng = np.random.default_rng(5)


def band(sig, lo, hi):
    sos = butter(4, [lo, hi], btype='band', fs=SR, output='sos')
    return sosfilt(sos, sig)


def write(name, sig, peak=0.85):
    sig = sig / (np.max(np.abs(sig)) + 1e-9) * peak
    wavfile.write(f'{OUT}/{name}.wav', SR, (sig * 32767).astype(np.int16))


# dial return click: a pawl snapping on a ratchet, inside a bakelite case
t = np.arange(int(0.045 * SR)) / SR
click = np.zeros_like(t)
for f, tau, amp in ((2150, 0.004, 1.0), (3720, 0.003, 0.7), (5900, 0.0018, 0.45), (1250, 0.007, 0.5)):
    click += amp * np.exp(-t / tau) * np.sin(2 * np.pi * f * t + rng.uniform(0, 6))
click += 0.6 * np.exp(-t / 0.011) * np.sin(2 * np.pi * 190 * t)          # body thump
click += 0.35 * rng.standard_normal(len(t)) * np.exp(-t / 0.0015)       # contact noise
click *= np.minimum(1, t / 0.0004)
write('dial_click', click, 0.7)

# dial tone: 350 + 440 Hz through an old line (band-limited, a little hum and hiss)
t = np.arange(SR * 2) / SR
tone = np.sin(2 * np.pi * 350 * t) + np.sin(2 * np.pi * 440 * t)
tone = np.tanh(1.3 * tone) / np.tanh(1.3 * 2)
tone += 0.015 * np.sin(2 * np.pi * 50 * t) + 0.006 * rng.standard_normal(len(t))
tone = band(tone, 300, 3400)
write('dial_tone', tone, 0.45)

# bell: clapper hammering two gongs ~20 times a second for 2 s, then 4 s rest
DUR = 6.0
t = np.arange(int(DUR * SR)) / SR
bell = np.zeros_like(t)
gongs = [1180.0, 1405.0]
ratios = [(1.0, 1.0, 1.6), (2.32, 0.55, 0.7), (4.25, 0.32, 0.35), (6.63, 0.18, 0.18), (8.9, 0.08, 0.1)]
strikes = np.arange(0, 2.0, 1 / 20.0)
for k, s0 in enumerate(strikes):
    g = gongs[k % 2]
    s = max(0.0, s0 + rng.uniform(-0.002, 0.002))
    i0 = int(s * SR)
    tt = t[i0:] - t[i0]
    hit = 0.85 + 0.15 * rng.random()
    for ratio, amp, tau in ratios:
        bell[i0:] += hit * amp * np.exp(-tt / tau) * np.sin(2 * np.pi * g * ratio * tt * (1 + 0.0005 * k % 2))
    n = min(len(tt), int(0.004 * SR))
    bell[i0:i0 + n] += 0.5 * hit * rng.standard_normal(n) * np.exp(-tt[:n] / 0.0008)
# damping when the clapper stops, and a soft fade to silence before the loop point
bell *= np.where(t < 2.05, 1.0, np.exp(-(t - 2.05) / 0.9))
bell *= np.clip((DUR - t) / 0.3, 0, 1)
bell = band(bell, 250, 9000)
write('bell', bell, 0.9)
print('sounds written to', OUT)
