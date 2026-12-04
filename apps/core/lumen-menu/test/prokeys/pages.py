#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Remote keys given a professional picture setting (2026-11-30, lumen-menu ProKeys): the DEVICE pages.

The X50 family's professional page is built from its profile (test/ProKeyRuleTest checks every row). The other families
build theirs in code: the page a MenuController.Pages class returns for PICTURE_PRO (the gmpf families' ProPicture, the
Play 6 page). A key can be given only a row with a name (Row.setKey), so every setting row of such a page must have
one, no name twice on a page, and the page must tell a waiting key when its values are read (Page.valuesShown at the
end of its apply). Every Pages class of the tree that answers PICTURE_PRO is checked, no list of models or files.

    python3 pages.py GSI_ROOT        exit 1 on a missing or repeated name or a page that never says it was read
"""
import os
import re
import sys

VALUE_ROWS = ("ToggleRow", "ChoiceRow", "SliderRow", "P6ChoiceRow", "P6SliderRow")


def java_files(root):
    for base, dirs, files in (w for top in ("apps", "vendors") for w in os.walk(os.path.join(root, top))):
        dirs[:] = [d for d in dirs if d not in ("test", "build", ".git")]
        for f in files:
            if f.endswith(".java"):
                yield os.path.join(base, f)


def body(text, start):
    """The block that opens at the first '{' from start, braces balanced (strings ignored roughly)."""
    i = text.index("{", start)
    depth = 0
    for j in range(i, len(text)):
        if text[j] == "{":
            depth += 1
        elif text[j] == "}":
            depth -= 1
            if depth == 0:
                return text[i:j + 1]
    raise ValueError("unbalanced block")


def no_comments(code):
    """The code with its comments blanked (same length): a '(' in a comment must not count."""
    code = re.sub(r"/\*.*?\*/", lambda m: " " * len(m.group(0)), code, flags=re.S)
    return re.sub(r"//[^\n]*", lambda m: " " * len(m.group(0)), code)


def statements(block):
    """The block's statements, split at ';' outside parentheses (comments and string contents do not count)."""
    block = no_comments(block)
    mask = re.sub(r'"(?:\\.|[^"\\])*"', lambda m: '"' + "x" * (len(m.group(0)) - 2) + '"', block)
    out, depth, start = [], 0, 0
    for i, ch in enumerate(mask):
        if ch == "(":
            depth += 1
        elif ch == ")":
            depth -= 1
        elif ch == ";" and depth == 0:
            out.append(block[start:i])
            start = i + 1
    return out


def rows_of(code, page_var):
    """(variable, row class, opens a page) of every row added to page_var, in order."""
    decl = dict((m.group(2), m.group(1)) for m in re.finditer(r"\b(\w+Row)\s+(\w+)\s*=\s*new\s+\1\b", code))
    out = []
    for st in statements(code):
        m = re.search(r"\b%s\.add\(\s*(?:new\s+(\w+)|(\w+)\s*\))" % re.escape(page_var), st)
        if not m:
            continue
        cls = m.group(1) or decl.get(m.group(2), "?")
        if cls in ("HeaderRow", "TextRow"):
            continue
        a = re.search(r"(?:^|[\s{])(\w+)(\[\w+\])?\s*=\s*(?:\w+\s*\?\s*)?(?:\(\s*)?\w*\s*%s\.add\(" % re.escape(page_var), st)
        var = (a.group(1) + ("[]" if a.group(2) else "")) if a else None
        out.append((var, cls, ".setChevron(false)" not in st))
    return out


def check_page(path, code, page_var, apply_code, problems):
    rows = rows_of(code, page_var)
    keys = []
    for var, cls, chevron in rows:
        setting = cls in VALUE_ROWS or (cls == "NavRow" and chevron)
        if not setting:
            continue
        if var is None:
            problems.append("%s: a %s on the professional page has no variable, so no name" % (path, cls))
            continue
        if var.endswith("[]"):
            v = var[:-2]
            m = re.search(r"for\s*\([^)]*\)\s*%s\[\w+\]\.setKey\((\w+)\[\w+\]\)" % re.escape(v), code)
            arr = m and re.search(r"String\[\]\s+%s\s*=\s*\{([^}]*)\}" % re.escape(m.group(1)), code)
            if not arr:
                problems.append("%s: the rows %s have no names" % (path, v))
                continue
            keys += re.findall(r'"([^"]+)"', arr.group(1))
            continue
        m = re.search(r"\b%s\.setKey\(\"([^\"]+)\"\)" % re.escape(var), code)
        if not m:
            problems.append("%s: the %s %s of the professional page has no name (setKey)" % (path, cls, var))
            continue
        keys.append(m.group(1))
    dup = sorted(set(k for k in keys if keys.count(k) > 1))
    if dup:
        problems.append("%s: names twice on the professional page: %s" % (path, dup))
    if not re.search(r"\b\w+\.valuesShown\(\)", apply_code):
        problems.append("%s: the professional page never says its values were read (valuesShown)" % path)
    return keys


def need(m, what):
    if m is None:
        raise SystemExit("FAIL the check cannot read %s: teach it" % what)
    return m


def profile_built(files, root, problems):
    """The pages built from the profile (MenuController.addRow, the X50 family's picture.settings): every row named by
    its feature id, every picture slider by its own, and the pages say when their values were read."""
    mc = next((f for f, t in files.items() if re.search(r"\bclass MenuController\b", t)), None)
    if mc is None:
        problems.append("no MenuController")
        return
    text = no_comments(files[mc])
    rel = os.path.relpath(mc, root)
    add = body(text, need(re.search(r"private void addRow\(Page p, FeatureId f\)\s*", text), "addRow").end() - 1)
    if not re.search(r"featureOf\.put\(row, f\);\s*if \(row instanceof Row\) \(\(Row\) row\)\.setKey\(f\.id\);", add):
        problems.append("%s: addRow does not name every row by its feature id (setKey(f.id))" % rel)
    if not re.search(r"SliderRow sr = p\.add\(new SliderRow\([^;]*;\s*sr\.setKey\(id\.id\);", add):
        problems.append("%s: the picture sliders have no names (setKey(id.id))" % rel)
    ap = body(text, need(re.search(r"private void apply\(MenuState st\)\s*", text), "apply(MenuState)").end() - 1)
    if not re.search(r"for \(Page p : subPages\.values\(\)\) p\.valuesShown\(\);", ap):
        problems.append("%s: its pages never say their values were read (valuesShown in apply)" % rel)
    else:
        print("ok   %s: rows named by their feature, pages say when read" % rel)


def main(root):
    problems, checked = [], []
    files = {p: open(p, encoding="utf-8").read() for p in java_files(root)}
    for path, text in files.items():
        if "implements MenuController.Pages" not in text or "case PICTURE_PRO:" not in text:
            continue
        rel = os.path.relpath(path, root)
        case = need(re.search(r"case PICTURE_PRO:\s*return\s+([^;]+);", text), rel).group(1).strip()
        if case == "pro().page":                        # the gmpf families: the shared ProPicture page
            pp = need(next((f for f, t in files.items() if re.search(r"\bclass ProPicture\b", t)), None), "ProPicture")
            src = files[pp]
            ctor = body(src, src.index("ProPicture(Context app"))
            apply_code = body(src, src.index("private void apply(State st)"))
            name = os.path.relpath(pp, root)
            if name not in [c[0] for c in checked]:
                checked.append((name, check_page(name, ctor, "page", apply_code, problems)))
        elif case == "pro()":                             # a page built by the Pages class itself
            m = need(re.search(r"private Page pro\(\)\s*", text), rel + " pro()")
            code = body(text, m.end() - 1)
            var = need(re.search(r"Page (\w+) = new Page\(", code), rel + " pro() page").group(1)
            am = need(re.search(r"private void applyPro\(\)\s*", text), rel + " applyPro()")
            checked.append((rel, check_page(rel, code, var, body(text, am.end() - 1), problems)))
        else:
            problems.append("%s: PICTURE_PRO answers %r, a page this check does not know: teach it" % (rel, case))
    profile_built(files, root, problems)
    for name, keys in checked:
        print("ok   %s: %d settings with a name: %s" % (name, len(keys), " ".join(keys)))
    if not checked:
        problems.append("no Pages class answers PICTURE_PRO")
    for p in problems:
        print("FAIL " + p)
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1] if len(sys.argv) > 1 else "."))
