#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""check_images.py: every Lumen image carries what the shared remote pairing (apps/core/lumen-remote) needs, read from
the plans of the images (no image, no device). Per model (MODELS below, data only):
  - the projector app's recipe names the module lumen-remote and its manifest requests the Bluetooth permissions the
    module uses (SCAN and CONNECT runtime, PRIVILEGED for createBond / setPairingConfirmation / HID host policy,
    BLUETOOTH for InputDevice.getBluetoothAddress, GRANT_RUNTIME_PERMISSIONS for the self-grant)
  - SCAN and CONNECT are granted at the first boot of a user (a DSU trial starts with empty data, so this is the
    trial case): a default-permissions file for the app's package that the recipe installs
  - BLUETOOTH_PRIVILEGED: platform signature (the app is signed with the image's platform key) or, for a priv-app on
    an image that enforces privapp permissions, the allowlist file the recipe installs
  - a Lumen key layout for every remote of vendors/xgimi/remotes/remotes.tsv with lumen_kl=1 is installed by the recipe
    (any XGIMI remote works on any projector: its keys are mapped even if the stock model never shipped it)
usage: check_images.py [MODEL...]      MODEL = a key of MODELS or its codename (g0155 = rs30); exit 0 green, 1 red
"""
import os
import re
import sys
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "apps"))
import lumen_apps  # noqa: E402  (one reader of recipes and menus, tools/apps/app)
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "devices"))
import image_plan  # noqa: E402

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
PERMS = ["android.permission.BLUETOOTH_SCAN", "android.permission.BLUETOOTH_CONNECT",
         "android.permission.BLUETOOTH_PRIVILEGED", "android.permission.BLUETOOTH",
         "android.permission.GRANT_RUNTIME_PERMISSIONS"]

# model: (layers recipe, manifest, codename, default-permissions (path in the image, source xml), privileged route
# ("signature" or the privapp xml in the image))
MODELS = {
    "z9x": ("devices/g0082/app/LumenProjector.layers", "apps/LumenProjector/core/AndroidManifest.xml", "g0082",
         ("product/etc/default-permissions/z9x-projector.xml", "platform/image/etc/projector-default-permissions.xml"), "signature"),
    "hb": ("vendors/xgimi/lines/hb/app/LumenProjector.layers", "vendors/xgimi/lines/hb/app/LumenProjector.manifest.diff", "g0130",
         ("etc/default-permissions/z9x-projector-default-permissions.xml", "platform/image/etc/projector-default-permissions.xml"), "devices/g0130/image/privapp-permissions-lumenprojector.xml"),
    "play6": ("devices/g0058/app/LumenProjector.layers", "devices/g0058/app/LumenProjector.manifest.xml", "g0058",
         ("product/etc/default-permissions/z9x-projector.xml", "platform/image/etc/projector-default-permissions.xml"), "signature"),
    "x50": ("vendors/xgimi/platforms/mt9681/app/LumenProjector.layers", "apps/LumenProjector/host/activity/AndroidManifest.xml", "g0111",
         ("product/etc/default-permissions/x50-projector.xml", "apps/LumenProjector/host/activity/image/x50-projector.xml"), "signature"),
    "x50max": ("vendors/xgimi/platforms/mt9681/app/LumenProjector.layers", "apps/LumenProjector/host/activity/AndroidManifest.xml", "g0100",
         ("product/etc/default-permissions/x50-projector.xml", "apps/LumenProjector/host/activity/image/x50-projector.xml"), "signature"),
    "rs30": ("vendors/xgimi/platforms/mt9681/app/LumenProjector.layers", "apps/LumenProjector/host/activity/AndroidManifest.xml", "g0155",
         ("product/etc/default-permissions/x50-projector.xml", "apps/LumenProjector/host/activity/image/x50-projector.xml"), "signature"),
}


def read(rel):
    return open(os.path.join(ROOT, rel), encoding="utf-8").read()


def table_layouts():
    """Vendor_<vid>_Product_<pid> of every remotes.tsv row with lumen_kl=1."""
    rows = [l.split("\t") for l in read("vendors/xgimi/remotes/remotes.tsv").splitlines() if l and not l.startswith("#")]
    head = rows[0]
    vp, kl = head.index("vid_pid"), head.index("lumen_kl")
    out = []
    for r in rows[1:]:
        if r[kl] == "1" and r[vp] != "-":
            v, p = r[vp].split(":")
            out.append("Vendor_%s_Product_%s" % (v, p))
    return out


def check(model):
    layers, manifest, code, grant, priv = MODELS[model]
    files = image_plan.plan(code).files()
    bad = []
    if not re.search(r"(?m)^module\s+lumen-remote\s*$", read(layers)):
        bad.append("%s does not name module lumen-remote" % layers)
    man = read(manifest)
    if manifest.endswith(".diff"):     # the HB: the core manifest plus its patch
        man = lumen_apps.patch(ROOT, os.path.join(ROOT, "apps/LumenProjector/core/AndroidManifest.xml"), os.path.join(ROOT, manifest))
    m = re.search(r'package="([^"]+)"', man)
    pkg = m.group(1) if m else "?"
    for p in PERMS:
        if 'android:name="%s"' % p not in man:
            bad.append("%s does not request %s" % (manifest, p))
    for k in table_layouts():
        if not files.get("product/usr/keylayout/%s.kl" % k, "").endswith("/%s.kl" % k):
            bad.append("the image has no key layout %s.kl" % k)
    target, src = grant
    if files.get(target) != src:
        bad.append("the image does not get %s from %s" % (target, src))
    xml = read(src)
    ex = re.search(r'<exception\s+package="%s"\s*>(.*?)</exception>' % re.escape(pkg), xml, re.S)
    granted = set(re.findall(r'<permission\s+name="([^"]+)"', ex.group(1))) if ex else set()
    for p in PERMS[:2]:
        if p not in granted:
            bad.append("%s does not grant %s to %s" % (src, p, pkg))
    if priv != "signature":
        px = read(priv)
        blk = re.search(r'<privapp-permissions\s+package="%s"\s*>(.*?)</privapp-permissions>' % re.escape(pkg), px, re.S)
        if not blk or "android.permission.BLUETOOTH_PRIVILEGED" not in blk.group(1):
            bad.append("%s does not allow BLUETOOTH_PRIVILEGED for %s" % (priv, pkg))
        if priv not in files.values():
            bad.append("the image does not get %s" % priv)
    print("check_images: %-7s %-24s %s" % (model, pkg, "OK" if not bad else "RED"))
    for b in bad:
        print("check_images:   " + b)
    return not bad


def codename(model):
    return MODELS[model][2]


def main(names):
    alias = {codename(m): m for m in MODELS}
    todo = [alias.get(n, n) for n in names] or list(MODELS)
    for n in todo:
        if n not in MODELS:
            print("check_images: unknown model %s (%s, or a codename: %s)" % (n, " ".join(MODELS), " ".join(alias)))
            return 2
    ok = [check(n) for n in todo]
    print("check_images: %d model(s), %d layouts per image, %s" % (len(todo), len(table_layouts()),
                                                                   "OK" if all(ok) else "RED"))
    return 0 if all(ok) else 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
