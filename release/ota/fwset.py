#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""fwset.py: the XGIMI set of a model for the Python tools, read from the one place it is kept, the Java module
vendors/xgimi/modules/lumen-fwcopy (FwModel rows, FwSet.NEVER and FwSet.DYNAMIC). The installer and the updater compile that
module; this reader lets ota_conf.py check devices/<codename>/ota.conf ab_ota_partitions against the same data instead
of a second copy (vendors/xgimi/modules/lumen-fwcopy/test FwListsTest pins both readers to one answer).

  fwset.py CODE...         print the update list of the model codes (one family, comma-separated) or exit 1
  fwset.py --last CODE...  print their last copy (what the updater copies itself before the switch; may be empty)
"""
import os
import re
import sys

HERE = os.path.dirname(os.path.realpath(__file__))   # through a linked tools/ (the test fixtures) to the tree
SRC = os.path.join(os.path.dirname(os.path.dirname(HERE)), "vendors", "xgimi", "modules", "lumen-fwcopy", "src", "org",
                   "lumen", "fwcopy")


def _strings(expr):
    """the text of a Java expression made of string literals joined by +"""
    return "".join(re.findall(r'"((?:[^"\\]|\\.)*)"', expr))


def _csv(expr):
    t = _strings(expr)
    return [x for x in t.split(",") if x] if t else []


def load(src=SRC):
    """{family: {"codes": [...], "stock": [...], "pairs": [...], "keep": [...], "refusal": bool, "install_only": [...],
    "last_copy": [...], "post_writes": [PostWrite constant names]}},
    NEVER, DYNAMIC"""
    m = open(os.path.join(src, "FwModel.java"), encoding="utf-8").read()
    s = open(os.path.join(src, "FwSet.java"), encoding="utf-8").read()
    consts = {}
    for name, expr in re.findall(r"static final List<String> (\w+) = list\((.*?)\);", m, re.S):
        consts[name] = _csv(expr)
    rows = {}
    for body in re.findall(r"public static final FwModel \w+ = new FwModel\((.*?)\);", m, re.S):
        first, rest = body.split(",", 1)
        fam = _strings(first)
        args = [a.strip() for a in re.findall(r"list\(\"[^)]*\"\)|PostWrite\.\w+|[A-Z0-9]+_[A-Z]+|null|\"(?:[^\"\\]|\\.)*\"(?:\s*\+\s*\"(?:[^\"\\]|\\.)*\")*", rest)]
        # after the eight values: the partitions the vendor's post-install step writes (PostWrite rows), never in the
        # update list (update_engine cannot write them)
        posts = [a for a in args[8:] if a.startswith("PostWrite.")]
        args = args[:8] + [a for a in args[8:] if not a.startswith("PostWrite.")]
        def val(a):
            return _csv(a[5:-1]) if a.startswith("list(") else consts.get(a, [])
        if len(args) != 8:
            raise ValueError("FwModel.java: the row of " + fam + " has " + str(len(args)) + " values, 8 wanted")
        rows[fam] = {"codes": val(args[0]), "stock": val(args[1]), "pairs": val(args[2]), "keep": val(args[3]),
                     "refusal": args[4] != "null", "install_only": val(args[6]), "last_copy": val(args[7]),
                     "post_writes": posts}
    def arr(name):
        g = re.search(r"List<String> " + name + r" = Collections\.unmodifiableList\(Arrays\.asList\((.*?)\)\);", s, re.S)
        if g is None:
            raise ValueError("FwSet.java has no list " + name)
        return re.findall(r'"([a-z0-9_]+)"', g.group(1))
    return rows, arr("NEVER") + arr("POST_ONLY"), arr("DYNAMIC")


def _row(codes, src):
    rows, never, dyn = load(src)
    fams = {f for f, r in rows.items() for c in codes if c in r["codes"]}
    if len(fams) != 1:
        return None, never, dyn
    r = rows[fams.pop()]
    return (None if r["refusal"] else r), never, dyn


def _copied(r, never, dyn):
    return [n for n in r["stock"] if n not in never and n not in dyn and n in r["pairs"] and n not in r["keep"]]


def update_list(codes, src=SRC):
    """the update list (FwSet.updateList) of the family of these model codes; None when they name no family or
    several, or the family never copies"""
    r, never, dyn = _row(codes, src)
    if r is None:
        return None
    return [n for n in _copied(r, never, dyn) if n not in r["install_only"] and n not in r["last_copy"]]


def last_list(codes, src=SRC):
    """the last copy (FwSet.lastList): what the updater copies itself as the last step, never update_engine; None as
    update_list"""
    r, never, dyn = _row(codes, src)
    if r is None:
        return None
    return [n for n in _copied(r, never, dyn) if n in r["last_copy"]]


if __name__ == "__main__":
    last = sys.argv[1:2] == ["--last"]
    codes = sys.argv[2:] if last else sys.argv[1:]
    out = (last_list if last else update_list)(codes)
    if out is None:
        sys.exit("no XGIMI set for " + " ".join(codes))
    print(",".join(out))
