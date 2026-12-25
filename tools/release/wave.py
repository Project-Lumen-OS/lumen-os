#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""wave.py: the betas of wave.tsv, from the signed images to the releases, as one queue on one build computer.

    wave.py check [--tags FILE]             wave.tsv against the registry, and with the tag names of GitHub (one in a line) against what is out
    wave.py candidates [MODEL ...]          the lines `candidates` for image-plan/registry.toml, without which no release version is built
    wave.py run --work DIR --images DIR [MODEL ...] [--publish] [--free-gib N]
                                            every model as far as it gets, all of the table without a name. Run it again to go on
    wave.py status --work DIR [MODEL ...]   how far each model is and what it waits for
    wave.py sign DIR/ask                    on the signing computer: sign.sh for every folder that waits there
    wave.py go --work DIR MODEL TAG COMMIT  the go for this one model, after its dry run. Nothing is published without it
    wave.py again --work DIR MODEL STEP     forget STEP and what came after it

--images has what the build left: <model>-<stock>/system.img with its summary.tsv, one folder for each model. The steps are

    updates          image notes unsigned digests finish kit sums verify dry go publish clean
    Lumen OS Live    image notes kit sums verify dry go publish clean

`image` asks check_finished.py, unsigned, finish and kit are those of ota.sh, verify and dry are verify.sh and publish.sh --dry-run.
`digests` and `sums` wait for the signing computer: DIR/ask/<model>-<step> has the small files and job.tsv. Take DIR/ask there, run
`wave.py sign`, bring it back and run the queue again. `go` waits for a person, and publish runs with --publish and GH_TOKEN only. `clean`
takes the large files away and leaves the logs, the signed sums and live_before, which withdraw.sh wants.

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
import model  # noqa: E402
import naming  # noqa: E402

STEPS = {"ota": "image notes unsigned digests finish kit sums verify dry go publish clean".split(),
         "live": "image notes kit sums verify dry go publish clean".split()}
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


def tool(argv, log, env=None):
    """one program of the kit, its whole output in log -> (exit code, output)"""
    with open(log, "w", encoding="utf-8") as f:
        rc = subprocess.run(argv, cwd=G, stdout=f, stderr=subprocess.STDOUT, env=dict(os.environ, **(env or {}))).returncode
    with open(log, encoding="utf-8", errors="replace") as f:
        return rc, f.read()


# ------------------------------------------------------------------ the table
def number(version):
    m = re.fullmatch(r"(\d+\.\d+\.\d+)-beta([1-9]\d*)", version)
    return (m.group(1), int(m.group(2))) if m else (None, 0)


def table_problems(rows, tags=None):
    reg, out = devices.load(G), []
    for m, r in rows.items():
        if m not in reg:
            out.append("%s: no model of the registry" % m)
            continue
        base, n = number(r["next"])
        last, k = number(r["last"])
        if not base or n > 49:
            out.append("%s: %s is no beta from 1 to 49" % (m, r["next"]))
        elif (r["last"] == "-") != (r["day"] == "-") or r["last"] != "-" and not re.fullmatch(r"20\d\d-\d\d-\d\d", r["day"]):
            out.append("%s: last and day belong together" % m)
        elif n != 1 if r["last"] == "-" else (last != base or n != k + 1):
            out.append("%s: %s does not follow %s" % (m, r["next"], r["last"]))
        if r["way"] == "ota" and model.facts(m, r["next"])["KIND"] != "ota":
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
    """the lines for image-plan/registry.toml: every stock of a model has its candidate, the image is the same one"""
    out = []
    for m in names:
        out += ["[model_%s]" % m, "candidates = [%s]" % ", ".join("'%s %s %s'" % (stock, rows[m]["next"], rows[m]["decision"])
                                                                for stock in devices.get(G, m)["vendor_firmware"])]
    return out


# ------------------------------------------------------------------ one model of the queue
class Model:
    def __init__(self, work, row, images=None, publish=False, free=0):
        self.row, self.code, self.version = row, row["model"], row["next"]
        self.facts = model.facts(self.code, self.version)
        self.work, self.dir, self.images, self.publish, self.free = work, os.path.join(work, self.code), images, publish, free
        self.steps = STEPS[row["way"]]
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

    def run(self):
        """-> None when everything is done; Wait or Stop with the reason"""
        os.makedirs(os.path.join(self.dir, "log"), exist_ok=True)
        old = {s: d for s in self.steps for d in [self.done(s)] if d}
        if len({(d["version"], d["image"]) for d in old.values()}) > 1 or any(d["version"] != self.version for d in old.values()):
            raise Stop("its markers are about another version or image: wave.py again %s image" % self.code)
        self.sha = next(iter(old.values()))["image"] if old else None
        if old and "clean" not in old and (not os.path.isfile(self.image) or check_finished.sha256_file(self.image) != self.sha):
            raise Stop("%s is no longer the image of the steps before: wave.py again %s image" % (self.image, self.code))
        while self.next():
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

    def ask(self, step, src, names):
        """the small files of a step go to the signing computer -> their folder once every signature is back"""
        d = os.path.join(self.work, "ask", "%s-%s" % (self.code, step))
        for n in names:
            old = os.path.join(d, n)
            if not os.path.isfile(old) or open(old, "rb").read() != open(os.path.join(src, n), "rb").read():
                shutil.rmtree(d, ignore_errors=True)   # nothing there yet, or what was asked for an earlier image
                break
        if not os.path.isdir(d):
            for n in names:
                os.makedirs(os.path.dirname(os.path.join(d, n)), exist_ok=True)
                shutil.copyfile(os.path.join(src, n), os.path.join(d, n))
            with open(os.path.join(d, "job.tsv"), "w", encoding="utf-8") as f:
                f.write("%s\t%s\t%s\n" % (self.code, self.version, step))
        lacks = [s for s in map(signature, names) if not os.path.isfile(os.path.join(d, s))]
        if lacks:
            raise Wait("the signing computer: %s in %s" % (" ".join(lacks), d))
        return d

    def do_digests(self):
        d = self.ask("digests", self.out, ["payload.hash", "metadata.hash"])
        for n in ("payload.sig", "metadata.sig"):
            shutil.copyfile(os.path.join(d, n), os.path.join(self.out, n))

    def do_sums(self):
        names = ["SHA256SUMS"] + ["channel/update-%s.json" % c.split(":")[0] for c in self.facts.get("CHANNEL_LIST", "").split()]
        d = self.ask("sums", self.kit, names)
        for n in names:
            shutil.copyfile(os.path.join(d, signature(n)), os.path.join(self.kit, signature(n)))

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

    def do_publish(self):
        if not self.publish:
            raise Wait("run --publish with GH_TOKEN, the go is there")
        if not os.environ.get("GH_TOKEN"):
            raise Stop("publish: GH_TOKEN is not set")
        self.do_go()   # it may have been taken back since
        self.call("publish", ["bash", "tools/release/publish.sh", self.code, self.version, self.kit], "VERIFY_GREEN")

    def do_clean(self):
        for d in (self.out, os.path.dirname(self.image)):
            shutil.rmtree(d, ignore_errors=True)
        for root, _, files in os.walk(self.kit):
            for n in files:
                if os.path.getsize(os.path.join(root, n)) >= KEEP_BELOW:
                    os.remove(os.path.join(root, n))


def signature(name):
    """payload.hash -> payload.sig, every other file -> its name and .sig, as sign.sh writes them"""
    return name[:-len("hash")] + "sig" if name.endswith(".hash") else name + ".sig"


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


def run(a, rows):
    held = lock(a.work)
    red, waits, absent = [], [], []
    for m in chosen(rows, a.models):
        one = Model(a.work, rows[m], a.images, a.publish, a.free_gib * GIB)
        try:
            one.run()
        except Absent as e:
            absent.append(m)
            waits += [(m, one.next(), str(e))] if a.models else []
        except Wait as e:
            waits.append((m, one.next(), str(e)))
        except (Stop, OSError, ValueError, KeyError) as e:
            red.append((m, one.next(), str(e) or type(e).__name__))
    for m, step, why in waits:
        print("WAITS    %s at %s for %s" % (m, step, why))
    if absent and not a.models:
        print("ABSENT   no image here of %s" % " ".join(absent))
    for m, step, why in red:
        print("STOPPED  %s at %s: %s" % (m, step, why))
    count = len(set(absent) | {m for m, _, _ in waits})
    print("WAVE_%s done=%d waits=%d stopped=%d" % ("RED" if red else "OK", len(chosen(rows, a.models)) - len(red) - count, count, len(red)))
    held.close()
    return 1 if red else 0


def status(a, rows):
    for m in chosen(rows, a.models):
        one = Model(a.work, rows[m])
        step = one.next()
        made = sum(1 for s in one.steps if one.done(s))
        print("%-8s %-16s %-5s group %s  %2d of %d  %s" % (m, one.version, rows[m]["way"], rows[m]["group"], made, len(one.steps), step or "finished"))
    return 0


def sign(folder):
    """sign.sh for every job whose signatures are not there yet"""
    jobs = 0
    for d in sorted(os.listdir(folder)):
        job = os.path.join(folder, d, "job.tsv")
        if not os.path.isfile(job):
            continue
        with open(job, encoding="utf-8") as f:
            code, version, step = f.read().rstrip("\n").split("\t")
        if step not in ("digests", "sums") or d != "%s-%s" % (code, step):
            raise SystemExit("wave: %s is no job of this folder" % job)
        if os.path.isfile(os.path.join(folder, d, "payload.sig" if step == "digests" else "SHA256SUMS.sig")):
            continue
        argv = ["bash", "tools/release/sign.sh", code, version, os.path.abspath(os.path.join(folder, d))] + (["--digests"] if step == "digests" else [])
        if subprocess.run(argv, cwd=G).returncode:
            raise SystemExit("wave: %s is not signed" % d)
        jobs += 1
    print("SIGNED %d" % jobs)
    return 0


def go(a, rows):
    chosen(rows, [a.model])
    one = Model(a.work, rows[a.model])
    if rows[a.model]["decision"] == "open":
        raise SystemExit("wave: the decision about %s is open in wave.tsv" % a.model)
    if one.done("dry") is None:
        raise SystemExit("wave: %s has had no dry run yet" % a.model)
    one.sha = one.done("dry")["image"]
    if "%s %s" % (a.tag, a.commit) != "%s %s" % (one.facts["TAG"], one.commit()):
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
    if one.done("publish"):
        raise SystemExit("wave: %s is published, take it back with withdraw.sh and give the next beta the next number" % one.facts["TAG"])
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
    c.add_argument("--free-gib", type=float, default=15)
    c.add_argument("models", nargs="*")
    c = sp.add_parser("status")
    c.add_argument("--work", required=True, type=os.path.abspath)
    c.add_argument("models", nargs="*")
    c = sp.add_parser("sign")
    c.add_argument("folder")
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
    if a.cmd == "sign":
        return sign(a.folder)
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
    return {"run": run, "status": status, "go": go, "again": again}[a.cmd](a, rows)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
