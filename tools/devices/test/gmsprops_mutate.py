#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""gmsprops_mutate.py: every mutant of the Google sign-in helper's image step (tools/build/gmsprops.py, its engine ops,
the build.py rule and staging, tools/patch_tar.py owners, the six recipes and the image checks) must turn
tools/devices/test/gmsprops_image_test.sh red. Each mutant edits its own copy of the input; the tree is never edited.
  python3 tools/devices/test/gmsprops_mutate.py [NAME...]      exit 0 = every mutant killed
"""
import os
import shutil
import subprocess
import sys
import tempfile
from concurrent.futures import ThreadPoolExecutor

G = os.path.dirname(os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))))
sys.path.insert(0, os.path.join(G, "tools", "devices"))
import layered  # noqa: E402  (vendor_path: data of the vendor layer, named without the vendor)
GM, EN, BU, PT = "tools/build/gmsprops.py", "tools/build/engine.py", "tools/build/build.py", "tools/patch_tar.py"
X50, RS30, RS20 = "devices/g0111/image/steps.tsv", "devices/g0155/image/steps.tsv", layered.vendor_path(G, "lines/rs20/image/steps.tsv")
P6, Z9X, HB = "devices/g0058/image/steps.tsv", "devices/g0082/image/steps.tsv", "devices/g0130/image/steps.tsv"
M = [  # (name, file, old, new)
    ("no_lib64", GM, '    if abi == "arm64":\n        out.append(', '    if False:\n        out.append('),
    ("bin_of_arm", GM, '"%s/%s/%s" % (STAGE, arch, BIN), 0o755, 0, SHELL, SYSTEM_FILE, arch, "bin"',
     '"%s/arm/%s" % (STAGE, BIN), 0o755, 0, SHELL, SYSTEM_FILE, "arm", "bin"'),
    ("bin_root_group", GM, "0o755, 0, SHELL,", "0o755, 0, 0,"),
    ("lib_system_file", GM, '0o644, 0, 0, SYSTEM_LIB, "arm", "lib"', '0o644, 0, 0, SYSTEM_FILE, "arm", "lib"'),
    ("pin_unchecked", GM, "    if got != want:\n", "    if False:\n"),
    ("elf_unchecked", GM, "if (cls, machine, k) != ELF[arch] + (kind,):", "if False:"),
    ("interp_is_load", GM, 'struct.unpack("<I", ph)[0] == 3', 'struct.unpack("<I", ph)[0] == 1'),
    ("rc_unchecked", GM, "            errs += rc_problems(src)", "            pass"),
    ("empty_conf_ok", GM, "elif not os.path.isfile(src) or os.path.getsize(src) == 0:", "elif not os.path.isfile(src):"),
    ("staged_errs_dropped", GM, "    if errs:\n        raise GmspropsError", "    if False:\n        raise GmspropsError"),
    ("abi_of_any_lib64", GM, '"arm64" if os.path.isdir(os.path.join(sysdir, "lib64"))', '"arm64" if os.path.exists(os.path.join(sysdir, "lib64"))'),
    ("install_no_chown", GM, "            os.chown(dst, e.uid, e.gid)", "            pass"),
    ("install_overwrites", GM, "        if os.path.lexists(dst):\n            raise", "        if False:\n            raise"),
    ("install_any_abi", GM, "    if abi_of(sysdir) != abi:\n        raise", "    if False:\n        raise"),
    ("install_no_parent_check", GM, "        if not os.path.isdir(os.path.dirname(dst)):", "        if False:"),
    ("check_sha_ignored", GM, "        if got != sha:", "        if False:"),
    ("check_owner_ignored", GM, "if (mode, uid, gid) != (e.mode, e.uid, e.gid):", "if mode != e.mode:"),
    ("check_mode_ignored", GM, "if (mode, uid, gid) != (e.mode, e.uid, e.gid):", "if (uid, gid) != (e.uid, e.gid):"),
    ("check_label_ignored", GM, "        if labelled and label != e.label:", "        if False:"),
    ("check_missing_passes", GM, '            out.append("missing %s" % e.path)\n            continue', "            continue"),
    ("check_not_regular_passes", GM, "        if not reg:\n            out.append", "        if False:\n            out.append"),
    ("tar_reads_other_paths", GM, "        for e in layout(abi):", "        for e in layout(abi)[1:]:"),
    ("tree_any_abi", GM, "    if abi_of(sysdir) != abi:\n        return", "    if False:\n        return"),
    ("tar_owner_dropped", GM, 'e.label,\n                 "%d:%d" % (e.uid, e.gid)]', "e.label]"),
    ("tar_any_userspace", GM, '!= (abi == "arm64"):\n        return', '!= (abi == abi):\n        return'),
    ("op_unchecked", EN, '        self.gmsprops_staged(abi)\n        self.tree("gmsprops"', '        self.tree("gmsprops"'),
    ("op_tar_paths", EN, '        self.tar_paths += ["system/" + e.path for e, _ in staged]', "        pass"),
    ("rule_two_steps", BU, "    if len(ops) != 1:", "    if not ops:"),
    ("rule_any_abi", BU, "    if a[:1] != [abi]:\n        return", "    if False:\n        return"),
    ("rule_check_before", BU, "any(j > i and target(a_, 4) == fs[-1]", "any(target(a_, 4) == fs[-1]"),
    ("rule_any_target", BU, "any(j > i and target(a_, 4) == fs[-1]", "any(j > i"),
    ("rule_check_abi", BU, "    if any(a_[3:4] != [abi] for _, a_ in chk):", "    if False:"),
    ("conf_not_staged", BU, '"devices/_image/gmsprops/gms_props.conf", ', ""),
    ("built_not_staged", BU, 'COMMON_BUILT = ("build/gmsprops",)', "COMMON_BUILT = ()"),
    ("module_not_staged", BU, '"framework.py", "gmsprops.py")', '"framework.py")'),
    ("patch_tar_owner", PT, "meta(ti, mode, label, owner)", "meta(ti, mode, label)"),
    ("x50_no_step", X50, "!image\tgmsprops\tarm64\t{sys}\n", ""),
    ("rs30_wrong_abi", RS30, "*\tgmsprops\tarm32\t{sys}\n", "*\tgmsprops\tarm64\t{sys}\n"),
    ("play6_no_check", P6, "*\trun\tgmsprops.py\tcheck\t{in}\tarm32\t{sys}\t>gmsprops.log\n", ""),
    ("z9x_no_check", Z9X, "*\trun_root\tgmsprops.py\tcheck\t{in}\tarm64\t{mn}/system\t>gmsprops.log\n", ""),
    ("rs20_stage_check_only", RS20, "*\trun_root\tgmsprops.py\tcheck\t{in}\tarm64\t{mn}/system\t>gmsprops.log\n", ""),
    ("hb_hand_row", HB, "lumen\tgmsprops\tarm32\t{sys}\n",
     "lumen\tgmsprops\tarm32\t{sys}\nlumen\tline\tgms_props.conf\tserial=2\n"),
    ("x50_verify_hand", "devices/g0111/image/verify.tsv", "*\tadd-gmsprops\n", ""),
    ("rs30_verify_no_check", layered.vendor_path(G, "lines/rs30/image/verify.tsv"), "*\tok-run\tthe Google sign-in helper: gmsprops.py check",
     "*\techo\tthe Google sign-in helper: gmsprops.py check"),
    # the one Google services signal of every model (sys.lumen.gapps): the rc check, the readers, the recipes
    ("rc_trigger_unchecked", GM, "    if len(at) != 1 or text[at[0] + 1:at[0] + 2] != [RC_LINES[0]]:", "    if False:"),
    ("rc_trigger_any_command", GM, " or text[at[0] + 1:at[0] + 2] != [RC_LINES[0]]:", ":"),
    ("rc_trigger_twice_ok", GM, "    if len(at) != 1 or ", "    if not at or "),
    ("signal_old_name", GM, 'SIGNAL = "sys.lumen.gapps"', 'SIGNAL = "sys.lumen.gapps_addon"'),
    ("reader_no_signal", "release/ota/image/lumen_gapps_addon.sh", '  setprop sys.lumen.gapps "$sv"\n', ""),
    ("x50_keeps_base_reader", X50, "!image\tinclude\tgapps_addon_script.tsv\n", ""),
    ("x50_verify_base_reader", "devices/g0111/image/verify.tsv", "*\tadd\tsystem/etc/lumen/lumen_gapps_addon.sh\t",
     "*\tadd\tsystem/etc/lumen/other_reader.sh\t"),
    ("titan_reader_not_staged", layered.vendor_path(G, "lines/titan/titan.build.conf"), " release/ota/image/lumen_gapps_addon.sh ", " "),
    ("rs20_no_reader", RS20, "!image\tinclude\tgapps_addon_script.tsv\n", ""),
    ("hb_no_reader", HB, "lumen\tinstall\t0755\tlumen_gapps_addon.sh\t{sys}/etc/lumen/lumen_gapps_addon.sh\n", ""),
    # the one way out (build.conf gmsprops_off=<a written reason>)
    ("optout_no_words", BU, "    if len(reason.split()) < GMSPROPS_OFF_WORDS:", "    if False:"),
    ("optout_with_step", BU, "    if places:\n        return", "    if False:\n        return"),
    ("optout_ignored", BU, "    elif gms and not any(gms) and not d.raw.get(GMSPROPS_OFF):", "    elif gms and not any(gms):"),
    ("optout_unchecked", BU, '    off = gmsprops_off_problem(d.raw.get(GMSPROPS_OFF, ""), any(gms))', "    off = None"),
    ("optout_key_unknown", "tools/build/recipe.py", " gmsprops_off update_files", " update_files"),
    ("rs30_reader", RS30, "ota\tinclude\tgapps_addon.tsv\n", "*\tinclude\tgapps_addon.tsv\n"),
    ("reader_marker_missing", "release/ota/image/gapps_addon.tsv",
     "*\tappend\tgapps_addon_prop.txt\t{sys}/product/etc/build.prop\n", ""),
]


def one(m):
    name, rel, old, new = m
    w = tempfile.mkdtemp(prefix="gmspmut.")
    try:
        copied = {"tools", "devices", "vendors"}
        if rel.startswith("release/ota/image/"):
            copied.add("release")
        for d in sorted(copied):
            shutil.copytree(os.path.join(G, d), os.path.join(w, d), ignore=shutil.ignore_patterns("__pycache__"))
        for d in os.listdir(G):                 # the rest read only, as it is
            if d not in copied and d != ".git":
                os.symlink(os.path.join(G, d), os.path.join(w, d))
        if old:
            p = os.path.join(w, rel)
            layered.unfold(p)   # a descriptor of the copy as its own file (the file wins over the TOML table)
            text = open(p, encoding="utf-8").read()
            if text.count(old) != 1:
                return name, "broken (%d matches)" % text.count(old)
            open(p, "w", encoding="utf-8").write(text.replace(old, new))
        env = dict(os.environ, TMPDIR=w)
        r = subprocess.run(["bash", os.path.join(w, "tools/devices/test/gmsprops_image_test.sh")], env=env,
                           capture_output=True, text=True, timeout=900)
        if not old:
            return name, "control ok" if r.returncode == 0 else "control FAILS: " + r.stdout[-400:]
        fails = [ln for ln in r.stdout.split("\n") if ln.startswith("FAIL")]
        return name, ("killed (%s)" % (fails[0][5:90] if fails else "exit %d" % r.returncode)) if r.returncode else "ALIVE"
    finally:
        shutil.rmtree(w, ignore_errors=True)


def main(argv):
    ms = [m for m in M if not argv or m[0] in argv]
    res = []
    with ThreadPoolExecutor(max_workers=int(os.environ.get("MUT_JOBS", "6"))) as ex:
        res = list(ex.map(one, [("control", GM, "", "")] + ms))
    bad = 0
    for name, what in res:
        print("%-26s %s" % (name, what))
        bad += 0 if what.startswith(("killed", "control ok")) else 1
    print("gmsprops_mutate: %d of %d mutants killed%s" % (sum(w.startswith("killed") for _, w in res), len(ms),
                                                         "" if not bad else ", %d not" % bad))
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
