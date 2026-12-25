#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""A PIT run of one module as numbers and a list (mutation testing).

  python3 tools/gradle/pit_report.py MUTATIONS_XML [--survivors] [--base OLD_MUTATIONS_XML]
                                     [--equivalents TSV [--check]] [--at-most N]

MUTATIONS_XML: build/gradle/<module>/reports/pitest/mutations.xml. Prints per class killed / survived / no coverage
and the total score; --survivors lists every mutant left (class, line, method, bytecode index, description); --base adds
the totals of an earlier run of the same module. --equivalents reads the module's test/pit-equivalents.tsv (mutants no
test can kill, each with its proof: class, method, line, index, description, reason) and splits the mutants left into
proven equivalent and open; with --check the exit code is 1 when a mutant is open or a row is stale (it names no mutant
left: a code change moved it or a new test killed it; a mutant whose run TIMED_OUT keeps its row, a timeout is no
test that kills it). --at-most is for a module without such a file: the exit code is 1 when more than N mutants are left.
"""
import argparse
import collections
import sys
import xml.etree.ElementTree as ET

LEFT = ("SURVIVED", "NO_COVERAGE")


def load(path):
    out = []
    for m in ET.parse(path).getroot().iter("mutation"):
        out.append({"cls": m.findtext("mutatedClass", "").rsplit(".", 1)[-1], "method": m.findtext("mutatedMethod"),
                    "line": int(m.findtext("lineNumber", "0")), "what": m.findtext("description"),
                    "mutator": m.findtext("mutator", "").rsplit(".", 1)[-1], "status": m.get("status"),
                    "index": m.findtext("indexes/index") or m.findtext("index") or ""})
    return out


def key(m):
    return (m["cls"], m["method"], str(m["line"]), str(m["index"]), m["what"])


def equivalents(path):
    """{key: reason} of a pit-equivalents.tsv (comment lines and the header skipped)."""
    out = {}
    with open(path, encoding="utf-8") as f:
        for n, raw in enumerate(f, 1):
            line = raw.rstrip("\n")
            if not line.strip() or line.startswith("#") or line.startswith("class\t"):
                continue
            cols = line.split("\t")
            if len(cols) != 6 or not cols[5].strip():
                raise SystemExit("%s:%d: want 6 tab-separated columns with a reason" % (path, n))
            k = tuple(cols[:5])
            if k in out:
                raise SystemExit("%s:%d: the same mutant twice" % (path, n))
            out[k] = cols[5]
    return out


def totals(ms):
    n = len(ms)
    killed = sum(1 for m in ms if m["status"] not in LEFT)
    return n, killed, sum(1 for m in ms if m["status"] == "NO_COVERAGE")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("xml")
    ap.add_argument("--survivors", action="store_true")
    ap.add_argument("--base")
    ap.add_argument("--equivalents")
    ap.add_argument("--check", action="store_true")
    ap.add_argument("--at-most", type=int)
    a = ap.parse_args()
    if a.check and not a.equivalents:
        ap.error("--check needs --equivalents")
    ms = load(a.xml)
    per = collections.defaultdict(collections.Counter)
    for m in ms:
        per[m["cls"]]["killed" if m["status"] not in LEFT else m["status"].lower()] += 1
    print("%-24s %6s %8s %11s" % ("class", "killed", "survived", "no_coverage"))
    for c in sorted(per):
        print("%-24s %6d %8d %11d" % (c, per[c]["killed"], per[c]["survived"], per[c]["no_coverage"]))
    n, k, nc = totals(ms)
    print("total %d mutants, killed %d (%d%%), survived %d, no coverage %d" % (n, k, round(100 * k / n), n - k - nc, nc))
    if a.base:
        bn, bk, bnc = totals(load(a.base))
        print("base  %d mutants, killed %d (%d%%), no coverage %d" % (bn, bk, round(100 * bk / bn), bnc))
    left = sorted((m for m in ms if m["status"] in LEFT), key=lambda m: (m["cls"], m["line"], int(m["index"] or 0)))
    eq = equivalents(a.equivalents) if a.equivalents else {}
    open_ = [m for m in left if key(m) not in eq]
    if a.survivors:
        for m in left:
            print("%s %s:%d %s #%s %s%s" % (m["status"][:2], m["cls"], m["line"], m["method"], m["index"], m["what"],
                                           "  (equivalent)" if key(m) in eq else ""))
    bad = 0
    if a.equivalents:
        # a row whose mutant ended TIMED_OUT is no stale row: a timeout is no test that kills it (on a loaded host an
        # equivalent mutant's run can pass PIT's time limit; CI runs 47701472277 and 47706222504 went red so)
        timed = {key(m) for m in ms if m["status"] == "TIMED_OUT"}
        for s in sorted(set(eq) & timed):
            print("TIMED %s:%s %s #%s %s (equivalent row, the run timed out: kept)" % (s[0], s[2], s[1], s[3], s[4]))
        stale = sorted(set(eq) - {key(m) for m in left} - timed)
        proven = len(left) - len(open_)
        print("left %d: proven equivalent %d, open %d; killed of the killable %d%%"
              % (len(left), proven, len(open_), round(100 * k / max(1, n - proven))))
        for m in open_:
            print("OPEN  %s:%d %s #%s %s" % (m["cls"], m["line"], m["method"], m["index"], m["what"]))
        for s in stale:
            print("STALE %s:%s %s #%s %s (no such mutant left: drop or move the row)" % (s[0], s[2], s[1], s[3], s[4]))
        bad = len(open_) + len(stale)
    if a.at_most is not None:
        print("left %d, at most %d%s" % (len(left), a.at_most, ": lower lumen.mutantsLeft of the module" if len(left) < a.at_most else ""))
        if len(left) > a.at_most:
            return 1
    return 1 if a.check and bad else 0


if __name__ == "__main__":
    sys.exit(main())
