#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""video_plane_test.py: the guard that keeps video on its own plane under Lumen windows (tools/arch/video_plane.py).
Host only, no build, a scratch tree under TMPDIR.

  python3 -B tools/arch/test/video_plane_test.py

A. the guard is green on this tree, and every folder it scans (video_plane.ROOTS) exists here.
B. a scratch tree with the real factory (lumen-ui Overlays) and the real ColourVision is green; each mutant below turns
   it red with its rule number (a second window factory, a non-translucent factory, a format set later, blur behind in
   code and in a theme, dim behind in code and in a theme, a wide colour / HDR window, the colour matrix written
   elsewhere), while the tokens inside comments, a dim switched off, view LayoutParams and a test folder stay green.
C. the vendor layer and the model data are scanned too: a vendor app (the XGIMI eye guard), a vendor module, a HAL
   family adapter's code and theme, and a model's manifest each turn the tree red with their rule; a vendor test folder
   stays green.
D. rule 7 (a user report, the picture blinked on every volume key): the real Lumen SystemUI overlay turns the base volume
   panel's blur off; that switch back on, gone, its file gone, or the switch turned on by another resource is red.
"""
import os
import shutil
import subprocess
import sys
import tempfile

G = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", ".."))
GUARD = os.path.join(G, "tools", "arch", "video_plane.py")
FACTORY = "apps/core/lumen-ui/src/org/lumen/ui/theme/Overlays.java"
COLOUR = "apps/core/lumen-system/src/org/lumen/system/ColourVision.java"
BLUR = "apps/overlays/systemui/res/values/config.xml"
CARD = "apps/core/lumen-demo/src/org/lumen/demo/Card.java"
THEME = "apps/core/lumen-demo/res/values/themes.xml"
MANIFEST = "apps/core/lumen-demo/AndroidManifest.xml"
# C: the vendor layer and the model data (scratch files at the real folder shapes)
V_APP = "vendors/xgimi/apps/eyeguard/src/org/lumen/x50/eyeguard/Cover.java"
V_MODULE = "vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/Probe.java"
V_ADAPTER = "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/projector/Family.java"
V_THEME = "vendors/xgimi/hal/aidl-gmpf/res/values/themes.xml"
V_TEST = "vendors/xgimi/modules/lumen-hal/test/Fake.java"
D_MANIFEST = "devices/g0082/probe/AndroidManifest.xml"
bad = []


def ok(cond, what, out=""):
    print(("ok   " if cond else "FAIL ") + what)
    if not cond:
        bad.append(what)
        if out:
            print("     " + out.strip().replace("\n", "\n     "))


def guard(root):
    r = subprocess.run([sys.executable, "-B", GUARD, "--root", root, "check"], capture_output=True, text=True)
    return r.returncode, r.stdout + r.stderr


def write(root, rel, text):
    p = os.path.join(root, rel)
    os.makedirs(os.path.dirname(p), exist_ok=True)
    with open(p, "w") as f:
        f.write(text)


CARD_OK = """package org.lumen.demo;

import android.graphics.PixelFormat;
import android.view.WindowManager;
import android.widget.FrameLayout;
import org.lumen.ui.theme.Overlays;

/** A card. Not here: FLAG_DIM_BEHIND, setBlurBehindRadius(, new WindowManager.LayoutParams( (comments only). */
final class Card {
    // lp.format = PixelFormat.OPAQUE would hide the video; getWindow().setColorMode( is banned too
    WindowManager.LayoutParams lp(android.content.Context c) {
        FrameLayout.LayoutParams child = new FrameLayout.LayoutParams(10, 10);
        sound.setFormat(value, cb);
        /* FLAG_BLUR_BEHIND
           setDimAmount( */
        return Overlays.passive(c, 100, 100, WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN);
    }
}
"""
THEME_OK = """<?xml version="1.0" encoding="utf-8"?>
<resources>
    <!-- android:backgroundDimEnabled="true" and windowBlurBehindEnabled true are banned (comment only) -->
    <style name="Card">
        <item name="android:backgroundDimEnabled">false</item>
        <item name="android:windowIsTranslucent">true</item>
    </style>
</resources>
"""
MANIFEST_OK = """<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="org.lumen.demo">
    <application><activity android:name=".Card" android:exported="false" /></application>
</manifest>
"""
VENDOR_JAVA = """package org.lumen.x;

/** Vendor code: no window of its own, the shared Overlays factory draws every Lumen window. */
final class V {
    void show() {
        hal.call(1);
    }
}
"""
D_MANIFEST_OK = """<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="org.lumen.halprobe">
    <application><activity android:name=".ProbeActivity" android:exported="true" /></application>
</manifest>
"""

# (name, file, old, new, rule)
MUTANTS = [
    ("second window factory", CARD, "return Overlays.passive(c, 100, 100, WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN);",
     "return new WindowManager.LayoutParams(1, 1, 2038, 0, PixelFormat.TRANSLUCENT);", 1),
    ("opaque factory", FACTORY, "PixelFormat.TRANSLUCENT", "PixelFormat.OPAQUE", 2),
    ("dim in the factory", FACTORY, "flags | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL",
     "flags | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL | WindowManager.LayoutParams.FLAG_DIM_BEHIND", 4),
    ("format set later", CARD, "sound.setFormat(value, cb);", "x.format = PixelFormat.RGBA_8888;", 2),
    ("window setFormat", CARD, "sound.setFormat(value, cb);", "getWindow().setFormat(PixelFormat.OPAQUE);", 2),
    ("blur flag", CARD, "sound.setFormat(value, cb);", "x.flags |= WindowManager.LayoutParams.FLAG_BLUR_BEHIND;", 3),
    ("blur radius", CARD, "sound.setFormat(value, cb);", "x.setBlurBehindRadius(40);", 3),
    ("background blur", CARD, "sound.setFormat(value, cb);", "getWindow().setBackgroundBlurRadius(20);", 3),
    ("theme blur", THEME, "<item name=\"android:windowIsTranslucent\">true</item>",
     "<item name=\"android:windowBlurBehindEnabled\">true</item>", 3),
    ("theme blur radius", THEME, "<item name=\"android:windowIsTranslucent\">true</item>",
     "<item name=\"android:windowBackgroundBlurRadius\">40dp</item>", 3),
    ("dim flag", CARD, "sound.setFormat(value, cb);", "x.flags |= WindowManager.LayoutParams.FLAG_DIM_BEHIND;", 4),
    ("dim amount", CARD, "sound.setFormat(value, cb);", "getWindow().setDimAmount(0.5f);", 4),
    ("theme dim", THEME, "<item name=\"android:backgroundDimEnabled\">false</item>",
     "<item name=\"android:backgroundDimEnabled\">true</item>", 4),
    ("wide colour window", CARD, "sound.setFormat(value, cb);",
     "getWindow().setColorMode(ActivityInfo.COLOR_MODE_WIDE_COLOR_GAMUT);", 5),
    ("hdr manifest", MANIFEST, "android:exported=\"false\"", "android:exported=\"false\" android:colorMode=\"hdr\"", 5),
    ("colour matrix elsewhere", CARD, "sound.setFormat(value, cb);",
     "Settings.Secure.putInt(cr, \"accessibility_display_daltonizer_enabled\", 1);", 6),
    # C: the vendor layer and the model data
    ("vendor app dim", V_APP, "hal.call(1);", "x.flags |= WindowManager.LayoutParams.FLAG_DIM_BEHIND;", 4),
    ("vendor module window factory", V_MODULE, "hal.call(1);",
     "Object lp = new WindowManager.LayoutParams(1, 1, 2038, 0, PixelFormat.TRANSLUCENT);", 1),
    ("vendor adapter blur", V_ADAPTER, "hal.call(1);", "getWindow().setBackgroundBlurRadius(20);", 3),
    ("vendor adapter theme dim", V_THEME, "<item name=\"android:backgroundDimEnabled\">false</item>",
     "<item name=\"android:backgroundDimEnabled\">true</item>", 4),
    ("model manifest wide colour", D_MANIFEST, "android:exported=\"true\"",
     "android:exported=\"true\" android:colorMode=\"wideColorGamut\"", 5),
    # D: the base volume panel's blur (rule 7)
    ("volume panel blur back on", BLUR, ">false</bool>", ">true</bool>", 7),
    ("volume panel blur switch gone", BLUR, "<bool name=\"config_volumeDialogUseBackgroundBlur\">false</bool>", "", 7),
    ("volume panel blur on in a theme", THEME, "<item name=\"android:windowIsTranslucent\">true</item>",
     "<item name=\"android:windowIsTranslucent\">true</item>\n    </style>\n    <bool name=\"config_volumeDialogUseBackgroundBlur\">"
     "true</bool>\n    <style name=\"X\">", 7),
]


def scratch(base):
    root = tempfile.mkdtemp(prefix="video_plane_", dir=base)
    for rel in (FACTORY, COLOUR, BLUR):
        os.makedirs(os.path.dirname(os.path.join(root, rel)), exist_ok=True)
        shutil.copyfile(os.path.join(G, rel), os.path.join(root, rel))
    write(root, CARD, CARD_OK)
    write(root, THEME, THEME_OK)
    write(root, MANIFEST, MANIFEST_OK)
    for rel in (V_APP, V_MODULE, V_ADAPTER):
        write(root, rel, VENDOR_JAVA)
    write(root, V_THEME, THEME_OK)
    write(root, D_MANIFEST, D_MANIFEST_OK)
    # a test folder may build any window it likes (stubs, fakes), in apps/ and in the vendor layer
    fake = "class Fake { Object o = new WindowManager.LayoutParams(); int f = FLAG_DIM_BEHIND; }\n"
    write(root, "apps/core/lumen-demo/test/Fake.java", fake)
    write(root, V_TEST, fake)
    return root


def main():
    tmp = os.environ.get("TMPDIR") or tempfile.gettempdir()
    rc, out = guard(G)
    ok(rc == 0, "A: the guard is green on this tree", out)
    sys.path.insert(0, os.path.dirname(GUARD))
    import video_plane  # noqa: E402  # pyright: ignore[reportMissingImports]
    roots = getattr(video_plane, "ROOTS", ())
    gone = [r for r in roots if not os.path.isdir(os.path.join(G, r))]
    ok(not gone and {"apps", "vendors", "devices"} <= set(roots),
       "A: the guard scans apps/, vendors/ and devices/ and each exists (%s)" % (gone or list(roots)))

    root = scratch(tmp)
    try:
        rc, out = guard(root)
        ok(rc == 0, "B: the scratch tree (real factory, ColourVision, clean card and vendor files, comments, test "
                    "folders) is green", out)
        for name, rel, old, new, rule in MUTANTS:
            p = os.path.join(root, rel)
            with open(p) as f:
                orig = f.read()
            if old not in orig:
                ok(False, "B: mutant %s: anchor not found in %s" % (name, rel))
                continue
            with open(p, "w") as f:
                f.write(orig.replace(old, new, 1))
            rc, out = guard(root)
            part = "D" if rule == 7 else "C" if rel.startswith(("vendors/", "devices/")) else "B"
            ok(rc == 1 and ("rule %d:" % rule) in out and rel in out,
               "%s: mutant %s -> red, rule %d, %s" % (part, name, rule, rel), out)
            with open(p, "w") as f:
                f.write(orig)
        rc, out = guard(root)
        ok(rc == 0, "B: green again after the mutants", out)
        fp = os.path.join(root, FACTORY)
        os.rename(fp, fp + ".gone")
        rc, out = guard(root)
        ok(rc == 1 and "missing" in out, "B: a tree without the one factory is red", out)
        os.rename(fp + ".gone", fp)
        bp = os.path.join(root, BLUR)
        os.rename(bp, bp + ".gone")
        rc, out = guard(root)
        ok(rc == 1 and "rule 7:" in out and BLUR in out, "D: a tree without the SystemUI overlay's blur switch is red", out)
        os.rename(bp + ".gone", bp)
    finally:
        shutil.rmtree(root, ignore_errors=True)

    print("video_plane_test: %s (%d failed)" % ("FAIL" if bad else "PASS", len(bad)))
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
