#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""dump_reader.py: the JMGO reader of a unit dump folder (vendors/jmgo/vendor.conf extract.*). A dump folder is what the
tester's read-only dump script writes: partitions/<name>.img, logs/getprop.txt; a folder with the unpacked stock
vendor (fs/vendor) next to it, or --vendor DIR, gives the vendor files. Lumen reads only the output formats of
vendors/xgimi/tools/extract.py (the kinds' formats are Lumen's, the reader is the vendor's).

  dump_reader.py stock-facts DUMP [--vendor DIR]   KIND KEY VALUE EVIDENCE rows: props, the fstab, the HALs
  dump_reader.py remotes DUMP --vendor DIR         NAME VENDOR_ID PRODUCT_ID KEYMAP rows of the stock key layouts
  dump_reader.py keylayouts --vendor DIR --labels LABELS [--map MAP] OUT
                                                   every stock key layout with the lines whose key label the
                                                   Lumen system knows (LABELS: one KEYCODE name a line, from the
                                                   base's framework); a JMGO label (JMGO_STATUS, FOUCS_POSITIVE...)
                                                   would make Android refuse the whole file. MAP (vendors/jmgo/
                                                   keylayout_map.tsv): JMGO LABEL<TAB>Lumen LABEL rows, the JMGO
                                                   keys whose stock action Lumen gives under a known label; their
                                                   lines are kept with that label, every other JMGO label dropped
Exit 0 green, 1 red, 2 usage.
"""
import argparse
import glob
import os
import re
import sys

PROPS = ("ro.boot.jmgo.device ro.product.device ro.jmgo.platform ro.board.platform ro.boot.hardware ro.vndk.version "
         "ro.build.fingerprint ro.vendor.build.fingerprint ro.product.cpu.abilist ro.zygote ro.kernel.version "
         "ro.dalvik.vm.enable_uffd_gc ro.boot.selinux ro.boot.verifiedbootstate ro.boot.vbmeta.device_state "
         "ro.boot.dynamic_partitions ro.virtual_ab.enabled ro.virtual_ab.compression.enabled ro.crypto.type "
         "ro.crypto.metadata.enabled ro.adb.secure").split()


def getprop(dump):
    out = {}
    for ln in open(os.path.join(dump, "logs", "getprop.txt"), encoding="utf-8", errors="replace"):
        m = re.match(r"^\[([^\]]+)\]: \[(.*)\]$", ln.strip())
        if m:
            out[m.group(1)] = m.group(2)
    return out


def stock_facts(dump, vendor):
    rows = []
    gp = getprop(dump)
    for k in PROPS:
        if k in gp:
            rows.append(("prop", k, gp[k], "logs/getprop.txt"))
    if vendor:
        for f in sorted(glob.glob(os.path.join(vendor, "etc", "fstab.*"))):
            for ln in open(f, encoding="utf-8"):
                p = ln.split()
                if len(p) >= 5 and not ln.startswith("#") and p[1] in ("/system", "/data", "/metadata", "/vendor"):
                    rows.append(("fstab", p[1], " ".join(p[2:5]), "vendor/etc/" + os.path.basename(f)))
        for f in sorted(glob.glob(os.path.join(vendor, "etc", "vintf", "manifest", "*.xml"))
                        + glob.glob(os.path.join(vendor, "etc", "vintf", "manifest.xml"))):
            s = open(f, encoding="utf-8", errors="replace").read()
            for m in re.finditer(r'<hal format="(\w+)"[^>]*>(.*?)</hal>', s, re.S):
                name = re.search(r"<name>(.*?)</name>", m.group(2)).group(1)
                rows.append(("hal", name, m.group(1), "vendor/etc/vintf/" + os.path.relpath(f, os.path.join(vendor, "etc", "vintf"))))
    seen, uniq = set(), []
    for r in rows:   # one row per KIND KEY (a HAL with two interfaces is one fact)
        if (r[0], r[1]) not in seen:
            seen.add((r[0], r[1]))
            uniq.append(r)
    return uniq


def kl_name(path):
    m = re.match(r"^Vendor_([0-9a-f]{4})_Product_([0-9a-f]{4})\.kl$", os.path.basename(path))
    return m.groups() if m else None


def remotes(vendor):
    rows = []
    for f in sorted(glob.glob(os.path.join(vendor, "usr", "keylayout", "*.kl"))):
        ids = kl_name(f)
        if ids:
            rows.append(("jmgo-" + "-".join(ids), "0x" + ids[0], "0x" + ids[1], "vendor/usr/keylayout/" + os.path.basename(f)))
    return rows


def label_map(path, known):
    """JMGO label -> Lumen label rows of MAP (comments and blank lines skipped); a target Lumen does not know is red."""
    m = {}
    for ln in open(path, encoding="utf-8") if path else ():
        p = ln.split("\t")
        if not ln.strip() or ln.startswith("#"):
            continue
        if len(p) < 2 or p[1].strip() not in known or p[0] in m:
            raise ValueError("%s: bad row %r (JMGO label, a label the Lumen system knows, once each)" % (path, ln))
        m[p[0].strip()] = p[1].strip()
    return m


def keylayouts(vendor, labels, out, mapping=None):
    known = {ln.strip() for ln in open(labels, encoding="utf-8") if ln.strip()}
    lumen = label_map(mapping, known)
    os.makedirs(out, exist_ok=True)
    n = 0
    for f in sorted(glob.glob(os.path.join(vendor, "usr", "keylayout", "*.kl"))):
        keep, dropped, mapped = [], [], []
        for ln in open(f, encoding="utf-8", errors="replace"):
            p = ln.split()
            if p and p[0] == "key":
                at = 3 if len(p) > 3 and p[1] == "usage" else 2
                label = p[at] if len(p) > at else ""
                if label not in known and label in lumen:
                    mapped.append("%s=%s" % (label, lumen[label]))
                    ln = re.sub(r"(?<=\s)%s(?=\s|$)" % re.escape(label), lumen[label], ln, count=1)
                elif label not in known:
                    dropped.append(label)
                    continue
            keep.append(ln.rstrip("\r\n"))
        head = ["# %s of the stock JMGO vendor (dump_reader.py keylayouts): the lines whose key label the Lumen"
                % os.path.basename(f), "# system knows; dropped: %s" % (" ".join(sorted(set(dropped))) or "none")]
        if mapped:
            head.append("# JMGO keys under the Lumen label of their stock action (vendors/jmgo/keylayout_map.tsv): %s"
                        % " ".join(sorted(set(mapped))))
        with open(os.path.join(out, "jmgo_" + os.path.basename(f)), "w", encoding="utf-8") as o:
            o.write("\n".join(head + keep) + "\n")
        n += 1
    return n


def main(argv):
    ap = argparse.ArgumentParser()
    ap.add_argument("kind", choices=("stock-facts", "remotes", "keylayouts"))
    ap.add_argument("arg", nargs="?")
    ap.add_argument("out", nargs="?")
    ap.add_argument("--vendor")
    ap.add_argument("--labels")
    ap.add_argument("--map")
    a = ap.parse_args(argv)
    vendor = a.vendor or (a.arg and os.path.isdir(os.path.join(a.arg, "fs", "vendor")) and os.path.join(a.arg, "fs", "vendor"))
    if a.kind == "keylayouts":
        if not (vendor and a.labels and a.arg):
            ap.error("keylayouts needs --vendor DIR --labels FILE [--map MAP] OUT")
        print("keylayouts: %d files" % keylayouts(vendor, a.labels, a.arg, a.map))
        return 0
    if not a.arg:
        ap.error("DUMP missing")
    rows = stock_facts(a.arg, vendor) if a.kind == "stock-facts" else remotes(vendor or "")
    if not rows:
        print("%s: nothing read from %s" % (a.kind, a.arg), file=sys.stderr)
        return 1
    print("# %s of a JMGO unit dump (vendors/jmgo/tools/dump_reader.py)" % a.kind)
    for r in rows:
        print("\t".join(r))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
