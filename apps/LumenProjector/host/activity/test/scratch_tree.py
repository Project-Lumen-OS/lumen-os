#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""scratch_tree.py: the scratch tree of the X50 menu and game mutators (menu_mutate.py, game_mutate.py).

apps/, vendors/, devices/ and tools/ are hard links of the checkout's files (tracked and untracked, not the ignored ones), every
other top-level entry is a symlink. A mutant replaces a file through write(), which breaks the link first, so the
checkout is never written: the CI runs these mutators next to the others on one checkout (tools/ci/mutants.tsv), and
one of them editing the profiles in place turned the suites of the others red."""
import os
import shutil
import subprocess
import tempfile

WALK = ("apps", "vendors", "devices", "tools")


def make(g):
    """A scratch copy of the tree G under TMPDIR; returns its root (remove it with drop())."""
    root = tempfile.mkdtemp(prefix="x50mut.")
    for e in os.listdir(g):
        if e != ".git" and e not in WALK:
            os.symlink(os.path.join(g, e), os.path.join(root, e))
    out = subprocess.run(["git", "-C", g, "ls-files", "-z", "-co", "--exclude-standard", "--"] + list(WALK),
                         capture_output=True, check=True).stdout.decode()
    for f in out.split("\0"):
        s = os.path.join(g, f)
        if not f or not os.path.lexists(s) or (os.path.isdir(s) and not os.path.islink(s)):
            continue
        d = os.path.join(root, f)
        os.makedirs(os.path.dirname(d), exist_ok=True)
        if os.path.islink(s):
            os.symlink(os.readlink(s), d)
            continue
        try:
            os.link(s, d)
        except OSError:            # another file system: a plain copy
            shutil.copy2(s, d)
    return root


def write(path, text):
    """Replace the file at PATH by TEXT as a new file (never through a hard link into the checkout)."""
    mode = os.stat(path).st_mode
    os.remove(path)
    with open(path, "w", encoding="utf-8") as fh:
        fh.write(text)
    os.chmod(path, mode)


def drop(root):
    shutil.rmtree(root, ignore_errors=True)
