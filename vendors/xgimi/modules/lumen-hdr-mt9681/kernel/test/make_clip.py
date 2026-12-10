#!/usr/bin/env python3
"""Synthetic HDR10 test clip for the Lumen HDR live test (our own pattern, no third-party content, no audio).
Neutral grey scenes in PQ (BT.2020, limited range 10-bit), 4 s each, scene peaks 150/2000/600/4000/150/1000/ramp/150 nits,
each with a moving disc at the scene peak, a mid-grey background and a 0..peak ramp strip at the bottom."""
import subprocess
import sys

import numpy as np
import imageio_ffmpeg

M1, M2 = 2610 / 16384, 2523 / 4096 * 128
C1, C2, C3 = 3424 / 4096, 2413 / 4096 * 32, 2392 / 4096 * 32


def pq(l):
    y = np.power(np.clip(np.asarray(l, dtype=np.float64) / 10000, 0, 1), M1)
    return np.power((C1 + C2 * y) / (1 + C3 * y), M2)


def main(out, w=1920, h=1080, fps=24, sec=4):
    scenes = [150, 2000, 600, 4000, 150, 1000, -4000, 150]
    ff = imageio_ffmpeg.get_ffmpeg_exe()
    x265 = ("colorprim=bt2020:transfer=smpte2084:colormatrix=bt2020nc:range=limited:hdr10=1:repeat-headers=1:"
            "master-display=G(13250,34500)B(7500,3000)R(34000,16000)WP(15635,16450)L(40000000,50):max-cll=4000,400")
    cmd = [ff, "-v", "error", "-y", "-f", "rawvideo", "-pix_fmt", "yuv420p10le", "-s", "%dx%d" % (w, h), "-r", str(fps),
           "-i", "-", "-an", "-c:v", "libx265", "-preset", "fast", "-crf", "16", "-pix_fmt", "yuv420p10le",
           "-x265-params", x265, "-color_primaries", "bt2020", "-color_trc", "smpte2084", "-colorspace", "bt2020nc",
           "-color_range", "tv", "-tag:v", "hvc1", out]
    p = subprocess.Popen(cmd, stdin=subprocess.PIPE)
    yy, xx = np.mgrid[0:h, 0:w]
    uv = np.full((h // 2) * (w // 2) * 2, 512, dtype="<u2").tobytes()
    for s, peak in enumerate(scenes):
        for f in range(fps * sec):
            t = f / (fps * sec)
            if peak < 0:  # full-width ramp scene 0..4000 nits
                lum = np.tile(np.linspace(0, -peak, w), (h, 1))
            else:
                lum = np.full((h, w), 20.0 if peak <= 200 else 60.0)
                lum += 30.0 * (yy / h)  # soft vertical gradient
                cx, cy, r = int(w * (0.2 + 0.6 * t)), h // 2, h // 6
                disc = (xx - cx) ** 2 + (yy - cy) ** 2 < r * r
                lum[disc] = peak
                halo = ((xx - cx) ** 2 + (yy - cy) ** 2 < (1.6 * r) ** 2) & ~disc
                lum[halo] = peak * 0.4
                lum[h - h // 10:, :] = np.tile(np.linspace(0, peak, w), (h // 10, 1))
            y10 = np.round(64 + 876 * pq(lum)).astype("<u2")
            p.stdin.write(y10.tobytes() + uv)
    p.stdin.close()
    sys.exit(p.wait())


if __name__ == "__main__":
    main(sys.argv[1])
