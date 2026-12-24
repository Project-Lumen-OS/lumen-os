#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""dsu_z9x_mutate.py: mutants of every write guard of the Z9X (G0082) live profile of the in-trial installer
(apps/live-installer: Revisions rows, Profile.Z9X, Profile.NEVER_WRITE, Engine.WriteGuard, the Writer, the Z9X image
check, the update channel of the Google choice). Each mutant breaks one rule in a scratch copy of the app; the Z9X
cases of DsuTests (Z9xTests.java, -Donly=z9x) must turn red for every one of them. Never touches the tree it reads.

    python3 tools/devices/test/dsu_z9x_mutate.py              every mutant
    MUT_ONLY=guard_ python3 tools/devices/test/dsu_z9x_mutate.py   only mutants whose name starts so
"""
import os
import shutil
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
GSI = os.path.abspath(os.path.join(HERE, "..", "..", ".."))
APP = os.path.join(GSI, "apps", "live-installer")
CORE = os.path.join(GSI, "apps", "core", "lumen-snapshot")
# a mutant of the shared lumen-snapshot module names its file relative to the app copy, like the app's own files
MODULE = "../core/lumen-snapshot/src/org/lumen/snapshot/"
# the shared firmware copy (vendors/xgimi/modules/lumen-fwcopy), compiled with the engine like lumen-snapshot
FWCOPY_SRC = "../../vendors/xgimi/modules/lumen-fwcopy/src/org/lumen/fwcopy/"
# the check marks of the details (CheckText.mark) are states of the shared icon set: its plain Java part
ICONS = os.path.join(GSI, "apps", "core", "lumen-icons")
ICONS_SRC = "../core/lumen-icons/src/org/lumen/icons/"
# the shared parallel download of the Google services package (apps/core/lumen-download), plain Java
DOWNLOAD_SRC = "../core/lumen-download/src/org/lumen/download/"
# the test double of the redirect cases (lumen-download's test dir has nothing else the app tests use)
DOWNLOAD_TEST = "../core/lumen-download/test/org/lumen/download/"
# the two plain-Java classes of apps/core/lumen-privacy the tests use, as apps/live-installer/test/run.sh compiles them
PRIVACY_SRC = "../core/lumen-privacy/src/org/lumen/privacy/"
PRIVACY_FILES = ("Choice.java", "LumenServers.java")
S = "src/org/lumen/dsuinstall/"
R, P, E = S + "Revisions.java", S + "Profile.java", S + "Engine.java"
FC = S + "FwConsent.java"
# the shared XGIMI set (vendors/xgimi/modules/lumen-fwcopy), named relative to the app copy like lumen-snapshot
FWM = FWCOPY_SRC + "FwModel.java"

# name, file, old, new (one anchor each, must occur exactly once)
MUTANTS = [
    # ---- the table: which stock may write
    ("rev_19_live", R, 'row("z9x", "G0082", Z9X, "6.15.19", RevisionVerdict.DRY,', 'row("z9x", "G0082", Z9X, "6.15.19", RevisionVerdict.LIVE,'),
    ("rev_any_dry", R, 'row("z9x", "G0082", Z9X, ANY, RevisionVerdict.REFUSE, null, null,',
     'row("z9x", "G0082", Z9X, ANY, RevisionVerdict.DRY, "Product_dapeng", Z9X_BLOBS_SET,'),
    ("rev_58_dry", R, 'row("z9x", "G0082", Z9X, "6.15.58", RevisionVerdict.LIVE,', 'row("z9x", "G0082", Z9X, "6.15.58", RevisionVerdict.DRY,'),
    ("rev_58_no_product", R, 'row("z9x", "G0082", Z9X, "6.15.58", RevisionVerdict.LIVE, "Product_dapeng",',
     'row("z9x", "G0082", Z9X, "6.15.58", RevisionVerdict.LIVE, null,'),
    ("rev_58_any_blobs_set", R, 'row("z9x", "G0082", Z9X, "6.15.58", RevisionVerdict.LIVE, "Product_dapeng", Z9X_BLOBS_SET,',
     'row("z9x", "G0082", Z9X, "6.15.58", RevisionVerdict.LIVE, "Product_dapeng", null,'),
    # ---- the profile: what is shared, copied, compared
    # the XGIMI set of vendors/xgimi/modules/lumen-fwcopy (the mt5877 rows are shared by the Z9X and the X50 family)
    ("set_no_tvconfig", FWM, '+ "tvconfig,tvservice,vbmeta,vbmeta_system,vendor,xgimiconfig");', '+ "tvservice,vbmeta,vbmeta_system,vendor,xgimiconfig");'),
    ("set_no_mboot_pair", FWM, 'list("boot,bootdata,dtbo,mboot,optee,owl,rom_emmc_boot,satf,tvconfig,tvservice,"',
     'list("boot,bootdata,dtbo,optee,owl,rom_emmc_boot,satf,tvconfig,tvservice,"'),
    ("set_z9x_keeps_boot", FWM, 'MT5877_STOCK, MT5877_PAIRS, list(""), null,\n            "G0082', 'MT5877_STOCK, MT5877_PAIRS, list("boot"), null,\n            "G0082'),
    ("set_z9x_refused", FWM, 'list(""), null,\n            "G0082', 'list(""), "test refusal",\n            "G0082'),
    ("prof_hal_bootctl", P, '4 << 20, "aidl", "f2fs", true, ALLOW_Z9X, false, null,', '4 << 20, "bootctl", "f2fs", true, ALLOW_Z9X, false, null,'),
    # the stock vbmeta of the running slot (flags 3) is a rule of the engine for every model since 392147cd3 (it was
    # a Profile flag): without it the Z9X install leaves vbmeta_a as it was
    ("prof_no_stock_vbmeta", E, 'p.vbmetaStockNew = p.vbmetaFlagsStock != Avb.flags(p.vbmetaNew) ? p.vbmetaNew : null;',
     'p.vbmetaStockNew = null;'),
    ("prof_keeps_product", P, 'Arrays.asList("product", "system_ext", "lumen_gapps_addon"), // the Z9X install deletes',
     'Arrays.asList("system_ext", "lumen_gapps_addon"), // the Z9X install deletes'),
    ("prof_no_device_check", P, 'if (!"z9x".equals(d.prop("ro.lumen.image_family"))) return', 'if (false) return'),
    # ---- the never-write list
    ("never_init_boot", P, '"init_boot", "vendor_boot",', '"vendor_boot",'),
    ("never_vendor", P, '"frp", "vendor",\n', '"frp",\n'),
    ("never_uenv", P, '"mmcblk0", "uenv",', '"mmcblk0",'),
    ("never_calibration", P, '"xgimicri", "xgimisps", "xgimidatabase", "persist", "project_id",', '"xgimicri", "xgimisps", "persist",'),
    ("never_recovery", P, '"vendor_boot", "recovery", "mmcblk0boot0",', '"vendor_boot", "mmcblk0boot0",'),
    # ---- the write guard
    ("guard_never_off", E, 'if (Profile.NEVER_WRITE.contains(base) || base.startsWith("mmcblk"))', 'if (false)'),
    ("guard_misc_any", E, 'return off == 0 && len <= Misc.BCB_SIZE || off == Choice.MISC_OFFSET && len == Choice.MISC_SIZE ? null', 'return true ? null'),
    ("guard_super_any_offset", E, 'if (off != p.lp.primaryOffset && off != p.lp.backupOffset) return', 'if (false) return',
     "second layer: the write must still start at one of Lp.slotOffsets(t), which are exactly these two offsets"),
    ("guard_super_any_length", E, 'if (len > p.lp.metadataMaxSize) return', 'if (false) return',
     "second layer: a longer write from a slot-t copy overlaps the next metadata slot (3 slots, primaries then backups)"),
    ("guard_super_both_layers", E, ('if (off != p.lp.primaryOffset && off != p.lp.backupOffset) return', 'if (len > p.lp.metadataMaxSize) return',
                                    'if (off < o + g.maxSize && o < off + len) return'),
     ('if (false) return', 'if (false) return', 'if (false) return')),
    ("guard_stock_vbmeta_early", E, 'return !switched ? "vbmeta" + p.s', 'return false ? "vbmeta" + p.s'),
    ("guard_switched_from_start", E, "        boolean switched;\n", "        boolean switched = true;\n"),
    ("guard_copy_not_planned", E, 'FwPlan.Part x = p.fw == null || !p.fw.copyNames().contains(base) ? null : p.fw.part(base);',
     'FwPlan.Part x = p.fw == null ? null : p.fw.part(base);'),
    ("guard_copy_any", E, ('if (name.endsWith(p.t) && p.copy.contains(base) && p.fwSet != null && p.fwSet.copy().contains(base)) {',
                           'FwPlan.Part x = p.fw == null || !p.fw.copyNames().contains(base) ? null : p.fw.part(base);'),
     ('if (name.endsWith(p.t)) {', 'FwPlan.Part x = p.fw == null ? null : p.fw.part(base);')),
    ("guard_copy_past_end", E, 'return x != null && off + len <= x.bytes ? null : name', 'return x != null ? null : name'),
    ("guard_stock_slot_and_copy", E,
     'if (name.endsWith(p.s)) return name + " belongs to the stock slot " + p.s.substring(1);\n'
     '            if (name.endsWith(p.t) && p.copy.contains(base) && p.fwSet != null && p.fwSet.copy().contains(base)) {',
     'if (p.copy.contains(base)) {'),
    # ---- the consent and the shared copy
    ("consent_skipped", E, 'if (!p.copy.isEmpty() && real && !fwConsent(p))', 'if (false)'),
    ("consent_any_value", E, 'return p.id != null && p.id.equals(fwConsentId);', 'return !fwConsentId.isEmpty();'),
    # the app's dialog (FwConsent, live G0130 2026-11-18): the names did not fit the property, the app never asked
    ("consent_publish_names", FC, 'return Integer.toString(copy.size());', 'return String.join(",", copy);'),
    ("consent_never_asked", FC, 'return !"0".equals(published.trim());', 'return false;'),
    ("copy_without_consent", E, 'Mode.REAL : Mode.DRY, !w.real || fwConsent(p));', 'Mode.REAL : Mode.DRY, true);'),
    ("copy_result_ignored", E, 'if (!fr.verified) throw new Failure("slots", "the XGIMI files: " + fr, true);', ''),
    ("verify_before_switch_off", E, 'String fwBad = p.copy.isEmpty() ? null : fwCopy(w, misc).verifyEqual(p.fw);', 'String fwBad = null;'),
    ("halves_trust_hal", E, '            return now.tries == 0 && now.successful == 0;\n        };', '            return true;\n        };'),
    ("plan_id_no_fw", E, 'b.append("\\nfw=").append(p.fw == null ? "-" : p.fw.id());', ''),
    ("guard_dm_any_name", E, 'return n.equals("lumen_dsu_system") || n.equals("lumen_dsu_blobs") || n.equals("lumen_dsu_gapps") ? null',
     'return true ? null'),
    ("guard_dm_any_extent", E, 'if (pl == null || ex.size() != 1 || ex.get(0)[0] != pl.startSector || ex.get(0)[1] != pl.numSectors)', 'if (pl == null)'),
    ("guard_dm_overlap_off", E, 'if (pl.startSector < e.targetData + e.numSectors && e.targetData < pl.startSector + pl.numSectors)', 'if (false)'),
    ("guard_unbootable_any", E, 'if (slot != p.ti || slot == p.si) throw new Failure("guard"', 'if (false) throw new Failure("guard"'),
    ("writer_put_unguarded", E, "            g.allow(path, off, data.length);\n", ""),
    ("writer_dm_unguarded", E, "            g.allowDm(name, ex);\n            g.allow(d.mapper(name), 0, n);\n            if (!real) { say(\"WOULD: dm-linear \" + name + \" = super sectors \" + pl.startSector + \"+\" + pl.numSectors + \", write \" + mib(n) + \" MiB\"); return; }\n            String dev = d.dmCreate(name, ex, false);\n            try {\n                if (d.size(dev) != pl.bytes()) throw new Failure(\"plan\", name + \" is \" + d.size(dev) + \" bytes, planned \" + pl.bytes(), true);\n                if (data != null) {",
     "            if (!real) { say(\"WOULD: dm-linear \" + name + \" = super sectors \" + pl.startSector + \"+\" + pl.numSectors + \", write \" + mib(n) + \" MiB\"); return; }\n            String dev = d.dmCreate(name, ex, false);\n            try {\n                if (d.size(dev) != pl.bytes()) throw new Failure(\"plan\", name + \" is \" + d.size(dev) + \" bytes, planned \" + pl.bytes(), true);\n                if (data != null) {"),
    # ---- the engine around it
    ("engine_stock_vbmeta_unconditional", E, "            if (p.vbmetaStockNew != null) {\n                try {", "            if (true) {\n                try {",
     "equivalent on the fake (stock vbmeta has flags 0, so vbmetaStockNew is set); the guard refuses a write when it is null"),
    ("engine_channel_ignored", E, 'String chan = d.prop("ro.lumen.ota.manifest_url");\n        if (chan.isEmpty()) chan = d.prop("ro.lumen.ota.manifest_url");',
     'String chan = "";'),
    ("engine_stock_tries_ignored", E, "if (cur.successful != 1 || cur.priority == 0 || cur.tries == 0 || cur.verityCorrupted != 0)",
     "if (cur.successful != 1 || cur.priority == 0 || cur.verityCorrupted != 0)"),
]


def run(cmd, cwd):
    return subprocess.run(cmd, cwd=cwd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)


def jdk():
    """JAVA_HOME when set (the builders), else JDK 17 or 21 from macOS java_home."""
    if os.environ.get("JAVA_HOME"):
        return os.environ["JAVA_HOME"]
    for v in ("17", "21"):
        try:
            r = subprocess.run(["/usr/libexec/java_home", "-v", v], stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True)
        except FileNotFoundError:
            break
        if r.returncode == 0:
            return r.stdout.strip()
    return ""


def copy_app(w):
    """the app and its modules (lumen-snapshot, lumen-fwcopy, lumen-icons, lumen-download, lumen-privacy) in w, laid out
    as in apps (build/ left out); returns the app copy"""
    tree = os.path.join(w, "apps", "live-installer")
    shutil.copytree(APP, tree, ignore=shutil.ignore_patterns("build"))
    shutil.copytree(CORE, os.path.join(w, "apps", "core", "lumen-snapshot"))
    shutil.copytree(os.path.join(GSI, "vendors", "xgimi", "modules", "lumen-fwcopy", "src"),
                    os.path.join(w, "vendors", "xgimi", "modules", "lumen-fwcopy", "src"))
    shutil.copytree(os.path.join(ICONS, "src"), os.path.join(w, "apps", "core", "lumen-icons", "src"))
    shutil.copytree(os.path.join(GSI, "apps", "core", "lumen-download", "src"), os.path.join(w, "apps", "core", "lumen-download", "src"))
    dt = os.path.join(w, "apps", "core", "lumen-download", "test", "org", "lumen", "download")
    os.makedirs(dt)
    shutil.copy(os.path.join(GSI, "apps", "core", "lumen-download", "test", "org", "lumen", "download", "RedirectMock.java"), dt)
    shutil.copytree(os.path.join(GSI, "apps", "core", "lumen-privacy", "src"), os.path.join(w, "apps", "core", "lumen-privacy", "src"))
    return tree


def sources(tree):
    """the host-built sources of an app copy: engine (no android.* class), the module, the tests"""
    srcs = []
    for d in ("src/org/lumen/dsuinstall", MODULE, FWCOPY_SRC, ICONS_SRC, DOWNLOAD_SRC, "test"):
        for f in sorted(os.listdir(os.path.join(tree, d))):
            p = os.path.join(tree, d, f)
            if f.endswith(".java") and "import android." not in open(p, encoding="utf-8").read():
                srcs.append(p)
    srcs += [os.path.join(tree, PRIVACY_SRC, f) for f in PRIVACY_FILES]
    srcs.append(os.path.join(tree, DOWNLOAD_TEST, "RedirectMock.java"))
    return srcs


def red_report(out, tail=2000):
    """what a red baseline prints: the last lines of the run, then the stack of each red case (DSU_TRACE prints it
    under its FAIL line) and, last, every FAIL line with its reason: the CI lane shows a red mutator's last 30 lines
    and its summary the last one. The tail alone lost the reasons, the FAIL lines of a long run sit far above its
    last 2000 characters (full lane 47407014973 said only '2 failed: [...]', the cause was an OutOfMemoryError)."""
    lines, fails, stacks, i = out.splitlines(), [], [], 0
    while i < len(lines):
        if lines[i].startswith("FAIL "):
            fails.append(lines[i])
            j = i + 1
            while j < len(lines) and j - i <= 8 and not lines[j].startswith(("ok   ", "FAIL ", "skip ")):
                stacks.append(lines[j])
                j += 1
            i = j
        else:
            i += 1
    if not fails:
        return out[-tail:]
    return out[-tail:] + "\nstacks of the red cases:\n" + "\n".join(stacks) + "\nred cases:\n" + "\n".join(fails)


def tests(tree, jh, only="z9x", failfast=False):
    cls = os.path.join(tree, "cls")
    shutil.rmtree(cls, ignore_errors=True)
    r = run([os.path.join(jh, "bin", "javac"), "-nowarn", "-d", cls] + sources(tree), tree)
    if r.returncode != 0:
        return "compile", r.stdout
    # a mutant stops at its first red case (DSU_FAILFAST), the baseline runs every case and prints the stack of a red
    # one (DSU_TRACE, for red_report)
    env = dict(os.environ, DSU_FAILFAST="1") if failfast else dict(
        {k: v for k, v in os.environ.items() if k != "DSU_FAILFAST"}, DSU_TRACE="1")
    r = subprocess.run([os.path.join(jh, "bin", "java"), "-Davbtool=" + os.path.join(GSI, "tools/sign/third_party/avbtool.py"),
                        "-Dgsi=" + GSI, "-Dcowheads=" + os.environ.get("LF_COW_HEADS", "").replace(" ", ","), "-Donly=" + only, "-cp", cls,
                        "org.lumen.dsuinstall.DsuTests"], cwd=tree, env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    return ("green" if r.returncode == 0 else "red"), r.stdout


def main(mutants=None, cases="z9x"):
    """Run every mutant (MUT_ONLY: name prefixes) against the DsuTests cases whose names contain cases."""
    mutants = MUTANTS if mutants is None else mutants
    jh = jdk()
    only = os.environ.get("MUT_ONLY", "").split()
    w = tempfile.mkdtemp(prefix="dsu_mut.")
    try:
        tree = copy_app(w)
        st, out = tests(tree, jh, cases)
        if st != "green":
            print("BASELINE not green (%s):\n%s" % (st, red_report(out)))
            return 2
        print("baseline green", flush=True)
        killed = alive = equiv = 0
        for m in mutants:
            name, rel, old, new = m[:4]
            why = m[4] if len(m) > 4 else None
            if only and not any(name.startswith(o) for o in only):
                continue
            path = os.path.join(tree, rel)
            orig = open(path, encoding="utf-8").read()
            olds, news = (old, new) if isinstance(old, tuple) else ((old,), (new,))
            mut = orig
            for o, n in zip(olds, news):
                if mut.count(o) != 1:
                    print("BROKEN mutant %s: anchor found %d times" % (name, mut.count(o)))
                    return 2
                mut = mut.replace(o, n)
            open(path, "w", encoding="utf-8").write(mut)
            st, out = tests(tree, jh, cases, failfast=True)
            open(path, "w", encoding="utf-8").write(orig)
            if st in ("red", "compile"):
                killed += 1
                first = next((l for l in out.splitlines() if l.startswith("FAIL ")), "(does not compile)" if st == "compile" else "")
                print("killed %-34s %s" % (name, first[:100]), flush=True)
            elif why:
                equiv += 1
                print("equiv  %-34s %s" % (name, why), flush=True)
            else:
                alive += 1
                print("ALIVE  %s" % name, flush=True)
        print("mutants: %d killed, %d alive, %d equivalent (documented)" % (killed, alive, equiv))
        return 0 if alive == 0 else 1
    finally:
        shutil.rmtree(w, ignore_errors=True)


if __name__ == "__main__":
    sys.exit(main())
