#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""dsu_apex_mutate.py: mutants of how the in-trial installer (apps/live-installer) reads files of a STOCK APEX: the
in-process ext4 reader (Ext4.java), the engine's stock resolver for /apex/NAME/... (Engine.Stock), and the reason the
check prints (Blobs.collect). Live Z9X 2026-11-11: the check failed with "libstagefright_foundation.so: not found in the
stock slot" because the stock VNDK APEX was reachable only through a loop mount. Each mutant breaks one rule in a
scratch copy of the app; the apex-ext4 cases of DsuTests (ApexExt4Tests.java, -Donly=apex-ext4) must turn red for
every one of them. Never touches the tree it reads.

    python3 tools/devices/test/dsu_apex_mutate.py                  every mutant
    MUT_ONLY=ext4_ python3 tools/devices/test/dsu_apex_mutate.py   only mutants whose name starts so
    LF_STOCK_VNDK_APEX=PATH                                         the real stock VNDK APEX for the real-bytes cases
"""
import os
import shutil
import subprocess
import sys
import tempfile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import dsu_z9x_mutate  # noqa: E402  (copy_app, sources: the app with its lumen-snapshot module)

HERE = os.path.dirname(os.path.abspath(__file__))
GSI = os.path.abspath(os.path.join(HERE, "..", "..", ".."))
S = "src/org/lumen/dsuinstall/"
E, X, B = S + "Engine.java", S + "Ext4.java", S + "Blobs.java"
STOCKAPEX = os.environ.get("LF_STOCK_VNDK_APEX", "")

# name, file, old, new[, why it is equivalent] (one anchor each, must occur exactly once)
MUTANTS = [
    # ---- the engine: which way a stock APEX is read, where its files go, links, reasons
    ("engine_loop_mount_again", E, "if (Ext4.isExt4(pl.file, pl.offset, pl.size)) {", "if (false) {"),
    ("engine_extract_outside_roots", E, "File out = new File(apexRoots.get(name), in.substring(1));",
     "File out = new File(d.workDir(), in.substring(1));"),
    ("engine_abs_link_as_relative", E,
     'String t = x.linkTarget(next);\n                    StringBuilder n = new StringBuilder(t.startsWith("/") ? t : parent + "/" + t);',
     'String t = x.linkTarget(next);\n                    StringBuilder n = new StringBuilder(parent + "/" + t);'),
    ("engine_apex_reason_dropped", E,
     'if (match) apexWhy.put(name, "the stock APEX " + f.getName() + " cannot be read: " + e.getMessage());', ""),
    ("engine_missing_file_reason_dropped", E,
     'if (ino == null) { because("the stock APEX " + name + " (" + apexFrom.get(name) + ") has no " + in.substring(1)); return null; }',
     "if (ino == null) return null;"),
    ("engine_system_ext_via_running", E, 'Arrays.asList("system_ext", "product", "vendor", "odm");',
     'Arrays.asList("product", "vendor", "odm");'),
    ("engine_stale_tree_kept", E, "                            wipeTree(files);\n", ""),
    ("blobs_reason_dropped", B, 'if (w != null) why = p + ": " + w;', ""),
    # ---- the ext4 reader
    ("ext4_block_size_fixed", X, "blockSize = 1024 << (int) logBs;", "blockSize = 4096;"),
    ("ext4_gdt_after_block_0", X, "long gdt = (firstDataBlock + 1) * blockSize + g * descSize;", "long gdt = blockSize + g * descSize;"),
    ("ext4_desc_size_32", X, "descSize = b64 ? Bin.u16le(sb, 0xFE) : 32;", "descSize = 32;"),
    ("ext4_unknown_features_read", X, "if ((incompat & ~INCOMPAT_OK) != 0)", "if (false)"),
    ("ext4_no_indirect", X, "for (int lvl = 1; lvl <= 3 && next[0] < need; lvl++)", "for (int lvl = 1; lvl <= 0 && next[0] < need; lvl++)"),
    ("ext4_no_double_indirect", X, "for (int lvl = 1; lvl <= 3 && next[0] < need; lvl++)", "for (int lvl = 1; lvl <= 1 && next[0] < need; lvl++)"),
    ("ext4_hole_not_counted", X, "if (ptr == 0) { next[0] += span; return; }", "if (ptr == 0) { return; }"),
    ("ext4_extent_tree_flat", X, "extents(block(leaf), 0, depth - 1, level + 1, out);", ""),
    ("ext4_dir_by_name_length", X, "                p += rec;\n", "                p += (8 + nl + 3) & ~3;\n"),
    ("ext4_fast_link_as_blocks", X,
     "if ((in.flags & (FL_EXTENTS | FL_INLINE_DATA)) == 0 && in.size < 60) t = Bin.slice(in.block, 0, (int) in.size);\n        else t = read(in, 4096);",
     "t = read(in, 4096);"),
    ("ext4_inline_read_as_blocks", X,
     'if ((in.flags & FL_INLINE_DATA) != 0) throw new IOException("ext4: inode " + in.ino + " keeps its data inline (not supported)");', ""),
    ("ext4_size_high_ignored", X, "size |= Bin.u32le(in, 0x6C) << 32;", "size |= 0;",
     "files of 4 GiB and more only; APEX files are far below (the reader also caps a file at 64 MiB)"),
    ("ext4_unwritten_as_data", X, "if (r[3] == 1) continue;   // unwritten extent: zeros", "",
     "mke2fs never writes unwritten extents and fresh image blocks are zero anyway"),
]


def run(cmd, cwd):
    return subprocess.run(cmd, cwd=cwd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)


def tests(tree, jh):
    cls = os.path.join(tree, "cls")
    shutil.rmtree(cls, ignore_errors=True)
    r = run([os.path.join(jh, "bin", "javac"), "-nowarn", "-d", cls] + dsu_z9x_mutate.sources(tree), tree)
    if r.returncode != 0:
        return "compile", r.stdout
    r = run([os.path.join(jh, "bin", "java"), "-Davbtool=" + os.path.join(GSI, "tools/sign/third_party/avbtool.py"),
             "-Dgsi=" + GSI, "-Dstockapex=" + STOCKAPEX, "-Donly=apex-ext4", "-cp", cls, "org.lumen.dsuinstall.DsuTests"], tree)
    return ("green" if r.returncode == 0 else "red"), r.stdout


def main():
    jh = dsu_z9x_mutate.jdk()
    only = os.environ.get("MUT_ONLY", "").split()
    w = tempfile.mkdtemp(prefix="dsu_apex_mut.")
    try:
        tree = dsu_z9x_mutate.copy_app(w)
        st, out = tests(tree, jh)
        if st != "green":
            print("BASELINE not green (%s):\n%s" % (st, dsu_z9x_mutate.red_report(out)))
            return 2
        print("baseline green", flush=True)
        killed = alive = equiv = 0
        for m in MUTANTS:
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
            st, out = tests(tree, jh)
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
