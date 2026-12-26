#!/usr/bin/env python3
"""capab.py OUTDIR KIND W H LABEL=FILE.yuv422 [...]: numbers for the Lumen HDR still from the stock vendor capture
(/vendor/bin/Cap -p 0 = E_MI_CAP_DISP_PATH_SRC_OUTPUT(OP2), the video plane after the whole PQ incl. HDR TMO).
Raw is packed 8-bit 4:2:2; the luma byte lane is found from the data (chroma of the grey pattern sits near 128).
Prints per label: background Y, the 10 highlight patches, the 10 shadow patches, the ramp (where it reaches the
top level, and 13 samples). Writes Y as PNG per label, a stacked sheet and capab_KIND.json."""
import json
import os
import sys

import numpy as np
from PIL import Image

SETS = {"bright": [100, 200, 400, 600, 800, 1000, 1500, 2000, 3000, 4000],
        "dim": [50, 100, 150, 200, 250, 300, 400, 450, 500, 600]}
LO = [0, 0.05, 0.1, 0.2, 0.5, 1, 2, 5, 10, 20]
ROWS = {"hi": (0.08, 0.30), "ramp": (0.38, 0.58), "lo": (0.66, 0.88)}


def luma(path, w, h):
    d = np.fromfile(path, dtype=np.uint8)[: w * h * 2].reshape(h, w * 2)
    a, b = d[:, 0::2].astype(float), d[:, 1::2].astype(float)
    # chroma lane: closest to 128 on the neutral pattern
    lane = a if abs(b.mean() - 128) < abs(a.mean() - 128) and b.std() < a.std() else b
    other = "even" if lane is a else "odd"
    return lane, other


def main(out, kind, w, h, *items):
    w, h = int(w), int(h)
    res, ims = {}, []
    for it in items:
        lab, f = it.split("=", 1)
        y, lane = luma(f, w, h)
        r = {"lane": lane, "hi": [], "lo": []}
        for row, vals in (("hi", SETS[kind]), ("lo", LO)):
            v0, v1 = ROWS[row]
            y0, y1 = int((v0 + 0.25 * (v1 - v0)) * h), int((v1 - 0.25 * (v1 - v0)) * h)
            for i, nits in enumerate(vals):
                x0, x1 = int((i + 0.3) / 10 * w), int((i + 0.7) / 10 * w)
                p = y[y0:y1, x0:x1]
                r[row].append({"nits": nits, "y": round(float(p.mean()), 2), "sd": round(float(p.std()), 2)})
        v0, v1 = ROWS["ramp"]
        prof = y[int((v0 + 0.3 * (v1 - v0)) * h):int((v1 - 0.3 * (v1 - v0)) * h), :].mean(axis=0)
        top = prof.max()
        r["ramp_top"] = round(float(top), 1)
        r["ramp_top_at"] = round(float(np.argmax(prof >= top - 0.5)) / w, 3)
        r["ramp"] = [round(float(prof[min(int(u * w), w - 1)]), 1) for u in np.linspace(0, 1, 13)]
        r["bg"] = round(float(y[int(0.33 * h):int(0.36 * h), int(0.05 * w):int(0.95 * w)].mean()), 2)
        res[lab] = r
        img = Image.fromarray(np.clip(y, 0, 255).astype(np.uint8))
        img.save(os.path.join(out, "cap_%s_%s.png" % (kind, lab)))
        ims.append(img)
    sheet = Image.new("L", (w, h * len(ims)))
    for i, im in enumerate(ims):
        sheet.paste(im, (0, i * h))
    sheet.save(os.path.join(out, "cap_%s_sheet.png" % kind))
    json.dump(res, open(os.path.join(out, "capab_%s.json" % kind), "w"), indent=1)
    print("label        bg  hi: " + " ".join("%6s" % v for v in SETS[kind]))
    for lab, r in res.items():
        print("%-10s %5.1f      " % (lab, r["bg"]) + " ".join("%6.1f" % p["y"] for p in r["hi"]))
    print("label           lo: " + " ".join("%6s" % v for v in LO))
    for lab, r in res.items():
        print("%-10s            " % lab + " ".join("%6.1f" % p["y"] for p in r["lo"]))
    for lab, r in res.items():
        print("%-10s ramp top %5.1f at %.3f | %s" % (lab, r["ramp_top"], r["ramp_top_at"], " ".join("%5.1f" % v for v in r["ramp"])))


if __name__ == "__main__":
    main(*sys.argv[1:])
