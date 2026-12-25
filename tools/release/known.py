#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""known.py: which versions of each model are out or were, as GitHub has them: the list by which the plan of the images counts.

    known.py FILE

GitHub is the only place that knows it. A release is `out`. A tag of a version without one that everybody sees is `gone`: withdraw.sh has made its release a draft, or
prune.py has taken its files away. Its number stays taken, because somebody may still run it. Tags that belong to no version of a model, such as those of the update channels, are
left out. The table has the columns tag, model, version and state."""
import os
import sys

sys.dont_write_bytecode = True
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import github  # noqa: E402
import model  # noqa: E402
import naming  # noqa: E402

HEAD = ("tag", "model", "version", "state")


def known(hub):
    out = {r["tag_name"] for r in hub.all("releases") if not r["draft"]}
    tags = out | {t["name"] for t in hub.all("tags")}
    rows = []
    for tag in sorted(tags):
        of = naming.of_tag(tag)
        if of:
            rows.append((tag,) + of + ("out" if tag in out else "gone",))
    return rows


def main(argv):
    if len(argv) != 1:
        print(__doc__, file=sys.stderr)
        return 2
    try:
        rows = known(github.GitHub(model.REPO))
    except github.Failed as e:
        print("known: %s" % e, file=sys.stderr)
        return 1
    with open(argv[0], "w", encoding="utf-8") as f:
        f.write("".join("\t".join(r) + "\n" for r in [HEAD] + rows))
    print("known: %d versions of %d models" % (len(rows), len({r[1] for r in rows})))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
