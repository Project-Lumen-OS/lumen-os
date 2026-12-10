#!/usr/bin/env python3
"""Host tests of the Lumen HDR engine (the exact C file the module builds) against an independent
float reference (BT.2390 EETF, PQ, gamma 2.2) and against real HDR10 frames.

usage: host_test.py LH_HOST_BIN CLIP HDR_INI OUTDIR [fps]
Needs numpy + imageio_ffmpeg (LH_PY of run_host.sh). Exit 0 only if every check passes."""
import json
import math
import os
import subprocess
import sys

import numpy as np
import imageio_ffmpeg

M1, M2 = 2610 / 16384, 2523 / 4096 * 128
C1, C2, C3 = 3424 / 4096, 2413 / 4096 * 32, 2392 / 4096 * 32
BINS = 32


def pq_to_nits(e):
    ep = np.power(np.clip(np.asarray(e, dtype=np.float64), 0, 1), 1 / M2)
    return 10000 * np.power(np.maximum(ep - C1, 0) / (C2 - C3 * ep), 1 / M1)


def nits_to_pq(l):
    y = np.power(np.clip(np.asarray(l, dtype=np.float64) / 10000, 0, 1), M1)
    return np.power((C1 + C2 * y) / (1 + C3 * y), M2)


def ref_curve(src_nits, target, panel):
    """float BT.2390 (black 0) on the 256 input codes, encoded gamma 2.2 relative to panel"""
    e_in = np.arange(256) * 4 / 1023.0
    tp, sp = float(nits_to_pq(target)), float(nits_to_pq(src_nits))
    if sp <= tp:
        e4 = np.minimum(e_in, tp)
    else:
        e1 = e_in / sp
        ml = tp / sp
        ks = max(1.5 * ml - 0.5, 0.0)
        t = np.clip((e1 - ks) / (1 - ks), 0, 1)
        p = (2 * t ** 3 - 3 * t ** 2 + 1) * ks + (t ** 3 - 2 * t ** 2 + t) * (1 - ks) + (-2 * t ** 3 + 3 * t ** 2) * ml
        e2 = np.where(e1 >= 1, ml, np.where(e1 < ks, e1, p))
        e4 = e2 * sp
    lin = np.clip(pq_to_nits(e4) / panel, 0, 1)
    return np.round(1023 * lin ** (1 / 2.2)).astype(int)


class RefEngine:
    def __init__(self, budget_ppm=1000, rise=350, fall=2500, cut=600, lo=400, hi=4000):
        self.b, self.rise, self.fall, self.cut = budget_ppm, rise, fall, cut
        self.lo, self.hi = float(nits_to_pq(lo)), float(nits_to_pq(hi))
        self.prev, self.sm = None, None

    def step(self, h, dt):
        h = np.asarray(h, dtype=np.float64)
        tot = h.sum()
        thr = tot * self.b / 1e6
        acc, peak = 0.0, 0.0
        for i in range(len(h) - 1, -1, -1):
            if h[i] and acc + h[i] > thr:
                peak = (i + 1 - (thr - acc) / h[i]) / len(h)
                break
            acc += h[i]
        peak = min(max(peak, self.lo), self.hi)
        norm = np.floor(h * 1000 / tot)
        cut = False
        if self.prev is None:
            self.sm = peak
        else:
            l1 = np.abs(norm - self.prev).sum()
            if l1 >= self.cut:
                cut, self.sm = True, peak
            else:
                a = dt / ((self.rise if peak > self.sm else self.fall) + dt)
                self.sm += (peak - self.sm) * a
        self.prev = norm
        return peak, self.sm, cut


def read_stock(ini):
    import re
    t = open(ini).read().split("[tmo_curve]")[1]
    inp = [int(x) for x in re.findall(r"\b\d+\b", t[t.index("input_PQ_10bits"):t.index("output_TMO_nits")])]
    out = [int(x, 16) for x in re.findall(r"0x[0-9a-fA-F]+", t[t.index("output_TMO_nits"):])]
    return np.array(inp[:256]), np.array(out[:256])


def frames_y(clip, w=192, h=108):
    """PQ-coded BT.2020 luma Y' (0..1) per pixel, full range."""
    ff = imageio_ffmpeg.get_ffmpeg_exe()
    vf = "scale=%d:%d:in_color_matrix=bt2020:in_range=tv:out_range=pc,format=rgb48le" % (w, h)
    raw = subprocess.run([ff, "-v", "error", "-i", clip, "-vf", vf, "-f", "rawvideo", "-"], check=True,
                         stdout=subprocess.PIPE).stdout
    rgb = np.frombuffer(raw, dtype="<u2").reshape(-1, h, w, 3).astype(np.float64) / 65535.0
    return rgb


def boost_master(pq_rgb):
    """SYNTHETIC bright master (same re-grade as the feasibility proto): highlights to 1000-4000 nits."""
    l = pq_to_nits(pq_rgb)
    m = l.max(-1, keepdims=True)
    k = 1 + 15 * np.clip((m - 120) / 180, 0, 1) ** 2
    return nits_to_pq(np.minimum(l * k, 4000.0))


def luma_hist(rgb):
    y = 0.2627 * rgb[..., 0] + 0.6780 * rgb[..., 1] + 0.0593 * rgb[..., 2]
    codes = np.clip(np.round(y * 1023), 0, 1023).astype(int)
    return np.bincount(codes.ravel() * BINS // 1024, minlength=BINS), y


def apply_curve_luma(y, out_codes, panel):
    """apply a 256-point curve to PQ luma (as a global 1D TMO would), return output nits"""
    x = np.arange(256) * 4 / 1023.0
    code = np.interp(y, x, out_codes)
    return panel * (code / 1023.0) ** 2.2, code


def main():
    host, clip, ini, out = sys.argv[1:5]
    fps = float(sys.argv[5]) if len(sys.argv) > 5 else 24.0
    os.makedirs(out, exist_ok=True)
    rep, fails = {"checks": []}, []

    def chk(name, ok, **detail):
        rep["checks"].append(dict(check=name, ok=bool(ok), **detail))
        if not ok:
            fails.append(name)

    def c_curve(src, tgt, panel=3405):
        o = subprocess.run([host, "curve", str(int(src)), str(int(tgt)), str(panel)], check=True,
                           capture_output=True, text=True).stdout
        return np.array([int(x) for x in o.split()])

    # 1. static curve vs float reference, sweep
    worst = 0
    for tgt in (2000, 3405, 5000):
        for src in (300, 400, 600, 1000, 1500, 2000, 4000, 10000):
            c = c_curve(src, tgt)
            r = ref_curve(src, tgt / 10, 340.5)
            d = int(np.abs(c - r).max())
            worst = max(worst, d)
            if np.any(np.diff(c) < 0):
                chk("monotonic src=%d tgt=%d" % (src, tgt), False)
    chk("C curve equals float BT.2390 within 1 code (24 curves)", worst <= 1, max_code_diff=worst)

    # 2. identity below the knee: source peak under the screen -> 1:1 up to the target
    c = c_curve(300, 3405)
    xin = pq_to_nits(np.arange(256) * 4 / 1023.0)
    ident = np.round(1023 * np.clip(np.minimum(xin, 340.5) / 340.5, 0, 1) ** (1 / 2.2))
    chk("identity when scene peak <= screen", int(np.abs(c - ident).max()) <= 1, max_code_diff=int(np.abs(c - ident).max()))

    # 3. stock HDR.ini curve vs our static 1000-nit curve
    inp, stock = read_stock(ini)
    chk("stock input points are 0,4,..1020", list(inp) == list(range(0, 1021, 4)))
    ours = c_curve(1000, 3405)
    d = ours - stock
    rep["stock_vs_static1000"] = {"max_abs": int(np.abs(d).max()), "at_idx": int(np.abs(d).argmax()),
                                  "stock_brighter_codes": int((-d).max()), "ours_brighter_codes": int(d.max()),
                                  "above_idx_160_max_abs": int(np.abs(d[160:]).max())}
    chk("our static 1000-nit curve within 12 codes of the stock HDR.ini curve", np.abs(d).max() <= 12,
        **rep["stock_vs_static1000"])

    # 4. real frames: engine vs float reference
    rgb_all = frames_y(clip)
    rep["frames"] = len(rgb_all)
    dt = int(round(1000 / fps))
    for label, frames in (("clip", rgb_all), ("bright_master_synthetic", boost_master(rgb_all))):
        hists, ys = [], []
        for fr in frames:
            hh, y = luma_hist(fr)
            hists.append(hh)
            ys.append(y)
        inp_txt = "".join("%d %d %s\n" % (dt, BINS, " ".join(str(int(v)) for v in hh)) for hh in hists)
        o = subprocess.run([host, "run", "3405", "100", "1000"], input=inp_txt, check=True, capture_output=True,
                           text=True).stdout.strip().split("\n")
        rows = [[int(v) for v in line.split()] for line in o]
        ref = RefEngine()
        dpk, dsm, cuts_c, cuts_r = 0.0, 0.0, 0, 0
        for hh, row in zip(hists, rows):
            rp, rs, rc = ref.step(hh, dt)
            dpk = max(dpk, abs(float(nits_to_pq(row[0])) - rp))
            dsm = max(dsm, abs(float(nits_to_pq(row[1])) - rs))
            cuts_c += row[3]
            cuts_r += rc
        chk("%s: raw scene peak equals reference within 0.005 PQ" % label, dpk <= 0.005, max_pq_diff=round(dpk, 5))
        chk("%s: smoothed peak equals reference within 0.005 PQ" % label, dsm <= 0.005, max_pq_diff=round(dsm, 5))
        chk("%s: scene cuts equal reference" % label, abs(cuts_c - cuts_r) <= 1, cuts_c=cuts_c, cuts_ref=cuts_r)
        chk("%s: every per-frame curve monotonic" % label, all(np.all(np.diff(r[5:]) >= 0) for r in rows))
        # picture metrics on 8 frames spread over the clip: stock static vs Lumen dynamic, curve on luma
        sel = np.linspace(0, len(frames) - 1, 8).astype(int)
        tab = []
        for i in sel:
            y = ys[i].ravel()
            src_n = pq_to_nits(y)
            res = {"frame": int(i), "src_peak_p999_nits": round(float(np.percentile(src_n, 99.9)), 1),
                   "engine_peak_nits": rows[i][2]}
            for name, cur in (("stock", stock), ("lumen", np.array(rows[i][5:]))):
                nits, code = apply_curve_luma(y, cur, 340.5)
                top = y >= np.percentile(y, 98)
                res[name] = {"clipped_pct": round(100 * float(np.mean(code >= 1022.5)), 2),
                             "mean_nits": round(float(nits.mean()), 1),
                             "highlight_detail_x1000": round(1000 * float(np.std(code[top] / 1023.0)), 2)}
            tab.append(res)
        rep[label] = {"series_peak_nits_min": min(r[2] for r in rows), "series_peak_nits_max": max(r[2] for r in rows),
                      "cuts": cuts_c, "frames": tab}
        with open(os.path.join(out, "series_%s.csv" % label), "w") as f:
            f.write("n,raw_nits,smooth_nits,src_nits,cut,apl_nits\n")
            for n, r in enumerate(rows):
                f.write("%d,%d,%d,%d,%d,%d\n" % (n, *r[:5]))
    # 5. pixel budget sweep on the synthetic bright master (picks the module default)
    frames = boost_master(rgb_all)
    hy = [luma_hist(fr) for fr in frames]
    inp_txt = "".join("%d %d %s\n" % (dt, BINS, " ".join(str(int(v)) for v in hh)) for hh, _ in hy)
    sel = np.linspace(0, len(frames) - 1, 24).astype(int)
    sweep = {}
    for budget in (30, 100, 300, 1000):
        o = subprocess.run([host, "run", "3405", "100", str(budget)], input=inp_txt, check=True, capture_output=True,
                           text=True).stdout.strip().split("\n")
        rows = [[int(v) for v in line.split()] for line in o]
        cl, det, mean = [], [], []
        for i in sel:
            y = hy[i][1].ravel()
            nits, code = apply_curve_luma(y, np.array(rows[i][5:]), 340.5)
            top = y >= np.percentile(y, 98)
            cl.append(100 * float(np.mean(code >= 1022.5)))
            det.append(1000 * float(np.std(code[top] / 1023.0)))
            mean.append(float(nits.mean()))
        sweep[budget] = {"clipped_pct": round(float(np.mean(cl)), 3), "highlight_detail_x1000": round(float(np.mean(det)), 2),
                         "mean_nits": round(float(np.mean(mean)), 1)}
    st = {"clipped_pct": [], "highlight_detail_x1000": [], "mean_nits": []}
    for i in sel:
        y = hy[i][1].ravel()
        nits, code = apply_curve_luma(y, stock, 340.5)
        top = y >= np.percentile(y, 98)
        st["clipped_pct"].append(100 * float(np.mean(code >= 1022.5)))
        st["highlight_detail_x1000"].append(1000 * float(np.std(code[top] / 1023.0)))
        st["mean_nits"].append(float(nits.mean()))
    sweep["stock"] = {k: round(float(np.mean(v)), 3) for k, v in st.items()}
    rep["budget_sweep_bright_24_frames"] = sweep
    print("budget sweep (bright master, 24 frames):", json.dumps(sweep))
    rep["ok"] = not fails
    json.dump(rep, open(os.path.join(out, "host_report.json"), "w"), indent=1)
    for c in rep["checks"]:
        print("%-72s %s" % (c["check"], "OK" if c["ok"] else "FAIL %s" % c))
    print("HOST_TESTS", "GREEN" if not fails else "RED %s" % fails)
    return 0 if not fails else 1


if __name__ == "__main__":
    sys.exit(main())
