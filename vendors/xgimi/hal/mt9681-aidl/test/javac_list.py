#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""javac_list.py LIST A=DIR S=DIR G=DIR: the javac argument file of a compile list (test/javac_main.txt): every line's
S/, A/ or G/ prefix replaced by its folder, globs expanded (sorted), each path quoted (folders with blanks). A line
that names no file is an error: a moved source must fail here, not compile a smaller suite."""
import glob
import sys

roots = dict(a.split("=", 1) for a in sys.argv[2:])
out = []
for n, line in enumerate(open(sys.argv[1], encoding="utf-8"), 1):
    line = line.strip()
    if not line or line.startswith("#"):
        continue
    head, rest = line.split("/", 1)
    pat = roots[head].rstrip("/") + "/" + rest
    hits = sorted(glob.glob(glob.escape(roots[head].rstrip("/")) + "/" + rest))
    if not hits:
        sys.exit("javac_list: %s:%d names no file: %s" % (sys.argv[1], n, pat))
    out += hits
print("\n".join('"%s"' % p.replace("\\", "\\\\").replace('"', '\\"') for p in out))
