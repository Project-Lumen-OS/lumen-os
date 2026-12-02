#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""javasrc.py: the small Java source reader of legacy2junit.py and assert_parity.py (no parser library on the hosts):
balanced brackets that skip strings, chars and comments, top-level argument splitting, method bodies, the assertion
calls of the old harnesses (ok(what, cond), eq(what, want, got)) and of their Truth form."""
import re

OPEN = {"(": ")", "{": "}", "[": "]"}
CLOSE = {v: k for k, v in OPEN.items()}


def skip_literal(s, i):
    """Index after a string, char, text block or comment starting at i, or i when there is none."""
    if s.startswith('"""', i):
        j = s.find('"""', i + 3)
        return j + 3
    c = s[i]
    if c in "\"'":
        j = i + 1
        while s[j] != c:
            j += 2 if s[j] == "\\" else 1
        return j + 1
    if s.startswith("//", i):
        j = s.find("\n", i)
        return len(s) if j < 0 else j
    if s.startswith("/*", i):
        return s.find("*/", i + 2) + 2
    return i


def match(s, i):
    """Index of the bracket closing the one at s[i]."""
    stack = [s[i]]
    j = i + 1
    while stack:
        k = skip_literal(s, j)
        if k != j:
            j = k
            continue
        c = s[j]
        if c in OPEN:
            stack.append(c)
        elif c in CLOSE:
            if stack[-1] != CLOSE[c]:
                raise ValueError("unbalanced %r at %d" % (c, j))
            stack.pop()
        j += 1
    return j - 1


def split_args(s):
    """Top-level comma split of an argument list text (without the outer parentheses)."""
    out, depth, start, j = [], 0, 0, 0
    while j < len(s):
        k = skip_literal(s, j)
        if k != j:
            j = k
            continue
        c = s[j]
        if c in OPEN:
            depth += 1
        elif c in CLOSE:
            depth -= 1
        elif c == "," and depth == 0:
            out.append(s[start:j])
            start = j + 1
        j += 1
    out.append(s[start:])
    return [a.strip() for a in out]


def norm(expr):
    """An expression with its whitespace normalised (line breaks and indentation of a wrapped argument)."""
    def code(t):
        t = re.sub(r"\s+", " ", t)
        return re.sub(r"\s*([()\[\],.+\-*/<>=!&|?:])\s*", r"\1", t)

    out, j, start = [], 0, 0
    while j < len(expr):
        k = skip_literal(expr, j)
        if k != j:
            out.append(code(expr[start:j]))
            lit = expr[j:k]
            if not lit.startswith(("//", "/*")):
                out.append(lit)
            j = start = k
            continue
        j += 1
    out.append(code(expr[start:]))
    return "".join(out).strip()


def code_positions(s, rx):
    """Matches of rx outside strings and comments."""
    hits, j = [], 0
    spans = []
    while j < len(s):
        k = skip_literal(s, j)
        if k != j:
            spans.append((j, k))
            j = k
            continue
        j += 1
    for m in rx.finditer(s):
        if not any(a <= m.start() < b for a, b in spans):
            hits.append(m)
    return hits


METHOD = re.compile(r"(?m)^(?P<ind>[ \t]+)(?P<mods>(?:(?:public|private|protected|static|final|synchronized)\s+)*)"
                    r"(?P<ret>[\w<>\[\], .?]+?)\s+(?P<name>\w+)\s*\((?P<params>[^()]*)\)\s*(?:throws\s+[\w., ]+)?\s*\{")


def methods(s):
    """Class-level methods: [(name, params, start of the signature line, index of '{', index of '}', indent)]."""
    out = []
    for m in code_positions(s, METHOD):
        if m.group("ret").strip() in ("new", "return", "else") or m.group("name") in ("if", "for", "while", "switch",
                                                                                    "catch", "synchronized"):
            continue
        b = m.end() - 1
        out.append((m.group("name"), m.group("params"), m.start(), b, match(s, b), m.group("ind")))
    return out


def enclosing(meths, pos):
    """The innermost method around pos (the last one starting before it that ends after it)."""
    best = None
    for name, _, start, b, e, _ in meths:
        if b < pos < e and (best is None or start > best[1]):
            best = (name, start)
    return best[0] if best else None


def arg_spans(s, o, e):
    """(start, end) of each top-level argument between the brackets at o and e, whitespace trimmed."""
    spans, depth, start, j = [], 0, o + 1, o + 1
    while j < e:
        k = skip_literal(s, j)
        if k != j:
            j = k
            continue
        c = s[j]
        if c in OPEN:
            depth += 1
        elif c in CLOSE:
            depth -= 1
        elif c == "," and depth == 0:
            spans.append((start, j))
            start = j + 1
        j += 1
    spans.append((start, e))
    out = []
    for a, b in spans:
        while a < b and s[a].isspace():
            a += 1
        while b > a and s[b - 1].isspace():
            b -= 1
        out.append((a, b))
    return out


OLD_CALL = re.compile(r"(?<![\w.$])(ok|eq)\s*\(")
NEW_CALL = re.compile(r"(?<![\w.$])assertWithMessage\s*\(")


def old_asserts(s, eq_order=("want", "got")):
    """Assertion calls of an old harness file: [dict(kind, what, want, got|cond, pos, method)]; eq_order names the
    roles of eq's second and third parameter."""
    meths = methods(s)
    out = []
    for m in code_positions(s, OLD_CALL):
        line_start = s.rfind("\n", 0, m.start()) + 1
        if re.match(r"\s*(?:(?:public|private|protected|static|final)\s+)*(?:void|boolean)\s+(ok|eq)\s*\(",
                    s[line_start:m.end()]):
            continue
        o = m.end() - 1
        e = match(s, o)
        args = split_args(s[o + 1:e])
        kind = m.group(1)
        if enclosing(meths, m.start()) in ("ok", "eq"):
            continue    # the harness's own eq calling its ok
        d = {"kind": kind, "pos": m.start(), "end": e + 1, "method": enclosing(meths, m.start()), "what": args[0],
             "what_span": arg_spans(s, o, e)[0]}
        if kind == "ok":
            if len(args) != 2:
                raise ValueError("ok( with %d arguments at %d" % (len(args), m.start()))
            d["cond"] = args[1]
        else:
            if len(args) != 3:
                raise ValueError("eq( with %d arguments at %d" % (len(args), m.start()))
            d[eq_order[0]] = args[1]
            d[eq_order[1]] = args[2]
        out.append(d)
    return out


TRUTH_TAIL = re.compile(r"\s*\.\s*that\s*\(")


def new_asserts(s):
    """assertWithMessage(what).that(x).isTrue() / .isEqualTo(want) calls of a converted file, same dicts."""
    meths = methods(s)
    out = []
    for m in code_positions(s, NEW_CALL):
        o = m.end() - 1
        e = match(s, o)
        what = s[o + 1:e]
        t = TRUTH_TAIL.match(s, e + 1)
        if not t:
            raise ValueError("assertWithMessage without .that( at %d" % m.start())
        o2 = t.end() - 1
        e2 = match(s, o2)
        subject = s[o2 + 1:e2]
        rest = re.match(r"\s*\.\s*(isTrue|isEqualTo)\s*\(", s[e2 + 1:])
        if not rest:
            raise ValueError("unknown Truth check at %d" % m.start())
        o3 = e2 + 1 + rest.end() - 1
        e3 = match(s, o3)
        d = {"pos": m.start(), "end": e3 + 1, "method": enclosing(meths, m.start()), "what": what.strip(),
             "what_span": arg_spans(s, o, e)[0]}
        if rest.group(1) == "isTrue":
            d["kind"] = "ok"
            d["cond"] = subject.strip()
        else:
            d["kind"] = "eq"
            d["got"] = subject.strip()
            d["want"] = s[o3 + 1:e3].strip()
        out.append(d)
    return out


def key(d):
    """What an assertion checks, independent of the harness: kind, message, expressions."""
    if d["kind"] == "ok":
        return ("ok", norm(d["what"]), norm(d["cond"]))
    return ("eq", norm(d["what"]), norm(d["want"]), norm(d["got"]))
