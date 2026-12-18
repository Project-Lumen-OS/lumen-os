#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Apps that enter the images as their published, already signed APK (devices/_image/prebuilt.tsv).

Such an app keeps its own signature: it updates itself (or from its store) over the copy in the image, so it is
never re-signed with a projector key. The table pins each file per ABI (size, sha256, signer, version) and names
the notice that travels with it. In the image the app is a plain system app with its native code unpacked next
to it, as the Android build does for a prebuilt app:

  system/app/<name>/<name>.apk           the published file, byte for byte
  system/app/<name>/NOTICE.txt           licences and where the source is (the table's notice)
  system/app/<name>/lib/<isa>/*.so       the APK's lib/<abi>/*.so (a system app's libraries are never extracted
                                         by Android itself: it reads them here), 0755 as Android unpacks them
                                         into /data: an app may run one as a program (Lumen Play's TorrServer).
                                         A pack that applies the AOSP fs_config defaults (the HB's mkfs.erofs
                                         --mount-point, Play 6's build_image) writes 0644 whatever the tree says,
                                         and the image checks expect that (fs_config_pack); Lumen Play 2.0.1 runs
                                         its TorrServer from its own copy (a change of Lumen Play itself), so it
                                         starts with either mode

  prebuilt.py fetch [--dir DIR] [--abi ABI] [NAME...]   download what is missing into DIR (build/prebuilt), check it
  prebuilt.py check [--apks DIR]                        the table (and, with DIR, every file there) is consistent
  prebuilt.py layout NAME ABI APK NOTICE                the entries the app adds, one per line (tests, reviews)
The image builder uses it as a module: tools/build/engine.py (ops prebuilt, tar_prebuilt), tools/build/build.py
(staging), and the image checks (build-logic/image/verify.py, op add-prebuilt of the HB and X50 family recipes,
tools/sign/check_image.py).
"""
import hashlib
import os
import re
import sys
import urllib.request
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
TABLE = "prebuilt.tsv"
COLUMNS = ("name", "abi", "package", "version", "file", "size", "sha256", "signer", "url", "notice")
# device.conf abi -> (the APK's lib/ folder, Android's instruction set folder of a system app)
ABIS = {"arm64": ("arm64-v8a", "arm64"), "arm32": ("armeabi-v7a", "arm")}
DIR_MODE, FILE_MODE, LIB_MODE = 0o755, 0o644, 0o755
LABEL = "u:object_r:system_file:s0"   # /system/app as every other app folder of the images
HEX64 = re.compile(r"^[0-9a-f]{64}$")


class PrebuiltError(Exception):
    pass


def table_path(root=None):
    """The table in a repository (devices/_image/prebuilt.tsv) or in a flat staging folder (prebuilt.tsv)."""
    root = root or os.path.dirname(os.path.dirname(HERE))
    for p in (os.path.join(root, "devices", "_image", TABLE), os.path.join(root, TABLE)):
        if os.path.isfile(p):
            return p
    raise PrebuiltError("no %s in %s" % (TABLE, root))


def load(path):
    rows = []
    for n, line in enumerate(open(path, encoding="utf-8").read().split("\n"), 1):
        if not line.strip() or line.startswith("#"):
            continue
        w = line.split("\t")
        if len(w) != len(COLUMNS):
            raise PrebuiltError("%s:%d: %d columns, want %d (%s)" % (path, n, len(w), len(COLUMNS), " ".join(COLUMNS)))
        r = dict(zip(COLUMNS, w))
        problems = [k for k, ok in (
            ("name", re.match(r"^[A-Z][A-Za-z0-9]+$", r["name"])), ("abi", r["abi"] in ABIS),
            ("package", re.match(r"^[a-z][a-z0-9_]*(\.[a-z0-9_]+)+$", r["package"])),
            ("version", r["version"].isdigit()), ("file", re.match(r"^[A-Za-z0-9._-]+\.apk$", r["file"])),
            ("size", r["size"].isdigit()), ("sha256", HEX64.match(r["sha256"])), ("signer", HEX64.match(r["signer"])),
            ("url", r["url"].startswith("https://") and r["url"].endswith("/" + r["file"])),
            ("notice", re.match(r"^[A-Za-z0-9._/-]+\.txt$", r["notice"]) and ".." not in r["notice"])) if not ok]
        if problems:
            raise PrebuiltError("%s:%d: bad %s" % (path, n, ", ".join(problems)))
        rows.append(dict(r, size=int(r["size"])))
    keys = [(r["name"], r["abi"]) for r in rows]
    dup = sorted({k for k in keys if keys.count(k) > 1})
    if dup:
        raise PrebuiltError("%s: more than one row for %s" % (path, dup))
    for name in {r["name"] for r in rows}:
        same = {(r["package"], r["version"], r["signer"], r["notice"]) for r in rows if r["name"] == name}
        if len(same) != 1:
            raise PrebuiltError("%s: the rows of %s differ in package, version, signer or notice" % (path, name))
    return rows


def row(rows, name, abi):
    for r in rows:
        if r["name"] == name and r["abi"] == abi:
            return r
    raise PrebuiltError("no %s row for abi %s in %s" % (name, abi, TABLE))


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for b in iter(lambda: f.read(1 << 20), b""):
            h.update(b)
    return h.hexdigest()


def check_file(r, path):
    """None when PATH is the pinned file of row R, else why not."""
    if not os.path.isfile(path):
        return "%s is missing (tools/build/prebuilt.py fetch)" % path
    if os.path.getsize(path) != r["size"]:
        return "%s has %d bytes, the pin %d" % (path, os.path.getsize(path), r["size"])
    got = sha256(path)
    if got != r["sha256"]:
        return "%s is not the pinned file (sha256 %s, want %s)" % (path, got, r["sha256"])
    return None


def libs(r, apk):
    """[(file name, bytes)] of the APK's lib/<abi>/*.so. Libraries of another ABI or below a subfolder: refused."""
    want = "lib/%s/" % ABIS[r["abi"]][0]
    out = []
    with zipfile.ZipFile(apk) as z:
        for i in z.infolist():
            if not i.filename.startswith("lib/") or i.is_dir():
                continue
            rest = i.filename[len(want):]
            if not i.filename.startswith(want) or "/" in rest or not rest.endswith(".so"):
                raise PrebuiltError("%s: %s is not a library of %s" % (r["file"], i.filename, want))
            out.append((rest, z.read(i)))
    if not out:
        raise PrebuiltError("%s: no %s*.so" % (r["file"], want))
    return sorted(out)


def layout(r, apk, notice):
    """[(path below the app folder, 'dir' or 'file', mode, sha256 or None)] in creation order."""
    isa = ABIS[r["abi"]][1]
    ents = [(".", "dir", DIR_MODE, None), ("%s.apk" % r["name"], "file", FILE_MODE, r["sha256"]),
            ("NOTICE.txt", "file", FILE_MODE, sha256(notice)), ("lib", "dir", DIR_MODE, None),
            ("lib/" + isa, "dir", DIR_MODE, None)]
    ents += [("lib/%s/%s" % (isa, n), "file", LIB_MODE, hashlib.sha256(b).hexdigest()) for n, b in libs(r, apk)]
    return ents


def staged(indir, names):
    """The rows of NAMES whose APK is in the staging folder INDIR (exactly one per name), checked."""
    rows = load(table_path(indir))
    out = []
    for name in names:
        rs = [r for r in rows if r["name"] == name and os.path.isfile(os.path.join(indir, r["file"]))]
        if len(rs) != 1:
            raise PrebuiltError("%s: %d of its APKs are staged in %s, want exactly one" % (name, len(rs), indir))
        why = check_file(rs[0], os.path.join(indir, rs[0]["file"]))
        if why:
            raise PrebuiltError(why)
        if not os.path.isfile(os.path.join(indir, os.path.basename(rs[0]["notice"]))):
            raise PrebuiltError("%s: its notice %s is not staged" % (name, os.path.basename(rs[0]["notice"])))
        out.append(rs[0])
    return out


def descriptor_names(indir):
    """The prebuilt= names of the staged build.conf (none when it has no such line, or no build.conf: a test
    fixture of an image check; every real staging folder has the descriptor, build.py stages it)."""
    conf = os.path.join(indir, "build.conf")
    sys.path[:0] = [HERE, os.path.join(os.path.dirname(HERE), "devices")]
    import layered
    if not layered.exists(conf):
        return []
    return layered.effective(conf).get("prebuilt", "").split()


def fs_config_pack(indir):
    """True when the staged build.conf packs with the AOSP fs_config defaults: mkfs.erofs --mount-point (the HB) or
    the base's build_image (Play 6). Such a pack gives every file below /system/app 0644 and every folder 0755,
    whatever mode the tree had."""
    conf = os.path.join(indir, "build.conf")
    sys.path[:0] = [HERE, os.path.join(os.path.dirname(HERE), "devices")]
    import layered
    if not layered.exists(conf):
        return False
    words = layered.effective(conf).get("pack", "").split()
    return bool(words) and (words[0] == "build_image"
                            or (words[0] == "erofs" and any(w.startswith("--mount-point") for w in words)))


def expected(indir, sysroot="system"):
    """{path: (kind, mode, sha256 or None)} of every staged prebuilt app below SYSROOT (the image checks): the modes
    of layout, or the fs_config defaults (files FILE_MODE) when the staged descriptor's pack applies them."""
    out = {}
    names = descriptor_names(indir)
    fsc = fs_config_pack(indir) if names else False
    for r in staged(indir, names) if names else []:
        top = "%s/app/%s" % (sysroot, r["name"])
        for rel, kind, mode, sha in layout(r, os.path.join(indir, r["file"]),
                                           os.path.join(indir, os.path.basename(r["notice"]))):
            if fsc and kind == "file":
                mode = FILE_MODE
            out[top if rel == "." else top + "/" + rel] = (kind, mode, sha)
    return out


def install(r, apk, notice, appdir, owner=(0, 0), label=LABEL):
    """Write the app folder APPDIR (root:root, the modes of layout, LABEL; run as root on the build host). Tests pass
    owner=None and label=None to write a tree as a normal user."""
    if os.path.lexists(appdir):
        raise PrebuiltError("%s exists already" % appdir)
    body = dict(libs(r, apk))
    for rel, kind, mode, sha in layout(r, apk, notice):
        p = os.path.join(appdir, rel) if rel != "." else appdir
        if kind == "dir":
            os.mkdir(p)
        else:
            src = apk if rel.endswith(".apk") else notice if rel == "NOTICE.txt" else None
            data = open(src, "rb").read() if src else body[os.path.basename(rel)]
            with open(p, "wb") as f:
                f.write(data)
        if owner:
            os.chown(p, *owner)
        os.chmod(p, mode)
        if label:
            os.setxattr(p, "security.selinux", label.encode() + b"\0", follow_symlinks=False)


def tar_args(r, apk, notice, member, work):
    """patch_tar.py arguments that add the app folder MEMBER (system/app/NAME) to a tar; libraries go to WORK."""
    body = dict(libs(r, apk))
    args = []
    for rel, kind, mode, sha in layout(r, apk, notice):
        m = member if rel == "." else member + "/" + rel
        if kind == "dir":
            args += ["--mkdir", m, "%o" % mode]
            continue
        if rel.endswith(".apk"):
            src = apk
        elif rel == "NOTICE.txt":
            src = notice
        else:
            src = os.path.join(work, os.path.basename(rel))
            os.makedirs(work, exist_ok=True)
            with open(src, "wb") as f:
                f.write(body[os.path.basename(rel)])
        args += ["--add", m, src, "%o" % mode]
    return args


def fetch(rows, dest, names=(), abi=None):
    os.makedirs(dest, exist_ok=True)
    bad = 0
    for r in rows:
        if (names and r["name"] not in names) or (abi and r["abi"] != abi):
            continue
        p = os.path.join(dest, r["file"])
        if check_file(r, p) is None:
            print("prebuilt: %s ok" % r["file"])
            continue
        tmp = p + ".part"
        with urllib.request.urlopen(r["url"], timeout=60) as resp, open(tmp, "wb") as f:
            for b in iter(lambda: resp.read(1 << 20), b""):
                f.write(b)
        os.replace(tmp, p)
        why = check_file(r, p)
        if why:
            os.remove(p)
            print("prebuilt: ERROR %s" % why)
            bad += 1
        else:
            print("prebuilt: %s fetched and checked" % r["file"])
    return 1 if bad else 0


def check(rows, root, apks=None):
    errs = []
    for r in rows:
        if not os.path.isfile(os.path.join(root, r["notice"])):
            errs.append("%s: notice %s is missing" % (r["name"], r["notice"]))
        if apks:
            p = os.path.join(apks, r["file"])
            why = check_file(r, p)
            if why:
                errs.append(why)
                continue
            try:
                layout(r, p, os.path.join(root, r["notice"]))
            except (PrebuiltError, OSError) as e:
                errs.append(str(e))
    for e in errs:
        print("prebuilt: ERROR %s" % e)
    print("prebuilt: %d rows, %d errors" % (len(rows), len(errs)))
    return 1 if errs else 0


def main(argv):
    root = os.path.dirname(os.path.dirname(HERE))
    opts = {}
    rest = []
    i = 0
    while i < len(argv):
        if argv[i] in ("--dir", "--abi", "--apks"):
            opts[argv[i]] = argv[i + 1]
            i += 2
        else:
            rest.append(argv[i])
            i += 1
    if not rest or rest[0] not in ("fetch", "check", "layout"):
        sys.stdout.write(__doc__ or "")
        return 2
    try:
        rows = load(table_path(root))
        if rest[0] == "fetch":
            return fetch(rows, opts.get("--dir", os.path.join(root, "build", "prebuilt")), rest[1:], opts.get("--abi"))
        if rest[0] == "check":
            return check(rows, root, opts.get("--apks"))
        name, abi, apk, notice = rest[1:5]
        for rel, kind, mode, sha in layout(row(rows, name, abi), apk, notice):
            print("%s\t%s\t%o\t%s" % (rel, kind, mode, sha or "-"))
        return 0
    except PrebuiltError as e:
        print("prebuilt: ERROR %s" % e, file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
