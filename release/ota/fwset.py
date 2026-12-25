#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""fwset.py: the XGIMI set of a model for the Python tools, read from the one place it is kept, the Java module
vendors/xgimi/modules/lumen-fwcopy (FwModel rows, FwSet.NEVER and FwSet.DYNAMIC). The installer and the updater compile that
module; this reader lets ota_conf.py check devices/<codename>/ota.conf ab_ota_partitions against the same data instead
of a second copy (vendors/xgimi/modules/lumen-fwcopy/test FwListsTest pins both readers to one answer). A row is named
by its word, `layout` in the table [installer] of its models.
"""
import os
import re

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
    """{family: {"stock": [...], "pairs": [...], "keep": [...], "install_only": [...], "last_copy": [...],
    "post_writes": [PostWrite constant names]}}, NEVER, DYNAMIC"""
    m = open(os.path.join(src, "FwModel.java"), encoding="utf-8").read()
    s = open(os.path.join(src, "FwSet.java"), encoding="utf-8").read()
    consts = {}
    for name, expr in re.findall(r"static final List<String> (\w+) = list\((.*?)\);", m, re.S):
        consts[name] = _csv(expr)
    rows = {}
    for body in re.findall(r"public static final FwModel \w+ = new FwModel\((.*?)\);", m, re.S):
        first, rest = body.split(",", 1)
        fam = _strings(first)
        args = [a.strip() for a in re.findall(r"list\(\"[^)]*\"\)|PostWrite\.\w+|[A-Z0-9]+_[A-Z]+|\"(?:[^\"\\]|\\.)*\"(?:\s*\+\s*\"(?:[^\"\\]|\\.)*\")*", rest)]
        # after the six values: the partitions the vendor's post-install step writes (PostWrite rows), never in the
        # update list (update_engine cannot write them)
        posts = [a for a in args[6:] if a.startswith("PostWrite.")]
        args = args[:6] + [a for a in args[6:] if not a.startswith("PostWrite.")]
        def val(a):
            return _csv(a[5:-1]) if a.startswith("list(") else consts.get(a, [])
        if len(args) != 6:
            raise ValueError("FwModel.java: the row of " + fam + " has " + str(len(args)) + " values, 6 wanted")
        rows[fam] = {"stock": val(args[0]), "pairs": val(args[1]), "keep": val(args[2]), "install_only": val(args[4]),
                     "last_copy": val(args[5]), "post_writes": posts}
    def arr(name):
        g = re.search(r"List<String> " + name + r" = Collections\.unmodifiableList\(Arrays\.asList\((.*?)\)\);", s, re.S)
        if g is None:
            raise ValueError("FwSet.java has no list " + name)
        return re.findall(r'"([a-z0-9_]+)"', g.group(1))
    return rows, arr("NEVER") + arr("POST_ONLY"), arr("DYNAMIC")


def _copied(r, never, dyn):
    return [n for n in r["stock"] if n not in never and n not in dyn and n in r["pairs"] and n not in r["keep"]]


def update_list(family, src=SRC):
    """the update list (FwSet.updateList) of the family; None for a word that no row has"""
    rows, never, dyn = load(src)
    r = rows.get(family)
    return None if r is None else [n for n in _copied(r, never, dyn) if n not in r["install_only"] and n not in r["last_copy"]]


def last_list(family, src=SRC):
    """the last copy (FwSet.lastList): what the updater copies itself as the last step, never update_engine; None as
    update_list"""
    rows, never, dyn = load(src)
    r = rows.get(family)
    return None if r is None else [n for n in _copied(r, never, dyn) if n in r["last_copy"]]
