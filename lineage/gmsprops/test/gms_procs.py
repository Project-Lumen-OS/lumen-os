#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""gms_procs.py: the four Google processes the sign-in helper can act in (src/gmsprops_conf.c GP_PROCS) against the
Google services add-ons the images take (MindTheGapps 14 ATV, arm for HB and Play 6, arm64 for Z9X, X50, TITAN and
RS 20; local inputs only, never committed: lineage/gapps). In each add-on, from the manifests of GMS
(PrebuiltGmsCorePano) and the TV Play Store (Tubesky) with aapt2, each listed process must host its component:
  GP_PROCS[0] DroidGuardService (Play Integrity, the sign-in's DroidGuard result)
  GP_PROCS[1] the Play Store's IntegrityService
  GP_PROCS[2] CheckinService (the per-device uncertified_status)
  GP_PROCS[3] auth.GetToken (the account sign-in)
    python3 gms_procs.py [ZIP...]     default: every MindTheGapps-14*-ATV-*.zip in lineage/gapps; none there = skipped
AAPT2 names aapt2 (default: the newest build-tools of $ANDROID_HOME or ~/Library/Android/sdk). Exit 0 = all match."""
import glob
import os
import re
import subprocess
import sys
import tempfile
import zipfile

D = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
GAPPS = os.path.join(D, "..", "gapps")
APKS = {"com.google.android.gms": "system/product/priv-app/PrebuiltGmsCorePano/PrebuiltGmsCorePano.apk",
        "com.android.vending": "system/product/priv-app/Tubesky/Tubesky.apk"}
WANT = ((0, "com.google.android.gms", "com.google.android.gms.droidguard.DroidGuardService"),
        (1, "com.android.vending", "com.google.android.finsky.integrityservice.IntegrityService"),
        (2, "com.google.android.gms", "com.google.android.gms.checkin.CheckinService"),
        (3, "com.google.android.gms", "com.google.android.gms.auth.GetToken"))


def gp_procs():
    src = open(os.path.join(D, "src", "gmsprops_conf.c")).read()
    m = re.search(r"GP_PROCS\[GP_NPROC\] = \{([^}]*)\}", src)
    if not m:
        sys.exit("gms_procs: no GP_PROCS in src/gmsprops_conf.c")
    return re.findall(r'"([^"]+)"', m.group(1))


def aapt2():
    if os.environ.get("AAPT2"):
        return os.environ["AAPT2"]
    for sdk in (os.environ.get("ANDROID_HOME", ""), os.path.expanduser("~/Library/Android/sdk"),
                os.path.expanduser("~/lumen-tools/android-sdk")):
        tools = sorted(glob.glob(os.path.join(sdk, "build-tools", "*", "aapt2")))
        if tools:
            return tools[-1]
    sys.exit("gms_procs: no aapt2 (set AAPT2)")


def processes(tool, apk, pkg):
    """component name -> process, as the package manager reads the manifest (string references resolved)"""
    res = subprocess.run([tool, "dump", "resources", apk], capture_output=True, text=True).stdout.split("\n")
    strings, rid = {}, None
    for ln in res:
        m = re.match(r"\s*resource (0x[0-9a-f]+) string/", ln)
        if m:
            rid = m.group(1)
            continue
        m = re.match(r'\s*\(\) "(.*)"$', ln)
        if rid and m:
            strings.setdefault(rid, m.group(1))
        rid = None
    xml = subprocess.run([tool, "dump", "xmltree", "--file", "AndroidManifest.xml", apk], capture_output=True,
                         text=True).stdout.split("\n")
    comps, cur, app = {}, None, pkg
    for ln in xml:
        s = ln.strip()
        m = re.match(r"E: (\S+)", s)
        if m:
            cur = {"tag": m.group(1)}
            if cur["tag"] in ("service", "receiver", "provider", "activity", "application"):
                comps.setdefault(cur["tag"], []).append(cur)
            continue
        m = re.match(r"A: http://schemas.android.com/apk/res/android:(name|process)\(0x[0-9a-f]+\)=(.*)", s)
        if m and cur is not None:
            v = m.group(2)
            q = re.match(r'"([^"]*)"', v)
            cur[m.group(1)] = q.group(1) if q else strings.get(v.lstrip("@"), v)
    for a in comps.get("application", []):
        app = a.get("process", pkg) or pkg
    out = {}
    for tag in ("service", "receiver", "provider", "activity"):
        for c in comps.get(tag, []):
            p = c.get("process") or app
            out[c.get("name", "")] = pkg + p if p.startswith(":") else p
    return out


def version(tool, apk):
    first = subprocess.run([tool, "dump", "badging", apk], capture_output=True, text=True).stdout.split("\n")[0]
    m = re.search(r"versionName='([^' ]+)", first)
    return m.group(1) if m else "?"


def main(zips):
    zips = zips or sorted(glob.glob(os.path.join(GAPPS, "MindTheGapps-14*-ATV-*.zip")))
    if not zips:
        print("gms_procs: no MindTheGapps 14 ATV zip in lineage/gapps (skipped)")
        return 0
    tool, procs, bad = aapt2(), gp_procs(), 0
    print("GP_PROCS: %s" % " ".join(procs))
    for z in zips:
        with tempfile.TemporaryDirectory() as t, zipfile.ZipFile(z) as zf:
            seen = {}
            for pkg, member in APKS.items():
                apk = os.path.join(t, os.path.basename(member))
                with open(apk, "wb") as f:
                    f.write(zf.read(member))
                seen[pkg] = (processes(tool, apk, pkg), version(tool, apk))
            for i, pkg, comp in WANT:
                got = seen[pkg][0].get(comp)
                good = i < len(procs) and got == procs[i]
                bad += 0 if good else 1
                print("%s %s %s %s: %s runs in %s (GP_PROCS[%d] %s)" % ("ok  " if good else "FAIL", os.path.basename(z),
                      pkg, seen[pkg][1], comp.rsplit(".", 1)[1], got, i, procs[i] if i < len(procs) else "-"))
    print("gms_procs: %s" % ("all match" if not bad else "%d wrong" % bad))
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
