#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""make.py OUT_ZIP: the boot animation of Lumen OS, pictures and sound (README.md)."""
import hashlib
import math
import os
import re
import subprocess
import sys
import tempfile
import wave
import zipfile
from multiprocessing import Pool

sys.dont_write_bytecode = True
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
import numpy as np
from PIL import Image
import gen_bootanim as G
import lumen_brand as B

RATE, SECONDS = 48000, 3.0
N = int(RATE * SECONDS)
T = np.arange(N) / RATE
LUFS = -20.0
_scene = None


# ---- the pictures

def scene():
    global _scene
    if _scene is None:
        _scene = G.Scene()
        _scene.word = _scene.mask(B.placed(_scene.wm_shapes, _scene.wm_box, _scene.wm_scale, _scene.cx - _scene.wm_w / 2,
                                           _scene.wm_top), lambda z: z)
    return _scene


def draw(p):
    """One frame: the opening rh and its angle rot, how much of the facets, the core and the word is there, and the light."""
    s = scene()
    q = dict(rh=B.MARK_HEX, rot=0., facet=1., core=1., glow=G.GLOW_REST, spill=G.SPILL_REST, hot=0., wm=1.)
    q.update(p)
    xf = s.mark_xf(q["rot"])
    facets = B.facets(rh=max(q["rh"], 0))
    disc = s.mask([B.circle(0, 0, B.MARK_R)], xf)
    if q["rh"] > .05:
        disc = disc * (1 - s.mask([B.hexagon(q["rh"])], xf))
    light = s.mask([facets[i] for i in (0, 2, 4)], xf) * disc
    r = s.r[..., None]
    img = np.broadcast_to(G.GROUND, (s.H, s.W, 3)).copy()
    opening = 1 - disc[..., None]
    if q["glow"] > 0 and q["rh"] > .05:
        glow = q["glow"] * q["core"] * np.exp(-np.maximum(r - B.CORE_R, 0) / 9.) * opening * (r < B.MARK_R)
        img = img + (G.CORE - G.GROUND) * glow * .55
    tone = G.FACET_B + (G.FACET_A - G.FACET_B) * light[..., None]
    spill = q["spill"] * q["core"] * np.exp(-np.maximum(r - q["rh"] * .866, 0) / 16.)
    tone = tone + (G.LIT - tone) * spill
    tone = G.GROUND + (tone - G.GROUND) * q["facet"]
    m = disc[..., None]
    img = img * (1 - m) + tone * m
    if q["core"] > 0:
        c = G.CORE + (G.HOT - G.CORE) * (q["hot"] * np.clip(1 - (r / B.CORE_R) ** 2, 0, 1))
        c = G.GROUND + (c - G.GROUND) * q["core"]
        m = np.clip((B.CORE_R - r) * G.SS * s.s * .5 + .5, 0, 1) * opening
        img = img * (1 - m) + c * m
    if q["wm"] > 0:
        m = s.word[..., None] * q["wm"]
        img = img * (1 - m) + G.FACET_A * m
    small = img.reshape(G.BOX_H, G.SS, G.BOX_W, G.SS, 3).mean(axis=(1, 3))
    return np.clip(small * 255 + .5, 0, 255).astype(np.uint8)


def opens(f):
    p = G.intro_params(f)
    return dict(rh=p["rh"], rot=p["rot"], facet=p["facet_a"], core=p["core_a"], glow=p["glow"], spill=p["spill"], hot=p["hot"],
                wm=p["wm_a"])


def breathes(f):
    b = .5 - .5 * math.cos(2 * math.pi * f / G.LOOP_FRAMES)
    return dict(glow=G.GLOW_REST + (G.GLOW_PEAK - G.GLOW_REST) * b, spill=G.SPILL_REST + (G.SPILL_PEAK - G.SPILL_REST) * b,
                hot=G.HOT_PEAK * b)


# ---- the sound: a chord that only grows and fades (D, A, D, F sharp, E), in a synthetic room

def lowpass(x, f):
    spectrum = np.fft.rfft(x, 2 * len(x))
    w = np.fft.rfftfreq(2 * len(x), 1 / RATE)
    return np.fft.irfft(spectrum / (1 + (w / f) ** 4) ** .5)[:len(x)]


def note(rng, midi, attack, decay, at=0, gain=1, pan=0, bright=1.):
    f = 440 * 2 ** ((midi - 69) / 12)
    left, right = np.zeros(N), np.zeros(N)
    for k, amp in ((1, 1), (2, .32 * bright), (3, .13 * bright), (4, .05 * bright)):
        for cents, place in ((-3.5, -.5), (0, 0), (3.5, .5)):
            s = np.sin(2 * np.pi * f * k * 2 ** (cents / 1200) * T + rng.uniform(0, 6.28)) * amp
            left += s * (.5 - .5 * place)
            right += s * (.5 + .5 * place)
    u = T - at
    grow = np.where(u < 0, 0, np.where(u < attack, .5 - .5 * np.cos(np.pi * np.clip(u / attack, 0, 1)), 1))
    e = grow * np.where(u < attack, 1, np.exp(-np.maximum(u - attack, 0) / decay)) * gain * .33
    return np.stack([left * e * (1 - max(pan, 0)), right * e * (1 + min(pan, 0))])


def room(rng, x, mix, length, dark):
    m = int(RATE * 2.6)
    u = np.arange(m) / RATE
    out = []
    for c in (0, 1):
        ir = rng.normal(0, 1, m) * np.exp(-u * 6.9 / length) * (1 - np.exp(-u / .03))
        ir = lowpass(ir, dark)
        ir /= np.sqrt((ir ** 2).sum())
        ir = np.concatenate([np.zeros(int(.018 * RATE)), ir])
        s = .7 * x[c] + .3 * x[1 - c]
        k = len(s) + len(ir)
        out.append(np.fft.irfft(np.fft.rfft(s, k) * np.fft.rfft(ir, k))[:N])
    return x + mix * np.array(out)


def write_wav(name, x):
    with wave.open(name, "wb") as w:
        w.setnchannels(2)
        w.setsampwidth(2)
        w.setframerate(RATE)
        w.writeframes((np.clip(x, -1, 1).T * 32767).round().astype("<i2").tobytes())


def loudness(name):
    text = subprocess.run(["ffmpeg", "-hide_banner", "-i", name, "-af", "ebur128=peak=true", "-f", "null", "-"],
                          capture_output=True, text=True, check=True).stderr
    return float(re.findall(r"I:\s+(-?[\d.]+) LUFS", text)[-1])


def sound(name):
    rng = np.random.default_rng(20261222)
    x = sum([note(rng, 38, 1.0, .9, gain=.75, bright=.5), note(rng, 45, 1.0, .95, .05, .8, -.15, .6),
             note(rng, 50, 1.05, 1.0, .12, .75, .15, .6), note(rng, 54, 1.1, 1.0, .25, .55, -.2, .5),
             note(rng, 64, 1.2, .8, .45, .16, .25, .3)])
    x = room(rng, x, .5, 1.8, 2600)
    x = np.array([c - lowpass(c, 38) for c in x])
    low = lowpass(x.mean(0), 140)   # the bass in the middle, for one loudspeaker
    x = np.array([c - lowpass(c, 140) + low for c in x])
    fade = np.ones(N)
    a, b = int(.02 * RATE), int(.8 * RATE)
    fade[:a] = .5 - .5 * np.cos(np.pi * np.arange(a) / a)
    fade[-b:] = .5 + .5 * np.cos(np.pi * np.arange(b) / (b - 1))
    x = x * fade
    x /= np.abs(x).max() * 1.6
    write_wav(name, x)
    write_wav(name, x * 10 ** ((LUFS - loudness(name)) / 20))


def main(out):
    with Pool() as pool:
        frames = pool.map(draw, [opens(f) for f in range(G.INTRO_FRAMES)] + [breathes(f) for f in range(G.LOOP_FRAMES)], chunksize=6)
    frames = [Image.fromarray(f, "RGB") for f in frames]
    G.check_frames(frames)
    intro, loop = frames[:G.INTRO_FRAMES], frames[G.INTRO_FRAMES:]
    pal_intro, pal_loop = G.palette_for(intro), G.palette_for(loop)
    rest = np.asarray(loop[0]).tobytes()
    first = [("part0/%03d.png" % i, G.png_bytes(im, pal_loop if np.asarray(im).tobytes() == rest else pal_intro))
             for i, im in enumerate(intro)]
    second = [("part1/%03d.png" % i, G.png_bytes(im, pal_loop)) for i, im in enumerate(loop)]
    desc = "%d %d %d\nc 1 0 part0 #0A0908\nf 0 0 part1 %d #0A0908\n" % (G.BOX_W, G.BOX_H, G.FPS, G.FADE_FRAMES)
    with tempfile.TemporaryDirectory() as scratch:
        G.AUDIO = os.path.join(scratch, "audio.wav")
        sound(G.AUDIO)
        with open(G.AUDIO, "rb") as f:
            audio = f.read()
        with zipfile.ZipFile(out, "w", zipfile.ZIP_STORED) as z:
            for name, data in [("desc.txt", desc.encode())] + first + [("part0/audio.wav", audio)] + second:
                info = zipfile.ZipInfo(name, (2008, 1, 1, 0, 0, 0))
                info.external_attr = 0o644 << 16
                z.writestr(info, data)
        G.check_zip(out)
    with open(out, "rb") as f:
        print(out, hashlib.sha256(f.read()).hexdigest())


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    main(sys.argv[1])
