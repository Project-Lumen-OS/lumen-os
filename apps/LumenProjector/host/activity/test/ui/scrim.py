#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Scrim profile of a screencap over a flat background: luminance along one row below the menu card, the biggest jump
between neighbouring columns (a hard edge shows as a jump), where the darkening ends. scrim.py PNG [ROW_FRACTION]"""
import sys
from PIL import Image

im = Image.open(sys.argv[1]).convert("L")
w, h = im.size
y = int(h * float(sys.argv[2] if len(sys.argv) > 2 else 0.97))
row = [sum(im.getpixel((x, yy)) for yy in range(y - 2, y + 3)) / 5.0 for x in range(w)]
bg = row[-1]
jumps = sorted(((abs(row[x + 1] - row[x]), x) for x in range(w - 1)), reverse=True)[:3]
end = next((x for x in range(w) if abs(row[x] - bg) < 1.0), w)
print("size=%dx%d row=%d bg=%.1f left=%.1f end=%d (%.1f%%) maxjump=%.1f@%d (%.1f%%)" % (
    w, h, y, bg, row[0], end, 100.0 * end / w, jumps[0][0], jumps[0][1], 100.0 * jumps[0][1] / w))
print("samples " + " ".join("%d%%:%.0f" % (p, row[min(w - 1, w * p // 100)]) for p in range(0, 101, 5)))
