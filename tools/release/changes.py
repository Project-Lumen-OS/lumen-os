#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""changes.py: the notes of the next release, one file per change.

    python3 -B tools/release/changes.py show [GSI]    the notes of the next release: changes/*.md newest first, then
                                                      the list CHANGELOG-next.md already holds
    python3 -B tools/release/changes.py fold [GSI]    folds changes/*.md into CHANGELOG-next.md (newest first, at the
                                                      top of its first list) and deletes them; the release does this once
    python3 -B tools/release/changes.py check [GSI]   every note is a list of '- ' lines in plain English

Why: every branch wrote its line at the top of the same list in CHANGELOG-next.md, so two branches always touched the
same lines and the second one conflicted at landing (after an earlier change; 20 of 63 landings of
2026-12-09..15 edited the file). A branch now adds changes/<branch>.md (its own file: never a conflict); the release
folds them. The order is the order they reached main (git log of the add), the newest first like the list itself.
"""
import os
import subprocess
import sys

DIR = "changes"
NEXT = "CHANGELOG-next.md"


def notes(root):
    """[(path, text)] of changes/*.md, the newest first (by the time git added it, else by name)"""
    d = os.path.join(root, DIR)
    if not os.path.isdir(d):
        return []
    out = []
    for n in sorted(os.listdir(d)):
        if not n.endswith(".md") or n == "README.md":
            continue
        p = os.path.join(DIR, n)
        t = subprocess.run(["git", "-C", root, "log", "--diff-filter=A", "--format=%ct", "-1", "--", p],
                           capture_output=True, text=True).stdout.strip()
        out.append((int(t) if t else 2 ** 40, n, p, open(os.path.join(root, p), encoding="utf-8").read()))
    out.sort(key=lambda x: (-x[0], x[1]))
    return [(p, text) for _, _, p, text in out]


def bad_lines(text):
    """lines of a note that are no list item ('- ' at the start) or its continuation (indented), nor empty"""
    return [l for l in text.splitlines() if l.strip() and not l.startswith("- ") and not l.startswith("  ")]


def fold(root):
    path = os.path.join(root, NEXT)
    lines = open(path, encoding="utf-8").read().split("\n")
    # the top of the first list: the first '- ' line after the first '## ' heading
    i = next(k for k, l in enumerate(lines) if l.startswith("## "))
    while i < len(lines) and not lines[i].startswith("- "):
        i += 1
    add = []
    ns = notes(root)
    for p, text in ns:
        add += [l for l in text.rstrip("\n").split("\n") if l.strip()]
    lines[i:i] = add
    open(path, "w", encoding="utf-8").write("\n".join(lines))
    for p, _ in ns:
        subprocess.run(["git", "-C", root, "rm", "-q", "--", p], check=True)
    return len(ns), len(add)


def main(argv):
    if len(argv) < 2 or argv[1] not in ("show", "fold", "check"):
        sys.exit(__doc__)
    root = os.path.abspath(argv[2] if len(argv) > 2 else ".")
    if argv[1] == "show":
        for p, text in notes(root):
            sys.stdout.write(text if text.endswith("\n") else text + "\n")
        nxt = open(os.path.join(root, NEXT), encoding="utf-8").read().split("\n")
        print("\n".join(l for l in nxt if l.startswith("- ")))
    elif argv[1] == "check":
        red = [(p, b) for p, t in notes(root) for b in bad_lines(t)] + [(p, "(empty)") for p, t in notes(root) if not t.strip()]
        for p, b in red:
            print("changes: %s: not a list item: %s" % (p, b[:80]))
        print("changes: %d note(s), %s" % (len(notes(root)), "RED" if red else "OK"))
        return 1 if red else 0
    else:
        n, k = fold(root)
        print("changes: %d note(s), %d line(s) folded into %s" % (n, k, NEXT))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
