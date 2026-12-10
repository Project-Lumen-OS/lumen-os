#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""base_fixes_mutate.py: every mutant of the image check (devices/_image/checks/base_fixes.py) and of its build rule
(tools/build/build.py) must turn tools/devices/test/base_fixes_test.sh red. Copies only, the tree is never edited.
  python3 tools/devices/test/base_fixes_mutate.py        exit 0 = every mutant killed
"""
import os
import shutil
import subprocess
import sys
import tempfile

G = os.path.dirname(os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))))
TOOL = os.path.join(G, "devices", "_image", "checks", "base_fixes.py")
BUILD = os.path.join(G, "tools", "build")
TEST = os.path.join(G, "tools", "devices", "test", "base_fixes_test.sh")
M = [  # (name, file, old, new)
    ("first_fix_result", "tool", "cs[-1] = (cs[-1][0] + [f[1]], f[4])", "cs[-1] = (cs[-1][0] + [f[1]], cs[-1][1])"),
    ("base_pin_not_result", "tool", "cs[-1] = (cs[-1][0] + [f[1]], f[4])", "cs[-1] = (cs[-1][0] + [f[1]], f[3])"),
    ("one_chain_per_file", "tool", "if cs and (cs[-1][1] == f[3] or f[1] != cs[0][0][0]):", "if cs:"),
    ("second_chain_ignored", "tool", "hit = [c for c in cs if c[1] == have]", "hit = [c for c in cs[:1] if c[1] == have]"),
    ("missing_passes", "tool", 'bad.append("no system/%s (the fixes %s ship in it)" % (rel, " ".join(ids)))', "pass"),
    ("stale_passes", "tool", "if not hit:", "if hit is None:"),
    ("apk_sha_not_dex", "tool", "return hashlib.sha256(z.read(DEX)).hexdigest()",
     "return z.read(DEX) and hashlib.sha256(apk).hexdigest()"),
    ("no_second_app_check", "tool", "if rel not in fixes:", "if False:"),
    ("system_ext_not_searched", "tool", '"system_ext/app", "system_ext/priv-app", ', '"system_ext/app", '),
    ("phone_settings_unknown", "tool", '"Settings", "SettingsGoogle", ', '"SettingsGoogle", '),
    ("exit_zero", "tool", "return 1 if bad else 0", "return 0"),
    ("tar_ignored", "tool", 'img = Tar(src[1]) if src[0] == "--tar" else Tree(src[0])', 'img = Tree(src[-1])'),
    ("rule_always_true", "build", 'a[:2] == ["base_fixes.py", "check"] for _, op, a in steps)', 'True for _ in [0])'),
    ("table_not_staged", "build", '"tools/base_patch/patches.tsv", "devices/_image/gmsprops/lumen_gmsprops.rc",',
     '"devices/_image/gmsprops/lumen_gmsprops.rc",'),
    ("check_not_staged", "build", '"devices/_image/checks/base_fixes.py",\n', ''),
]


def main():
    killed, alive, broken = [], [], []
    # control: the unmutated copies pass, so a kill below is the mutant's, never the harness's
    for name, which, old, new in [("control_tool", "tool", "", ""), ("control_build", "build", "", "")] + M:
        w = tempfile.mkdtemp(prefix="bfmut.")
        try:
            env = dict(os.environ)
            if which == "tool":
                src, dst = TOOL, os.path.join(w, "base_fixes.py")
                shutil.copy(os.path.join(os.path.dirname(TOOL), "first_start.py"), w)
                env["BASE_FIXES_TOOL"] = dst
            else:
                shutil.copytree(BUILD, os.path.join(w, "build"))
                src, dst = os.path.join(BUILD, "build.py"), os.path.join(w, "build", "build.py")
                env["BASE_FIXES_BUILD"] = os.path.join(w, "build")
            text = open(src, encoding="utf-8").read()
            if old and text.count(old) != 1:
                broken.append(name)
                continue
            open(dst, "w", encoding="utf-8").write(text.replace(old, new) if old else text)
            r = subprocess.run(["bash", TEST], env=env, capture_output=True, text=True, timeout=600)
            if not old:
                if r.returncode != 0:
                    broken.append(name + ": the unmutated copy fails")
                continue
            (killed if r.returncode != 0 else alive).append(name)
        finally:
            shutil.rmtree(w, ignore_errors=True)
    for n in killed:
        print("killed  " + n)
    for n in alive:
        print("ALIVE   " + n)
    for n in broken:
        print("BROKEN  " + n + " (anchor not found once)")
    print("base_fixes_mutate: %d/%d killed" % (len(killed), len(M)))
    return 0 if len(killed) == len(M) and not broken else 1


if __name__ == "__main__":
    sys.exit(main())
