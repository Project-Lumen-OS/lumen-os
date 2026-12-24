#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""image_plan.py: what the image of a model gets from this tree, for the checks that need no image.

The build in image-plan writes down for every model what its system layer does, row by row
(image-plan/layer/plans/<model>.tsv, format in image-plan/layer/FORMAT.md), and `./gradlew check` refuses a plan that is
not what the recipes give. So a check of the sources asks the plan and not the recipes.

  image_plan.py models                 the models that have an image
  image_plan.py files MODEL            path in the image <TAB> file of this tree
  image_plan.py word MODEL NAME        one value of the model, "" when it has none
"""
import os
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
PLANS = os.path.join("image-plan", "layer", "plans")
COLUMNS = ("operation", "by", "path", "source", "value", "mode", "uid", "gid", "label")


class Plan:
    """The plan of one model. rows: a dict of COLUMNS for each row, in the order in which they work."""

    def __init__(self, root, model):
        self.model, self.flags, self.words, self.rows = model, set(), {}, []
        with open(os.path.join(root, PLANS, model + ".tsv"), encoding="utf-8") as f:
            lines = f.read().splitlines()
        if not lines or lines[0] != "layer-plan\t2":
            raise ValueError("%s: not a plan of format 2" % model)
        head = lines.index("\t".join(COLUMNS))
        for line in lines[1:head]:
            key, _, value = line.partition("\t")
            if key == "flag":
                self.flags.add(value)
            else:
                self.words[key.removeprefix("word.")] = value
        self.rows = [dict(zip(COLUMNS, line.split("\t"))) for line in lines[head + 1:]]

    def files(self):
        """{path in the image: file of this tree} of every file that the layer places. A file that the build makes or
        fetches (made/, inputs/) is none of this tree."""
        return {r["path"]: r["source"] for r in self.rows
                if r["operation"] == "file" and not r["source"].startswith(("made/", "inputs/"))}

    def sources(self):
        """Every file of this tree that a row names."""
        return sorted({s for r in self.rows for s in r["source"].split(",")
                       if s not in ("", "-") and not s.startswith(("made/", "inputs/"))})

    def has(self, operation, by=None, path=None):
        return [r for r in self.rows if r["operation"] == operation and by in (None, r["by"]) and path in (None, r["path"])]


def models(root=ROOT):
    return sorted(f[:-4] for f in os.listdir(os.path.join(root, PLANS)) if f.endswith(".tsv"))


def plan(model, root=ROOT):
    return Plan(root, model)


def main(a):
    if a == ["models"]:
        print("\n".join(models()))
    elif len(a) == 2 and a[0] == "files":
        print("\n".join("%s\t%s" % x for x in sorted(plan(a[1]).files().items())))
    elif len(a) == 3 and a[0] == "word":
        print(plan(a[1]).words.get(a[2], ""))
    else:
        print(__doc__, file=sys.stderr)
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
