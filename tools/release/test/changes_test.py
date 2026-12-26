#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""changes_test.py: tools/release/changes.py (the notes of the next release, one file per change) in a throwaway git
repository: two notes added in two commits are shown and folded newest first at the top of CHANGELOG-next.md's list
and deleted; a note that is no list is red in check. And every file of the real folder is a list."""
import os
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
TOOL = os.path.join(os.path.dirname(HERE), "changes.py")
fails = []


def check(ok, what):
    print(("ok   " if ok else "FAIL ") + what)
    if not ok:
        fails.append(what)


def git(root, *a):
    subprocess.run(["git", "-C", root, "-c", "user.name=t", "-c", "user.email=t@t"] + list(a), check=True,
                   capture_output=True)


def run(root, *a):
    p = subprocess.run([sys.executable, "-B", TOOL] + list(a) + [root], capture_output=True, text=True)
    return p.returncode, p.stdout


with tempfile.TemporaryDirectory() as d:
    git(d, "init", "-q")
    os.makedirs(os.path.join(d, "changes"))
    open(os.path.join(d, "CHANGELOG-next.md"), "w").write("# Next\n\n## Next beta\n\nEvery line ...\n\n- old one\n- old two\n")
    open(os.path.join(d, "changes", "README.md"), "w").write("notes\n")
    git(d, "add", "-A"); git(d, "commit", "-q", "-m", "seed", "--date=2026-12-01T00:00:00")
    open(os.path.join(d, "changes", "b-1.md"), "w").write("- B note\n")
    git(d, "add", "-A")
    subprocess.run(["git", "-C", d, "-c", "user.name=t", "-c", "user.email=t@t", "commit", "-q", "-m", "b"], check=True,
                   env=dict(os.environ, GIT_COMMITTER_DATE="2026-12-02T00:00:00"))
    open(os.path.join(d, "changes", "a-1.md"), "w").write("- A note\n  continued\n")
    git(d, "add", "-A")
    subprocess.run(["git", "-C", d, "-c", "user.name=t", "-c", "user.email=t@t", "commit", "-q", "-m", "a"], check=True,
                   env=dict(os.environ, GIT_COMMITTER_DATE="2026-12-03T00:00:00"))
    rc, out = run(d, "show")
    check(rc == 0 and out.split("\n")[:4] == ["- A note", "  continued", "- B note", "- old one"],
          "show: the newest note first, then the list of CHANGELOG-next.md (%r)" % out[:120])
    rc, out = run(d, "check")
    check(rc == 0 and "2 note(s), OK" in out, "check: two notes that are lists are OK")
    rc, out = run(d, "fold")
    text = open(os.path.join(d, "CHANGELOG-next.md")).read()
    check(rc == 0 and "- A note\n  continued\n- B note\n- old one\n- old two\n" in text and text.startswith("# Next\n\n## Next beta\n"),
          "fold: the notes newest first at the top of the first list (%r)" % text[:160])
    check(sorted(os.listdir(os.path.join(d, "changes"))) == ["README.md"], "fold: the folded notes are deleted")
    # the list as it stands today, without a heading of its own
    open(os.path.join(d, "CHANGELOG-next.md"), "w").write("# Next\n\nEvery line ...\n- old one\n")
    open(os.path.join(d, "changes", "d-1.md"), "w").write("- D note\n")
    git(d, "add", "-A"); git(d, "commit", "-q", "-m", "d")
    rc, out = run(d, "fold")
    check(rc == 0 and open(os.path.join(d, "CHANGELOG-next.md")).read() == "# Next\n\nEvery line ...\n- D note\n- old one\n",
          "fold: a list without a heading takes the notes at its top")
    open(os.path.join(d, "changes", "c-1.md"), "w").write("This is no list\n")
    rc, out = run(d, "check")
    check(rc == 1 and "not a list item: This is no list" in out, "check: a note that is no list is red")

rc, out = run(os.path.dirname(os.path.dirname(os.path.dirname(HERE))), "check")
check(rc == 0 and "changes: 0 note" not in out, "the files of this tree: " + out.strip())

print("changes_test: %s (%d failed)" % ("FAIL" if fails else "OK", len(fails)))
sys.exit(1 if fails else 0)
