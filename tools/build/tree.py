# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Root-side tree helpers of the image builder (run as root: python3 -I tree.py OP ARGS).
  unpack-capex DIR                      every .capex of DIR becomes its original_apex (maintainer, label of the .capex)
  base-signed SIG BASE TOP MODE MUST..  the Mac-signed platform set over the base copy (SIG/base_signed.tsv)
  keep-rules LIST SYS ODEX [KEEP..]     a removal list removes no classpath APEX and no provisioning app
  remove LIST ROOT                      every listed path is in ROOT, removed, and nothing else goes
  label PATH LABEL                      security.selinux of PATH
  zip-empty FILE                        FILE becomes an empty zip in place (inode, owner, mode, label kept)
  apk-roles SYS IN ROW..                manifest roles of the image's own apps (ROW = REL:PACKAGE:ROLE[?])
  prebuilt IN NAME ABI APPDIR           NAME's published APK for ABI as the system app folder APPDIR (prebuilt.py)
  gmsprops IN ABI SYSDIR                the Google sign-in helper of userspace ABI below SYSDIR (gmsprops.py)
  meta-dump DIR OUT                     (rootless, outside the fakeroot session) owner, mode, type and xattrs of every
                                        entry of the FUSE-mounted image DIR -> OUT (JSON; - = standard output)
  xattr-order DIR                       (rootless, inside the session, right before the pack) the xattrs of every entry
                                        of DIR listed in the order they were set, as a real file system lists them
                                        (faked lists the newest first): mkfs.erofs writes them in the order it reads
  xattr-save DIR OUT / xattr-load DIR IN (rootless, inside the session) the xattrs of every entry of DIR kept across
                                        two sessions: faked's state file holds owners and modes, not xattrs (the
                                        --stage-only and --image-only runs of one image)
  relink DIR                            (rootless, inside the session) every symlink of DIR made again with its target,
                                        owner and xattrs: a new link is 0777 as a root copy's (fuse2fs shows the ext4
                                        inode's 0644 and faked keeps it through rsync, a symlink's mode cannot be set)
  meta-apply DIR IN                     (rootless, inside the session) those values (IN, - = standard input) set on the
                                        entries of DIR (faked keeps them; the read-only mount refuses the real change,
                                        which is ignored), then read back through the session; stops when faked already
                                        holds a record of any entry of the fresh mount (a stale one)
"""
import glob
import hashlib
import io
import os
import shutil
import sys
import time
import zipfile

ROLES = ("setup", "home", "persistent", "plain", "nohome")


def fail(m):
    sys.exit("ERROR: " + m)


def sha(p):
    h = hashlib.sha256()
    with open(p, "rb") as f:
        for b in iter(lambda: f.read(1 << 20), b""):
            h.update(b)
    return h.hexdigest()


def xattrs(p):
    return {k: os.getxattr(p, k, follow_symlinks=False) for k in os.listxattr(p, follow_symlinks=False)}


def unpack_capex(d):
    n = 0
    for c in sorted(glob.glob(os.path.join(d, "*.capex"))):
        out = c[:-len(".capex")] + ".apex"
        with zipfile.ZipFile(c) as z, open(out, "wb") as f:
            f.write(z.read("original_apex"))
        st = os.stat(c)
        os.chown(out, st.st_uid, st.st_gid)
        os.chmod(out, 0o644)
        for k in os.listxattr(c):
            os.setxattr(out, k, os.getxattr(c, k))
        os.unlink(c)
        n += 1
    print("apex: %d .capex unpacked, %d .apex in total, %d .capex left" % (
        n, len(glob.glob(os.path.join(d, "*.apex"))), len(glob.glob(os.path.join(d, "*.capex")))))


def base_signed(sig, base, top, mode, must, touch=False):
    """Every row of base_signed.tsv goes over its base copy only when the base file is the one the Mac read (old
    sha256) and the staged file the one it wrote (new sha256). Owner and label stay the tree's; MODE is keep (the
    base path's) or an octal mode. A row whose base file is a .capex writes the .apex: over the unpacked one, or
    in place of the .capex (removed)."""
    rows, kinds = [], {}
    for n, line in enumerate(open(os.path.join(sig, "base_signed.tsv")), 1):
        if line.startswith("#") or not line.strip():
            continue
        p = line.rstrip("\n").split("\t")
        if len(p) != 5:
            fail("base_signed: base_signed.tsv:%d: expected 5 columns" % n)
        path, kind, old, new, rep = p
        for x in (path, rep):
            if not x.startswith("system/") or ".." in x.split("/") or "//" in x:
                fail("base_signed: base_signed.tsv:%d: bad path %r" % (n, x))
        if kind not in ("apk", "apex", "mac_permissions"):
            fail("base_signed: base_signed.tsv:%d: unknown kind %r" % (n, kind))
        if rep != path and not (kind == "apex" and rep.endswith(".capex") and path == rep[:-len(".capex")] + ".apex"):
            fail("base_signed: %s replaces %s: only a .capex may be replaced by its .apex" % (path, rep))
        src, bf, dst = os.path.join(sig, path), os.path.join(base, rep), os.path.join(top, path)
        if not os.path.isfile(src) or sha(src) != new:
            fail("base_signed: %s: not the file the Mac signed (new sha256 %s)" % (path, new))
        if not os.path.isfile(bf) or os.path.islink(bf) or sha(bf) != old:
            fail("base_signed: %s: the base file is not the one the Mac signed (old sha256 %s)" % (rep, old))
        target = dst if os.path.lexists(dst) else os.path.join(top, rep)
        if not os.path.isfile(target) or os.path.islink(target):
            fail("base_signed: %s: not in the composed tree" % path)
        rows.append((path, src, dst, target))
        kinds[kind] = kinds.get(kind, 0) + 1
    paths = {r[0] for r in rows}
    for m in must:
        if m not in paths:
            fail("base_signed: %s is not in the signed set: not a complete base output of the Mac" % m)
    now = time.time()
    for path, src, dst, target in rows:
        st, attrs = os.lstat(target), xattrs(target)
        shutil.copyfile(src, dst)
        os.chown(dst, st.st_uid, st.st_gid)
        os.chmod(dst, st.st_mode & 0o7777 if mode == "keep" else int(mode, 8))
        for k, v in attrs.items():
            os.setxattr(dst, k, v, follow_symlinks=False)
        if target != dst:
            os.unlink(target)
        if touch:
            os.utime(os.path.dirname(dst), (now, now))
    print("base_signed: %d files installed over the base (%s)" % (len(rows), ", ".join("%s %d" % kv for kv in sorted(kinds.items()))))


def entries(listfile):
    out = []
    for line in open(listfile, encoding="utf-8"):
        p = line.rstrip("\n").split("\t")[0].strip()
        if p and not p.startswith("#"):
            out.append(p)
    return out


def expand(root, paths):
    out = []
    for p in paths:
        if "*" in p:
            out += sorted(os.path.relpath(x, root) for x in glob.glob(os.path.join(root, p)))
        else:
            out.append(p)
    return out


def keep_rules(listfile, sysdir, odex, keep):
    """No APEX that puts jars on the classpath (the system_server odex lists them; removing one makes odrefresh
    recompile at every boot) and no provisioning app (ManagedProvisioning is the work-profile app); every KEEP
    path stays in the base."""
    if not os.path.isfile(odex) or not os.path.getsize(odex):
        fail("debloat: no %s (the system_server odex lists the classpath APEXes)" % odex)
    blob = open(odex, "rb").read()
    for p in entries(listfile):
        if p.endswith((".apex", ".capex")):
            m = os.path.basename(p).rsplit(".", 1)[0]
            if ("/apex/%s/" % m).encode() in blob:
                fail("debloat: %s puts jars on the classpath: never removed" % m)
        if "rovision" in p and "ManagedProvisioning" not in p:
            fail("debloat: %s is a provisioning app: it stays" % p)
    for k in keep:
        if not os.path.lexists(os.path.join(sysdir, k)):
            fail("debloat: %s is missing in the base" % k)


def remove(listfile, root):
    def tree():
        out = set()
        for d, dirs, files in os.walk(root):
            for n in dirs + files:
                out.add(os.path.relpath(os.path.join(d, n), root))
        return out
    paths = expand(root, entries(listfile))
    for p in paths:
        if p.startswith("/") or ".." in p.split("/"):
            fail("remove: bad path %s" % p)
    twice = sorted({p for p in paths if paths.count(p) > 1} | {p for p in paths for q in paths if p.startswith(q + "/")})
    if twice:
        fail("remove: listed twice or inside another entry: " + ", ".join(twice))
    missing = [p for p in paths if not os.path.lexists(os.path.join(root, p))]
    if missing:
        fail("remove: not in the base: " + ", ".join(missing))
    before = tree()
    expect = {x for x in before for p in paths if x == p or x.startswith(p + "/")}
    for p in paths:
        f = os.path.join(root, p)
        if os.path.isdir(f) and not os.path.islink(f):
            shutil.rmtree(f)
        else:
            os.unlink(f)
    gone, new = before - tree(), tree() - before
    if new or gone != expect:
        fail("remove: removed %s, unexpected %s" % (sorted(gone ^ expect)[:20], sorted(new)[:20]))
    print("remove: %d paths of %s, %d files and folders removed, nothing else" % (len(paths), os.path.basename(listfile), len(gone)))


def label(path, value):
    os.setxattr(path, "security.selinux", value.encode() + b"\0", follow_symlinks=False)


def zip_empty(path):
    b = io.BytesIO()
    zipfile.ZipFile(b, "w").close()
    with open(path, "r+b") as f:
        f.truncate(0)
        f.write(b.getvalue())
    print("%s now holds no entry (%d bytes)" % (path, len(b.getvalue())))


HOME = "android.intent.category.HOME"
SETUP_HOME = 10


def live_home_priorities(els):
    """The HOME filter priorities PackageManager resolves, from apkinfo.parse_axml elements: only activity and
    activity-alias filters, and none of an application or activity that the manifest disables (android:enabled false,
    as ManagedProvisioning's PostEncryptionActivity at 10)."""
    out, app_on, comp_on, comp_depth, flt = [], True, True, None, None
    for depth, tag, a in els:
        if comp_depth is not None and depth <= comp_depth:
            comp_depth, comp_on = None, True
        if tag == "application":
            app_on = a.get("enabled", True) is not False
        elif tag in ("activity", "activity-alias"):
            comp_depth, comp_on = depth, a.get("enabled", True) is not False
        elif tag == "intent-filter":
            flt = [a.get("priority", 0), app_on and comp_on, False] if comp_depth is not None else None
            if flt:
                out.append(flt)
        elif tag == "category" and flt is not None and a.get("name") == HOME:
            flt[2] = True
    return [p for p, live, home in out if live and home]


def home_clashes(setup, home, others):
    """Who else answers HOME: SETUP and HOME are the priorities of Lumen Setup and Lumen Home (None = not in the
    image), OTHERS (rel, live HOME priorities) every other priv-app (only a priv-app's priority is not capped). An app
    at 10 or above takes the first start from Lumen Setup; one at or above Lumen Home's priority makes Android show
    its chooser (a tie, the RS30 beta2 trial: TvProvision and Lumen Home both at 3) or open that app instead."""
    out = []
    for rel, prios in others:
        top = max(prios) if prios else None
        if top is None:
            continue
        if setup is not None and top >= SETUP_HOME:
            out.append("%s has a HOME filter at priority %s (Lumen Setup is %s)" % (rel, top, SETUP_HOME))
        elif home is not None and top >= home:
            out.append("%s has a HOME filter at priority %s, Lumen Home %s: Android shows its chooser or opens it"
                       % (rel, top, home))
    return out


def apk_roles(sysdir, indir, rows):
    """setup: HOME priority exactly 10, no SETUP_WIZARD; home: a HOME filter below 10; persistent: persistent, no
    HOME; plain: not persistent, no HOME; nohome: no HOME. REL:PKG:ROLE? = only when present. Then, when a setup or a
    home row is given, no other priv-app of the tree takes HOME from them (home_clashes)."""
    sys.path.insert(0, indir)
    import apkinfo  # tools/lumen/apkinfo.py, staged, read only
    wiz = "android.intent.category.SETUP_WIZARD"

    def manifest(rel):
        with open(os.path.join(sysdir, rel), "rb") as f, zipfile.ZipFile(io.BytesIO(f.read())) as z:
            return z.read("AndroidManifest.xml")

    def facts(rel):
        return apkinfo.manifest_facts(manifest(rel))
    said, setup, home_rel, home_prio = [], None, None, None
    for row in rows:
        rel, pkg, role = row.split(":")
        optional = role.endswith("?")
        role = role.rstrip("?")
        if role not in ROLES:
            fail("apk roles: unknown role %s" % role)
        if optional and not os.path.exists(os.path.join(sysdir, rel)):
            said.append("no %s" % rel)
            continue
        f = facts(rel)
        home, pers = f["homePriorities"], f.get("persistent")
        ok = f["package"] == pkg and {
            "setup": home == [SETUP_HOME] and wiz not in f["categories"],
            "home": bool(home) and max(home or [0]) < SETUP_HOME,
            "persistent": bool(pers) and not home,
            "plain": not pers and not home,
            "nohome": not home}[role]
        if not ok:
            fail("apk roles: %s: %s, persistent %s, HOME %s (want %s %s)" % (rel, f["package"], pers, home, pkg, role))
        if role == "setup":
            setup = rel
        if role == "home":
            home_rel, home_prio = rel, max(home)
        said.append("%s %s" % (pkg, role))
    others = []
    for part in ("", "product", "system_ext") if setup or home_rel else ():
        for apk in sorted(glob.glob(os.path.join(sysdir, part, "priv-app", "*", "*.apk"))):
            rel = os.path.relpath(apk, sysdir)
            if rel not in (setup, home_rel):
                others.append((rel, live_home_priorities(apkinfo.parse_axml(manifest(rel)))))
    bad = home_clashes(SETUP_HOME if setup else None, home_prio, others)
    if bad:
        fail("apk roles: " + "; ".join(bad))
    below = min(p for p in (SETUP_HOME if setup else None, home_prio) if p is not None) if others else None
    print("apk roles: %s%s" % ("; ".join(said), "; %d other priv-apps below HOME %s" % (len(others), below)
                                if others else ""))


def install_prebuilt(indir, name, abi, appdir):
    """The app folder of a prebuilt app (tools/build/prebuilt.py install), its APK checked against the table first."""
    sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
    import prebuilt
    try:
        r = prebuilt.row(prebuilt.load(os.path.join(indir, prebuilt.TABLE)), name, abi)
        why = prebuilt.check_file(r, os.path.join(indir, r["file"]))
        if why:
            fail("prebuilt: " + why)
        prebuilt.install(r, os.path.join(indir, r["file"]), os.path.join(indir, os.path.basename(r["notice"])), appdir)
    except prebuilt.PrebuiltError as e:
        fail("prebuilt: %s" % e)
    n = sum(len(fs) + len(ds) for _, ds, fs in os.walk(appdir)) + 1
    print("prebuilt: %s %s (%s, versionCode %s) as %s, %d entries" % (name, r["file"], r["package"], r["version"], appdir, n))


def install_gmsprops(indir, abi, sysdir):
    """The Google sign-in helper's entries of ABI below SYSDIR (tools/build/gmsprops.py install), checked first."""
    sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
    import gmsprops
    try:
        done = gmsprops.install(indir, abi, sysdir)
    except gmsprops.GmspropsError as e:
        fail("gmsprops: %s" % e)
    else:
        print("gmsprops: %s, %s" % (abi, " ".join(done)))


def walk(top):
    yield ""
    for root, dirs, files in os.walk(top):
        dirs.sort()
        rel = os.path.relpath(root, top)
        for n in sorted(dirs) + sorted(files):
            yield n if rel == "." else os.path.join(rel, n)


def meta(path):
    st = os.lstat(path)
    return [st.st_uid, st.st_gid, st.st_mode & 0o7777, st.st_mode & 0o170000, {k: v.hex() for k, v in xattrs(path).items()}]


def meta_dump(top, out):
    """OUT '-' = standard output: the engine pipes it into meta-apply, so no file of it exists on a disk the session
    tracks (a file the session opens is looked up in faked by its device and inode like any other)."""
    import json
    if os.environ.get("FAKEROOTKEY"):
        fail("meta-dump runs outside the fakeroot session (the real metadata of the mount)")
    rows = {p: meta(os.path.join(top, p) if p else top) for p in walk(top)}
    if out == "-":
        json.dump(rows, sys.stdout)
        sys.stdout.flush()
    else:
        with open(out, "w") as f:
            json.dump(rows, f)
    print("meta: %d entries of %s read" % (len(rows), top), file=sys.stderr if out == "-" else sys.stdout)


def meta_apply(top, listfile):
    import errno
    import json
    if not os.environ.get("FAKEROOTKEY"):
        fail("meta-apply runs inside the fakeroot session")
    rows = json.load(sys.stdin) if listfile == "-" else json.load(open(listfile))

    def faked(call, *args, **kw):   # faked keeps the value; the read-only mount refuses the real change (fuse2fs: EIO)
        try:
            call(*args, **kw)
        except OSError as e:
            if e.errno not in (errno.EROFS, errno.EPERM, errno.EACCES, errno.EIO):
                raise
    # a fresh mount is unknown to faked: every entry reads root:root, its real type and mode, no xattrs. Anything else
    # is a record faked keeps (by device and inode) of an entry that is gone, e.g. of an earlier mount on the same
    # device number: applying over it would mix two images, so stop
    stale = [p for p, (uid, gid, mode, fmt, xa) in rows.items()
             if meta(os.path.join(top, p) if p else top) != [0, 0, mode, fmt, {}]]
    if stale:
        fail("%d entries of the fresh mount %s already have records in faked (another image's on this device number, "
             "or a state file of another session), first %s" % (len(stale), top, stale[:3]))
    for p, (uid, gid, mode, fmt, xa) in rows.items():
        d = os.path.join(top, p) if p else top
        faked(os.chown, d, uid, gid, follow_symlinks=False)
        # the mode only when the session shows another one (a FUSE mount already shows its real modes, and a chmod
        # on a read-only fuse2fs mount answers EIO and leaves the server answering ERANGE); a symlink's is 0777
        if fmt != 0o120000 and os.lstat(d).st_mode & 0o7777 != mode:
            faked(os.chmod, d, mode)
        for k, v in xa.items():
            os.setxattr(d, k, bytes.fromhex(v), follow_symlinks=False)

    def same(got, want):
        return got[:2] + got[3:] == want[:2] + want[3:] and (want[3] == 0o120000 or got[2] == want[2])
    bad = [p for p, r in rows.items() if not same(meta(os.path.join(top, p) if p else top), r)]
    if bad:
        fail("%d entries of %s read back with other metadata through the session, first %s" % (len(bad), top, bad[:3]))
    print("meta: %d entries of %s set in the session (%d with xattrs), read back ok" % (
        len(rows), top, sum(1 for r in rows.values() if r[4])))


def xattr_order(top):
    """faked lists an entry's xattrs newest first (a new one goes in front, a replaced one keeps its place), the kernel's
    ext4 oldest first (a new one goes last, a replaced one keeps its place): the same set calls leave one order the
    reverse of the other. Set again in the listed order, faked lists them in the reversed one, the ext4 order of the
    sudo path, so mkfs.erofs writes the same bytes."""
    if not os.environ.get("FAKEROOTKEY"):
        fail("xattr-order runs inside the fakeroot session")
    n = 0
    for p in walk(top):
        d = os.path.join(top, p) if p else top
        names = os.listxattr(d, follow_symlinks=False)
        if len(names) < 2:
            continue
        vals = [(k, os.getxattr(d, k, follow_symlinks=False)) for k in names]
        for k in names:
            os.removexattr(d, k, follow_symlinks=False)
        for k, v in vals:
            os.setxattr(d, k, v, follow_symlinks=False)
        if os.listxattr(d, follow_symlinks=False) != names[::-1]:
            fail("%s: the session does not list xattrs newest first (%s)" % (d, os.listxattr(d, follow_symlinks=False)))
        n += 1
    print("xattr-order: %d entries of %s with several xattrs listed oldest first" % (n, top))


def xattr_save(top, out):
    import json
    if not os.environ.get("FAKEROOTKEY"):
        fail("xattr-save runs inside the fakeroot session")
    rows = {}
    for p in walk(top):
        d = os.path.join(top, p) if p else top
        names = os.listxattr(d, follow_symlinks=False)
        if names:
            rows[p] = [[k, os.getxattr(d, k, follow_symlinks=False).hex()] for k in names]
    with open(out + ".part", "w") as f:
        json.dump(rows, f)
    os.replace(out + ".part", out)
    print("xattrs: %d entries of %s saved for the next session" % (len(rows), top))


def xattr_load(top, listfile):
    """the saved xattrs set again in a new session, listed in the saved order (faked lists the newest first, so they
    go in from the last to the first)"""
    import json
    if not os.environ.get("FAKEROOTKEY"):
        fail("xattr-load runs inside the fakeroot session")
    rows = json.load(open(listfile))
    n = 0
    for p, items in rows.items():
        d = os.path.join(top, p) if p else top
        if not os.path.lexists(d):
            continue
        want = [(k, bytes.fromhex(v)) for k, v in items]
        if [(k, os.getxattr(d, k, follow_symlinks=False)) for k in os.listxattr(d, follow_symlinks=False)] == want:
            continue
        for k in os.listxattr(d, follow_symlinks=False):
            os.removexattr(d, k, follow_symlinks=False)
        for k, v in reversed(want):
            os.setxattr(d, k, v, follow_symlinks=False)
        if os.listxattr(d, follow_symlinks=False) != [k for k, _ in want]:
            fail("%s: the xattrs read back in another order (%s)" % (d, os.listxattr(d, follow_symlinks=False)))
        n += 1
    print("xattrs: %d of %d saved entries of %s set in this session" % (n, len(rows), top))


def relink(top):
    n = 0
    for root, dirs, files in os.walk(top):
        for name in dirs + files:
            p = os.path.join(root, name)
            st = os.lstat(p)
            if st.st_mode & 0o170000 != 0o120000 or st.st_mode & 0o7777 == 0o777:
                continue
            target, xa = os.readlink(p), xattrs(p)
            os.unlink(p)
            os.symlink(target, p)
            os.chown(p, st.st_uid, st.st_gid, follow_symlinks=False)
            for k, v in xa.items():
                os.setxattr(p, k, v, follow_symlinks=False)
            n += 1
    print("relink: %d symlinks of %s made again (mode 0777)" % (n, top))


def main(argv):
    op, args = argv[0], argv[1:]
    if op == "meta-dump":
        meta_dump(*args)
    elif op == "meta-apply":
        meta_apply(*args)
    elif op == "relink":
        relink(*args)
    elif op == "xattr-order":
        xattr_order(*args)
    elif op == "xattr-save":
        xattr_save(*args)
    elif op == "xattr-load":
        xattr_load(*args)
    elif op == "unpack-capex":
        unpack_capex(*args)
    elif op == "base-signed":
        mode = args[3]
        base_signed(args[0], args[1], args[2], mode.split("+")[0], args[4:], touch=mode.endswith("+touch"))
    elif op == "keep-rules":
        keep_rules(args[0], args[1], args[2], args[3:])
    elif op == "remove":
        remove(*args)
    elif op == "label":
        label(*args)
    elif op == "zip-empty":
        zip_empty(*args)
    elif op == "apk-roles":
        apk_roles(args[0], args[1], args[2:])
    elif op == "prebuilt":
        install_prebuilt(*args)
    elif op == "gmsprops":
        install_gmsprops(*args)
    else:
        fail("unknown op %s" % op)


if __name__ == "__main__":
    main(sys.argv[1:])
