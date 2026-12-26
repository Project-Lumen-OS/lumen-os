#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""gen_poweron.py OUT.wav: the sound of Lumen OS at power-on, "shimmer fifth" (README.md).

Everything is synthesised here (additive and FM tones, reverb from a synthetic impulse response). No samples, no third-party audio."""
import sys

import numpy as np
import pyloudnorm as pyln
from scipy import signal
from scipy.io import wavfile
from scipy.ndimage import minimum_filter1d, uniform_filter1d

SR = 48000
TARGET_LUFS = -18.0
CEIL_DBTP = -3.0
FADE_OUT = 0.6
TWO_PI = 2 * np.pi
PC = {"C": 0, "D": 2, "E": 4, "F": 5, "G": 7, "A": 9, "B": 11}


def hz(name):
    pc, i = PC[name[0]], 1
    while name[i] in "#b":
        pc += 1 if name[i] == "#" else -1
        i += 1
    return 440.0 * 2 ** ((12 * (int(name[i:]) + 1) + pc - 69) / 12)


def cents(c):
    return 2 ** (c / 1200)


def tvec(dur):
    return np.arange(int(round(dur * SR))) / SR


def filt(x, kind, f, order=2):
    return signal.sosfilt(signal.butter(order, f, kind, fs=SR, output="sos"), x, axis=-1)


def ramp(x):
    """0..1 -> raised cosine 0..1, clipped."""
    return 0.5 - 0.5 * np.cos(np.pi * np.clip(x, 0, 1))


def ahr(t, att, hold, rel):
    return ramp(t / att) * (1 - ramp((t - att - hold) / rel))


def perc(t, att, tau):
    return ramp(t / att) * np.exp(-np.maximum(t - att, 0) / tau)


def panlaw(p):
    th = (p + 1) * np.pi / 4
    return np.cos(th) * np.sqrt(2), np.sin(th) * np.sqrt(2)


def pan_st(st, p):
    gl, gr = panlaw(p)
    return np.stack([st[0] * gl, st[1] * gr])


def place(dst, sig, t0, gain=1.0):
    k = int(round(t0 * SR))
    m = min(sig.shape[-1], dst.shape[-1] - k)
    if m > 0:
        dst[..., k:k + m] += gain * sig[..., :m]


def delay(x, sec):
    k = int(round(sec * SR))
    return np.concatenate([np.zeros(x.shape[:-1] + (k,)), x[..., :x.shape[-1] - k]], axis=-1)


def fm_tone(t, f, ratio=1.0, index=1.2, idx_tau=0.1, tau=0.6, att=0.006):
    mod = index * np.exp(-t / idx_tau) * np.sin(TWO_PI * f * ratio * t)
    return np.sin(TWO_PI * f * t + mod) * perc(t, att, tau)


def pad_note(t, f, env, bright, rng, voices=((-7, -0.6), (0, 0.0), (7, 0.6)), nmax=24):
    """Detuned band-limited saw voices with time-varying brightness. Returns (2, n)."""
    out = np.zeros((2, t.size))
    for c, pan in voices:
        fv = f * cents(c + rng.uniform(-1.5, 1.5))
        x = np.zeros_like(t)
        for n in range(1, int(min(nmax, 6500 // fv)) + 1):
            w = np.exp(-(n - 1) / bright) / n
            x += w * np.sin(TWO_PI * fv * n * t + rng.uniform(0, TWO_PI))
        gl, gr = panlaw(pan)
        out += np.stack([gl * x, gr * x])
    return out * env / len(voices)


def warm_sub(t, f, env, h2=0.45, h3=0.22, h4=0.08):
    """Sub sine plus explicit harmonics so small speakers still hear the pitch."""
    w = TWO_PI * f * t
    return env * (np.sin(w) + h2 * np.sin(2 * w + 0.3) + h3 * np.sin(3 * w + 0.7) + h4 * np.sin(4 * w + 1.1))


def mod_delay(x, base_ms, depth_ms, rate, phase):
    idx = np.arange(x.shape[-1])
    d = (base_ms + depth_ms * np.sin(TWO_PI * rate * idx / SR + phase)) * SR / 1000
    return np.interp(idx - d, idx, x, left=0.0, right=0.0)


def chorus_st(st, mix, rng, base=13.0, depth=2.5):
    r1, r2 = rng.uniform(0.17, 0.33, 2)
    p = rng.uniform(0, TWO_PI)
    left = st[0] + mix * mod_delay(st[0], base, depth, r1, p)
    right = st[1] + mix * mod_delay(st[1], base + 2.5, depth, r2, p + np.pi / 2)
    return np.stack([left, right]) / (1 + mix)


def pingpong(st, dt, fb, reps, lp=3200.0):
    out = np.zeros_like(st)
    cur = st.mean(axis=0)
    for k in range(1, reps + 1):
        cur = filt(cur, "low", lp) * fb
        out[k % 2] += delay(cur, dt * k)
    return out


def make_ir(rt60, rng, predelay, er):
    n = int(SR * min(rt60 * 1.15, 3.2))
    t = np.arange(n) / SR
    nz = rng.standard_normal(n)
    late = (filt(nz, "low", 400) * np.exp(-6.91 * t / (rt60 * 1.15))
            + filt(nz, "band", [400, 2500]) * np.exp(-6.91 * t / rt60)
            + 0.5 * filt(nz, "high", 2500) * np.exp(-6.91 * t / (rt60 * 0.4)))
    late *= 1 - np.exp(-t / 0.03)
    late /= np.sqrt(np.sum(late ** 2))
    pd = int(predelay * SR)
    ir = np.zeros(n + pd)
    ir[pd:] = late
    for k, tt in enumerate(np.sort(rng.uniform(0.005, 0.05, 10))):
        ir[int(tt * SR)] += er * 0.3 * 0.8 ** k
    return ir


def reverb(bus, rt60, seed, predelay=0.02, er=0.6):
    rng = np.random.default_rng(seed)
    x = filt(filt(bus, "high", 160), "low", 6500)
    h = [make_ir(rt60, rng, predelay, er) for _ in range(4)]
    n = bus.shape[1]

    def cv(a, ir):
        return signal.fftconvolve(a, ir)[:n]

    return np.stack([cv(x[0], h[0]) + 0.45 * cv(x[1], h[1]), cv(x[1], h[2]) + 0.45 * cv(x[0], h[3])])


class Mix:
    def __init__(self, dur):
        self.n = int(round(dur * SR))
        self.dry = np.zeros((2, self.n))
        self.bus = np.zeros((2, self.n))

    def add(self, sig, t0=0.0, pan=0.0, gain=1.0, rev=0.3):
        if sig.ndim == 1:
            gl, gr = panlaw(pan)
            sig = np.stack([gl * sig, gr * sig])
        place(self.dry, sig, t0, gain)
        place(self.bus, sig, t0, gain * rev)

    def render(self, rt60, wet, seed, predelay=0.02, er=0.6):
        return self.dry + wet * reverb(self.bus, rt60, seed, predelay, er)


def shimmer_fifth():
    """Rising shimmer arpeggio resolving to an open fifth, A."""
    rng = np.random.default_rng(202)
    dur = 3.0
    m = Mix(dur)
    arp = np.zeros((2, m.n))
    names = ["A3", "E4", "A4", "B4", "C#5", "E5", "A5"]
    pans = np.linspace(-0.7, 0.7, len(names))
    for k, name in enumerate(names):
        tn = tvec(1.6)
        f = hz(name)
        x = fm_tone(tn, f, 1.0, 1.8, 0.12, 0.55, 0.006)
        tw = fm_tone(tn, f * cents(5), 1.0, 1.0, 0.09, 0.5, 0.008)
        gl, gr = panlaw(pans[k])
        hl, hr = panlaw(-pans[k] * 0.6)
        st = np.stack([gl * x + 0.4 * hl * tw, gr * x + 0.4 * hr * tw])
        place(arp, st, 0.04 + 0.072 * k, 0.75 + 0.05 * k)
    m.add(arp, gain=0.11, rev=0.5)
    m.add(pingpong(arp, 0.16, 0.38, 4), gain=0.09, rev=0.6)
    tr = tvec(dur - 0.5)
    env = ahr(tr, 0.4, 0.75, 1.1)
    bright = 1.5 + 1.8 * ramp(tr / 0.5)
    for name, pan, g in [("A2", 0.0, 1.0), ("E3", -0.4, 0.8), ("A3", 0.4, 0.65), ("E4", 0.0, 0.45)]:
        st = pan_st(pad_note(tr, hz(name), env, bright, rng), pan)
        m.add(chorus_st(st, 0.5, rng), 0.5, gain=0.15 * g, rev=0.45)
    m.add(warm_sub(tr, hz("A1"), ahr(tr, 0.35, 0.7, 1.0)), 0.5, gain=0.08, rev=0.0)
    th = tvec(2.4)
    for name, pan in [("A5", -0.75), ("E6", 0.75), ("A5", 0.3), ("E6", -0.3)]:
        f = hz(name) * cents(rng.uniform(-4, 4))
        x = np.sin(TWO_PI * f * th + rng.uniform(0, TWO_PI)) * ahr(th, 0.5, 0.6, 1.1)
        x *= 1 + 0.15 * np.sin(TWO_PI * 0.7 * th + rng.uniform(0, TWO_PI))
        m.add(x, 0.35, pan=pan, gain=0.03, rev=0.9)
    return m.render(rt60=2.4, wet=0.4, seed=22)


def lufs(x):
    return pyln.Meter(SR).integrated_loudness(x.T)


def true_peak(x):
    return np.abs(signal.resample_poly(x, 4, 1, axis=-1)).max()


def limiter(x, ceil, look=0.004, rel=0.08):
    n = x.shape[1]
    up = np.abs(signal.resample_poly(x, 4, 1, axis=-1)).max(axis=0)[: n * 4]
    pk = up.reshape(n, 4).max(axis=1)
    need = np.minimum(1.0, ceil / np.maximum(pk, 1e-9))
    la = int(look * SR)
    g = uniform_filter1d(minimum_filter1d(need, 2 * la + 1), la)
    a, s = np.exp(-1 / (rel * SR)), 1.0
    out = np.empty_like(g)
    for i, v in enumerate(g):
        s = v if v < s else a * s + (1 - a) * v
        out[i] = s
    return x * out


def fades(n):
    t = np.arange(n) / SR
    return ramp(t / 0.02) * (1 - ramp((t - (t[-1] - FADE_OUT)) / FADE_OUT))


def finalize(st, target_corr=0.55):
    x = filt(filt(st, "high", 28), "low", 10000)
    mid, side = (x[0] + x[1]) / 2, filt((x[0] - x[1]) / 2, "high", 140)  # bass stays mono
    pm, ps, pms = np.mean(mid ** 2), np.mean(side ** 2), np.mean(mid * side)
    gs = np.linspace(0.6, 1.8, 241)
    corr = (pm - gs ** 2 * ps) / np.sqrt((pm + gs ** 2 * ps) ** 2 - 4 * gs ** 2 * pms ** 2)
    g = float(gs[np.argmin(np.abs(corr - target_corr))])
    x = np.stack([mid + g * side, mid - g * side]) * fades(x.shape[1])
    ceil = 10 ** (CEIL_DBTP / 20) * 0.96
    for _ in range(8):
        x *= 10 ** ((TARGET_LUFS - lufs(x)) / 20)
        if true_peak(x) <= ceil:
            break
        x = limiter(x, ceil * 0.97)
    return x


def write_wav(path, x, rng):
    tpdf = (rng.random(x.shape) - rng.random(x.shape)) / 32768 * fades(x.shape[1])
    y = np.clip(np.round((x + tpdf) * 32767), -32767, 32767).astype(np.int16)
    wavfile.write(path, SR, y.T)


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    write_wav(sys.argv[1], finalize(shimmer_fifth()), np.random.default_rng(7))
