#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""The DSU installer's model x stock version table, read from its source (nothing built, nothing run).

apps/live-installer/src/org/lumen/dsuinstall/Revisions.java is the one table of which (model code, stock version)
may take a real install from a DSU try (LIVE), a check and a dry run only (DRY), or nothing (REFUSE). The computer
installer's lib/devices.conf (MODELS_OK, MODELS_CHECK_ONLY) and the Lumen Installer's signed list of projectors
(tools/devices/installer_index.py, built from the registry and this table) must say the same; the host tests compare
them with what this prints, so a switch moved in one place only turns them red.
    python3 tools/devices/test/dsu_revisions.py PROFILE        one line per row with an exact version:
                                                                '<live|dry|refuse> <model> v<version>'
    python3 tools/devices/test/dsu_revisions.py PROFILE --check-only
                                                                the models whose rows are all DRY (none LIVE),
                                                                space separated, in table order
    python3 tools/devices/test/dsu_revisions.py PROFILE --start-models
                                                                the models of this table whose trial the Lumen
                                                                Installer's list starts with the install open, space
                                                                separated
A verdict is 'RevisionVerdict.X' or 'FLAG ? RevisionVerdict.X : RevisionVerdict.Y' with FLAG a 'public static final boolean' of the class.
A model with both LIVE and DRY rows is an error (exit 2): the computer installer's switch is per model.
"""
import os
import re
import sys
from pathlib import Path

G = Path(os.path.abspath(__file__)).parents[3]
REV = G / "apps" / "live-installer" / "src" / "org" / "lumen" / "dsuinstall" / "Revisions.java"

def _index_models(profile, want):
    """the models of the Lumen Installer's list of projectors (a fresh build from the registry) for this profile:
    want 'start' = trial and install open, 'trial-only' = trial, install closed"""
    sys.path.insert(0, str(G / "tools" / "devices"))
    import installer_index
    return installer_index.models_of(installer_index.build(serial=1), profile, want)


def start_models(profile):
    return _index_models(profile, "start")


def trial_only(profile):
    return _index_models(profile, "trial-only")


# one row of the table: profile, model code, stock version, verdict (or a flag's ternary), stock product
ROW = r'row\("([a-z0-9]+)", "([A-Z][0-9]{4})", [^,]+, (ANY|"[0-9.]+"), ([^,]+), ("[^"]*"|null),'


def rows(profile):
    src = REV.read_text(encoding="utf-8")
    flags = dict(re.findall(r"public static final boolean ([A-Z0-9_]+) = (true|false);", src))
    out = []
    for prof, model, ver, expr, _ in re.findall(ROW, src):
        if prof != profile:
            continue
        expr = expr.strip()
        m = re.match(r"([A-Z0-9_]+) \? RevisionVerdict\.([A-Z]+) : RevisionVerdict\.([A-Z]+)$", expr)
        if m:
            if m.group(1) not in flags:
                sys.exit("dsu_revisions: unknown flag %s in %s" % (m.group(1), REV))
            verdict = m.group(2) if flags[m.group(1)] == "true" else m.group(3)
        else:
            m = re.match(r"RevisionVerdict\.([A-Z]+)$", expr)
            if not m:
                sys.exit("dsu_revisions: cannot read the verdict %r in %s" % (expr, REV))
            verdict = m.group(1)
        out.append((verdict.lower(), model, None if ver == "ANY" else "v" + ver.strip('"')))
    if not out:
        sys.exit("dsu_revisions: no rows of profile %s in %s" % (profile, REV))
    return out


def products(profile):
    """{model: stock product name} of the table's live and dry-run rows (one product per model, else exit 2)"""
    src = REV.read_text(encoding="utf-8")
    named = [(m, None if p == "null" else p.strip('"')) for prof, m, _, _, p in re.findall(ROW, src) if prof == profile]
    rs = rows(profile)
    if [m for m, _ in named] != [m for _, m, _ in rs]:
        sys.exit("dsu_revisions: cannot read the products of profile %s in %s" % (profile, REV))
    out = {}
    for (verdict, m, _), (_, p) in zip(rs, named):
        if verdict in ("live", "dry") and out.setdefault(m, p) != p:
            sys.exit("dsu_revisions: model %s has the products %s and %s" % (m, out[m], p))
    return out


def main(argv):
    if len(argv) not in (2, 3) or (len(argv) == 3 and argv[2] not in ("--check-only", "--start-models")):
        sys.exit(__doc__)
    rs = rows(argv[1])
    order = []
    for _, m, _ in rs:
        if m not in order:
            order.append(m)
    if len(argv) == 2:
        for v, m, ver in rs:
            if ver:
                print(v, m, ver)
        return 0
    if argv[2] == "--check-only":
        out = []
        for m in order:
            vs = {v for v, mm, _ in rs if mm == m and v != "refuse"}
            if vs == {"live", "dry"}:
                print("dsu_revisions: model %s has LIVE and DRY rows: the computer installer's switch is per model" % m,
                      file=sys.stderr)
                return 2
            if vs == {"dry"}:
                out.append(m)
        print(" ".join(out))
        return 0
    start = start_models(argv[1])
    print(" ".join(x for x in order if x in start))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
