#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""frames.py: what the boot animation is made of (make.py draws it), and the check of a finished one.

    python3 frames.py ZIP        the zip as libbootanimation of Android 14 reads it, and its budgets

The approved mark (2A, six facets around a hexagonal opening with a warm core) on the Lumen ground #0A0908, with the "lumen"
wordmark under it. Geometry only: no font, no asset of others.

  part0  'c 1 0', INTRO_FRAMES (1.5 s), plays once to the end: the closed aperture (a full disc of facets) rises out of the dark,
         the facets turn and open like an iris from the centre while the warm core lights up, then the wordmark fades in.
  part1  'f 0 0 part1 24', LOOP_FRAMES: the core glows gently until Android is ready (service.bootanim.exit=1); then
         libbootanimation fades the running loop out to the background over 24 frames (0.4 s). The loop starts on the exact
         last intro frame.

Both parts carry the background colour (#0A0908, desc.txt "#RRGGBB" field), so the whole screen outside the small box is the same
ground as the frames, and the fade-out ends on it. Every entry is STORED (libbootanimation maps stored PNGs only), desc.txt comes
first, and the pictures are 8-bit palette PNGs with ONE palette per part: a static pixel keeps its colour from frame to frame
(per-frame palettes made the edges of the still mark shimmer at 60 fps).

Budgets: the zip without the sound <= ZIP_MAX, GL textures <= 40 MB counting every frame (AOSP 14 keeps a texture per frame until
the exit), an even box, no trim.txt, one sound: part0/audio.wav, Stored (RIFF PCM 16 bit, 48 kHz, stereo, 2.0 to 3.5 s,
<= AUDIO_MAX), which the AOSP player (audioplay.cpp) plays when part0 starts while persist.sys.bootanim.play_sound is not 0
(boot_sound/README.md).
"""
import io
import math
import os
import struct
import sys
import zipfile

import numpy as np
from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(HERE))
sys.dont_write_bytecode = True
import lumen_brand as B  # noqa: E402

GSI = os.path.normpath(os.path.join(HERE, "..", "..", ".."))
SHIPPED = os.path.join(GSI, "platform", "image", "bootanimation.zip")

SCREEN_W, SCREEN_H = 1920, 1080           # ro.config.size_override=1920,1080 on the Z9X
FPS = 60
SS = 4                                    # supersampling (box filter on the way down)
INTRO_FRAMES = 90                         # 1.5 s
LOOP_FRAMES = 150                         # 2.5 s glow period
FADE_FRAMES = 24                          # 0.4 s fade-out done by libbootanimation ('f' part)
COLORS = 96                               # palette size per part (shared by all its frames)
KMEANS = 3                                # k-means passes refining the median-cut palette

MARK_PX = 72.0                            # outer radius of the mark on screen (144 px disc)
WM_XHEIGHT = 26.0                         # wordmark x-height on screen (px)
WM_GAP = 44.0                             # mark bottom -> top of the "l"
OPTICAL_LIFT = 6.0                        # lockup centre sits this far above the screen centre
BOX_W, BOX_H = 152, 248                   # even; content keeps >= 2 px from every edge (checked)

ZIP_MAX = 960 * 1024
TEX_MAX_MB = 40.0
AUDIO_ENTRY = "part0/audio.wav"
AUDIO_MAX = 640 * 1024
AUDIO_SECONDS = (2.0, 3.5)

GROUND = np.array(B.rgb(B.GROUND), np.float32) / 255.0
FACET_A = np.array(B.rgb(B.FACET_A), np.float32) / 255.0
FACET_B = np.array(B.rgb(B.FACET_B), np.float32) / 255.0
CORE = np.array(B.rgb(B.CORE), np.float32) / 255.0
HOT = np.array(B.rgb("#FFE3BC"), np.float32) / 255.0      # the core's centre at full glow
LIT = np.array(B.rgb("#FFD7A3"), np.float32) / 255.0      # warm light on the inner facet edges

GLOW_REST, GLOW_PEAK = 0.30, 0.80          # light in the opening: at rest / at the top of the loop
SPILL_REST, SPILL_PEAK = 0.06, 0.26        # warm touch on the facets' inner edges
HOT_PEAK = 0.55                            # core centre towards HOT at the top of the loop


def clamp01(t):
    return min(1.0, max(0.0, t))


def seg(f, a, b):
    return clamp01((f - a) / float(b - a))


def ease_out(t):
    return 1 - (1 - clamp01(t)) ** 3


def ease_in_out(t):
    t = clamp01(t)
    return 0.5 - 0.5 * math.cos(math.pi * t)


class Scene:
    """Static geometry of the box (supersampled pixels)."""

    def __init__(self):
        self.W, self.H = BOX_W * SS, BOX_H * SS
        self.s = MARK_PX / B.MARK_R                        # px per mark unit
        shapes, box = B.wordmark()
        self.wm_scale = WM_XHEIGHT / B.WM_X
        self.wm_w = (box[2] - box[0]) * self.wm_scale
        wm_h = B.WM_ASC * self.wm_scale
        lock_h = 2 * MARK_PX + WM_GAP + wm_h               # mark top .. baseline
        top = BOX_H / 2.0 - OPTICAL_LIFT - lock_h / 2.0
        self.cx, self.cy = BOX_W / 2.0, top + MARK_PX      # mark centre (px)
        self.wm_top = top + 2 * MARK_PX + WM_GAP
        self.wm_shapes, self.wm_box = shapes, box
        ys, xs = np.mgrid[0:self.H, 0:self.W].astype(np.float32)
        u = ((xs + 0.5) / SS - self.cx) / self.s
        v = ((ys + 0.5) / SS - self.cy) / self.s
        self.r = np.sqrt(u * u + v * v)                    # distance from the centre, mark units

    def mask(self, paths, xf):
        """Union of the contours, binary at the supersampled size. xf(Path) -> Path in px."""
        im = Image.new("L", (self.W, self.H), 0)
        d = ImageDraw.Draw(im)
        for p in paths:
            for poly in xf(p).polygons(step=1.5):
                d.polygon([(x * SS, y * SS) for x, y in poly], fill=255)
        return np.asarray(im, dtype=np.float32) / 255.0

    def mark_xf(self, rot):
        return lambda p: p.xf(self.s, rot, self.cx, self.cy)


def intro_params(f):
    """part0. Ends (f = INTRO_FRAMES - 1) exactly on the first frame of the loop."""
    p_in = ease_out(seg(f, 0, 24))                      # 0..24 the closed disc rises out of the dark
    p_open = ease_in_out(seg(f, 6, 56))                 # 6..56 the iris opens
    p_turn = ease_out(seg(f, 0, 66))                    # 0..66 the facets turn by 30 degrees
    p_tone = ease_in_out(seg(f, 20, 62))                # 20..62 the facets come up to full tone
    p_core = ease_out(seg(f, 16, 50))                   # 16..50 the core lights up
    t = seg(f, 30, 84)
    flash = math.sin(math.pi * t) if t < 1.0 else 0.0   # 30..84 brightens and settles
    p_wm = ease_out(seg(f, 52, 86))                     # 52..86 the wordmark fades in
    return dict(rh=B.MARK_HEX * p_open, rot=-30.0 * (1 - p_turn), facet_a=min(1.0, 0.3 * p_in + 0.7 * p_tone),
                core_a=p_core, glow=GLOW_REST + (1.0 - GLOW_REST) * flash,
                spill=SPILL_REST + (0.32 - SPILL_REST) * flash, hot=0.75 * flash, wm_a=p_wm)


def palette_for(frames):
    """One palette (COLORS x RGB, int32) for all the frames of a part; the entry nearest to the
    ground is set to the exact ground colour (the box must not show)."""
    mosaic = Image.fromarray(np.concatenate([np.asarray(im) for im in frames], axis=0))
    q = mosaic.quantize(colors=COLORS, method=Image.Quantize.MEDIANCUT, dither=Image.Dither.NONE,
                        kmeans=KMEANS)
    pal = np.array(q.getpalette()[:3 * COLORS], np.int32).reshape(-1, 3)
    g = np.array(B.rgb(B.GROUND), np.int32)
    pal[int(np.argmin(np.abs(pal - g).sum(axis=1)))] = g
    return pal


def png_bytes(img, pal):
    """8-bit palette PNG with every pixel mapped to its nearest entry of `pal` (exact and
    deterministic: the same colour gets the same entry in every frame of the part)."""
    a = np.asarray(img).reshape(-1, 3).astype(np.int32)
    cols, inv = np.unique(a, axis=0, return_inverse=True)
    near = np.argmin(((cols[:, None, :] - pal[None, :, :]) ** 2).sum(axis=2), axis=1).astype(np.uint8)
    q = Image.frombytes("P", img.size, near[inv.ravel()].tobytes())
    q.putpalette(pal.astype(np.uint8).ravel().tolist())
    buf = io.BytesIO()
    q.save(buf, "PNG", optimize=True)
    return buf.getvalue()


def check_frames(frames):
    """Content margins and an exact-ground border on every frame."""
    g = np.array(B.rgb(B.GROUND), np.int16)
    acc = None
    for im in frames:
        a = np.asarray(im).astype(np.int16)
        diff = np.abs(a - g).max(axis=2) > 0
        acc = diff if acc is None else (acc | diff)
    ys, xs = np.nonzero(acc)
    margin = (int(xs.min()), int(ys.min()), BOX_W - 1 - int(xs.max()), BOX_H - 1 - int(ys.max()))
    if min(margin) < 2:
        sys.exit("content touches the box edge (margins l,t,r,b %s): enlarge BOX_W / BOX_H" % (margin,))
    return margin


def wav_info(data):
    """The fmt of a RIFF WAVE the way AOSP 14 audioplay.cpp parseClipBuf walks it (chunks until "data"), plus the
    length. Raises ValueError when the player would refuse it."""
    if len(data) < 12 or data[:4] != b"RIFF" or data[8:12] != b"WAVE":
        raise ValueError("not a riff/wave file")
    pos, fmt = 12, None
    while pos + 8 <= len(data):
        cid, size = data[pos:pos + 4], struct.unpack_from("<I", data, pos + 4)[0]
        pos += 8
        if cid == b"fmt ":
            fmt = struct.unpack_from("<HHIIHH", data, pos)
        elif cid == b"data":
            if fmt is None:
                raise ValueError("no fmt chunk before data")
            tag, ch, rate, _, align, bits = fmt
            if size > len(data) - pos:
                raise ValueError("data chunk runs past the file")
            return dict(tag=tag, channels=ch, rate=rate, bits=bits, seconds=size / float(align * rate))
        pos += size
    raise ValueError("no data chunk")


def audio_errors(z, names):
    """The sound entry: exactly part0/audio.wav, Stored, PCM 16 bit 48 kHz stereo, 2.0..3.5 s."""
    errs = []
    sounds = [n for n in names if n.endswith("audio.wav")]
    if sounds != [AUDIO_ENTRY]:
        return ["sound entries %s, expected exactly %s" % (sounds, AUDIO_ENTRY)], 0
    data = z.read(AUDIO_ENTRY)
    try:
        w = wav_info(data)
    except ValueError as e:
        return ["%s: %s" % (AUDIO_ENTRY, e)], len(data)
    if (w["tag"], w["bits"], w["rate"], w["channels"]) != (1, 16, 48000, 2):
        errs.append("%s is not PCM 16 bit 48 kHz stereo: %s" % (AUDIO_ENTRY, w))
    if not AUDIO_SECONDS[0] <= w["seconds"] <= AUDIO_SECONDS[1]:
        errs.append("%s lasts %.2f s, allowed %s" % (AUDIO_ENTRY, w["seconds"], AUDIO_SECONDS))
    if len(data) > AUDIO_MAX:
        errs.append("%s is %d bytes, budget %d" % (AUDIO_ENTRY, len(data), AUDIO_MAX))
    return errs, len(data)


def check_zip(path, verbose=True):
    """Validates the zip the way libbootanimation (AOSP 14) reads it. Returns a summary dict."""
    errs = []
    size = os.path.getsize(path)
    z = zipfile.ZipFile(path)
    infos = z.infolist()
    names = [i.filename for i in infos]
    if not names or names[0] != "desc.txt":
        errs.append("desc.txt is not the first entry")
    bad = [i.filename for i in infos if i.compress_type != zipfile.ZIP_STORED]
    if bad:
        errs.append("compressed entries: %s" % bad[:3])
    if any(n.endswith("trim.txt") for n in names):
        errs.append("trim.txt present")
    sound_errs, sound = audio_errors(z, names)
    errs += sound_errs
    lines = [l for l in z.read("desc.txt").decode("ascii").split("\n") if l.strip()]
    head = lines[0].split()
    if len(head) != 3 or not all(x.isdigit() for x in head):
        errs.append("desc.txt line 1 is not 'W H FPS': %r" % lines[0])
        head = ["0", "0", "0"]
    w, h, fps = map(int, head)
    if not (0 < w <= SCREEN_W and 0 < h <= SCREEN_H and w % 2 == 0 and h % 2 == 0 and fps == FPS):
        errs.append("bad box / fps: %r" % lines[0])
    parts, frames_total = [], 0
    for l in lines[1:]:
        t = l.split()
        if len(t) < 4 or t[0] not in ("p", "c", "f") or not t[1].isdigit() or not t[2].isdigit():
            errs.append("bad part line %r" % l)
            continue
        rest_ = t[4:]
        if t[0] == "f":
            if not rest_ or not rest_[0].isdigit():
                errs.append("'f' part without a fade count: %r" % l)
            rest_ = rest_[1:]
        if rest_ and not (rest_[0].startswith("#") and len(rest_[0]) == 7):
            errs.append("background colour is not #RRGGBB: %r" % l)
        fr = sorted(n for n in names if n.startswith(t[3] + "/") and n.endswith(".png"))
        if not fr:
            errs.append("no frames in %s" % t[3])
        stray = [n for n in names if n.startswith(t[3] + "/") and not n.endswith(".png") and n != AUDIO_ENTRY]
        if stray:
            errs.append("non-PNG entries in %s: %s" % (t[3], stray[:3]))
        for n in fr:
            data = z.read(n)
            if data[:8] != b"\x89PNG\r\n\x1a\n":
                errs.append("%s is not a PNG" % n)
                continue
            im = Image.open(io.BytesIO(data))
            if im.size != (w, h):
                errs.append("%s is %dx%d, box %dx%d" % (n, im.size[0], im.size[1], w, h))
        parts.append((t[0], int(t[1]), int(t[2]), t[3], len(fr)))
        frames_total += len(fr)
    if parts and (parts[0][:4] != ("c", 1, 0, "part0") or parts[-1][0] != "f" or parts[-1][3] != "part1"):
        errs.append("wanted 'c 1 0 part0' first and an 'f ... part1' last: %s" % parts)
    tex = frames_total * w * h * 4 / 1e6
    if size - sound > ZIP_MAX:
        errs.append("zip without the sound is %d bytes, budget %d" % (size - sound, ZIP_MAX))
    if tex > TEX_MAX_MB:
        errs.append("GL textures %.1f MB, budget %.1f MB" % (tex, TEX_MAX_MB))
    if errs:
        for e in errs:
            print("ERROR " + e)
        sys.exit(1)
    if verbose:
        print("check ok: %s, %d bytes, box %dx%d@%d, parts %s, %d frames, %.1f MB GL textures"
              % (path, size, w, h, fps, ["%s %d %d %s (%d)" % p for p in parts], frames_total, tex))
    return dict(size=size, w=w, h=h, frames=frames_total, tex=tex, sound=sound)


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    check_zip(sys.argv[1])
