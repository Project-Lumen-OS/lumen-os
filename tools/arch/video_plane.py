#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""video_plane.py: the guard that keeps decoded and HDMI video on its own hardware plane while a Lumen window is up.

2026-11-30: when the video is 10-bit, no Lumen OSD or overlay may lower its precision, on any path, on every
family. On every XGIMI family (MStar/MTK HWC) the video goes to the video plane at 10 bits: Device(MM) for MediaCodec
(the app's buffer is a 4 KiB handle, the frame stays in the decoder's memory) and SIDEBAND for HDMI. Every Lumen
window is drawn by the GPU into the one RGBA_8888 UI plane (GOP) and blended over the video in the display mixer, so a
window costs the video nothing outside its own area. Measured on the X50 with a 10-bit HDR10 ramp: the post-PQ video
captures (OP2, VOP2) are bit-identical with the signal card, the signal sheet, the sensor card, the quick menu, the
light bar and the volume panel on screen, and the video layer stays Device(MM). Only a window property that makes
SurfaceFlinger read or recolour the layers below it would pull the video off its plane into the 8-bit GPU path; this
guard keeps those out.

Scope: every folder whose code or resources reach a Lumen APK or a window theme (ROOTS): apps/ (the projector app's
core, the shared modules, the stand-alone apps), vendors/ (the HAL family adapters, vendors/<v>/apps such as the XGIMI
eye guard, vendors/<v>/modules) and devices/ (a model's overlays, manifests and probes). Java, Kotlin and XML, test
folders excluded, comments ignored.

Rules:
  1. one factory: `new WindowManager.LayoutParams(` only in FACTORY (lumen-ui Overlays: passive, panel, system).
  2. the factory gives translucent windows only, and no code changes a window format afterwards
     (`.format = PixelFormat.X`, `setFormat(PixelFormat.X)`).
  3. no blur behind: FLAG_BLUR_BEHIND, setBlurBehindRadius, setBackgroundBlurRadius, windowBlurBehindEnabled,
     windowBlurBehindRadius, windowBackgroundBlurRadius.
  4. no dim behind: FLAG_DIM_BEHIND, setDimAmount, android:backgroundDimEnabled true.
  5. no wide colour or HDR window colour mode: getWindow().setColorMode(...), COLOR_MODE_WIDE_COLOR_GAMUT / HDR,
     android:colorMode wideColorGamut / hdr.
  6. the display colour matrix (Android colour correction, colour inversion) is written only by the files in
     COLOUR_MATRIX_OK: the user's own accessibility choice, as on stock (it moves the video to the GPU while it is on).
  7. the base system's own windows over the video: the TvSystemUI volume panel sends a blur region on every frame
     (VolumeDialogImpl sets its radius whether or not cross-window blur is on), and SurfaceFlinger then composes every
     layer under it on the GPU (Output::findLayerRequestingBackgroundComposition; it takes blur regions even when it
     cannot blur). An app's video left the video plane while the panel was up and the picture blinked on each volume
     key (a user report, Z9X HB: VK, YouTube). The Lumen SystemUI overlay (BASE_BLUR_OFF, in every image) turns that
     switch off, and no resource in the scanned folders turns it on again.

  video_plane.py [--root GSI] check     exit 0 green, 1 red (one line per hit: file:line rule text), 2 usage
"""
import argparse
import os
import re
import sys

ROOTS = ("apps", "vendors", "devices")
FACTORY = "apps/core/lumen-ui/src/org/lumen/ui/theme/Overlays.java"
COLOUR_MATRIX_OK = {"apps/core/lumen-system/src/org/lumen/system/ColourVision.java"}
# rule 7: the overlay file and the base switches it must turn off (bool resource names)
BASE_BLUR_OFF = ("apps/overlays/systemui/res/values/config.xml", ("config_volumeDialogUseBackgroundBlur",))
EXT = (".java", ".kt", ".xml")
SKIP_DIRS = {"test", "tests", "build", "out", ".git"}

CODE_RULES = [
    (1, re.compile(r"\bnew\s+(?:android\.view\.)?WindowManager\.LayoutParams\s*\("),
     "window parameters outside the one factory (use lumen-ui Overlays)"),
    (2, re.compile(r"\.format\s*=\s*PixelFormat\.|\bsetFormat\s*\(\s*PixelFormat\."),
     "a window format set outside the factory"),
    (3, re.compile(r"\bFLAG_BLUR_BEHIND\b|\bsetBlurBehindRadius\s*\(|\bsetBackgroundBlurRadius\s*\("),
     "blur behind a window (SurfaceFlinger would read the video)"),
    (4, re.compile(r"\bFLAG_DIM_BEHIND\b|\bsetDimAmount\s*\("),
     "dim behind a window"),
    (5, re.compile(r"\bgetWindow\(\)\s*\.\s*setColorMode\s*\(|\bCOLOR_MODE_(?:WIDE_COLOR_GAMUT|HDR)\b"),
     "a wide colour or HDR window colour mode"),
    (6, re.compile(r"accessibility_display_daltonizer|accessibility_display_inversion_enabled"),
     "the display colour matrix written outside ColourVision"),
]
XML_RULES = [
    (3, re.compile(r"windowBlurBehindEnabled\"?>\s*true|windowBlurBehindEnabled=\"true\"|windowBlurBehindRadius|"
                   r"windowBackgroundBlurRadius"), "blur behind a window (SurfaceFlinger would read the video)"),
    (4, re.compile(r"backgroundDimEnabled\"\s*>\s*true|backgroundDimEnabled=\"true\""), "dim behind a window"),
    (5, re.compile(r"colorMode\s*=\s*\"(?:wideColorGamut|hdr)\"|colorMode\"\s*>\s*(?:wideColorGamut|hdr)"),
     "a wide colour or HDR window colour mode"),
    (7, re.compile(r"name=\"(?:%s)\"\s*>\s*true" % "|".join(BASE_BLUR_OFF[1])),
     "a base window blur switched on (SurfaceFlinger composes the video under it on the GPU)"),
]
FACTORY_FORMAT = re.compile(r"PixelFormat\.([A-Z0-9_]+)")
JAVA_COMMENT = re.compile(r"/\*.*?\*/|//[^\n]*", re.S)
XML_COMMENT = re.compile(r"<!--.*?-->", re.S)


def blank(m):
    """keeps the line count of a removed comment, so a hit still names its line"""
    return "\n" * m.group(0).count("\n")


def files(root):
    for top in ROOTS:
        for d, subs, names in os.walk(os.path.join(root, top)):
            subs[:] = sorted(s for s in subs if s not in SKIP_DIRS)
            for n in sorted(names):
                if n.endswith(EXT):
                    p = os.path.join(d, n)
                    yield os.path.relpath(p, root).replace(os.sep, "/"), p


def hits(rel, text):
    out = []
    xml = rel.endswith(".xml")
    body = (XML_COMMENT if xml else JAVA_COMMENT).sub(blank, text)
    for num, rx, what in (XML_RULES if xml else CODE_RULES):
        if num in (1, 2) and rel == FACTORY:
            continue
        if num == 6 and rel in COLOUR_MATRIX_OK:
            continue
        for m in rx.finditer(body):
            out.append((rel, body.count("\n", 0, m.start()) + 1, num, what))
    if rel == FACTORY:
        for m in FACTORY_FORMAT.finditer(body):
            if m.group(1) not in ("TRANSLUCENT", "TRANSPARENT"):
                out.append((rel, body.count("\n", 0, m.start()) + 1, 2,
                            "the factory gives a window format other than translucent: " + m.group(1)))
    return out


def base_blur_off(root):
    """rule 7: every base blur switch of BASE_BLUR_OFF set false in the overlay file (comments ignored)"""
    rel, names = BASE_BLUR_OFF
    try:
        with open(os.path.join(root, rel), encoding="utf-8", errors="replace") as f:
            body = XML_COMMENT.sub(blank, f.read())
    except OSError:
        return [(rel, 1, 7, "missing: the base volume panel's blur stays on (the video blinks under it)")]
    return [(rel, 1, 7, "%s is not set false: the base window blurs over the video" % n) for n in names
            if not re.search(r"<bool\s+name=\"%s\"\s*>\s*false\s*</bool>" % n, body)]


def check(root):
    if not os.path.isfile(os.path.join(root, FACTORY)):
        print("red: %s is missing (rule 1 needs the one factory)" % FACTORY)
        return 1
    found = base_blur_off(root)
    for rel, path in files(root):
        with open(path, encoding="utf-8", errors="replace") as f:
            found += hits(rel, f.read())
    for rel, line, num, what in found:
        print("%s:%d rule %d: %s" % (rel, line, num, what))
    print("video_plane: %s (%d hits)" % ("red" if found else "green", len(found)))
    return 1 if found else 0


def main(argv):
    ap = argparse.ArgumentParser(description=(__doc__ or "").split("\n")[0])
    ap.add_argument("--root", default=os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..")))
    ap.add_argument("cmd", choices=["check"])
    a = ap.parse_args(argv)
    return check(a.root)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
