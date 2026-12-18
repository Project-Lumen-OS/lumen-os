#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""image_updater_rows.py: the update client rows of an image recipe, held by the REAL image check.

  python3 -B image_updater_rows.py GSI RECIPE RETIRED [[ota:]STEPS...]

RECIPE is the recipe file of a model family (devices/<code>/image/verify.tsv, or its line's), RETIRED the name of the
retired updater (its file must never be in an image). The rows that decide the update client are taken from RECIPE as
they stand (the setup rows, the updater `add` and `file-is` rows and all `ota` add rows, every names/banned/absent/absent-any row, the
diff row) and run by build-logic/image/verify.py itself (Verify.run, the code the image build runs) over small trees
made here:

  with updates        the shared updater (system/app/LumenUpdater/LumenUpdater.apk), nothing else -> verify: OK
  with updates        + the retired updater's file                                               -> refused by the ban
  with updates        a different staged APK at the updater path   -> refused by the exact-file check (addressed diff)
  with updates        without the updater APK                       -> refused by the required-file row
  without updates     the updater APK in the image                  -> refused by the absent row (recipe with a flag ota)
  without updates     nothing                                                                    -> verify: OK

The ban is a `names file` row (a prefix of a file name) or a `banned` row (a word of any path). STEPS are the step files
of the recipe that place files (steps.tsv and the layers it includes, `ota:` = only an image with updates): no word of a
ban row, the retired one included, may be a part of a path those rows place (verify.py would refuse the build's own
image: the shared updater LumenUpdater against a ban of LumenUpdater).

Only the owner and label of a file are supplied by this test (every file reads as root:root with the label an add row
wants): setting them needs root, and the one place that does is the image build. Every decision is verify.py's.
Exit status 0 only when every case ends as listed."""
import contextlib
import importlib.util
import io
import os
import shutil
import sys
import tempfile

G, RECIPE, RETIRED = sys.argv[1:4]
STEPS = sys.argv[4:]

# A new layer included by a recipe must not escape the banned-path check.
if STEPS:
    with open(os.path.join(G, STEPS[0]), encoding="utf-8") as source:
        includes = {r[2] for line in source if not line.startswith("#")
                    for r in [line.rstrip("\n").split("\t")] if len(r) >= 3 and r[1] == "include"}
    for folder in {os.path.dirname(path) for path in STEPS[1:] if not path.startswith("ota:")}:
        layers = {os.path.join(folder, name) for name in os.listdir(os.path.join(G, folder))
                  if name in includes and "_layer" in name and name.endswith(".tsv")}
        missing = layers.difference(STEPS)
        if missing:
            sys.exit("FAIL untested recipe layers: " + ", ".join(sorted(missing)))


spec = importlib.util.spec_from_file_location("image_verify", os.path.join(G, "build-logic/image/verify.py"))
verify = importlib.util.module_from_spec(spec)
sys.dont_write_bytecode = True
spec.loader.exec_module(verify)


def lst(p):
    s = os.lstat(p)
    return os.stat_result((s.st_mode, s.st_ino, s.st_dev, s.st_nlink, 0, 0, s.st_size, s.st_atime, s.st_mtime, s.st_ctime))


def xattr(p, k):
    return b"u:object_r:system_file:s0\0" if k == "security.selinux" else None


verify.lst, verify.xattr = lst, xattr

rows = [ln.rstrip("\n").split("\t") for ln in open(RECIPE, encoding="utf-8") if ln.strip() and not ln.startswith("#")]
SETUP = {"need", "flag", "flag-line", "labels", "scan", "diff", "names", "banned", "absent", "absent-any"}
APK = "system/app/LumenUpdater/LumenUpdater.apk"
picked = [r for r in rows if r[1] in SETUP or (r[1] == "add" and (r[2] == APK or "ota" in r[0].split(",")))
          or (r[1] == "file-is" and r[2] == APK)]
adds = [r for r in picked if r[1] == "add"]
OLD = "system/app/%s/%s.apk" % (RETIRED, RETIRED)
HAS_OTA = any(t.lstrip("!") == "ota" for r in rows for t in r[0].split(","))   # a recipe with updates and without
ban = [r for r in picked if (r[1] == "names" and r[2] == "file" and RETIRED in r[3].split("|")) or
       (r[1] == "banned" and RETIRED in r[2:])]
gone = [r for r in picked if r[1] == "absent" and (APK in r[3:] or os.path.dirname(APK) in r[3:]) and "!ota" in r[0].split(",")]
need_add = [r for r in adds if r[2] == APK]
ADDRESSED = any(r[1] == "diff" and "addressed" in r[2:] for r in picked)
FAILS = 0
if len(ban) != 1:
    print("FAIL the recipe has %d ban rows (names file, banned) of the retired updater %s, not one" % (len(ban), RETIRED))
    FAILS += 1
if HAS_OTA and not gone:
    print("FAIL the recipe has no absent row of the updater in an image without updates")
    FAILS += 1
if any(r[6].startswith("=") for r in adds):
    print("FAIL an updater fixture add row is pinned by sha256 (%s): this test cannot stage it" % [r[2] for r in adds if r[6].startswith("=")])
    sys.exit(1)


def ban_message(path):
    r = ban[0]
    return r[4].replace("@0@", path) if r[1] == "names" else "banned name: " + path


def ban_words():
    out = []
    for r in rows:
        if r[1] == "banned":
            out += [(w, "banned") for w in r[2:]]
        elif r[1] == "names" and r[2] == "file":
            out += [(w, "file") for w in r[3].split("|")]
    return out


W = tempfile.mkdtemp(prefix="updater_rows.", dir=os.environ.get("TMPDIR") or None)
recipe = os.path.join(W, "recipe.tsv")
with open(recipe, "w", encoding="utf-8") as f:
    f.writelines("\t".join(r) + "\n" for r in picked)
NEEDS = {k for r in picked if r[1] == "need" for k in r[2:]}
FLAGS_ROW = any(r[1] == "flag" and r[3] == "flags" for r in picked)
# the capability flags the recipe itself reads from the command line (its `flag NAME flags REGEX` rows): all are set in every
# case except `ota` (the case's own: an image with updates) and `openadb` (a release's open-adb exception, never a fixture's)
BASE_FLAGS = [r[2] for r in picked if r[1] == "flag" and r[3] == "flags" and r[2] not in ("ota", "openadb")]


def mkdir(p):
    os.makedirs(p, exist_ok=True)
    os.chmod(p, 0o755)


def put(root, rel, data, mode):
    mkdir(os.path.dirname(os.path.join(root, rel)))
    with open(os.path.join(root, rel), "wb") as f:
        f.write(data)
    os.chmod(os.path.join(root, rel), mode)


def case(name, ota, extra=(), omit=(), staged=(), wrong_updater=False):
    """one image tree: the files of the recipe's ota add rows (with updates), EXTRA (any bytes) and STAGED (bytes of
    the composer's inputs too, as every file the build places from a recipe input)"""
    d = os.path.join(W, name)
    base, new, inn = (os.path.join(d, x) for x in ("base", "new", "in"))
    mkdir(base), mkdir(new), mkdir(inn)
    put(inn, "prop.txt", b"+ro.lumen.ota.gate=%d\n" % ota, 0o644)
    put(inn, "mprop.txt", b"\n", 0o644)
    listed = [r for r in adds if ota and r[2] not in omit]   # the files the recipe adds: they are not in the base
    files = [(r[2], int(r[4], 8), r[6]) for r in listed] + [(p, 0o644, "*") for p in extra] + \
            [(p, 0o644, "stage") for p in staged]
    for path, mode, src in files:
        if src == "/":
            mkdir(os.path.join(new, path))
            continue
        data = b"" if src == "-" else ("staged %s\n" % path).encode()
        put(new, path, data, mode)
        if src == "stage":
            put(inn, "stage/" + os.path.basename(path), data, 0o644)
        elif src not in ("-", "*"):
            put(inn, src, data, 0o644)
    if wrong_updater:
        # Leave the real updater staged too; the addressed diff accepts either staged digest.
        other = b"other staged APK\n"
        put(inn, "stage/LumenHome.apk", other, 0o644)
        put(new, APK, other, 0o644)
    added = {p for p, _, _ in files if p in {r[2] for r in listed}}
    for path, _, _ in files:
        up = os.path.dirname(path)
        while up:
            mkdir(os.path.join(new, up))
            if up not in added:
                mkdir(os.path.join(base, up))
            up = os.path.dirname(up)
    verify._SHA.clear()
    verify._ST.clear()
    words = {"base": base, "new": new, "in": inn, "v": "1.0.0", "bid": "b", "codename": "c", "propf": "prop.txt",
             "mpropf": "mprop.txt", "model": "M", "prefix": "m", "pcert": "0" * 64,
             "flags": ",".join(BASE_FLAGS + ["ota"] * bool(ota and FLAGS_ROW))}
    words.update({k: "x" for k in NEEDS if k not in words})
    out = io.StringIO()
    with contextlib.redirect_stdout(out):
        rc = verify.Verify(recipe, ["%s=%s" % kv for kv in words.items()]).run()
    return rc, out.getvalue()


def expect(name, rc_want, got, must=()):
    global FAILS
    rc, out = got
    errs = [ln for ln in out.splitlines() if ln.startswith("verify: ERROR") or ln.startswith("verify: STOP")]
    good = rc == rc_want and all(m in out for m in must) and (rc_want != 0 or "verify: OK" in out)
    print("%s %s: verify.py rc=%d (want %d)%s" % ("ok  " if good else "FAIL", name, rc, rc_want,
                                                   "" if not errs else "; " + " | ".join(e[8:] for e in errs[:3])))
    if not good:
        FAILS += 1
        for m in must:
            if m not in out:
                print("     missing in the verify.py output: " + m)
        if rc_want == 0 and "verify: OK" not in out:
            print("     no 'verify: OK'")


def placed(ota):
    """(path, where) of every file or folder the STEPS place in an image of this kind (not the mounted-image rows)"""
    out = []
    for arg in STEPS:
        only_ota, path = (True, arg[4:]) if arg.startswith("ota:") else (False, arg)
        if only_ota and not ota:
            continue
        for n, ln in enumerate(open(os.path.join(G, path), encoding="utf-8"), 1):
            r = ln.rstrip("\n").split("\t")
            if len(r) < 3 or ln.startswith("#"):
                continue
            skip = False
            for t in r[0].split(","):
                if t == "*":
                    continue
                neg, word = t.startswith("!"), t.lstrip("!")
                if word == "ota" and neg == bool(ota):
                    skip = True
                if word == "image" and not neg:
                    skip = True
            if skip:
                continue
            dests = [r[3]] if r[1] == "place" and len(r) > 3 else (r[3:] if r[1] == "mkdir" else [])
            out += [(x.replace("{sys}", "system"), "%s:%d" % (path, n)) for x in dests if x.startswith("{sys}/")]
    return out


def collisions(ota):
    return ["ban word %r (%s row) is in %s, placed by %s" % (w, how, dest, where)
            for dest, where in placed(ota) for w, how in ban_words()
            if (w in dest if how == "banned" else os.path.basename(dest).startswith(w))]


try:
    # Keep the positive fixture populated even if the required-file row is missing.
    current = () if need_add else (APK,)
    expect("updates_ok", 0, case("a", 1, staged=current))
    # In addressed mode, even a retired file with staged bytes must fail the name check.
    expect("updates_retired_file_refused", 1,
           case("b", 1, extra=() if ADDRESSED else (OLD,), staged=current + ((OLD,) if ADDRESSED else ())),
           ["verify: ERROR " + ban_message(OLD)] if ban else ["verify: ERROR banned name: " + OLD])
    expect("updates_without_updater_refused", 1, case("c", 1, omit=(APK,)),
           ["verify: ERROR added file missing: " + APK])
    if ADDRESSED:
        expect("updates_wrong_staged_updater_refused", 1, case("f", 1, staged=current, wrong_updater=True),
               ["verify: ERROR " + APK + " is not the staged stage/LumenUpdater.apk"])
    if HAS_OTA:
        expect("no_updates_updater_refused", 1, case("d", 0, staged=(APK,)),
               ["verify: ERROR " + gone[0][2].replace("@0@", next(p for p in gone[0][3:] if p in (APK, os.path.dirname(APK))))] if gone else [APK])
        expect("no_updates_ok", 0, case("e", 0))
    if STEPS:
        for ota in ((1, 0) if HAS_OTA else (0,)):
            hits = collisions(ota)
            must = ota or not HAS_OTA   # an image without updates is only noted when the recipe has both kinds
            if hits and must:
                FAILS += 1
            print("%s placed_paths_%s: %d ban hit(s) in %d placed path(s)%s" % (
                "FAIL" if hits and must else ("note" if hits else "ok  "),
                "with_updates" if must else "without_updates", len(hits), len(placed(ota)),
                "".join("\n     " + h for h in hits[:6])))
finally:
    shutil.rmtree(W, ignore_errors=True)
print("image_updater_rows: %s" % ("FAILED (%d)" % FAILS if FAILS else "OK"))
sys.exit(1 if FAILS else 0)
