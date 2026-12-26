#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""changes.py: what the next release brings, one file per change (changes/README.md).

    python3 -B tools/release/changes.py show [ROOT]    changes/*.md, the newest first, then the list that CHANGELOG-next.md
                                                       already holds
    python3 -B tools/release/changes.py fold [ROOT]    folds changes/*.md into CHANGELOG-next.md (newest first, at the
                                                       top of its first list) and deletes them. A person starts it after a release
    python3 -B tools/release/changes.py check [ROOT]   every file is a list of '- ' lines

The order is the order in which they reached main (git log of the add).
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
    # the top of the first list: the first '- ' line, behind the first '## ' heading if there is one
    i = next((k for k, l in enumerate(lines) if l.startswith("## ")), 0)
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
