#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""The Google sign-in helper in every image (sources lineage/gmsprops, data devices/_image/gmsprops): one layout and one
check for every model; the model's userspace (device.conf abi) picks the builds.

  system/lib/liblumen_gmsprops.so      arm build: the 32-bit zygote's library (every model)
  system/lib64/liblumen_gmsprops.so    arm64 build (abi arm64 only: the 64-bit zygote)
  system/bin/lumen_gmsprops            the init helper, the build of the userspace (arm32: arm, arm64: arm64)
  system/etc/init/lumen_gmsprops.rc    the init rc (when it acts, the check-in service)
  system/etc/lumen/gms_props.conf      the identity the listed Google processes see (one file for every model)
Owner, mode and label are what the Android build gives these paths (fs_config, plat_file_contexts): libraries 0644
root:root system_lib_file, the helper 0755 root:shell system_file, rc and data 0644 root:root system_file. A tree
without labels (the Play 6 tree, labelled from file_contexts when it is packed) gets none and is checked without them.

Inputs, staged for every device by tools/build/build.py: lumen_gmsprops.rc, gms_props.conf, gmsprops_arm.sha256,
gmsprops_arm64.sha256 (the pins) and the folder gmsprops/ = build/gmsprops of the tree, the output of
'sh lineage/gmsprops/build.sh build/gmsprops' (reproducible: the same bytes on every build host). Every use checks
each build against its pin and its ELF class, machine and kind first.

  gmsprops.py built [DIR]                  DIR (default build/gmsprops) holds both builds with the pinned bytes
  gmsprops.py layout ABI                   the image entries of ABI (arm32, arm64), one per line
  gmsprops.py check IN ABI SYSDIR          a tree or mounted image (its system folder) carries exactly the layout
  gmsprops.py check IN ABI --tar TAR       the same for the members of a system tar (the Z9X)
The image builder uses it as a module: tools/build/engine.py (ops gmsprops, tar_gmsprops), tools/build/tree.py,
tools/build/build.py (staging, the recipe rule) and the image checks of the recipes that list every added file
(build-logic/image/verify.py, op add-gmsprops of the HB, X50 family and RS 20 recipes).
"""
import collections
import hashlib
import os
import stat
import struct
import sys
import tarfile

HERE = os.path.dirname(os.path.abspath(__file__))
RC, CONF, LIB, BIN = "lumen_gmsprops.rc", "gms_props.conf", "liblumen_gmsprops.so", "lumen_gmsprops"
STAGE = "gmsprops"                       # the staged folder of the builds (build/gmsprops in the tree)
BUILT = "build/" + STAGE
DATA = "devices/_image/gmsprops"         # rc, data file and pins in the tree
ABIS = {"arm32": "arm", "arm64": "arm64"}            # device.conf abi -> the build of its userspace
PIN = "gmsprops_%s.sha256"
SYSTEM_FILE, SYSTEM_LIB = "u:object_r:system_file:s0", "u:object_r:system_lib_file:s0"
SHELL = 2000                             # AID_SHELL: fs_config gives /system/bin/* root:shell
# the rc lines the helper needs: the switch and Google services props apply it, the check-in service runs after boot
RC_LINES = ("    exec_background u:r:su:s0 root root -- /system/bin/lumen_gmsprops apply",
            "    start lumen_gmsprops_checkin")
# the one Google services signal of every model's add-on reader (lineage/gmsprops/src/gmsprops_conf.h GP_GAPPS): the rc
# applies the helper on it (TRIGGER, then the apply line)
SIGNAL = "sys.lumen.gapps"
TRIGGER = "on property:%s=*" % SIGNAL
# build -> ELF class (1 = 32-bit, 2 = 64-bit) and machine (40 ARM, 183 AArch64)
ELF = {"arm": (1, 40), "arm64": (2, 183)}

# path below the system folder, staged source below IN, mode, uid, gid, label, build (None: a data file), kind
Entry = collections.namedtuple("Entry", "path src mode uid gid label arch kind")


class GmspropsError(Exception):
    pass


def layout(abi):
    """The image entries of the helper for a userspace of ABI (device.conf abi), in install order."""
    if abi not in ABIS:
        raise GmspropsError("abi %r is not one of %s" % (abi, " ".join(sorted(ABIS))))
    arch = ABIS[abi]
    out = [Entry("lib/" + LIB, "%s/arm/%s" % (STAGE, LIB), 0o644, 0, 0, SYSTEM_LIB, "arm", "lib")]
    if abi == "arm64":
        out.append(Entry("lib64/" + LIB, "%s/arm64/%s" % (STAGE, LIB), 0o644, 0, 0, SYSTEM_LIB, "arm64", "lib"))
    out += [Entry("bin/" + BIN, "%s/%s/%s" % (STAGE, arch, BIN), 0o755, 0, SHELL, SYSTEM_FILE, arch, "bin"),
            Entry("etc/init/" + RC, RC, 0o644, 0, 0, SYSTEM_FILE, None, "rc"),
            Entry("etc/lumen/" + CONF, CONF, 0o644, 0, 0, SYSTEM_FILE, None, "conf")]
    return out


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for b in iter(lambda: f.read(1 << 20), b""):
            h.update(b)
    return h.hexdigest()


def pins(pindir, arch):
    """{file name: sha256} of the pin file of ARCH (gmsprops_<arch>.sha256) in PINDIR."""
    p = os.path.join(pindir, PIN % arch)
    if not os.path.isfile(p):
        raise GmspropsError("no pin file %s" % p)
    out = {}
    for line in open(p, encoding="utf-8").read().split("\n"):
        w = line.split()
        if len(w) == 2 and len(w[0]) == 64 and all(c in "0123456789abcdef" for c in w[0]):
            out[w[1]] = w[0]
        elif line.strip():
            raise GmspropsError("%s: not a sha256 line: %r" % (p, line))
    if sorted(out) != sorted((LIB, BIN)):
        raise GmspropsError("%s pins %s, want %s and %s" % (p, " ".join(sorted(out)) or "nothing", LIB, BIN))
    return out


def elf_kind(path):
    """(class, machine, 'bin' | 'lib') of an ELF shared object or PIE (a PT_INTERP header = an executable)."""
    with open(path, "rb") as f:
        head = f.read(64)
        if len(head) < 52 or head[:4] != b"\x7fELF" or head[5] != 1:
            raise GmspropsError("%s is not a little-endian ELF file" % path)
        cls = head[4]
        if cls == 1:
            e_type, machine, _, _, phoff, _, _, _, phsize, phnum = struct.unpack_from("<HHIIIIIHHH", head, 16)
        elif cls == 2 and len(head) == 64:
            e_type, machine, _, _, phoff, _, _, _, phsize, phnum = struct.unpack_from("<HHIQQQIHHH", head, 16)
        else:
            raise GmspropsError("%s: ELF class %d" % (path, cls))
        if e_type != 3:
            raise GmspropsError("%s: ELF type %d, want a shared object or PIE (3)" % (path, e_type))
        interp = False
        for i in range(min(phnum, 64)):
            f.seek(phoff + i * phsize)
            ph = f.read(4)
            interp |= len(ph) == 4 and struct.unpack("<I", ph)[0] == 3
    return cls, machine, "bin" if interp else "lib"


def check_build(path, arch, kind, want):
    """None when PATH is the pinned build (sha256 WANT) of ARCH and KIND, else why not."""
    if not os.path.isfile(path):
        return "%s is missing (sh lineage/gmsprops/build.sh %s on a build host)" % (path, BUILT)
    got = sha256(path)
    if got != want:
        return "%s is not the pinned build (sha256 %s, want %s)" % (path, got, want)
    try:
        cls, machine, k = elf_kind(path)
    except GmspropsError as e:
        return str(e)
    if (cls, machine, k) != ELF[arch] + (kind,):
        return "%s: ELF class %d machine %d %s, want the %s %s" % (path, cls, machine, k, arch, kind)
    return None


def rc_problems(path):
    text = open(path, encoding="utf-8").read().split("\n")
    out = ["%s lacks the line %r" % (path, ln) for ln in RC_LINES if ln not in text]
    at = [i for i, ln in enumerate(text) if ln == TRIGGER]
    if len(at) != 1 or text[at[0] + 1:at[0] + 2] != [RC_LINES[0]]:
        out.append("%s does not apply the helper on %s (the line %r once, then %r)" % (path, SIGNAL, TRIGGER, RC_LINES[0]))
    return out


def staged(indir, abi):
    """[(Entry, sha256 of its source)] of ABI, every source in the staging folder INDIR checked: the builds against
    their pins (IN/gmsprops_<arch>.sha256), the rc for its lines, the data file present."""
    out, errs = [], []
    for e in layout(abi):
        src = os.path.join(indir, e.src)
        if e.arch:
            why = check_build(src, e.arch, e.kind, pins(indir, e.arch)[os.path.basename(e.src)])
            if why:
                errs.append(why)
                continue
        elif not os.path.isfile(src) or os.path.getsize(src) == 0:
            errs.append("%s is missing or empty" % src)
            continue
        elif e.kind == "rc":
            errs += rc_problems(src)
        out.append((e, sha256(src)))
    if errs:
        raise GmspropsError("; ".join(errs))
    return out


def expected(indir, abi, sysroot="system"):
    """{path below the image root: (mode, uid, gid, label, sha256, source below IN)} of ABI (the image checks)."""
    return {"%s/%s" % (sysroot, e.path): (e.mode, e.uid, e.gid, e.label, sha, e.src) for e, sha in staged(indir, abi)}


def abi_of(sysdir):
    """The userspace of a system folder: arm64 when it has lib64 (the zygote64 libraries), else arm32."""
    return "arm64" if os.path.isdir(os.path.join(sysdir, "lib64")) else "arm32"


def read_label(path):
    """security.selinux of PATH, None when the tree carries no labels (or the host cannot read them)."""
    get = getattr(os, "getxattr", None)
    if get is None:
        return None
    try:
        return get(path, "security.selinux", follow_symlinks=False).rstrip(b"\0").decode()
    except OSError:
        return None


def install(indir, abi, sysdir, owner=True):
    """Write the entries of ABI below SYSDIR (run as root on the build host): mode, owner, and the label when the tree
    carries labels (SYSDIR has one). Every parent folder is the base's; nothing is ever overwritten. Tests pass
    owner=False to write a tree as a normal user."""
    if abi_of(sysdir) != abi:
        raise GmspropsError("%s is a %s userspace, the step says %s" % (sysdir, abi_of(sysdir), abi))
    labels = read_label(sysdir) is not None
    done = []
    for e, _ in staged(indir, abi):
        dst = os.path.join(sysdir, e.path)
        if not os.path.isdir(os.path.dirname(dst)):
            raise GmspropsError("%s: no folder %s in the base" % (e.path, os.path.dirname(dst)))
        if os.path.lexists(dst):
            raise GmspropsError("%s exists already" % dst)
        with open(os.path.join(indir, e.src), "rb") as f, open(dst, "wb") as o:
            o.write(f.read())
        if owner:
            os.chown(dst, e.uid, e.gid)
        os.chmod(dst, e.mode)
        if labels:
            os.setxattr(dst, "security.selinux", e.label.encode() + b"\0", follow_symlinks=False)
        done.append(e.path)
    return done


def tar_args(indir, abi, sysroot="system"):
    """tools/patch_tar.py arguments that add the entries of ABI to a system tar (its members' labels and owners)."""
    args = []
    for e, _ in staged(indir, abi):
        args += ["--add", "%s/%s" % (sysroot, e.path), os.path.join(indir, e.src), "%o" % e.mode, e.label,
                 "%d:%d" % (e.uid, e.gid)]
    return args


def tree_meta(path):
    """(is a regular file, mode, uid, gid, label or None, sha256 or None) of an image path."""
    try:
        st = os.lstat(path)
    except OSError:
        return None
    reg = stat.S_ISREG(st.st_mode)
    return reg, stat.S_IMODE(st.st_mode), st.st_uid, st.st_gid, read_label(path), sha256(path) if reg else None


def problems(indir, abi, meta, labelled):
    """What is wrong with an image of ABI: META(path below the system folder) gives tree_meta's tuple or None,
    LABELLED says the image carries labels. (A 64-bit library in a 32-bit image: the userspace checks refuse it.)"""
    try:
        want = staged(indir, abi)
    except GmspropsError as e:
        return [str(e)]
    out = []
    for e, sha in want:
        m = meta(e.path)
        if m is None:
            out.append("missing %s" % e.path)
            continue
        reg, mode, uid, gid, label, got = m
        if not reg:
            out.append("%s is not a regular file" % e.path)
            continue
        if got != sha:
            out.append("%s is not the staged %s (sha256 %s, want %s)" % (e.path, e.src, got, sha))
        if (mode, uid, gid) != (e.mode, e.uid, e.gid):
            out.append("%s is %o %d:%d, want %o %d:%d" % (e.path, mode, uid, gid, e.mode, e.uid, e.gid))
        if labelled and label != e.label:
            out.append("%s is labelled %s, want %s" % (e.path, label, e.label))
    return out


def check_tree(indir, abi, sysdir, meta=None):
    """Problems of the tree or mounted image whose system folder is SYSDIR ([] = the exact layout of ABI)."""
    if not os.path.isdir(sysdir):
        return ["no system folder %s" % sysdir]
    if abi_of(sysdir) != abi:
        return ["%s is a %s userspace, the step says %s" % (sysdir, abi_of(sysdir), abi)]
    meta = meta or (lambda rel: tree_meta(os.path.join(sysdir, rel)))
    return problems(indir, abi, meta, read_label(sysdir) is not None)


def check_tar(indir, abi, tar, sysroot="system"):
    """Problems of the members of a system tar ([] = the exact layout of ABI, labels and owners included)."""
    mem = {}
    with tarfile.open(tar, encoding="utf-8", errors="surrogateescape") as t:
        names = {m.name.rstrip("/") for m in t}
        for e in layout(abi):
            m = t.getmember("%s/%s" % (sysroot, e.path)) if "%s/%s" % (sysroot, e.path) in names else None
            if m is None:
                continue
            data = t.extractfile(m).read() if m.isreg() else None
            mem[e.path] = (m.isreg(), stat.S_IMODE(m.mode), m.uid, m.gid,
                           m.pax_headers.get("SCHILY.xattr.security.selinux", "").rstrip("\x00") or None,
                           hashlib.sha256(data).hexdigest() if data is not None else None)
    if any(n == sysroot + "/lib64" or n.startswith(sysroot + "/lib64/") for n in names) != (abi == "arm64"):
        return ["%s is not a %s userspace" % (tar, abi)]
    return problems(indir, abi, mem.get, True)


def check_built(builddir, pindir):
    """Problems of a build folder (build/gmsprops): both builds of both files with the pinned bytes."""
    errs = []
    for arch in sorted(ELF):
        try:
            want = pins(pindir, arch)
        except GmspropsError as e:
            errs.append(str(e))
            continue
        for name, kind in ((LIB, "lib"), (BIN, "bin")):
            why = check_build(os.path.join(builddir, arch, name), arch, kind, want[name])
            if why:
                errs.append(why)
    return errs


def main(argv):
    root = os.path.dirname(os.path.dirname(HERE))
    if argv[:1] == ["built"] and len(argv) <= 2:
        errs = check_built(argv[1] if len(argv) > 1 else os.path.join(root, BUILT), os.path.join(root, DATA))
        what = "the builds are the pins"
    elif argv[:1] == ["layout"] and len(argv) == 2:
        try:
            for e in layout(argv[1]):
                print("system/%s\t%o\t%d:%d\t%s\t%s" % (e.path, e.mode, e.uid, e.gid, e.label, e.src))
        except GmspropsError as e:
            print("gmsprops: ERROR %s" % e, file=sys.stderr)
            return 1
        return 0
    elif argv[:1] == ["check"] and len(argv) == 4:
        errs = check_tree(argv[1], argv[2], argv[3])
        what = "%s carries the %s layout" % (argv[3], argv[2])
    elif argv[:1] == ["check"] and len(argv) == 5 and argv[3] == "--tar":
        errs = check_tar(argv[1], argv[2], argv[4])
        what = "%s carries the %s layout" % (argv[4], argv[2])
    else:
        sys.stdout.write(__doc__ or "")
        return 2
    for e in errs:
        print("gmsprops: FAIL %s" % e)
    print("gmsprops: %s" % ("OK " + what if not errs else "%d problems" % len(errs)))
    return 1 if errs else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
