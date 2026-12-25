#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""stage.py: one stage of a release for the images that the owner has approved, on the computer that publishes. image-plan/ci/release.sh starts it, after the task
imageStage has asked GitHub about the approval and laid the images down. By hand the same steps are ./gradlew releaseRun, releaseGo, releasePublish and liveCatalogue.

    stage.py STAGE RELEASES WORD HANDOVER COMMIT REPORT

RELEASES/WORD is the folder of these images: models.tsv with a model and its version in each line, images/ and the work folder of wave.py. COMMIT is the
one that the images were made from. REPORT gets a line for each model, without a path or the name of a computer.

    take             update packages, notes, sums and a dry run. Nothing goes out
    release          the files of each model
    ota              the update channels, the stable channel of a version without a mark, and then the large files here are thrown away
    live-catalogue   the lists of Lumen OS Live, out of what is out now

It ends with 0 when all of it is done, with 3 when only a signature is missing, and else with 1. A signature that is missing holds nobody: the same stage starts again
when the computer with the keys has answered, and does what is left. The approval of the owner stands for the word of wave.py go: his approval names the digest of
exactly these images, and the word that is written here has the digest of each.
"""
import os
import shutil
import sys

sys.dont_write_bytecode = True
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import catalogue  # noqa: E402
import github  # noqa: E402
import naming  # noqa: E402
import signature  # noqa: E402
import wave  # noqa: E402

UNTIL = {"take": "dry", "release": "release", "ota": "clean"}
STAGES = (*UNTIL, "live-catalogue")


def models_of(place, rows):
    """the models of these images. Each has to be the version that wave.tsv gives out next: one table decides, not two"""
    with open(os.path.join(place, "models.tsv"), encoding="utf-8") as f:
        mine = dict(line.rstrip("\n").split("\t") for line in f)
    for m, version in mine.items():
        if m not in rows or rows[m]["next"] != version:
            raise wave.Stop("the image of %s is %s, and wave.tsv gives out %s" % (m, version, rows[m]["next"] if m in rows else "nothing"))
    return mine


def releases(stage, place, handover, commit, rows, say):
    mine = models_of(place, rows)
    work = os.path.join(place, "work")
    if stage == "release":
        for m, version in mine.items():
            wave.go(rows, work, m, naming.tag(m, version), commit)
    out = wave.walk(rows, list(mine), work, os.path.join(place, "images"), handover, stage != "take", UNTIL[stage])
    for m, (step, why) in out.items():
        print("%s at %s: %s" % (m, step, why or "done"))
        say("%s %s: %s" % (m, mine[m], "done" if why is None else "waits for the signature (%s)" % step if isinstance(why, wave.Unsigned) else "stopped at %s, the reason is in the log" % step))
    reasons = [why for _, why in out.values() if why]
    if not reasons and stage == "ota":
        shutil.rmtree(os.path.join(place, "images"), ignore_errors=True)
    return 0 if not reasons else 3 if all(isinstance(why, wave.Unsigned) for why in reasons) else 1


def live(releases_folder, handover, say):
    try:
        changed = catalogue.run(os.path.join(releases_folder, "catalogue"), handover, None, github.GitHub(catalogue.REPO), True)
    except signature.Waits as e:
        print("the lists wait for their signature: %s" % e)
        say("the lists of Lumen OS Live wait for their signature")
        return 3
    say("the lists of Lumen OS Live are %s" % ("out" if changed else "right already"))
    return 0


def main(argv):
    if len(argv) != 6 or argv[0] not in STAGES:
        print(__doc__, file=sys.stderr)
        return 2
    stage, folder, word, handover, commit, report = argv
    said = []
    try:
        if stage != "take" and not os.environ.get("GH_TOKEN"):
            raise wave.Stop("GH_TOKEN is not set")
        code = live(folder, handover, said.append) if stage == "live-catalogue" else releases(stage, os.path.join(folder, word), handover, commit, naming.wave(), said.append)
    except (wave.Stop, signature.Refused, github.Failed, OSError, ValueError, KeyError, SystemExit) as e:
        print("STAGE_STOPPED: %s" % e)
        said.append("%s stopped, the reason is in the log" % stage)
        code = 1
    with open(report, "w", encoding="utf-8") as f:
        f.write("".join("* %s\n" % line for line in said))
    print({0: "STAGE_OK", 3: "STAGE_WAITS"}.get(code, "STAGE_RED") + " " + stage)
    return code


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
