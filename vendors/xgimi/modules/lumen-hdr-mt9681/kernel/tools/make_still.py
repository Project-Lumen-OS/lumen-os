#!/usr/bin/env python3
"""Static HDR10 test stills for the Lumen HDR A/B on the wall (our own pattern, no third-party content, no audio).
PQ BT.2020 limited 10-bit, one frame held for SEC seconds, so stock and Lumen HDR are compared on the very same frame.
Layout (1920x1080, background BG nits):
  row 1  y 0.08-0.30  10 highlight patches  (bright: 100..4000 nits, dim: 50..600 nits)
  row 2  y 0.38-0.58  full-width ramp 0..RAMP nits, linear in PQ code
  row 3  y 0.66-0.88  10 shadow patches 0, 0.05, 0.1, 0.2, 0.5, 1, 2, 5, 10, 20 nits on a 0-nit strip
Usage: make_still.py bright|dim OUT.mp4 [SEC]"""
import subprocess
import sys

import numpy as np
import imageio_ffmpeg

M1, M2 = 2610 / 16384, 2523 / 4096 * 128
C1, C2, C3 = 3424 / 4096, 2413 / 4096 * 32, 2392 / 4096 * 32
SETS = {
    "bright": dict(bg=5.0, hi=[100, 200, 400, 600, 800, 1000, 1500, 2000, 3000, 4000], ramp=4000),
    "dim": dict(bg=5.0, hi=[50, 100, 150, 200, 250, 300, 400, 450, 500, 600], ramp=600),
}
LO = [0, 0.05, 0.1, 0.2, 0.5, 1, 2, 5, 10, 20]
ROWS = {"hi": (0.08, 0.30), "ramp": (0.38, 0.58), "lo": (0.66, 0.88)}


def pq(lum):
    y = np.power(np.clip(np.asarray(lum, dtype=np.float64) / 10000, 0, 1), M1)
    return np.power((C1 + C2 * y) / (1 + C3 * y), M2)


def frame(kind, w=1920, h=1080):
    s = SETS[kind]
    lum = np.full((h, w), s["bg"])
    code = pq(lum)

    def patches(row, vals):
        y0, y1 = int(ROWS[row][0] * h), int(ROWS[row][1] * h)
        cw = w // len(vals)
        for i, v in enumerate(vals):
            code[y0:y1, i * cw + cw // 8:(i + 1) * cw - cw // 8] = pq(v)
        return y0, y1

    patches("hi", s["hi"])
    y0, y1 = int(ROWS["ramp"][0] * h), int(ROWS["ramp"][1] * h)
    code[y0:y1, :] = np.tile(np.linspace(0, pq(s["ramp"]), w), (y1 - y0, 1))
    y0, y1 = int(ROWS["lo"][0] * h), int(ROWS["lo"][1] * h)
    code[y0 - h // 50:y1 + h // 50, :] = 0.0
    patches("lo", LO)
    return np.round(64 + 876 * code).astype("<u2")


def main(kind, out, sec=300, fps=24):
    w, h = 1920, 1080
    ff = imageio_ffmpeg.get_ffmpeg_exe()
    x265 = ("colorprim=bt2020:transfer=smpte2084:colormatrix=bt2020nc:range=limited:hdr10=1:repeat-headers=1:"
            "master-display=G(13250,34500)B(7500,3000)R(34000,16000)WP(15635,16450)L(40000000,50):max-cll=4000,400")
    cmd = [ff, "-v", "error", "-y", "-f", "rawvideo", "-pix_fmt", "yuv420p10le", "-s", "%dx%d" % (w, h), "-r", str(fps),
           "-i", "-", "-an", "-c:v", "libx265", "-preset", "ultrafast", "-crf", "12", "-pix_fmt", "yuv420p10le",
           "-x265-params", x265, "-color_primaries", "bt2020", "-color_trc", "smpte2084", "-colorspace", "bt2020nc",
           "-color_range", "tv", "-tag:v", "hvc1", out]
    p = subprocess.Popen(cmd, stdin=subprocess.PIPE)
    y = frame(kind, w, h).tobytes()
    uv = np.full((h // 2) * (w // 2) * 2, 512, dtype="<u2").tobytes()
    for _ in range(int(sec) * fps):
        p.stdin.write(y + uv)
    p.stdin.close()
    sys.exit(p.wait())


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2], *(int(a) for a in sys.argv[3:]))
