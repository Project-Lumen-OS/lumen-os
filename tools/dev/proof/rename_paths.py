#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""rename_paths.py: carry a branch over a tree step that moved paths (docs/architecture: the cleanup phases).

A map file (tools/dev/proof/maps/<step>.tsv) lists the moves of one step, one per line: OLD<TAB>NEW, where OLD and NEW
are repository paths of a folder or a file ('#' comments). The longest OLD that is a prefix of a path wins.

  rename_paths.py MAP --moves [--root GSI] [--dry]
      git mv every tracked file still under an OLD path to its NEW path (a file a branch added in an old folder)
  rename_paths.py MAP --text FILE... [--root GSI] [--dry]
      rewrite the OLD path strings in the given text files (an OLD followed by '/', the end of the word or a
      character that cannot continue a path), longest OLD first; binary files are left alone
  rename_paths.py MAP --since BASE [--root GSI] [--dry] [--frozen LIST]
      --moves, then --text on every file the branch changed since BASE (git diff --name-only BASE...HEAD, after
      the moves), except the files of LIST (one path per line: files whose bytes reach an APK or an image, left as
      they are)

Nothing is committed; the diff is the branch maintainer's to review. Exit 0 done, 1 error, 2 usage.
"""
import os
import re
import subprocess
import sys

PATH_CHAR = r"[A-Za-z0-9_.\-]"


def load_map(path):
    rows = []
    with open(path, encoding="utf-8") as f:
        for n, line in enumerate(f, 1):
            s = line.rstrip("\n")
            if not s.strip() or s.startswith("#"):
                continue
            w = s.split("\t")
            if len(w) != 2 or not w[0] or not w[1]:
                raise SystemExit("rename_paths: %s:%d: not OLD<TAB>NEW" % (path, n))
            rows.append((w[0].rstrip("/"), w[1].rstrip("/")))
    return sorted(rows, key=lambda r: -len(r[0]))


def new_path(rows, p):
    for old, new in rows:
        if p == old or p.startswith(old + "/"):
            return new + p[len(old):]
    return None


def git(root, *args):
    return subprocess.run(("git",) + args, cwd=root, capture_output=True, text=True, check=True).stdout


def moves(root, rows, dry):
    done = 0
    for p in git(root, "ls-files").splitlines():
        q = new_path(rows, p)
        if q and q != p:
            print("move %s -> %s" % (p, q))
            done += 1
            if not dry:
                os.makedirs(os.path.join(root, os.path.dirname(q)), exist_ok=True)
                git(root, "mv", p, q)
    return done


def pattern(rows):
    alts = "|".join(re.escape(old) for old, _ in rows)
    return re.compile("(%s)(?!%s)" % (alts, PATH_CHAR))


def text(root, rows, files, dry):
    rx, table, changed = pattern(rows), dict(rows), 0
    for rel in files:
        p = os.path.join(root, rel)
        if not os.path.isfile(p) or os.path.islink(p):
            continue
        raw = open(p, "rb").read()
        if b"\0" in raw:
            continue
        try:
            t = raw.decode("utf-8")
        except UnicodeDecodeError:
            continue
        n = rx.sub(lambda m: table[m.group(1)], t)
        if n != t:
            changed += 1
            print("text %s (%d)" % (rel, len(rx.findall(t))))
            if not dry:
                with open(p, "w", encoding="utf-8", newline="") as f:
                    f.write(n)
    return changed


def main(argv):
    if len(argv) < 2:
        print(__doc__)
        return 2
    m, rest = argv[0], argv[1:]
    root = os.getcwd()
    dry = "--dry" in rest
    rest = [a for a in rest if a != "--dry"]
    if "--root" in rest:
        i = rest.index("--root")
        root = os.path.abspath(rest[i + 1])
        del rest[i:i + 2]
    frozen = set()
    if "--frozen" in rest:
        i = rest.index("--frozen")
        frozen = {ln.strip() for ln in open(rest[i + 1], encoding="utf-8") if ln.strip()}
        del rest[i:i + 2]
    rows = load_map(m)
    if rest[:1] == ["--moves"]:
        print("rename_paths: %d moved" % moves(root, rows, dry))
    elif rest[:1] == ["--text"]:
        print("rename_paths: %d files rewritten" % text(root, rows, rest[1:], dry))
    elif rest[:1] == ["--since"] and len(rest) == 2:
        moves(root, rows, dry)
        files = [f for f in git(root, "diff", "--name-only", rest[1] + "...HEAD").splitlines()]
        files += git(root, "diff", "--name-only", "--cached").splitlines()
        files = sorted({new_path(rows, f) or f for f in files} - frozen)
        print("rename_paths: %d files rewritten" % text(root, rows, files, dry))
    else:
        print(__doc__)
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
