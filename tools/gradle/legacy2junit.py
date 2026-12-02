#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""legacy2junit.py: turn an old main() test harness into a JUnit 5 + Truth test class, mechanically
("Migrating a module").

    python3 tools/gradle/legacy2junit.py OLD.java NEW.java

What it does, and nothing else:
  1. every ok(what, cond) becomes assertWithMessage(what).that(cond).isTrue(), every eq(what, want, got) becomes
     assertWithMessage(what).that(got).isEqualTo(want) (the order of eq's parameters is read from its definition:
     (what, got, want) harnesses exist); the argument texts are kept byte for byte;
  2. the ok / eq definitions and the pass/fail counters go, and so do main()'s summary line and System.exit;
  3. main() becomes the test methods:
       calls   main only calls methods without arguments (SignalTest): each of them becomes a @Test method;
       blocks  main is a list of cases, each opened by a top-level // comment (OkHoldTest): each case becomes a
               @Test method named after its comment, the locals declared before the first case become constants;
       other   main does more (reads fixtures, passes arguments): it is kept as `void main_TODO()` with a TODO and
               the tool exits 3; split it by hand, then prove the result with assert_parity.py.
  4. imports of Truth's assertWithMessage and JUnit's @Test are added.
An eq whose expected value is evaluated with a side effect after the old order (want before got) would change
meaning when Truth evaluates got first: such calls are listed (exit 4) for a look; constants and literals are fine.
Prove every conversion with tools/gradle/assert_parity.py (same assertions, same order, same run counts).
"""
import re
import sys

import javasrc as J

SUMMARY = re.compile(r"System\.(out\.println|exit)\s*\(|if\s*\(\s*fails\b")
COUNTERS = re.compile(r"(?m)^[ \t]*(?:private\s+)?static\s+int\s+(?:fails|oks|checks|passed|failed)"
                      r"(?:\s*,\s*(?:fails|oks|checks|passed|failed))*\s*;[ \t]*\n")


def eq_order(src):
    """The roles of eq's 2nd and 3rd parameter, from its definition (want, got by default)."""
    for name, params, *_ in J.methods(src):
        if name == "eq":
            ps = [p.split()[-1] for p in params.split(",")]
            if len(ps) == 3:
                a, b = ps[1].lower(), ps[2].lower()
                if a in ("got", "actual", "have", "is") or b in ("want", "expected", "should", "exp"):
                    return ("got", "want")
    return ("want", "got")


def impure(expr):
    """True when an expected value may run code (a call other than a constructor of a plain value)."""
    t = J.norm(expr)
    t = re.sub(r'"(?:[^"\\]|\\.)*"', '""', t)
    return bool(re.search(r"[A-Za-z_]\w*\s*\(", t)) and not re.fullmatch(
        r"(?:(?:Integer|Long|Double|Float|Boolean|String|Character|Short|Byte)\.valueOf|List\.of|Set\.of|Map\.of|"
        r"Arrays\.asList|EnumSet\.of|Collections\.\w+|new [\w.<>]+)\(.*\)", t)


def rewrite_asserts(src, order):
    calls = J.old_asserts(src, order)
    flagged = []
    for d in sorted(calls, key=lambda d: -d["pos"]):
        if d["kind"] == "ok":
            new = "assertWithMessage(%s).that(%s).isTrue()" % (d["what"], d["cond"])
        else:
            if impure(d["want"]) and impure(d["got"]):
                flagged.append(d)
            new = "assertWithMessage(%s).that(%s).isEqualTo(%s)" % (d["what"], d["got"], d["want"])
        src = src[:d["pos"]] + new + src[d["end"]:]
    return src, len(calls), flagged


def drop_helpers(src):
    for name, params, start, b, e, ind in sorted(J.methods(src), key=lambda m: -m[2]):
        if name in ("ok", "eq") and params.strip().startswith("String"):
            end = e + 1
            if src[end:end + 1] == "\n":
                end += 1
            # a blank line left behind between two members: drop one
            if src[end:end + 1] == "\n" and src[start - 2:start] == "\n\n":
                end += 1
            src = src[:start] + src[end:]
    return COUNTERS.sub("", src)


def statements(body):
    """Top-level statements of a method body: [(comment lines above, statement text)]."""
    out, comment, j, n = [], [], 0, len(body)
    while j < n:
        while j < n and body[j] in " \t\n":
            j += 1
        if j >= n:
            break
        if body.startswith("//", j):
            e = body.find("\n", j)
            e = n if e < 0 else e
            comment.append(body[j:e])
            j = e
            continue
        start = j
        if body[j] == "{":
            j = J.match(body, j) + 1
        else:
            m = re.match(r"(for|while|if|try|switch)\b", body[j:])
            if m:
                j = stmt_end(body, j)
            else:
                while body[j] != ";":
                    k = J.skip_literal(body, j)
                    if k != j:
                        j = k
                        continue
                    if body[j] in J.OPEN:
                        j = J.match(body, j)
                    j += 1
                j += 1
        out.append((comment, body[start:j]))
        comment = []
    if comment:
        out.append((comment, ""))
    return out


def stmt_end(body, j):
    """End of one statement starting at j (a control statement with its body, a block or a simple statement)."""
    while body[j] in " \t\n":
        j += 1
    if body[j] == "{":
        return J.match(body, j) + 1
    m = re.match(r"(for|while|if|switch)\s*\(", body[j:])
    if m:
        o = j + m.end() - 1
        j = stmt_end(body, J.match(body, o) + 1)
        if m.group(1) == "if":
            e = re.match(r"\s*else\b", body[j:])
            if e:
                j = stmt_end(body, j + e.end())
        return j
    if body.startswith("try", j):
        j = stmt_end(body, j + 3)
        while True:
            c = re.match(r"\s*catch\s*\(", body[j:])
            f = re.match(r"\s*finally\b", body[j:])
            if c:
                j = stmt_end(body, J.match(body, j + c.end() - 1) + 1)
            elif f:
                j = stmt_end(body, j + f.end())
            else:
                return j
    while body[j] != ";":
        k = J.skip_literal(body, j)
        if k != j:
            j = k
            continue
        if body[j] in J.OPEN:
            j = J.match(body, j)
        j += 1
    return j + 1


def camel(comment, used):
    words = re.sub(r"\([^)]*\)", " ", " ".join(c.lstrip("/ ").strip() for c in comment))
    words = re.split(r"[:;,.(]", words)[0].replace("'s ", " ")
    ws = re.findall(r"[A-Za-z0-9]+", words)[:7] or ["case"]

    def mixed(w):
        return any(c.isupper() for c in w[1:]) and not w.isupper()
    name = (ws[0][:1].lower() + ws[0][1:] if mixed(ws[0]) else ws[0].lower()) + "".join(
        w if mixed(w) else w[:1].upper() + w[1:].lower() for w in ws[1:])
    if name[0].isdigit():
        name = "case" + name
    base, i = name, 2
    while name in used:
        name, i = "%s%d" % (base, i), i + 1
    used.add(name)
    return name


def dedent(text, n):
    return "\n".join(l[n:] if l.startswith(" " * n) else l for l in text.split("\n"))


def convert_main(src):
    main = next((m for m in J.methods(src) if m[0] == "main"), None)
    if main is None:
        return src, "none"
    name, params, start, b, e, ind = main
    body = src[b + 1:e]
    stmts = [(c, s) for c, s in statements(body) if not (s and SUMMARY.search(s) and "assertWithMessage" not in s)]
    end = e + 1 + (1 if src[e + 1:e + 2] == "\n" else 0)
    # the javadoc / comment lines right above main go with it
    while True:
        prev = src.rfind("\n", 0, start - 1) + 1
        if re.match(r"\s*(//|/\*\*|\*)", src[prev:start]) and prev < start:
            start = prev
        else:
            break
    calls = [re.fullmatch(r"(\w+)\(\);", s.strip()) for c, s in stmts if s]
    if stmts and all(calls) and not any(c for c, s in stmts):
        names = [m.group(1) for m in calls]
        src = src[:start] + src[end:].lstrip("\n") if src[start - 2:start] == "\n\n" else src[:start] + src[end:]
        for n in names:
            m = next(m for m in J.methods(src) if m[0] == n and not m[1].strip())
            sig = src[m[2]:m[3]]
            new = re.sub(r"\bstatic\s+", "", sig, count=1)
            new = m[5] + "@Test\n" + new
            src = src[:m[2]] + new + src[m[3]:]
        return src, "calls"
    if stmts and any(c for c, s in stmts):
        # blocks: statements before the first comment are shared locals
        first = next(i for i, (c, s) in enumerate(stmts) if c)
        consts = []
        for c, s in stmts[:first]:
            d = re.fullmatch(r"(?:final\s+)?([\w<>\[\]]+)\s+(\w+)\s*=\s*(.+);", s.strip(), re.S)
            if not d:
                return src, "other"
            consts.append("%sprivate static final %s %s = %s;\n" % (ind, d.group(1), d.group(2), d.group(3)))
        cases, used = [], set(m[0] for m in J.methods(src))
        for c, s in stmts[first:]:
            if c:
                cases.append([c, []])
            if s:
                cases[-1][1].append(s)
        out = consts[:]
        for c, ss in cases:
            if not ss:
                continue
            mname = camel(c, used)
            lines = [ind + l.strip() for l in c]
            if len(ss) == 1 and ss[0].startswith("{"):
                inner = ss[0][1:-1].strip("\n")
                inner = dedent(inner.rstrip(), 4).rstrip()
                code = inner
            else:
                code = ""
                for s in ss:
                    code += ind * 2 + s.strip() + "\n"
                code = code.rstrip()
            out.append("\n" + "\n".join(lines) + "\n" + ind + "@Test\n" + ind + "void " + mname + "() {\n" + code
                       + "\n" + ind + "}\n")
        src = src[:start] + "".join(out).lstrip("\n") + src[end:]
        return src, "blocks"
    return src, "other"


def wrap(src, width=120):
    """Lines the rewrite made longer than the tree's 120 columns: .that( and .isEqualTo( go on continuation lines."""
    out = []
    for line in src.split("\n"):
        if len(line) <= width or "assertWithMessage(" not in line:
            out.append(line)
            continue
        ind = re.match(r"\s*", line).group(0) + " " * 8
        parts = [line]
        for cut in (".that(", ".isEqualTo(", ".isTrue("):
            last = parts[-1]
            if len(last) <= width:
                break
            i = top_level(last, cut)
            if i > 0:
                parts[-1:] = [last[:i].rstrip(), ind + last[i:]]
        out.extend(parts)
    return "\n".join(out)


def top_level(line, cut):
    """Index of the last cut in line that is outside strings (-1)."""
    best, j = -1, 0
    while j < len(line):
        k = J.skip_literal(line, j) if line[j] in "\"'/" else j
        if k != j:
            j = k
            continue
        if line.startswith(cut, j):
            best = j
        j += 1
    return best


def add_imports(src):
    lines = ["import static com.google.common.truth.Truth.assertWithMessage;", "import org.junit.jupiter.api.Test;"]
    imps = list(re.finditer(r"(?m)^import .*;\n", src))
    block = "\n".join(lines[1:]) + "\n"
    if imps:
        at = imps[-1].end()
        sep = "\n" if imps[-1].group(0).startswith("import java") else ""
        src = src[:at] + sep + block + src[at:]
    else:
        pk = re.search(r"(?m)^package .*;\n", src)
        src = src[:pk.end()] + "\n" + block + src[pk.end():]
    pk = re.search(r"(?m)^package .*;\n\n?", src)
    return src[:pk.end()] + lines[0] + "\n\n" + src[pk.end():]


def convert(src):
    order = eq_order(src)
    src = drop_helpers(src)
    src, n, flagged = rewrite_asserts(src, order)
    src, mode = convert_main(src)
    src = add_imports(src)
    src = re.sub(r"(\bclass \w+[^{\n]*\{\n)\n+", r"\1", src)
    return wrap(src), n, flagged, mode


def main(argv):
    if len(argv) != 3:
        print(__doc__)
        return 2
    src = open(argv[1], encoding="utf-8").read()
    out, n, flagged, mode = convert(src)
    if mode == "other":
        m = next(m for m in J.methods(out) if m[0] == "main")
        sig = out[m[2]:m[3]]
        out = out[:m[2]] + m[5] + "// TODO split main into @Test methods by hand (legacy2junit.py: main does more than"\
            " call cases)\n" + sig + out[m[3]:]
    open(argv[2], "w", encoding="utf-8").write(out)
    print("%s: %d assertions rewritten, main: %s" % (argv[2], n, mode))
    for d in flagged:
        print("CHECK eq with a computed expected value (Truth evaluates got first): %s" % J.norm(d["what"])[:100])
    if mode == "other":
        return 3
    return 4 if flagged else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
