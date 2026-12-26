#!/usr/bin/env python3
"""stockfit.py STOCK.yuv422 PROBE.yuv422 PROBE_CURVE.txt OUT.txt [W H RAMP_NITS]
Measured stock TMO for the stock-curve unit test. The still's ramp (make_still.py) runs linearly in PQ code from 0 to
pq(RAMP_NITS) across the width. PROBE is the capture with a known 256-point LUT (PROBE_CURVE, flags PQ in / gamma out)
written through customer mode: it gives the output encoding F (LUT out code -> captured Y). STOCK gives Y(input code)
of the stock TMO; out(code) = F^-1(Y_stock(code)) is the LUT that should reproduce stock. Codes past the ramp end keep
the last value. Prints the curve and how well the probe fit is determined."""
import sys

import numpy as np

M1, M2 = 2610 / 16384, 2523 / 4096 * 128
C1, C2, C3 = 3424 / 4096, 2413 / 4096 * 32, 2392 / 4096 * 32


def pq(lum):
    y = np.power(np.clip(np.asarray(lum, dtype=np.float64) / 10000, 0, 1), M1)
    return np.power((C1 + C2 * y) / (1 + C3 * y), M2)


def ramp(path, w, h):
    d = np.fromfile(path, dtype=np.uint8)[: w * h * 2].reshape(h, w * 2)[:, 0::2].astype(float)
    return d[int(0.44 * h):int(0.52 * h), :].mean(axis=0)


def main(stock, probe, curve, out, w=960, h=540, rnits=4000):
    w, h, rnits = int(w), int(h), float(rnits)
    xs = (np.arange(w) + 0.5) / w
    code = xs * pq(rnits) * 1023                      # full-range 10-bit PQ code at each column
    lut = np.array([float(v) for v in open(curve).read().split()])
    lin = np.arange(256) * 4.0
    probe_out = np.interp(code, lin, lut)             # LUT out code the probe applied at each column
    yp, ys = ramp(probe, w, h), ramp(stock, w, h)
    # F: out code -> Y, monotone, from the probe (drop the clipped top)
    m = yp < 254.5
    o, y = probe_out[m], np.maximum.accumulate(yp[m])
    print("probe fit: out code %.0f..%.0f -> Y %.1f..%.1f (%d columns)" % (o.min(), o.max(), y.min(), y.max(), m.sum()))
    # inverse: Y -> out code; stock Y above the probe range maps past it by the gamma 2.2 slope
    order = np.argsort(y, kind="stable")
    yo, oo = y[order], o[order]
    yo, idx = np.unique(yo, return_index=True)
    oo = oo[idx]

    def finv(v):
        if v <= yo[-1]:
            return float(np.interp(v, yo, oo))
        return float(min(1023.0, oo[-1] * (v / yo[-1]) ** 2.2 if yo[-1] > 0 else 1023.0))

    stock_out = np.array([finv(v) for v in ys])
    res = []
    for i in range(256):
        c = i * 4.0
        v = np.interp(c, code, stock_out) if c <= code[-1] else stock_out[-1]
        res.append(int(round(min(1023, max(0, v)))))
    res = list(np.maximum.accumulate(res))
    open(out, "w").write(" ".join(str(v) for v in res) + "\n")
    print("stock fit:", " ".join("%d:%d" % (i * 4, res[i]) for i in range(0, 256, 16)), "1020:%d" % res[255])


if __name__ == "__main__":
    main(*sys.argv[1:])
