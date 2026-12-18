# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Host side of the one image builder: runs a device's steps (recipe.Variant.steps) on the build host.

Every op is a method op_<name>(*args). Paths: an absolute path is used as is, a bare name is a file of {in}
(the staged inputs). Ops that write the image tree run as root (sudo, unless already root: the Play 6 runs in
docker). Root-side helpers live in tree.py, run as "python3 -I tree.py OP ...".
Rootless (build.py compose inside one fakeroot session, LUMEN_ROOTLESS=1; no sudo on a build host): owners, modes and
labels the ops set live in faked; an image is mounted read-only with FUSE (fuse2fs for ext4, erofsfuse for erofs, as
the user: the folder must be under $HOME, /tmp, /mnt or /media, Ubuntu's fusermount3 rules), and right after the mount
the real owners, modes and xattrs of every entry are read outside the session and set on the mounted entries inside
it (tree.py meta-dump / meta-apply), so every later op reads the image as root would.
"""
import glob
import hashlib
import os
import re
import shlex
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))


def shutil_which(name):
    import shutil
    return shutil.which(name)


class Stop(Exception):
    pass


class BuildError(Exception):
    pass


# ---- the image's statistics consent app list on the finished artefact
# The tree a pack takes and the tar a self-build patches hold exactly one ro.lumen.stats.apps line over all their prop
# files, and it is the list build.py derived for the plan ({stats_apps}: the consent apps the plan installs; empty
# when it installs none). Checked here on the produced files, whatever the recipe wrote (a second row anywhere, a
# hand-written or malformed value, a missing write all stop the build); read by apps/core/lumen-privacy
# StatisticsConsent, which treats a missing or malformed list as no consent.
STATS_KEY = "ro.lumen.stats.apps"
STATS_LINE = re.compile(r"^[ \t]*ro\.lumen\.stats\.apps[ \t]*=.*$", re.M)
STATS_PACKAGE = re.compile(r"^[A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z][A-Za-z0-9_]*)+$")
PROP_FILES = ("build.prop", "default.prop", "prop.default")


def prop_texts(src):
    """(path, text) of every prop file (PROP_FILES by name) of the tar SRC (the build user's own file)."""
    out = []
    import tarfile
    with tarfile.open(src, "r|*") as t:
        for m in t:
            if m.isfile() and os.path.basename(m.name) in PROP_FILES:
                f = t.extractfile(m)
                if f is None:
                    raise BuildError("%s: cannot read %s of %s" % (STATS_KEY, m.name, src))
                out.append((m.name, f.read().decode("utf-8", "replace")))
    return out


def stats_prop_problem(texts, want):
    """None when TEXTS ((path, text) of the artefact's prop files) hold exactly one ro.lumen.stats.apps line and it is
    ro.lumen.stats.apps=WANT, WANT a comma list of package ids or empty; else why not."""
    if want is None:
        return "the plan's derived list is unknown (build.py stats_apps_of, LUMEN_STATS_APPS)"
    if want and not all(STATS_PACKAGE.match(x) for x in want.split(",")):
        return "the derived list %r is no list of package ids" % want
    lines = [(n, m.group(0)) for n, t in texts for m in STATS_LINE.finditer(t)]
    if len(lines) != 1:
        return "%d %s lines in the prop files (%s), want exactly one" % (
            len(lines), STATS_KEY, "; ".join("%s: %s" % x for x in lines) or "none")
    if lines[0][1] != "%s=%s" % (STATS_KEY, want):
        return "%s holds %r, not the derived %s=%s" % (lines[0][0], lines[0][1], STATS_KEY, want)
    return None


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for b in iter(lambda: f.read(1 << 20), b""):
            h.update(b)
    return h.hexdigest()


class Engine:
    def __init__(self, variant, indir):
        self.var, self.indir = variant, indir
        self.su = [] if os.geteuid() == 0 or variant.d.raw.get("root") == "user" else ["sudo"]
        self.rootless = os.environ.get("LUMEN_ROOTLESS") == "1" and bool(os.environ.get("FAKEROOTKEY"))
        self.mounts = []
        self.tar_args, self.tar_paths, self.tar_spec = [], [], []
        self.base_sha = None
        if variant.d.raw["pack"].split()[0] == "build_image":
            os.environ["PATH"] = variant.vals["pack_tool"] + ":" + os.environ.get("PATH", "")

    # ---- helpers
    def die(self, msg):
        raise BuildError(msg)

    def p(self, name):
        return name if name.startswith("/") else os.path.join(self.indir, name)

    def tool(self, name):
        """A build tool: staged in {in}, else from the tree this engine runs in (tools/build, tools)."""
        for d in (self.indir, HERE, os.path.dirname(HERE)):
            if os.path.isfile(os.path.join(d, name)):
                return os.path.join(d, name)
        self.die("no build tool %s" % name)

    def sh(self, cmd, root=False, out=None, check=True, quiet=False, env=None, input=None):
        cmd = (self.su if root else []) + cmd
        if out:
            with open(out, "w") as f:
                r = subprocess.run(cmd, stdout=f, stderr=subprocess.STDOUT, env=env, input=input)
        else:
            r = subprocess.run(cmd, stdout=subprocess.PIPE if quiet else None, stderr=subprocess.STDOUT if quiet else None,
                               env=env, input=input)
        if check and r.returncode != 0:
            if out and os.path.exists(out):
                sys.stdout.write(open(out, errors="replace").read()[-6000:])
            self.die("%s failed (exit %d)" % (" ".join(shlex.quote(c) for c in cmd), r.returncode))
        return r.returncode

    def outside(self, cmd):
        """A command outside the fakeroot session (the real owners and xattrs of a FUSE mount): its standard output."""
        env = {k: v for k, v in os.environ.items() if k not in ("LD_PRELOAD", "FAKEROOTKEY", "FAKED_MODE")}
        r = subprocess.run(cmd, env=env, stdout=subprocess.PIPE)
        if r.returncode:
            self.die("%s failed (exit %d)" % (" ".join(shlex.quote(c) for c in cmd), r.returncode))
        return r.stdout

    def fuse_mount(self, kind, img, d):
        """rootless: IMG read-only on D with FUSE, then its real metadata set on the mounted entries in faked. faked keys
        its records by (device, inode), so both must stay the same for the life of the mount: fuse2fs (libfuse's
        high-level API without use_ino) answers with libfuse's node ids as inode numbers and gives an entry a new id
        when the kernel has evicted its inode (memory pressure) unless noforget keeps every node; erofsfuse numbers
        inodes by their nid. The metadata goes from outside the session to inside through a pipe, never a file."""
        sysroot = os.path.join(os.environ.get("LUMEN_TOOLS") or os.path.expanduser("~/lumen-tools"), "sysroot")
        tool = "erofsfuse" if kind == "erofs" else "fuse2fs"
        path = next((p for p in (os.path.join(sysroot, "usr", "bin", tool), shutil_which(tool)) if p and os.access(p, os.X_OK)), None)
        if not path:
            self.die("rootless mount: no %s (the %s package in %s)" % (tool, tool, sysroot))
        env = {k: v for k, v in os.environ.items() if k not in ("LD_PRELOAD", "FAKEROOTKEY", "FAKED_MODE")}
        env["LD_LIBRARY_PATH"] = os.path.join(sysroot, "usr", "lib", "x86_64-linux-gnu")
        cmd = [path, img, d] + ([] if kind == "erofs" else ["-o", "ro,fakeroot,noforget"])
        if subprocess.run(cmd, env=env, stdout=subprocess.DEVNULL).returncode or not os.path.ismount(d):
            self.die("rootless mount of %s on %s failed (FUSE mounts only under $HOME, /tmp, /mnt, /media)" % (img, d))
        self.mounts.append(d)
        dump = self.outside(["python3", "-I", os.path.join(HERE, "tree.py"), "meta-dump", d, "-"])
        self.sh(["python3", "-I", os.path.join(HERE, "tree.py"), "meta-apply", d, "-"], root=True, input=dump)

    def unmount(self, d):
        if self.rootless:
            return subprocess.run(["fusermount3", "-u", d], stderr=subprocess.DEVNULL).returncode
        return subprocess.run(self.su + ["umount", d], stderr=subprocess.DEVNULL).returncode

    def tree(self, *args, out=None):
        return self.sh(["python3", "-I", os.path.join(HERE, "tree.py")] + list(args), root=True, out=out)

    def lines(self, path, root=False):
        if root:
            r = subprocess.run(self.su + ["cat", path], stdout=subprocess.PIPE)
            if r.returncode:
                self.die("cannot read %s" % path)
            return r.stdout.decode("utf-8", "replace").split("\n")
        return open(path, encoding="utf-8", errors="replace").read().split("\n")

    @staticmethod
    def split_env(args):
        """The leading NAME=value words of a run step are the script's environment (as in a shell), the rest its
        arguments: an argument such as --need CONFIG_USERFAULTFD=y stays an argument."""
        n = 0
        while n < len(args) and re.match(r"^[A-Z_]+=", args[n]):
            n += 1
        return args[:n], args[n:]

    def script(self, name, args, root, log):
        f = self.p(name)
        env, args = self.split_env(args)
        cmd = (["env"] + env if env else []) + (["python3", "-I", f] if f.endswith(".py") else ["bash", f]) + args
        log = os.path.join(self.var.vals["t"], log) if log else None
        self.sh(cmd, root=root, out=log)
        if log:
            tail = [l for l in open(log, errors="replace").read().split("\n") if l.strip()]
            print("\n".join(tail[-3:]))

    def split_log(self, args):
        if args and args[-1].startswith(">"):
            return args[:-1], args[-1][1:]
        return args, None

    def step(self, n, op, args):
        args = [self.var.expand(a) for a in args]
        fn = getattr(self, "op_" + op, None)
        if fn is None:
            self.die("step %d: unknown op %s" % (n, op))
        try:
            fn(*args)
        except TypeError as e:
            self.die("step %d: %s %s: %s" % (n, op, " ".join(args), e))

    def run(self, steps):
        # rootless: faked's state file keeps owners and modes between the sessions of one image (--stage-only, then
        # --image-only), not xattrs: the tree's xattrs go to a file at the end of a session and come back at the start
        tree = self.var.vals.get("root")
        keep = os.path.join(self.var.vals["t"], ".rootless_xattrs.json") if self.rootless and tree else None
        if keep and os.path.isfile(keep) and os.path.isdir(tree):
            self.tree("xattr-load", tree, keep)
        done = False
        try:
            for n, op, args in steps:
                self.step(n, op, args)
            done = True
        except Stop:
            done = True
        finally:
            for m in reversed(self.mounts):
                self.unmount(m)
        if done and keep and os.path.isdir(tree):
            self.tree("xattr-save", tree, keep)

    # ---- inputs
    def op_need(self, *names):
        for n in names:
            if not os.path.isfile(self.p(n)) or os.path.getsize(self.p(n)) == 0:
                self.die("missing input %s (build.py run stages it)" % self.p(n))

    def op_sha(self, name, want):
        f = self.p(name)
        got = sha256(f) if os.path.isfile(f) else "none"
        if got != want:
            self.die("%s is not the pinned file (sha256 %s, want %s)" % (f, got, want))

    def op_sums(self, d):
        r = subprocess.run(["sha256sum", "-c", "--quiet", "--strict", "SHA256SUMS"], cwd=self.p(d))
        if r.returncode:
            self.die("%s: files do not match SHA256SUMS" % self.p(d))

    def op_listed(self, d, *names):
        rows = open(os.path.join(self.p(d), "SHA256SUMS")).read().split("\n")
        for n in names:
            if not any(r.endswith("  " + n) for r in rows):
                self.die("%s: %s is not in SHA256SUMS" % (self.p(d), n))

    def op_line(self, name, line):
        if line not in self.lines(self.p(name), root=name.startswith("/")):
            self.die("%s lacks the line %r" % (self.p(name), line))

    def op_noline(self, name, regex):
        """No line of NAME matches REGEX; a NAME with * is every file it matches (at least one)."""
        rx = re.compile(regex)
        paths = sorted(glob.glob(self.p(name))) if "*" in name else [self.p(name)]
        if not paths:
            self.die("no file %s" % name)
        for p in paths:
            bad = [l for l in self.lines(p) if rx.search(l)]
            if bad:
                self.die("%s has %r" % (p, bad[0]))

    def op_sh_n(self, name):
        self.sh(["sh", "-n", self.p(name)])

    def op_dsu_rc(self, name):
        """The install-from-DSU rc (apps/live-installer/image): its three disabled oneshot services start only on a
        sys.lumen.dsu.request trigger that also needs ro.gsid.image_running=1."""
        rows = self.lines(self.p(name))
        on = [l for l in rows if l.startswith("on ")]
        good = re.compile(r"^on property:sys\.lumen\.dsu\.request=(check|install|reboot) && property:ro\.gsid\.image_running=1$")
        bad = [l for l in on if not good.match(l)]
        if bad or len(on) != 3:
            self.die("%s: triggers %s (want the three DSU requests with ro.gsid.image_running=1)" % (name, bad or on))
        if sum(l.startswith("service ") for l in rows) != 3 or sum(l == "    disabled" for l in rows) != 3:
            self.die("%s is not the three disabled services of apps/live-installer/image" % name)

    def op_file_type(self, name, regex):
        r = subprocess.run(["file", "-b", self.p(name)], stdout=subprocess.PIPE).stdout.decode()
        if not re.match(regex, r):
            self.die("%s: %s, want %s" % (self.p(name), r.strip(), regex))

    def op_tool(self, *names):
        for n in names:
            if not any(os.access(os.path.join(d, n), os.X_OK) for d in os.environ.get("PATH", "").split(":") + ["/sbin"]):
                self.die("no %s on this host" % n)

    def op_run(self, name, *args):
        args, log = self.split_log(list(args))
        self.script(name, args, False, log)

    def op_run_root(self, name, *args):
        args, log = self.split_log(list(args))
        self.script(name, args, True, log)

    def op_out_is(self, name, script, *args):
        """The output of IN/SCRIPT ARGS is the content of IN/NAME (e.g. the id of the base the Mac signed)."""
        r = subprocess.run(["bash", self.p(script)] + list(args), stdout=subprocess.PIPE)
        got, want = r.stdout.decode().strip(), open(self.p(name)).read().strip()
        if r.returncode or got != want:
            self.die("%s %s gives %s, not %s (%s)" % (script, " ".join(args), got or "nothing", want, name))

    def op_out_eq(self, want, name, *args):
        """The output of the staged script NAME ARGS is exactly WANT (e.g. one oat header key of the base)."""
        f = self.p(name)
        r = subprocess.run((["python3", "-I", f] if f.endswith(".py") else ["bash", f]) + list(args), stdout=subprocess.PIPE)
        got = r.stdout.decode("utf-8", "replace").strip()
        if r.returncode or got != want:
            self.die("%s %s gives %s, not %s" % (name, " ".join(args), got or "nothing", want))

    def op_echo(self, *words):
        print(" ".join(words))

    def op_include(self, path):
        """The step rows of the file PATH (WHEN, OP, ARGS as in steps.tsv), written by an earlier step: e.g. one row
        per APK of a plan that a check produced."""
        import recipe
        for n, when, op, args in recipe.read_steps(self.p(path)):
            if recipe.holds(when, self.var.flags):
                self.step(n, op, args)

    def op_join(self, out, *parts):
        """OUT = the PARTS joined with newlines, each without its trailing newlines (a shell's "$(cat F)"), plus one
        newline; a part text:WORDS is the literal WORDS, any other part a file."""
        text = [x[5:] if x.startswith("text:") else open(self.p(x), encoding="utf-8").read().rstrip("\n") for x in parts]
        with open(out, "w", encoding="utf-8") as f:
            f.write("\n".join(text) + "\n")

    def op_sub_file(self, out, src, regex, repl, count="0", want=""):
        """OUT = the file SRC with the matches of REGEX (multiline) replaced by REPL (a re template), at most COUNT per
        line (0: every one; 1: the first of each line, as sed s///). WANT (optional): the number of replacements there
        must be, so a moved anchor stops the build instead of leaving the file unchanged."""
        rx, n = re.compile(regex), int(count)
        rows = open(self.p(src), encoding="utf-8").read().split("\n")
        done = [rx.subn(repl, l, count=n) for l in rows]
        if want and sum(k for _, k in done) != int(want):
            self.die("%s: %d replacements of %r, want %s" % (src, sum(k for _, k in done), regex, want))
        with open(out, "w", encoding="utf-8") as f:
            f.write("\n".join(l for l, _ in done))

    def op_spec_file(self, kind, member, path):
        """One member spec line KIND MEMBER LINE per line of PATH that is no comment and not blank (T: each line of a
        props snippet is in MEMBER)."""
        for l in self.lines(self.p(path)):
            if l and not l.startswith("#"):
                self.tar_spec.append("%s %s %s" % (kind, member, l))

    def op_stop(self):
        raise Stop()

    # ---- base
    def base(self):
        kind, _, path = self.var.expand(self.var.d.pick("base", self.var.flags)).partition(" ")
        return kind, path

    def op_base_pin(self):
        kind, path = self.base()
        want = open(self.p("base.sha256")).read().split()[0]
        if not os.path.isfile(path) or os.path.getsize(path) == 0:
            self.die("no base image %s" % path)
        print("base: checking sha256 of %s" % path)
        got = sha256(path)
        if got != want:
            self.die("base sha256 %s is not the pinned %s (base.sha256)" % (got, want))
        self.base_sha = self.var.vals["base_sha256"] = got
        print("base: ok %s" % got)

    def op_out(self, *what):
        v = self.var.vals
        if "fresh" in what:
            self.sh(["rm", "-rf", v["t"]], root=True)
        os.makedirs(v["t"], exist_ok=True)
        for d in ("mb", "mn") if "mounts" in what else ():
            os.makedirs(v[d], exist_ok=True)

    def op_base_mount(self):
        kind, path = self.base()
        if self.rootless:
            return self.fuse_mount(kind, path, self.var.vals["mb"])
        opt = ["-t", "erofs"] if kind == "erofs" else []
        self.sh(["mount"] + opt + ["-o", "loop,ro", path, self.var.vals["mb"]], root=True)
        self.mounts.append(self.var.vals["mb"])

    def op_base_line(self, rel, line):
        if line not in self.lines(os.path.join(self.var.vals["mb"], rel), root=True):
            self.die("the base is not the pinned build: %s lacks %r" % (rel, line))

    def op_base_prefix(self, rel, prefix):
        if not any(l.startswith(prefix) for l in self.lines(os.path.join(self.var.vals["mb"], rel), root=True)):
            self.die("the base is not the pinned build: no %s line in %s" % (prefix, rel))

    def op_copy_base(self):
        v = self.var.vals
        self.sh(["rm", "-rf", v["root"]], root=True)
        self.sh(["rsync", "-aHAX", "--numeric-ids", v["mb"] + "/", v["root"] + "/"], root=True)
        if self.rootless:
            self.tree("relink", v["root"])
        n = subprocess.run(self.su + ["find", v["root"]], stdout=subprocess.PIPE).stdout.count(b"\n")
        print("base: copied %d entries" % n)

    def op_copy_dir(self, src, dst):
        self.sh(["cp", "-a", src, dst], root=True)

    def op_boot_image_gate(self, dexp, framework):
        n = 0
        for f in sorted(glob.glob(dexp + "/dex_bootjars/android/system/framework/arm/boot*.*")) + \
                sorted(glob.glob(dexp + "/dex_mainlinejars/android/system/framework/arm/boot*.*")):
            if not f.endswith((".art", ".oat", ".vdex")) or not os.path.isfile(f):
                continue
            if self.sh(["cmp", "-s", f, os.path.join(framework, os.path.basename(f))], root=True, check=False):
                self.die("dexpreopt: %s differs from the base's %s" % (f, framework))
            n += 1
        if not n:
            self.die("dexpreopt: no boot image under %s" % dexp)
        print("dexpreopt: boot image gate ok, %d files identical to the base's %s" % (n, framework))

    # ---- tree (root)
    def op_unpack_capex(self, d):
        self.tree("unpack-capex", d)

    def op_base_signed(self, sig, base, top, mode, *must):
        self.tree("base-signed", self.p(sig), base, top, mode, *must)

    def op_keep_rules(self, listname, odex, *keep):
        self.tree("keep-rules", self.p(listname), self.var.vals["sys"], odex, *keep)

    def op_remove(self, listname, root):
        self.tree("remove", self.p(listname), root)

    def op_rm(self, path):
        if self.sh(["test", "-e", path], root=True, check=False):
            self.die("%s is not in the base" % path)
        self.sh(["rm", "-rf", path], root=True)

    def op_exists(self, path):
        if self.sh(["test", "-e", path], root=True, check=False):
            self.die("%s is missing" % path)

    def op_is_dir(self, path):
        if self.sh(["test", "-d", path], root=True, check=False):
            self.die("%s is not a directory" % path)

    def op_absent(self, path):
        hit = glob.glob(path) if "*" in path else [path] if not self.sh(["test", "-e", path], root=True, check=False) else []
        if hit:
            self.die("%s is already in the tree" % hit[0])

    def op_nofind(self, d, pattern):
        """No file under D has a name matching PATTERN (find -name: e.g. no .capex left in the image)."""
        r = subprocess.run(self.su + ["find", d, "-name", pattern, "-print", "-quit"], stdout=subprocess.PIPE)
        hit = r.stdout.decode("utf-8", "replace").strip()
        if r.returncode or hit:
            self.die("%s holds %s" % (d, hit or "nothing readable"))

    def op_gone(self, listname, root):
        """Every path of the staged list LISTNAME (one per line, # comments, * allowed) is absent under ROOT."""
        for p in self.lines(self.p(listname)):
            p = p.strip()
            if not p or p.startswith("#"):
                continue
            r = subprocess.run(self.su + ["find", root, "-path", os.path.join(root, p), "-print", "-quit"],
                               stdout=subprocess.PIPE)
            if r.returncode or r.stdout.strip():
                self.die("%s: %s is still under %s" % (listname, p, root))

    def op_only(self, d, *names):
        got = sorted(subprocess.run(self.su + ["ls", "-A", d], stdout=subprocess.PIPE).stdout.decode().split())
        if got != sorted(names):
            self.die("%s holds %s, want %s" % (d, got, sorted(names)))

    def op_same(self, path, name):
        """PATH (in the tree or the mounted image) is byte for byte the staged input NAME."""
        if self.sh(["cmp", "-s", path, self.p(name)], root=True, check=False):
            self.die("%s is not %s" % (path, self.p(name)))

    def op_link_is(self, path, target):
        got = subprocess.run(self.su + ["readlink", path], stdout=subprocess.PIPE).stdout.decode().strip()
        if got != target:
            self.die("%s links to %r, want %r" % (path, got, target))

    def op_mkdir(self, mode, *dirs):
        self.sh(["install", "-d", "-o", "root", "-g", "root", "-m", mode] + list(dirs), root=True)

    def op_install(self, mode, src, dst):
        srcs = sorted(glob.glob(self.p(src))) if "*" in src else [self.p(src)]
        if not srcs:
            self.die("no input %s" % src)
        self.sh(["install", "-o", "root", "-g", "root", "-m", mode] + srcs + [dst], root=True)

    # ---- an app as its published, already signed APK (tools/build/prebuilt.py, devices/_image/prebuilt.tsv)
    def prebuilt_row(self, name, abi):
        import prebuilt
        try:
            r = prebuilt.row(prebuilt.load(prebuilt.table_path(self.indir)), name, abi)   # tree or flat staging folder
        except prebuilt.PrebuiltError as e:
            self.die(str(e))
        why = prebuilt.check_file(r, self.p(r["file"]))
        if why:
            self.die(why)
        return r

    def op_prebuilt(self, name, abi, appdir):
        """NAME's pinned APK for ABI as the system app folder APPDIR: the APK, NOTICE.txt and lib/<isa>/*.so."""
        self.prebuilt_row(name, abi)
        self.tree("prebuilt", self.indir, name, abi, appdir)

    def op_tar_prebuilt(self, name, abi, member):
        """The same folder as members of a tar base (MEMBER = system/app/NAME), added by tar_patch."""
        import prebuilt
        r = self.prebuilt_row(name, abi)
        work = os.path.join(self.var.vals["t"], "prebuilt", name)
        try:
            args = prebuilt.tar_args(r, self.p(r["file"]), self.p(os.path.basename(r["notice"])), member, work)
        except prebuilt.PrebuiltError as e:
            self.die(str(e))
        self.tar_args += args
        self.tar_paths += [args[i + 1] for i, a in enumerate(args) if a == "--add"]
        print("tar_prebuilt: %s %s as %s, %d members" % (name, r["file"], member, args.count("--add") + args.count("--mkdir")))

    # ---- the services.jar fix of the base (tools/build/framework.py, tools/base_patch/framework.tsv)
    def op_framework(self, base, sysdir):
        """BASE's pinned framework files over the base's own below SYSDIR ({sys}): each must be the pinned base file
        first; written in place (maintainer, mode, label stay), then checked."""
        import framework
        try:
            todo = framework.plan(self.indir, base)
        except framework.FrameworkError as e:
            self.die(str(e))
        for p, src, old, new in todo:
            dst = os.path.join(sysdir, p.split("/", 1)[1])
            have = subprocess.run(self.su + ["sha256sum", dst], stdout=subprocess.PIPE).stdout.decode()[:64]
            if have != old:
                self.die("framework %s: %s is %s, not the base file %s" % (base, dst, have or "missing", old))
            self.sh(["cp", src, dst], root=True)
            have = subprocess.run(self.su + ["sha256sum", dst], stdout=subprocess.PIPE).stdout.decode()[:64]
            if have != new:
                self.die("framework %s: %s not written" % (base, dst))
        print("framework: %s, %d files of the services.jar fix" % (base, len(todo)))

    def op_tar_framework(self, base):
        """The same files as members of a tar base, added by tar_patch over the base's members."""
        import framework
        try:
            todo = framework.plan(self.indir, base)
        except framework.FrameworkError as e:
            self.die(str(e))
        for p, src, old, new in todo:
            self.tar_args += ["--add", p, src, "644"]
            self.tar_paths.append(p)
        print("tar_framework: %s, %d members" % (base, len(todo)))

    # ---- the Google sign-in helper of every image (tools/build/gmsprops.py, devices/_image/gmsprops)
    def gmsprops_staged(self, abi):
        import gmsprops
        try:
            return gmsprops.staged(self.indir, abi)
        except gmsprops.GmspropsError as e:
            self.die("gmsprops: %s" % e)

    def op_gmsprops(self, abi, sysdir):
        """The helper's library, init helper, rc and data file of userspace ABI below SYSDIR ({sys}), every staged build
        checked against its pin first; owner, mode and label as the Android build gives them (tree.py, as root)."""
        self.gmsprops_staged(abi)
        self.tree("gmsprops", self.indir, abi, sysdir)

    def op_tar_gmsprops(self, abi):
        """The same entries as members of a tar base, added by tar_patch with their owners and labels."""
        import gmsprops
        staged = self.gmsprops_staged(abi)
        self.tar_args += gmsprops.tar_args(self.indir, abi)
        self.tar_paths += ["system/" + e.path for e, _ in staged]
        print("tar_gmsprops: %s, %d members" % (abi, len(staged)))

    def op_place(self, src, dst, mode, uid, gid, label):
        """A file with an explicit owner, mode and SELinux label (the label is not left to file contexts)."""
        if src == "-":
            self.sh(["sh", "-c", ': > "$1"', "place", dst], root=True)
        else:
            self.sh(["cp", self.p(src), dst], root=True)
        self.sh(["chown", "%s:%s" % (uid, gid), dst], root=True)
        self.sh(["chmod", mode, dst], root=True)
        self.tree("label", dst, label)

    def op_label(self, path, label):
        self.tree("label", path, label)

    def op_zip_empty(self, path):
        self.tree("zip-empty", path)

    def op_apk_roles(self, sysdir, *rows):
        self.tree("apk-roles", sysdir, self.indir, *rows)

    def op_append(self, src, dst):
        self.sh(["sh", "-c", 'cat "$1" >> "$2"', "append", self.p(src), dst], root=True)

    def op_concat(self, out, *srcs):
        self.sh(["sh", "-c", 'out=$1; shift; cat "$@" > "$out"', "concat", out] + list(srcs), root=True)

    def op_apk_apex_list(self, out):
        root = self.var.vals["root"]
        cmd = ("cd \"$1\" && find . -type f \\( -name '*.apk' -o -name '*.apex' -o -name '*.capex' \\) -print0 "
               "| LC_ALL=C sort -z | xargs -0 sha256sum | sed 's#  \\./#  #'")
        with open(out, "w") as f:
            if subprocess.run(self.su + ["sh", "-c", cmd, "list", root], stdout=f).returncode:
                self.die("cannot list the APKs and APEXes")
        print("apk_apex: %d APKs and APEXes listed for the S1 check" % len(open(out).read().splitlines()))

    def op_cleanup(self, *paths):
        hits = [h for p in paths for h in (sorted(glob.glob(p)) if "*" in p else [p])]
        if hits:
            self.sh(["rm", "-rf"] + hits, root=True)

    # ---- a tar base (the published image's tar, patched: tools/patch_tar.py). Every op also writes the line of the
    # member spec it stands for (tar_spec: A added, P/M replaced, F content, R removed; lumen_checks.py verify)
    def op_tar_add(self, member, src, mode, label=None):
        """A new member from SRC with MODE and the SELinux LABEL (default system_file)."""
        self.tar_args += ["--add", member, self.p(src), mode] + ([label] if label else [])
        self.tar_paths.append(member)
        self.tar_spec += ["A %s %s%s" % (member, mode, " " + label if label else ""), "F %s %s" % (member, self.p(src))]

    def op_tar_replace(self, member, src, mode, label=None):
        """A member of the base replaced by SRC: MODE and LABEL given (spec P), or without LABEL the plain 0644
        system_file member of the base (spec M)."""
        self.tar_args += ["--add", member, self.p(src), mode] + ([label] if label else [])
        self.tar_paths.append(member)
        self.tar_spec += ["P %s %s %s" % (member, mode, label) if label else "M %s" % member,
                          "F %s %s" % (member, self.p(src))]

    def op_tar_mkdir(self, member, mode, label=None):
        self.tar_args += ["--mkdir", member, mode] + ([label] if label else [])
        self.tar_spec.append("A %s %s%s" % (member, mode, " " + label if label else ""))

    def op_tar_rm(self, member):
        """Drop MEMBER (a file or a whole directory) from the tar: a base file the image must not keep."""
        self.tar_args += ["--remove", member]
        self.tar_spec.append("R %s" % member)

    def op_tar_rm_list(self, listname, tar=None):
        """tar_rm of every path of the list LISTNAME (one per line, # comments, white space ignored); with TAR only the
        paths TAR has."""
        names = None
        if tar:
            names = {n.rstrip("/") for n in subprocess.run(["tar", "-tf", tar], stdout=subprocess.PIPE).stdout.decode(
                "utf-8", "surrogateescape").split("\n")}
        for line in self.lines(self.p(listname)):
            path = re.sub(r"\s", "", line.split("#", 1)[0])
            if path and (names is None or path in names):
                self.op_tar_rm(path)

    def op_tar_sub(self, member, src):
        """MEMBER's whole text but its last newline becomes the content of SRC (without trailing newlines)."""
        self.tar_args += ["--sub", member, r"\A[\s\S]*(?=\n\Z)", open(self.p(src)).read().rstrip("\n")]
        self.tar_paths.append(member)

    def op_tar_resub(self, member, regex, repl):
        """Every match of REGEX (multiline) in MEMBER's text becomes REPL (Python re template: \\n, \\1); @file(F) in
        REPL stands for the text of F without its trailing newlines."""
        def text(m):
            return open(self.p(m.group(1)), encoding="utf-8").read().rstrip("\n").replace("\\", "\\\\")
        self.tar_args += ["--sub", member, regex, re.sub(r"@file\(([^)]+)\)", text, repl)]
        if member not in self.tar_paths:
            self.tar_paths.append(member)

    def op_tar_get(self, tar, member, out):
        """The regular member MEMBER of TAR into the file OUT (e.g. a file of the base a check or a tool reads)."""
        data = self.tar_text(tar, member)
        if not data:
            self.die("%s has no regular member %s" % (tar, member))
        with open(out, "wb") as f:
            f.write(data)

    def op_tar_prop(self, name, tar, member, key):
        """{NAME} = the value of the one KEY= line of MEMBER of TAR."""
        vals = re.findall(r"^%s=(.*)$" % re.escape(key), self.tar_text(tar, member).decode("utf-8", "replace"), re.M)
        if len(vals) != 1:
            self.die("%s of %s: %d %s= lines, want one" % (member, tar, len(vals), key))
        self.var.vals[name] = vals[0]

    def op_spec(self, *words):
        """One line of the member spec as it is (C changed, T required line, X forbidden line, K kept props)."""
        self.tar_spec.append(" ".join(words))

    def op_tar_spec(self, out):
        """The member spec of every tar op so far into OUT (lumen_checks.py verify BASE TAR OUT)."""
        with open(out, "w") as f:
            f.write("\n".join(self.tar_spec) + "\n")

    def op_tar_patch(self, out):
        kind, base = self.base()
        if kind != "tar":
            self.die("tar_patch needs a tar base, not %s" % kind)
        log = os.path.join(self.var.vals["t"], "patch_tar.log")
        self.sh(["python3", self.tool("patch_tar.py"), base, out, "--mtime", self.var.vals["ts"]] + self.tar_args, out=log)
        print("\n".join(open(log).read().split("\n")[-5:]))
        with open(os.path.join(self.var.vals["t"], "tar_paths.txt"), "w") as f:
            f.write("\n".join(self.tar_paths) + "\n")
        self.stats_check(out)

    def stats_check(self, src):
        """The finished tree or tar SRC carries exactly the plan's ro.lumen.stats.apps line (stats_prop_problem)."""
        p = stats_prop_problem(self.artefact_props(os.path.expanduser(self.p(src))), self.var.vals.get("stats_apps"))
        if p:
            self.die("%s: %s: %s" % (src, STATS_KEY, p))
        print("%s: %s=%s, the one line" % (os.path.basename(src.rstrip("/")) or src, STATS_KEY, self.var.vals["stats_apps"]))

    def artefact_props(self, src):
        """(path, text) of every prop file of the tree or tar SRC. A tree is read as its owner reads it (the stage tree
        of a sudo build is root's, its build.prop files 0600): find and cat through sudo there; any failure stops."""
        if not os.path.isdir(src):
            return prop_texts(src)
        names = []
        for n in PROP_FILES:
            names += ["-o", "-name", n] if names else ["-name", n]
        r = subprocess.run(self.su + ["find", src, "-type", "f", "("] + names + [")", "-print0"],
                           stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        if r.returncode:
            self.die("%s: cannot list the prop files of %s: %s" % (STATS_KEY, src, r.stderr.decode(errors="replace")[-300:]))
        out = []
        for p in sorted(x for x in r.stdout.decode("utf-8", "replace").split("\0") if x):
            c = subprocess.run(self.su + ["cat", "--", p], stdout=subprocess.PIPE, stderr=subprocess.PIPE)
            if c.returncode:
                self.die("%s: cannot read %s: %s" % (STATS_KEY, p, c.stderr.decode(errors="replace")[-300:]))
            out.append((os.path.relpath(p, src), c.stdout.decode("utf-8", "replace")))
        return out

    def tar_text(self, tar, member):
        return subprocess.run(["tar", "-xOf", tar, member], stdout=subprocess.PIPE).stdout

    def op_tar_same(self, tar, member, src):
        if self.tar_text(tar, member) != open(self.p(src), "rb").read():
            self.die("%s in %s is not %s" % (member, tar, src))

    def op_tar_line(self, tar, member, line):
        if line not in self.tar_text(tar, member).decode("utf-8", "replace").split("\n"):
            self.die("%s of %s lacks %r" % (member, tar, line))

    def op_tar_noname(self, tar, regex):
        names = subprocess.run(["tar", "-tf", tar], stdout=subprocess.PIPE).stdout.decode().split("\n")
        bad = [n for n in names if re.search(regex, n)]
        if bad:
            self.die("%s has %s" % (tar, bad[:5]))

    def op_tar_noline(self, tar, regex, *members):
        for m in members:
            bad = [l for l in self.tar_text(tar, m).decode("utf-8", "replace").split("\n") if re.search(regex, l)]
            if bad:
                self.die("%s of %s has %r" % (m, tar, bad[0]))

    # ---- image
    def op_pack(self, src):
        self.stats_check(src)   # the artefact itself: exactly the plan's ro.lumen.stats.apps line
        v, d = self.var.vals, self.var.d
        kind, *args = self.var.expand(d.raw["pack"]).split()
        tool = self.var.expand(d.pick("pack_tool", self.var.flags))
        img, log = v["img"], os.path.join(v["t"], "mkfs.log")
        if kind == "build_image":
            return self.build_image(src, tool, args)
        if kind == "erofs_tar":
            return self.erofs_tar(src, tool, args)
        if kind != "erofs":
            self.die("pack %s: not an erofs pack" % kind)
        for t in ("mkfs.erofs", "fsck.erofs"):
            if not os.access(os.path.join(tool, t), os.X_OK):
                self.die("no host tool %s/%s" % (tool, t))
        for f in (img, img + ".sha256"):
            if os.path.exists(f):
                os.unlink(f)
        v["uuid"] = self.var.expand(d.raw["uuid"])
        uuid = subprocess.run(["python3", "-I", "-c", "import sys, uuid; print(uuid.uuid5(uuid.NAMESPACE_OID, sys.argv[1]))",
                               v["uuid"]], stdout=subprocess.PIPE).stdout.decode().strip()
        v["uuid"] = uuid
        # -T alone fixes every inode's time (compact inodes). SOURCE_DATE_EPOCH in mkfs.erofs's environment would switch
        # it to clamping with extended inodes (erofs-utils 1.7 parse_source_date_epoch): sudo's env_reset always dropped
        # it, so the image never depends on whether the pack runs through sudo or in the rootless session
        env = {k: val for k, val in os.environ.items() if k != "SOURCE_DATE_EPOCH"}
        if self.rootless:
            self.tree("xattr-order", src)
        self.sh([tool + "/mkfs.erofs"] + args + ["-T" + v["ts"], "-U" + uuid, img, src], root=True, out=log, env=env)
        self.sh(["chown", "%d:%d" % (os.getuid(), os.getgid()), img], root=True)
        self.sh([tool + "/fsck.erofs", img], out=os.path.join(v["t"], "fsck.log"))
        print("fsck.erofs: ok")

    def erofs_tar(self, tar, tool, args):
        """The image of a tar where the LineageOS host tools are (pack_runner, e.g. a container on the Mac), then
        fsck, extract and the read back of every added or substituted member (erofs_tar.sh)."""
        v, t = self.var.vals, self.var.vals["t"]
        runner = self.var.expand(self.var.d.pick("pack_runner", self.var.flags) or "").split()
        inside = (lambda p: p.replace(t, "/work")) if runner else (lambda p: p)
        sh = os.path.join(t, "erofs_tar.sh")
        self.sh(["cp", self.tool("erofs_tar.sh"), sh])
        cmd = runner + ["bash", inside(sh), tool, inside(v["img"]), inside(tar), inside(os.path.join(t, "tar_paths.txt")),
                        str(len(self.tar_paths))] + args
        self.sh(cmd, out=os.path.join(t, "img.log"))
        log = open(os.path.join(t, "img.log")).read()
        if "FSCK_OK" not in log or "EXTRACT_OK" not in log or " 0 mismatches" not in log:
            self.die("erofs_tar: fsck, extract or read back failed (img.log)")
        print("\n".join(l for l in log.split("\n") if l.startswith(("readback", "FSCK", "EXTRACT"))))

    def build_image(self, src, tool, args):
        """The base build's own build_image with its image_info (ext4: fs_config, file_contexts, reserve, hashtree);
        it picks the partition type from the output name, so it writes system.img; run from the source tree, which
        the image_info's avb key path is relative to."""
        info, srcdir = args
        v = self.var.vals
        out = os.path.join(v["t"], "system.img")
        self.sh(["cp", info, os.path.join(v["t"], "image_info.txt")])
        if subprocess.run(["build_image", src, os.path.join(v["t"], "image_info.txt"), out, src], cwd=srcdir).returncode:
            self.die("build_image failed")
        os.replace(out, v["img"])

    def op_mount_image(self):
        v = self.var.vals
        if self.rootless:
            return self.fuse_mount("erofs", v["img"], v["mn"])
        self.sh(["mount", "-t", "erofs", "-o", "loop,ro", v["img"], v["mn"]], root=True)
        self.mounts.append(v["mn"])

    def op_umount(self, path):
        if self.rootless:
            if self.unmount(path):
                self.die("fusermount3 -u %s failed" % path)
        else:
            self.sh(["umount", path], root=True)
        self.mounts = [m for m in self.mounts if m != path]

    def op_budget(self, limit):
        size = os.path.getsize(self.var.vals["img"])
        self.var.vals["size"] = str(size)
        if size > int(limit):
            self.die("image is %d bytes, over the budget %s" % (size, limit))

    def op_sha256(self):
        img = self.var.vals["img"]
        self.var.vals["size"] = str(os.path.getsize(img))
        self.var.vals["sha256"] = h = sha256(img)
        with open(img + ".sha256", "w") as f:
            f.write("%s  %s\n" % (h, os.path.basename(img)))

    def op_set(self, name, src, regex):
        """{NAME} = group 1 of the first match of REGEX in the file SRC (one source for a value, e.g. a cert)."""
        m = re.search(regex, open(self.p(src), encoding="utf-8").read())
        if not m:
            self.die("%s: no %s in %s" % (name, regex, src))
        self.var.vals[name] = m.group(1)

    INFO = re.compile(r"@(sha|catsha|first)\(([^)]*)\)")

    def info_value(self, m):
        kind, arg = m.group(1), m.group(2)
        if kind == "sha":
            return sha256(self.p(arg))
        if kind == "catsha":
            h = hashlib.sha256()
            for f in arg.split(","):
                h.update(open(self.p(f), "rb").read())
            return h.hexdigest()
        f, _, prefix = arg.partition(",")
        return next((l[len(prefix):] for l in self.lines(self.p(f)) if l.startswith(prefix)), "")

    def op_info(self, name, *rows):
        """Rows into {t}/NAME; @sha(F), @catsha(F,F..), @first(F,PREFIX) are computed, a row @file(F) copies F."""
        out = []
        for r in rows:
            if r.startswith("@file(") and r.endswith(")"):
                out.append(open(self.p(r[6:-1])).read().rstrip("\n"))
            else:
                out.append(self.INFO.sub(self.info_value, r))
        if name == "BUILD_INFO.txt" and os.environ.get("LUMEN_SOURCE_COMMIT"):
            # the public commit of a release build, the one props.py writes into the image as ro.lumen.source_commit
            # (tools/release/source_gate.sh reads it here and tags the release on it)
            out.append("source_commit=" + os.environ["LUMEN_SOURCE_COMMIT"])
        with open(os.path.join(self.var.vals["t"], name), "w") as f:
            f.write("\n".join(out) + "\n")
        if name == "BUILD_INFO.txt":
            sys.stdout.write("\n".join(out) + "\n")
