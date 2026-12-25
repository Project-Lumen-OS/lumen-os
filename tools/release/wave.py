#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""wave.py: the betas of wave.tsv, from the signed images to the releases, as one queue on one build computer.

    wave.py check [--tags FILE]             wave.tsv against the registry, and with the tag names of GitHub (one in a line) against what is out
    wave.py candidates [MODEL ...]          the lines `candidates` for the table [release] of each model.toml, without which no release version is built
    wave.py run --work DIR --images DIR [MODEL ...] [--publish] [--until STEP] [--handover DIR] [--free-gib N]
                                            every model as far as it gets, all of the table without a name. Run it again to go on
    wave.py status --work DIR [MODEL ...]   how far each model is and what it waits for
    wave.py go --work DIR MODEL TAG COMMIT  the go for this one model, after its dry run. Nothing is published without it
    wave.py again --work DIR MODEL STEP     forget STEP and what came after it

--images has what the build left: <model>-<stock>/system.img with its summary.tsv, one folder for each model. The steps are

    updates          image notes unsigned digests finish kit sums verify dry go release channel clean
    Lumen OS Live    image notes kit sums verify dry go release clean
    a stable         the same, and `stable` before clean

`image` asks check_finished.py, unsigned, finish and kit are those of ota.sh, verify and dry are verify.sh and publish.sh --dry-run.
`digests`, `sums` and `stable` wait for the computer with the keys: signature.py lays their small files into the hand-over folder (--handover, else
LUMEN_HANDOVER, else DIR/handover), a person starts tools/sign/sign_job.py there, and the next run of the queue takes the answer. `go` waits for a person,
and what comes after it runs with --publish and GH_TOKEN only: `release` and `channel` are the two halves of publish.sh, and `stable` is stable.py for a version
without a mark. `clean` takes the large files away and leaves the logs, the signed sums and live_before, which withdraw.sh wants. --until STEP goes no
further than this step.

Each step leaves one marker, DIR/<model>/done/<step>, with the sha256 of the image that it was made of. A step without a marker runs
again from its beginning, and a marker of another image stops the model. One model that stops does not stop the others. Each build
computer has a work folder and images of its own, and the order of the publication is the order in which somebody gives the go: the
groups of wave.tsv one after the other.
"""
import argparse
import fcntl
import os
import re
import shutil
import subprocess
import sys
import time

sys.dont_write_bytecode = True
H = os.path.dirname(os.path.abspath(__file__))
G = os.path.dirname(os.path.dirname(H))
sys.path[:0] = [H, os.path.join(G, "release", "ota"), os.path.join(G, "tools", "devices")]
import check_finished  # noqa: E402
import devices  # noqa: E402
import github  # noqa: E402
import model  # noqa: E402
import naming  # noqa: E402
import signature  # noqa: E402
import stable  # noqa: E402

ORDER = "image notes unsigned digests finish kit sums verify dry go release channel stable clean".split()
LIVE_ALONE = ("unsigned", "digests", "finish", "channel")     # what a release of Lumen OS Live alone has not
GIB = 1 << 30
# what the steps of one model write at most, as a multiple of its image: payload twice, package, the image that ota_extractor rebuilds
ROOM = {"ota": 5, "live": 2}
KEEP_BELOW = 1 << 20   # clean leaves the files of a kit that are smaller


class Stop(Exception):
    """this model cannot go on"""


class Wait(Exception):
    """this model waits for somebody"""


class Absent(Wait):
    """nothing of this model is on this computer"""


class Unsigned(Wait):
    """the computer with the keys has not answered yet"""


def tool(argv, log, env=None):
    """one program of the kit, its whole output in log -> (exit code, output)"""
    with open(log, "w", encoding="utf-8") as f:
        rc = subprocess.run(argv, cwd=G, stdout=f, stderr=subprocess.STDOUT, env=dict(os.environ, **(env or {}))).returncode
    with open(log, encoding="utf-8", errors="replace") as f:
        return rc, f.read()


# ------------------------------------------------------------------ the table
STABLE = 99      # stands behind every beta of its x.y.z


def number(version):
    """1.0.10-beta5 -> ((1, 0, 10), 5), the stable 1.0.10 -> ((1, 0, 10), STABLE), anything else -> (None, 0)"""
    m = re.fullmatch(r"(\d+)\.(\d+)\.(\d+)(?:-beta([1-9]\d*))?", version)
    return (tuple(int(x) for x in m.groups()[:3]), int(m.group(4) or STABLE)) if m else (None, 0)


def follows(last, new):
    """the next beta of the same x.y.z, its stable, or the first beta of a higher one"""
    (base, n), (before, k) = number(new), number(last)
    if before is None:
        return n == 1
    return base == before and (n == k + 1 or n == STABLE) and k != STABLE or base > before and n == 1


def table_problems(rows, tags=None):
    reg, out = devices.load(G), []
    for m, r in rows.items():
        if m not in reg:
            out.append("%s: no model of the registry" % m)
            continue
        base, n = number(r["next"])
        if not base or n > 49 and n != STABLE or r["next"].endswith("-beta%d" % STABLE):
            out.append("%s: %s is no beta from 1 to 49 and no stable" % (m, r["next"]))
        elif (r["last"] == "-") != (r["day"] == "-") or r["last"] != "-" and not re.fullmatch(r"20\d\d-\d\d-\d\d", r["day"]):
            out.append("%s: last and day belong together" % m)
        elif not follows(r["last"], r["next"]):
            out.append("%s: %s does not follow %s" % (m, r["next"], r["last"]))
        if r["way"] == "ota" and model.facts(m)["KIND"] != "ota":
            out.append("%s: takes no updates, its way is live" % m)
        if not r["group"].isdigit():
            out.append("%s: group %s is no number" % (m, r["group"]))
        if tags is not None:
            line = naming.line(m, tags)
            newest = naming.of_tag(line[0])[1] if line else "-"
            if newest != r["last"]:
                out.append("%s: the newest release is %s, the table says %s" % (m, newest, r["last"]))
    return out


def candidates(rows, names):
    """the lines for the table [release] of devices/<model>/model.toml: every stock of a model has its candidate, the image is the same one"""
    out = []
    for m in names:
        out += ["# devices/%s/model.toml" % m, "candidates = ["]
        out += ["    '%s %s %s'," % (stock, rows[m]["next"], rows[m]["decision"]) for stock in devices.get(G, m)["vendor_firmware"]] + ["]"]
    return out


# ------------------------------------------------------------------ one model of the queue
class Model:
    def __init__(self, work, row, images=None, publish=False, free=0, handover=None):
        self.row, self.code, self.version = row, row["model"], row["next"]
        self.facts = model.facts(self.code, self.version)
        self.work, self.dir, self.images, self.publish, self.free = work, os.path.join(work, self.code), images, publish, free
        self.handover = handover or os.environ.get("LUMEN_HANDOVER") or os.path.join(work, "handover")
        self.steps = [s for s in ORDER if (row["way"] == "ota" or s not in LIVE_ALONE) and (s != "stable" or number(self.version)[1] == STABLE)]
        self.out, self.kit = os.path.join(self.dir, "out"), os.path.join(self.dir, "kit")
        self.notes = os.path.join(self.dir, "notes")
        self.image = os.path.join(self.dir, "image", self.facts["IMAGE"] if row["way"] == "ota" else "system.img")

    def marker(self, step):
        return os.path.join(self.dir, "done", step)

    def done(self, step):
        if not os.path.isfile(self.marker(step)):
            return None
        with open(self.marker(step), encoding="utf-8") as f:
            return dict(x.rstrip("\n").split(" ", 1) for x in f)

    def next(self):
        return next((s for s in self.steps if self.done(s) is None), None)

    def mark(self, step):
        head = subprocess.run(["git", "-C", G, "rev-parse", "HEAD"], capture_output=True, text=True).stdout.strip() or "none"
        os.makedirs(os.path.join(self.dir, "done"), exist_ok=True)
        tmp = self.marker(step) + ".new"
        with open(tmp, "w", encoding="utf-8") as f:
            f.write("version %s\nimage %s\ntree %s\nat %s\n" % (self.version, self.sha, head, time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())))
        os.replace(tmp, self.marker(step))

    def run(self, until=None):
        """-> None when everything is done, or all up to the step until; Wait or Stop with the reason"""
        os.makedirs(os.path.join(self.dir, "log"), exist_ok=True)
        old = {s: d for s in self.steps for d in [self.done(s)] if d}
        if len({(d["version"], d["image"]) for d in old.values()}) > 1 or any(d["version"] != self.version for d in old.values()):
            raise Stop("its markers are about another version or image: wave.py again %s image" % self.code)
        self.sha = next(iter(old.values()))["image"] if old else None
        if old and "clean" not in old and (not os.path.isfile(self.image) or check_finished.sha256_file(self.image) != self.sha):
            raise Stop("%s is no longer the image of the steps before: wave.py again %s image" % (self.image, self.code))
        while self.next() and ORDER.index(self.next()) <= ORDER.index(until or ORDER[-1]):
            step, began = self.next(), time.time()
            getattr(self, "do_" + step)()
            self.mark(step)
            print("%s  %-7s %-15s %-8s %4d s" % (time.strftime("%H:%M:%S"), self.code, self.version, step, time.time() - began), flush=True)

    def call(self, step, argv, word):
        log = os.path.join(self.dir, "log", step + ".log")
        rc, said = tool(argv, log)
        if rc or not re.search(r"^(?:\S+ )?%s\b" % word, said, re.M):
            raise Stop("%s: %s (%s)" % (step, (said.strip().splitlines() or ["no answer"])[-1][:300], log))
        return said

    def room(self, size):
        free = shutil.disk_usage(self.work).free
        if free < self.free + size:
            raise Wait("room on the disk: %.1f GiB are free, this step wants %.1f and leaves %.0f" % (free / GIB, size / GIB, self.free / GIB))

    # ---- the steps
    def do_image(self):
        if not self.images:
            raise Wait("--images, the folder with the signed image")
        found = [d for d in sorted(os.listdir(self.images)) if d.rsplit("-", 1)[0] == self.code and os.path.isfile(os.path.join(self.images, d, "system.img"))]
        if not found:
            raise Absent("its signed image in %s" % self.images)
        if len(found) > 1:
            raise Stop("image: %s, which one is it" % " and ".join(found))
        src = os.path.join(self.images, found[0])
        self.room(ROOM[self.row["way"]] * os.path.getsize(os.path.join(src, "system.img")))
        shutil.rmtree(os.path.dirname(self.image), ignore_errors=True)
        os.makedirs(os.path.dirname(self.image))
        try:
            os.link(os.path.join(src, "system.img"), self.image)
        except OSError as e:
            raise Stop("image: --images and --work have to be on one file system (%s)" % e.strerror)
        shutil.copyfile(os.path.join(src, "summary.tsv"), os.path.join(os.path.dirname(self.image), "summary.tsv"))
        self.call("image", [sys.executable, "-B", "release/ota/check_finished.py", "--model", self.code, self.image], "FINISHED_OK")
        self.sha = check_finished.receipt_of(self.image).one("image")

    def do_notes(self):
        self.call("notes", [sys.executable, "-B", "tools/release/notes.py", "write", self.code, self.notes], "NOTES_OK")

    def ota(self, step, *more):
        return self.call(step, ["bash", "tools/release/ota.sh", step, self.code, self.version, self.image, self.out, *more], step.upper() + "_OK")

    def do_unsigned(self):
        self.ota("unsigned")

    def do_finish(self):
        self.ota("finish", os.path.join(self.notes, "changelog.json"))

    def do_kit(self):
        more = [os.path.join(self.notes, "changelog.json")] if self.row["way"] == "ota" else []
        self.ota("kit", self.kit, os.path.join(self.notes, "notes.md"), *more)
        for n in ("payload.bin", "payload.unsigned.bin"):   # the package has it
            if os.path.exists(os.path.join(self.out, n)):
                os.remove(os.path.join(self.out, n))

    def signed(self, ask, folder):
        """signature.py puts the signatures beside the files of folder, once the computer with the keys has given them"""
        os.makedirs(self.handover, exist_ok=True)
        try:
            ask(self.facts, self.version, folder, self.handover)
        except signature.Waits as e:
            raise Unsigned("the signature: %s" % e)
        except signature.Refused as e:
            raise Stop(str(e))

    def do_digests(self):
        self.signed(signature.digests, self.out)

    def do_sums(self):
        self.signed(signature.sums, self.kit)

    def do_verify(self):
        self.call("verify", ["bash", "tools/release/verify.sh", self.code, self.version, self.kit], "VERIFY_OK")

    def do_dry(self):
        self.call("dry", ["bash", "tools/release/publish.sh", self.code, self.version, self.kit, "--dry-run"], "PUBLISH_DRY_RUN_OK")

    def commit(self):
        with open(os.path.join(self.kit, "BUILD_INFO.txt"), encoding="utf-8") as f:
            return dict(x.rstrip("\n").split("=", 1) for x in f)["source_commit"]

    def go_word(self):
        return "%s %s %s" % (self.facts["TAG"], self.commit(), self.sha)

    def do_go(self):
        p = os.path.join(self.dir, "GO")
        if not os.path.isfile(p):
            raise Wait("the go: wave.py go --work %s %s %s %s" % (self.work, self.code, self.facts["TAG"], self.commit()))
        with open(p, encoding="utf-8") as f:
            if f.read().strip() != self.go_word():
                raise Stop("go: %s is about another build" % p)

    def may_publish(self, step):
        if not self.publish:
            raise Wait("run --publish with GH_TOKEN, the go is there")
        if not os.environ.get("GH_TOKEN"):
            raise Stop("%s: GH_TOKEN is not set" % step)
        self.do_go()   # it may have been taken back since

    def half(self, step):
        self.may_publish(step)
        self.call(step, ["bash", "tools/release/publish.sh", self.code, self.version, self.kit, "--only", step], "VERIFY_GREEN")

    def do_release(self):
        self.half("release")

    def do_channel(self):
        self.half("channel")

    def do_stable(self):
        self.may_publish("stable")
        with open(os.path.join(self.dir, "log", "stable.log"), "a", encoding="utf-8") as log:
            self.signed(lambda facts, version, folder, place: stable.run(facts, version, folder, place, github.GitHub(facts["REPO"]), True, lambda x: print(x, file=log)),
                        os.path.join(self.dir, "stable"))

    def do_clean(self):
        for d in (self.out, os.path.dirname(self.image)):
            shutil.rmtree(d, ignore_errors=True)
        for root, _, files in os.walk(self.kit):
            for n in files:
                if os.path.getsize(os.path.join(root, n)) >= KEEP_BELOW:
                    os.remove(os.path.join(root, n))


# ------------------------------------------------------------------ the commands
def chosen(rows, names):
    unknown = [n for n in names if n not in rows]
    if unknown:
        raise SystemExit("wave: no row in wave.tsv for %s" % " ".join(unknown))
    return sorted(names or rows, key=lambda m: (int(rows[m]["group"]), list(rows).index(m)))


def lock(work):
    os.makedirs(work, exist_ok=True)
    f = open(os.path.join(work, "lock"), "w")
    try:
        fcntl.flock(f, fcntl.LOCK_EX | fcntl.LOCK_NB)
    except OSError:
        raise SystemExit("wave: another queue works in %s" % work)
    return f


def walk(rows, models, work, images=None, handover=None, publish=False, until=None, free=0):
    """Every model as far as it gets -> {model: (the step it stands at or None, the exception that stopped it or None)}"""
    held, out = lock(work), {}
    for m in chosen(rows, models):
        one, why = Model(work, rows[m], images, publish, free, handover), None
        try:
            one.run(until)
        except (Wait, Stop, github.Failed, OSError, ValueError, KeyError) as e:
            why = e
        out[m] = (one.next(), why)
    held.close()
    return out


def run(a, rows):
    out = walk(rows, a.models, a.work, a.images, a.handover, a.publish, a.until, a.free_gib * GIB)
    absent = [m for m, (_, why) in out.items() if isinstance(why, Absent)]
    waits = [m for m, (_, why) in out.items() if isinstance(why, Wait)]
    red = [m for m, (_, why) in out.items() if why and m not in waits]
    for m in waits:
        if m not in absent or a.models:
            print("WAITS    %s at %s for %s" % (m, *out[m]))
    if absent and not a.models:
        print("ABSENT   no image here of %s" % " ".join(absent))
    for m in red:
        print("STOPPED  %s at %s: %s" % (m, out[m][0], str(out[m][1]) or type(out[m][1]).__name__))
    print("WAVE_%s done=%d waits=%d stopped=%d" % ("RED" if red else "OK", len(out) - len(red) - len(waits), len(waits), len(red)))
    return 1 if red else 0


def status(a, rows):
    for m in chosen(rows, a.models):
        one = Model(a.work, rows[m])
        step = one.next()
        made = sum(1 for s in one.steps if one.done(s))
        print("%-8s %-16s %-5s group %s  %2d of %d  %s" % (m, one.version, rows[m]["way"], rows[m]["group"], made, len(one.steps), step or "finished"))
    return 0


def go(rows, work, code, tag, commit):
    """the word that lets one model go, for the image of its dry run alone"""
    chosen(rows, [code])
    one = Model(work, rows[code])
    if rows[code]["decision"] == "open":
        raise SystemExit("wave: the decision about %s is open in wave.tsv" % code)
    if one.done("dry") is None:
        raise SystemExit("wave: %s has had no dry run yet" % code)
    one.sha = one.done("dry")["image"]
    if "%s %s" % (tag, commit) != "%s %s" % (one.facts["TAG"], one.commit()):
        raise SystemExit("wave: this is %s of the commit %s" % (one.facts["TAG"], one.commit()))
    with open(os.path.join(one.dir, "GO"), "w", encoding="utf-8") as f:
        f.write(one.go_word() + "\n")
    print("GO %s" % one.go_word())
    return 0


def again(a, rows):
    chosen(rows, [a.model])
    held = lock(a.work)
    one = Model(a.work, rows[a.model])
    if a.step not in one.steps:
        raise SystemExit("wave: %s has the steps %s" % (a.model, " ".join(one.steps)))
    if one.done("release"):
        raise SystemExit("wave: %s is out, take it back with withdraw.sh and give the next beta the next number" % one.facts["TAG"])
    for s in one.steps[one.steps.index(a.step):]:
        if one.done(s):
            os.remove(one.marker(s))
            print("forgot %s %s" % (a.model, s))
    if os.path.exists(os.path.join(one.dir, "GO")):
        os.remove(os.path.join(one.dir, "GO"))
    held.close()
    return 0


def main(argv):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sp = ap.add_subparsers(dest="cmd", required=True)
    c = sp.add_parser("check")
    c.add_argument("--tags")
    c = sp.add_parser("candidates")
    c.add_argument("models", nargs="*")
    c = sp.add_parser("run")
    c.add_argument("--work", required=True, type=os.path.abspath)
    c.add_argument("--images", type=os.path.abspath)
    c.add_argument("--publish", action="store_true")
    c.add_argument("--until", choices=ORDER)
    c.add_argument("--handover", type=os.path.abspath)
    c.add_argument("--free-gib", type=float, default=15)
    c.add_argument("models", nargs="*")
    c = sp.add_parser("status")
    c.add_argument("--work", required=True, type=os.path.abspath)
    c.add_argument("models", nargs="*")
    c = sp.add_parser("go")
    c.add_argument("--work", required=True, type=os.path.abspath)
    c.add_argument("model")
    c.add_argument("tag")
    c.add_argument("commit")
    c = sp.add_parser("again")
    c.add_argument("--work", required=True, type=os.path.abspath)
    c.add_argument("model")
    c.add_argument("step")
    a = ap.parse_args(argv)
    rows = naming.wave()
    if a.cmd == "check":
        errs = table_problems(rows, open(a.tags, encoding="utf-8").read().split() if a.tags else None)
        for e in errs:
            print("wave: " + e)
        print("wave: %d models, %d of them undecided, %s" % (len(rows), sum(r["decision"] == "open" for r in rows.values()), "RED" if errs else "OK"))
        return 1 if errs else 0
    if a.cmd == "candidates":
        print("\n".join(candidates(rows, chosen(rows, a.models))))
        return 0
    if a.cmd == "go":
        return go(rows, a.work, a.model, a.tag, a.commit)
    return {"run": run, "status": status, "again": again}[a.cmd](a, rows)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
