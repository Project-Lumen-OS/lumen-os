#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# base_fixes_test.sh: every image ships the base APKs of tools/base_patch with all their fixes
# (devices/_image/checks/base_fixes.py). X50 Ultra, Ultra Max and TITAN 1.0.10-beta21/15 shipped TvSettings 16c4aa9a
# (no tvsettings_focus) because their kits took an older signed platform set: nothing in the image build looked at the
# settings app's dex. Checks: the real patches.tsv chain, the build.py rule (every variant of every descriptor runs the
# check, a variant without it is refused, both files are staged for every device), and the check itself on scratch
# trees and tars (good, an older fix's dex, missing, no dex, a second settings app, overlays and providers ignored).
#   bash tools/devices/test/base_fixes_test.sh
# Mutants: python3 tools/devices/test/base_fixes_mutate.py (BASE_FIXES_TOOL / BASE_FIXES_BUILD point at mutated copies).
set -u
G=$(cd "$(dirname "$0")/../../.." && pwd)
W=$(mktemp -d "${TMPDIR:-/tmp}/base_fixes.XXXXXX") || exit 2
trap 'rm -rf "$W"' EXIT
python3 -B - "$G" "$W" <<'EOF'
import hashlib, io, os, subprocess, sys, tarfile, zipfile
G, W = sys.argv[1], sys.argv[2]
TOOL = os.environ.get("BASE_FIXES_TOOL") or os.path.join(G, "devices", "_image", "checks", "base_fixes.py")
sys.path[:0] = [os.path.dirname(TOOL), os.environ.get("BASE_FIXES_BUILD") or os.path.join(G, "tools", "build"),
                 os.path.join(G, "tools", "devices")]
import importlib.util
spec = importlib.util.spec_from_file_location("base_fixes", TOOL)
bf = importlib.util.module_from_spec(spec)
spec.loader.exec_module(bf)
import build
TABLE = os.path.join(G, "tools", "base_patch", "patches.tsv")
TVS = "system/system_ext/priv-app/TvSettingsTwoPanel/TvSettingsTwoPanel.apk"
bad = []


def ok(name, cond, detail=""):
    print(("ok   " if cond else "FAIL ") + name + ("" if cond else "  | " + str(detail)[-400:]))
    if not cond:
        bad.append(name)


def run(*a):
    r = subprocess.run([sys.executable, "-I", TOOL] + list(a), capture_output=True, text=True)
    return r.returncode, r.stdout + r.stderr


# ---- the real table: the TvSettings chains (one per base build of the file: the 1.0.9 base's TvSettings and the one
# the source-built bases make with lineage/patches/settings) and the last result of each
rows = [l.rstrip("\n").split("\t") for l in open(TABLE, encoding="utf-8") if l.strip() and not l.startswith("#")]
tvs = [r for r in rows if r[0] == TVS]
chains = []   # the table's rows split where a row's base pin is not the result of the row above
for r in tvs:
    if chains and chains[-1][-1][4] == r[3]:
        chains[-1].append(r)
    else:
        chains.append([r])
t = bf.table(TABLE)
got = t.get(TVS[len("system/"):], [])
ok("table_tvsettings_chain", [c[0] for c in got] == [[r[1] for r in c] for c in chains] and len(chains) >= 1
   and all(len(c) >= 3 for c in chains), (got, chains))
ok("table_last_result", [c[1] for c in got] == [c[-1][4] for c in chains], (got, chains))
ok("table_focus_fix_in_chain", bool(got) and all("tvsettings_focus" in c[0] for c in got), got)
# each row's base pin is the result of the row above in its chain (the chain base_patch.py applies); another chain is
# the same fixes in the same order written for another base build of the file
ok("table_chain_links", all(c[i][3] == c[i - 1][4] for c in chains for i in range(1, len(c))), chains)
ok("table_chains_carry_every_fix", all([r[1] for r in c] == [r[1] for r in chains[0]] for c in chains), chains)
# the Z9X image builds on the arm64 base this tree builds and has no base signer of its own: the Mac's release signing
# of that base (tools/sign/sign_tar.py --base-signed reads this table) puts every base file of the table, fixed,
# into stage/base_signed; the recipe needs that set, lays it over the base and drops each file's base oat/ folder (it
# names the unfixed dex), so a new row cannot skip the Z9X
z9x = open(os.path.join(G, "devices", "g0082", "image", "steps.tsv"), encoding="utf-8").read()
need = [l.split("\t") for l in z9x.splitlines() if l.startswith("*\tneed\t")]
ok("z9x_needs_base_signed", any("stage/base_signed/base_signed.tsv" in n for n in need), need)
ok("z9x_lays_base_signed", sum(l.startswith("!image\tbase_signed\tstage/base_signed\t") for l in z9x.splitlines()) == 1)
for path in sorted(set(r[0] for r in rows)):
    ok("z9x_drops_oat_%s" % os.path.basename(path),
       "!image\trm\t{sys}/%s/oat\n" % os.path.dirname(path)[len("system/"):] in z9x, path)

# ---- the build rule: every variant of every descriptor runs the check, both files staged for every device
devs = sorted(c for c in os.listdir(os.path.join(G, "devices")) if build.recipe.layered.exists(os.path.join(G, "devices", c, "build.conf")))
ok("every_model_has_a_descriptor", len(devs) == 29, devs)
for f in ("devices/_image/checks/base_fixes.py", "tools/base_patch/patches.tsv"):
    ok("common_file_%s" % os.path.basename(f), f in build.COMMON_FILES, build.COMMON_FILES)
for c in devs:
    d = build.descriptor(G, c)
    files = build.stage_files(G, d)
    ok("stages_%s" % c, "tools/base_patch/patches.tsv" in files and "devices/_image/checks/base_fixes.py" in files,
       files[:10])
    plans = 0
    for name, args in build.variants(d):
        for s in d.raw.get("samples", "").split():
            try:
                v, steps = build.plan_variant(d, s, args, G)
            except build.RecipeError:
                continue
            plans += 1
            ok("checks_image_%s_%s_%s" % (c, name, s), build.has_base_fixes_check(steps))
            stripped = [st for st in steps if st[2][:2] != ["base_fixes.py", "check"]]
            ok("refused_without_check_%s_%s_%s" % (c, name, s), not build.has_base_fixes_check(stripped))
            # the check reads the staged table, never a path outside in/
            for st in steps:
                if st[2][:2] == ["base_fixes.py", "check"]:
                    ok("reads_staged_table_%s_%s_%s" % (c, name, s), st[2][2].endswith("/patches.tsv") and
                       os.path.dirname(st[2][2]) == v.vals["in"], st)
    ok("planned_%s" % c, plans > 0)

# ---- scratch trees: a chain of two fixes on a.apk, one fix on b.apk (rows of the two files interleaved)
def sha(b):
    return hashlib.sha256(b).hexdigest()


D0, D1, D2, E0, E1 = b"dex-base", b"dex-fix1", b"dex-fix2", b"b-base", b"b-fix"
A = "system/system_ext/priv-app/TvSettingsTwoPanel/TvSettingsTwoPanel.apk"
B = "system/priv-app/Other/Other.apk"
T = os.path.join(W, "patches.tsv")
open(T, "w").write("# header\n" + "\n".join("\t".join(r) for r in (
    (A, "fix1", "La;", sha(D0), sha(D1)), (B, "bfix", "Lb;", sha(E0), sha(E1)), (A, "fix2", "La;", sha(D1), sha(D2)))) + "\n")


def apk(dex, extra=b"res"):
    b = io.BytesIO()
    with zipfile.ZipFile(b, "w") as z:
        z.writestr("AndroidManifest.xml", b"m")
        if dex is not None:
            z.writestr("classes.dex", dex)
        z.writestr("resources.arsc", extra)
    return b.getvalue()


def tree(name, files):
    s = os.path.join(W, name, "system")
    for rel, data in files.items():
        p = os.path.join(W, name, rel)
        os.makedirs(os.path.dirname(p), exist_ok=True)
        open(p, "wb").write(data)
    os.makedirs(s, exist_ok=True)
    return s


def tar(name, files):
    p = os.path.join(W, name + ".tar")
    with tarfile.open(p, "w") as t:
        for rel, data in files.items():
            i = tarfile.TarInfo(rel)
            i.size = len(data)
            t.addfile(i, io.BytesIO(data))
    return p


GOOD = {A: apk(D2), B: apk(E1), "system/priv-app/SettingsProvider/SettingsProvider.apk": apk(b"p"),
        "system/product/overlay/TvSettingsProviderOverlay.apk": apk(None),
        "system/product/overlay/TvSettingsTwoPanel__auto_generated_rro_product.apk": apk(None),
        "system/product/priv-app/SettingsIntelligence/SettingsIntelligence.apk": apk(b"i"),
        "system/build.prop": b"ro.x=1\n"}
rc, out = run("check", T, tree("good", GOOD))
ok("check_good_tree", rc == 0 and "OK, every base file has all its fixes" in out, out)
ok("check_names_chain", "fix1 + fix2" in out and "bfix" in out, out)
rc, out = run("check", T, "--tar", tar("good", GOOD))
ok("check_good_tar", rc == 0, out)

stale = dict(GOOD, **{A: apk(D1)})                       # the result of the first fix only (an older signed set)
rc, out = run("check", T, tree("stale", stale))
ok("check_refuses_older_fix", rc == 1 and "TvSettingsTwoPanel.apk: classes.dex %s, not %s" % (sha(D1), sha(D2)) in out
   and "fix1 fix2" in out, out)
rc, out = run("check", T, "--tar", tar("stale", stale))
ok("check_refuses_older_fix_tar", rc == 1 and sha(D1) in out, out)
rc, out = run("check", T, tree("base", dict(GOOD, **{A: apk(D0)})))
ok("check_refuses_base_dex", rc == 1 and sha(D0) in out, out)
rc, out = run("check", T, tree("other_file", dict(GOOD, **{B: apk(E0)})))
ok("check_refuses_second_file", rc == 1 and "Other.apk: classes.dex %s" % sha(E0) in out, out)

missing = {k: v for k, v in GOOD.items() if k != A}
rc, out = run("check", T, tree("missing", missing))
ok("check_refuses_missing", rc == 1 and "no %s" % A in out, out)
rc, out = run("check", T, "--tar", tar("missing", missing))
ok("check_refuses_missing_tar", rc == 1 and "no %s" % A in out, out)
rc, out = run("check", T, tree("nodex", dict(GOOD, **{A: apk(None)})))
ok("check_refuses_no_dex", rc == 1 and "classes.dex None" in out, out)
rc, out = run("check", T, tree("notzip", dict(GOOD, **{A: b"not a zip"})))
ok("check_refuses_not_a_zip", rc == 1 and "classes.dex None" in out, out)

for i, extra in enumerate(("system/priv-app/Settings/Settings.apk", "system/system_ext/priv-app/TvSettings/TvSettings.apk",
                           "system/product/priv-app/SettingsGoogle/SettingsGoogle.apk", "system/app/TvSettingsGoogle/x.apk",
                           "system/system_ext/app/TvSettingsTwoPanel/TvSettingsTwoPanel.apk")):
    rc, out = run("check", T, tree("second%d" % i, dict(GOOD, **{extra: apk(D2)})))
    ok("check_refuses_second_settings_app_%d" % i, rc == 1 and "%s: a settings app" % extra in out, out)
rc, out = run("check", T, "--tar", tar("second_tar", dict(GOOD, **{"system/priv-app/Settings/Settings.apk": apk(D0)})))
ok("check_refuses_second_settings_app_tar", rc == 1 and "Settings.apk: a settings app" in out, out)

# two chains of one file (base_patch.py chains: the same fixes for another base build of it): the end of either passes,
# a middle or the base of the second does not
F0, F1, F2 = b"dex-other-base", b"dex-other-fix1", b"dex-other-fix2"
T2 = os.path.join(W, "patches2.tsv")
open(T2, "w").write("\n".join("\t".join(r) for r in (
    (A, "fix1", "La;", sha(D0), sha(D1)), (A, "fix2", "La;", sha(D1), sha(D2)),
    (A, "fix1", "La;", sha(F0), sha(F1)), (A, "fix2", "La;", sha(F1), sha(F2)))) + "\n")
ok("table_two_chains", bf.table(T2).get(A[len("system/"):]) == [(["fix1", "fix2"], sha(D2)), (["fix1", "fix2"], sha(F2))],
   bf.table(T2))
for name, dex, want in (("first_end", D2, 0), ("second_end", F2, 0), ("second_middle", F1, 1), ("second_base", F0, 1)):
    rc, out = run("check", T2, tree("two_" + name, {A: apk(dex)}))
    ok("check_two_chains_" + name, rc == want and (want == 0 or "not %s or %s" % (sha(D2), sha(F2)) in out), out)

rc, out = run("check", T)
ok("usage", rc == 2, out)
open(os.path.join(W, "broken.tsv"), "w").write("system/x.apk\tid\tLx;\tabc\n")
r = subprocess.run([sys.executable, "-I", TOOL, "check", os.path.join(W, "broken.tsv"), tree("good2", GOOD)],
                   capture_output=True, text=True)
ok("refuses_broken_table", r.returncode not in (0,), r.stdout + r.stderr)

print("base_fixes_test: %d failed" % len(bad) if bad else "base_fixes_test: ALL PASSED")
sys.exit(1 if bad else 0)
EOF
