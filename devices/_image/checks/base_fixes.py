#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""base_fixes.py: every image ships the base APKs of tools/base_patch with all their fixes, one rule for every model.

A fix of tools/base_patch (patches.tsv) reaches an image only through the signer that re-signs the base APK
(sign_device.py, sign_x50_base.py, sign_play6.py, the Z9X recipe's patched TvSettings). A kit that takes an older signed
platform set instead ships the settings app of that older build: X50 Ultra, Ultra Max and TITAN 1.0.10-beta21/15 kept
TvSettings 16c4aa9a (no tvsettings_focus), so the special app access lists stayed dead for the remote there. The image
builder stages this script and patches.tsv for every device (tools/build/build.py COMMON_FILES) and build.py check
refuses a variant without a "base_fixes.py check" step.

  base_fixes.py check TABLE SYSDIR        a tree or a mounted image (SYSDIR = its system/)
  base_fixes.py check TABLE --tar TAR     a system tar (members system/...)

The image passes only when:
  - every base file TABLE names (image path system/...) is there and its classes.dex is the result of the LAST fix of
    one of its chains (the patched sha256 of a chain's last row; one chain per base build of the file);
  - no other APK of an app folder is a settings app (SETTINGS_APPS by folder name), so the patched one is the only
    settings app that answers the android.settings screens.
Standard library only. As root on a tree or a mounted image (some folders are root only).
"""
import hashlib
import io
import os
import sys
import zipfile

sys.dont_write_bytecode = True
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from first_start import Tar, Tree  # noqa: E402

DEX = "classes.dex"
# the settings apps of AOSP / LineageOS 21 (phone, TV, TV TwoPanel, Google): any of these folders in an app folder of the
# image must be a file of TABLE
SETTINGS_APPS = ("Settings", "SettingsGoogle", "TvSettings", "TvSettingsTwoPanel", "TvSettingsGoogle")
APP_DIRS = ("app", "priv-app", "system_ext/app", "system_ext/priv-app", "product/app", "product/priv-app")


def table(path):
    """{image path under system/: [(fix ids in order, the result sha256 of the last fix), one per chain]} of
    patches.tsv: a row whose base pin is not the result pin of the row above starts another chain of its file (the
    same fixes written for another base build of it, tools/base_patch/base_patch.py chains)"""
    out = {}
    for line in open(path, encoding="utf-8"):
        if not line.strip() or line.startswith("#"):
            continue
        f = line.rstrip("\n").split("\t")
        if len(f) != 5 or not f[0].startswith("system/"):
            raise ValueError("%s: not a patches.tsv row: %r" % (path, line))
        cs = out.setdefault(f[0][len("system/"):], [])
        if cs and (cs[-1][1] == f[3] or f[1] != cs[0][0][0]):
            cs[-1] = (cs[-1][0] + [f[1]], f[4])
        else:
            cs.append(([f[1]], f[4]))
    return out


def dex_sha(apk):
    """sha256 of the APK bytes' classes.dex, None when it is no zip or has none"""
    try:
        with zipfile.ZipFile(io.BytesIO(apk)) as z:
            return hashlib.sha256(z.read(DEX)).hexdigest()
    except (zipfile.BadZipFile, KeyError):
        return None


def settings_apps(files):
    """the rel paths of APKs in an app folder whose folder is a settings app"""
    out = []
    for rel in files:
        d, name = os.path.split(rel)
        top, app = os.path.split(d)
        if name.endswith(".apk") and top in APP_DIRS and app in SETTINGS_APPS:
            out.append(rel)
    return out


def check(table_path, src):
    fixes = table(table_path)
    img = Tar(src[1]) if src[0] == "--tar" else Tree(src[0])
    bad, ok = [], []
    for rel, cs in sorted(fixes.items()):
        ids = cs[0][0]
        data = img.read(rel)
        if data is None:
            bad.append("no system/%s (the fixes %s ship in it)" % (rel, " ".join(ids)))
            continue
        have = dex_sha(data)
        hit = [c for c in cs if c[1] == have]
        if not hit:
            bad.append("system/%s: classes.dex %s, not %s, the result of %s (sign the base APK again through "
                       "tools/base_patch, never take it from an older signed set)" % (
                           rel, have, " or ".join(c[1] for c in cs), " ".join(ids)))
        else:
            ok.append("system/%s: classes.dex %s = %s" % (rel, have[:16], " + ".join(hit[0][0])))
    for rel in settings_apps(img.files()):
        if rel not in fixes:
            bad.append("system/%s: a settings app tools/base_patch does not fix" % rel)
    return bad, ok


def main(a):
    if a[:1] == ["check"] and (len(a) == 3 or (len(a) == 4 and a[2] == "--tar")):
        bad, ok = check(a[1], a[2:])
        for b in bad:
            print("base_fixes: ERROR " + b)
        for o in ok:
            print("base_fixes: " + o)
        if not bad:
            print("base_fixes: OK, every base file has all its fixes")
        return 1 if bad else 0
    sys.stdout.write(__doc__ or "")
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
