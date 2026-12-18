# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Content manifest of a system image or tree (run as root on the build host: owners, labels, unreadable files).
  manifest.py IMAGE|DIR OUTDIR    OUTDIR/files.tsv (sorted: path type mode uid gid nlink size sha256|target xattrs)
                                  OUTDIR/props.txt (the build.prop files, path:line)
  diff A B                        every differing row of two OUTDIRs; exit 1 when they differ
An image is mounted read-only (erofs or ext4, found by its magic); a DIR is read as it is.
"""
import hashlib
import os
import stat
import subprocess
import sys
import tempfile

PROPS = ("system/build.prop", "system/product/etc/build.prop", "system/system_ext/etc/build.prop",
         "build.prop", "product/etc/build.prop", "system_ext/etc/build.prop")
TYPES = ((stat.S_ISREG, "f"), (stat.S_ISDIR, "d"), (stat.S_ISLNK, "l"), (stat.S_ISCHR, "c"), (stat.S_ISBLK, "b"),
         (stat.S_ISFIFO, "p"), (stat.S_ISSOCK, "s"))


def fs_kind(img):
    with open(img, "rb") as f:
        head = f.read(2048)
    if head[1024:1028] == b"\xe2\xe1\xf5\xe0":
        return "erofs"
    if head[1080:1082] == b"\x53\xef":
        return "ext4"
    raise SystemExit("manifest: %s is neither erofs nor ext4" % img)


def file_sha(p):
    h = hashlib.sha256()
    with open(p, "rb") as f:
        for b in iter(lambda: f.read(1 << 20), b""):
            h.update(b)
    return h.hexdigest()


def xattr_text(p):
    out = []
    for k in sorted(os.listxattr(p, follow_symlinks=False)):
        v = os.getxattr(p, k, follow_symlinks=False)
        out.append("%s=%s" % (k, v.rstrip(b"\0").decode() if k == "security.selinux" else v.hex()))
    return ",".join(out) or "-"


def walk(top):
    rows = []
    for d, dirs, files in os.walk(top):
        dirs.sort()
        for n in sorted(dirs + files):
            p = os.path.join(d, n)
            rel = os.path.relpath(p, top)
            st = os.lstat(p)
            kind = next(t for f, t in TYPES if f(st.st_mode))
            what = file_sha(p) if kind == "f" else os.readlink(p) if kind == "l" else "-"
            rows.append("\t".join([rel, kind, "%04o" % stat.S_IMODE(st.st_mode), str(st.st_uid), str(st.st_gid),
                                   str(st.st_nlink) if kind == "f" else "-", str(st.st_size) if kind == "f" else "-",
                                   what, xattr_text(p)]))
    return sorted(rows)


def props(top):
    out = []
    for rel in PROPS:
        p = os.path.join(top, rel)
        if os.path.isfile(p) and not os.path.islink(p):
            out += ["%s:%s" % (rel, l) for l in open(p, encoding="utf-8", errors="replace").read().split("\n")
                    if l.strip() and not l.startswith("#")]
    return out


def write(top, outdir):
    os.makedirs(outdir, exist_ok=True)
    rows, pr = walk(top), props(top)
    for name, data in (("files.tsv", rows), ("props.txt", pr)):
        with open(os.path.join(outdir, name), "w") as f:
            f.write("\n".join(data) + "\n")
    tsv = os.path.join(outdir, "files.tsv")
    print("manifest: %d entries, %d props, files.tsv %s" % (len(rows), len(pr), file_sha(tsv)))


def main(argv):
    target, outdir = argv[0], argv[1]
    if os.path.isdir(target):
        write(target, outdir)
        return 0
    mnt = tempfile.mkdtemp(prefix="lumen-manifest-")
    kind = fs_kind(target)
    opts = ["-t", "erofs", "-o", "loop,ro"] if kind == "erofs" else ["-t", "ext4", "-o", "loop,ro,noload"]
    subprocess.run(["mount"] + opts + [target, mnt], check=True)
    try:
        write(mnt, outdir)
    finally:
        subprocess.run(["umount", mnt])
        os.rmdir(mnt)
    return 0


def diff(a, b):
    bad = 0
    for name in ("files.tsv", "props.txt"):
        ra = {l.split("\t")[0] if name == "files.tsv" else l: l for l in open(os.path.join(a, name)).read().split("\n") if l}
        rb = {l.split("\t")[0] if name == "files.tsv" else l: l for l in open(os.path.join(b, name)).read().split("\n") if l}
        for k in sorted(set(ra) | set(rb)):
            if ra.get(k) != rb.get(k):
                bad += 1
                print("%s\n  A %s\n  B %s" % (k, ra.get(k, "(absent)"), rb.get(k, "(absent)")))
        print("diff %s: %d rows in A, %d in B" % (name, len(ra), len(rb)))
    print("diff: %s" % ("identical" if not bad else "%d differences" % bad))
    return 1 if bad else 0


if __name__ == "__main__":
    if sys.argv[1:2] == ["diff"]:
        sys.exit(diff(sys.argv[2], sys.argv[3]))
    sys.exit(main(sys.argv[1:]))
