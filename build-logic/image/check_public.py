#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""check_public.py: the one public-image check of every model: may this system image be published? What a model's
image must and must not hold is model data (its rules file); this file names no model.

  check_public.py --model CODE IMAGE [--dump DUMP_EROFS] [--room BYTES] [--no-signers]
  check_public.py --model CODE IMAGE_ROOT BASE_ROOT STOCK_FS [CACHE]

IMAGE is a system image file (mode image): the OTA tools' scanner (release/ota/ota_conf.py check_image runs it with
--model and --dump before a payload or a manifest is made) and the check before a release's SHA256SUMS is signed.
IMAGE_ROOT is a composed image's file tree (mode tree, at compose time): BASE_ROOT the public base it was composed
on, STOCK_FS the stock dump's file trees, CACHE an optional file for the dump's hash list (made once, then reused).
Read only: an erofs image through dump.erofs (--dump, else $DUMP, PATH), an ext4 image through one debugfs rdump into
a temp folder (E2FS=<dir>, Homebrew e2fsprogs, PATH), a tree as it is. Exit 0: the image may be published; 1: it
may not (every finding listed); 2: usage.

RULES: image/public.tsv in the model's folder devices/<code>/, else in the nearest family folder its device.conf
includes (tools/devices/layered.py find). One op per row, OP<TAB>ARG..., '#' starts a comment line; an argument
"-" is nothing, \\t in it a tab and \\n a new line; {NAME} is a value of the run, {NAME!r} its repr, {NAME!e} it
regex-escaped, {prop:KEY} the image's effective prop KEY (None when unset; {prop?:KEY}: "" then), {{ and }} braces.
Values: model, root (the tree), img, name (its file name), size, mode (image or tree), msg (the text a report line
shows), n (findings so far), n_<group> (rows of the group so far) and what the ops below set. Paths in an image are
absolute (/system/...): {path} is one, {rel} the same without the leading /, {src} a path in the tree.
The rows run in order:
  report KIND TEMPLATE          how the run reports: ok (an info line), fail (a finding, printed when found), head
                                and each (the findings at the end), after (always at the end), bad or good (the last
                                line); unset kinds print nothing (ok: the text itself)
  msg GROUP.EVENT TEMPLATE      the text of EVENT for the rows of GROUP
  if COND / elif COND / else / end   COND: terms that must all hold: mode=image|tree, prop:KEY=VALUE,
                                prop:KEY!=VALUE, clean (no finding yet), clean:MARK (none since the row since MARK),
                                has:NAME (the value is set); !TERM negates
  since MARK                    remember the number of findings
  say TEMPLATE                  an info line
  stop TEMPLATE                 end the run at once (exit 1)
  let NAME TEMPLATE             a value
  fs erofs|ext4|dir             how IMAGE is read
  tool STOP                     the reader's tool is there, else stop with STOP
  open STOP                     read an ext4 image now ({stderr} of a failed rdump)
  name STOP RX...               version = group 1 of the last RX the file name matches, else stop
  magic OFFSET HEX OK FAIL fatal|error   the bytes HEX at OFFSET of the file
  size MAX OK FAIL              the file has at most MAX bytes (--room replaces MAX): {room}, {left} (MiB)
  word NAME FILE                the first word of a tree file
  confkey NAME FILE KEY STOP    the value of the first KEY= line of a tree file: None when absent, or stop with STOP
  code NAME o1|xyz VERSION      the version code of VERSION (o1: ota_conf.version_code, xyz: x*10000+y*100+z)
  otaconf parse|device ARG ERROR   the OTA data: ota_conf.parse of the tree file ARG, or ota_conf.device of the model
                                ARG; sets ota, wire_id, repo, manifest_tag, ab_csv, last_copy_csv ("," lists; None
                                when empty); ERROR ({error}) when it refuses (ota stays None)
  table NAME SHA TEXT / table-py NAME PYFILE ATTR   a table sha256 -> what (rows, or a dict/list of a tree module)
  scan SUMMARY TABLE TEMPLATE ...   every regular file hashed; one whose sha256 is in a TABLE is a finding ({path},
                                {what}); SUMMARY: {files}, {bytes}, {n_TABLE}
  same GROUP PATH SRC           PATH is a regular file with the bytes of SRC: missing, differs, owner (owned by uid 0,
                                checked when set: {st}), ok ({sha16}, {mode})
  repo-same A B DIFFERS SAME MISSING   two tree files hold the same bytes (when A exists)
  absent GROUP PATH             nothing at PATH: found
  present GROUP PATH            a file at PATH: missing
  named base|base+links|suffix each|list TEMPLATE NAME...   no file named NAME (base+links: links too), or whose
                                path ends in NAME; each: a finding per file, list: one for all ({list} of {rel})
  mode GROUP MODE PATH          PATH has MODE: bad
  pin GROUP PATH WANT BASE ABSENT UID MODE   the sha256 of PATH ({got}; ABSENT when missing) is WANT ({want}) and
                                not BASE ({base}), with UID and MODE when given: base, differs, owner ({st}), ok
  placeholder GROUP PATH        an empty file at PATH: missing, big ({bytes})
  apk GROUP PATH zip|pk         an APK at PATH (zip: one with AndroidManifest.xml; pk: PK at its start): missing,
                                notapk, ok ({sha16})
  apk-libs GROUP PATH ABI       an APK whose lib/ABI/*.so are stored and start on 4096 (mapped from the APK): missing,
                                notapk, nolibs, unaligned ({list}), ok ({sha16}, {n})
  applets GROUP PATH OPT... -- TOOL...   every <folder of PATH>/TOOL a link to PATH's name, PATH holds every OPT:
                                links ({list}), missing, lacks ({list}), ok ({n}, {sha16})
  otacerts PATH DEVICE NAMES FOREIGN   PATH is what release/ota/make_otacerts.py builds for DEVICE: build ({tail});
                                missing when set, else a missing file counts as empty; with otacerts.notzip set also
                                a zip of exactly the entries NAMES (comma list: names {names}), no private key
                                (privkey), certificates only (notcert), none of the FOREIGN globs (foreign: {cert});
                                ok ({n}: certificates of other key sets checked)
  run PATH SCRIPT TEMPLATE      python3 SCRIPT on the file PATH (when it is one) passes, else TEMPLATE ({out})
  aot-ref PATH ISA FILTER / aot GROUP APK   the APK has oat/ISA/<name>.odex and .vdex, compiled FILTER against the
                                boot image of the odex PATH (tools/lumen/lumen_checks.py oat_keys): missing, bad
                                ({filter}, {sums}, {base})
  signers SCRIPT FAIL OK        python3 SCRIPT on every APK (skipped with --no-signers): FAIL ({n}, {rc}), OK ({tail})
  stock-scan MIN PREBUILT DIRS FILE ENTRY   (mode tree) no file of MIN+ bytes, nor entry of an APK/JAR/APEX/zip,
                                that is not byte-equal in the public base has the sha256 of a stock file or stock
                                entry (the DIRS of STOCK_FS, comma list) the public base does not carry; the APKs of
                                the PREBUILT table whose sha256 is pinned there count as public; sets files, new,
                                stock, stock_new
  props kv|line NEED STOP MISSING FILE...   the effective props of the FILEs (the last line of a key wins; kv: key
                                and value stripped, line: the line); NEED (comma list) must exist, else stop with STOP;
                                MISSING: a finding per missing FILE
  prop GROUP KEY VALUE          bad ({key}, {got}, {want})
  prop-re KEY RX TEMPLATE       the prop ("" when unset) matches RX
  prop-in KEY TEMPLATE VALUE... the prop is one of the VALUEs
  prop-channel KEY RX TEMPLATE  the prop matches RX and its group 1 is no channel of ota_conf.Z9X_CHANNELS ({channel})
  propis KEY VALUE TEMPLATE     the prop is not VALUE
  noprop KEY TEMPLATE           the prop is unset
  noprefix PREFIX TEMPLATE      no prop starts with PREFIX (a finding per key)
  grep TEMPLATE RX FILE...      no stripped line of the FILEs matches RX ({line})
  model-prop KEY RX TEMPLATE    device = the prop: a model code (RX) with devices/<device>/build.conf
  show TEMPLATE KEY...          an info line, {list} = KEY=value, ...
Standard library only.
"""
import glob
import hashlib
import io
import os
import re
import shutil
import struct
import subprocess
import sys
import tempfile
import zipfile

sys.dont_write_bytecode = True
HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
RULES = "image/public.tsv"
ZIPS = (".apk", ".jar", ".apex", ".zip")
TOKEN = re.compile(r"\{\{|\}\}|\{([^{}]*)\}")
USAGE = ("usage: check_public.py --model CODE IMAGE [--dump DUMP_EROFS] [--room BYTES] [--no-signers]\n"
         "       check_public.py --model CODE IMAGE_ROOT BASE_ROOT STOCK_FS [CACHE]")


def sha_bytes(b):
    return hashlib.sha256(b).hexdigest()


def sha_file(p):
    h = hashlib.sha256()
    with open(p, "rb") as f:
        for b in iter(lambda: f.read(1 << 20), b""):
            h.update(b)
    return h.hexdigest()


# ---- readers: one interface over an erofs image, an ext4 image (rdump) and a tree
class Erofs:
    """An erofs image through dump.erofs. Before a scan a path is read by --path (None when dump.erofs refuses it);
    after one, a path is a regular file of the walk or nothing."""

    def __init__(self, img, dump):
        self.img, self.dump, self.nids, self.shas = img, dump, None, {}

    def tool(self):
        return os.path.isfile(self.dump) and os.access(self.dump, os.X_OK)

    def open(self, stop):
        pass

    def run(self, *args):
        r = subprocess.run([self.dump, *args, self.img], stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        if r.returncode != 0:
            raise RuntimeError("dump.erofs %s: %s" % (" ".join(args), r.stderr.decode(errors="replace").strip()[-200:]))
        return r.stdout

    def info(self, path):
        """(type, uid, mode) of a path, or None when it is not in the image."""
        # (dump.erofs 1.9 exits 0 for a missing path too, with only an error line: the "Path :" header tells)
        r = subprocess.run([self.dump, "--path=" + path, self.img], stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        t = r.stdout.decode(errors="replace")
        if r.returncode != 0 or not t.startswith("Path : "):
            return None
        m = re.search(r"Uid: (\d+)\s+Gid: (\d+)\s+Access: ([0-7]{4})", t)
        kind = "dir" if " directory" in t else "file" if "regular file" in t else "other"
        return kind, int(m.group(1)) if m else -1, m.group(3) if m else "?"

    def link(self, path):
        """The target of a symbolic link, or None when the path is no link (or not in the image)."""
        r = subprocess.run([self.dump, "--path=" + path, self.img], stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        t = r.stdout.decode(errors="replace")
        if r.returncode != 0 or not t.startswith("Path : ") or "symlink file" not in t:
            return None
        return self.run("--cat", "--path=" + path).decode(errors="replace")

    def files(self):
        """Every regular file of the image, sorted."""
        if self.nids is None:
            nids, todo, seen = {}, [("/", None)], set()
            while todo:
                path, nid = todo.pop()
                out = self.run("--ls", "--nid=%d" % nid if nid is not None else "--path=" + path)
                rows = out.decode(errors="surrogateescape").split("\n")
                start = next((i for i, x in enumerate(rows) if x.split() == ["NID", "TYPE", "FILENAME"]), None)
                if start is None:
                    raise RuntimeError("dump.erofs --ls %s: no listing" % path)
                for x in rows[start + 1:]:
                    p = x.strip().split(None, 2)
                    if len(p) != 3 or p[2] in (".", ".."):
                        continue
                    n, t, name = int(p[0]), int(p[1]), p[2]
                    child = path.rstrip("/") + "/" + name
                    if t == 2 and n not in seen:
                        seen.add(n)
                        todo.append((child, n))
                    elif t == 1:
                        nids[child] = n
            self.nids = nids
        return sorted(self.nids)

    def names(self):
        return self.files()

    def bytes(self, path):
        if self.nids is not None:
            return self.run("--cat", "--nid=%d" % self.nids[path]) if path in self.nids else None
        r = subprocess.run([self.dump, "--cat", "--path=" + path, self.img], capture_output=True)
        return r.stdout if r.returncode == 0 and not r.stderr.strip().startswith(b"<E>") else None

    def digest(self, path):
        if path in self.shas:
            return self.shas[path]
        b = self.bytes(path)
        if b is None:
            return None
        self.shas[path] = (sha_bytes(b), len(b))
        return self.shas[path]

    def isfile(self, path):
        return self.bytes(path) is not None

    def exists(self, path):
        return self.info(path) is not None

    def has_mode(self, path, mode):
        st = self.info(path)
        return bool(st) and st[2] == mode

    def lines(self, path):
        b = self.bytes(path)
        return None if b is None else b.decode("utf-8", "replace").splitlines(True)

    def close(self):
        if getattr(self, "tmp", None):
            shutil.rmtree(self.tmp, ignore_errors=True)

    def local(self, path):
        b = self.bytes(path)
        if b is None:
            return None
        if not getattr(self, "tmp", None):
            self.tmp = tempfile.mkdtemp(prefix="pubcheck.", dir=os.environ.get("TMPDIR"))
        p = os.path.join(self.tmp, path.strip("/").replace("/", "_"))
        with open(p, "wb") as f:
            f.write(b)
        return p


class Tree:
    """A folder as an image: a mounted or staged tree (follow=False: links and other non-files are no files) or the
    rdump of an ext4 image (Ext4: a link to a file reads as the file)."""
    follow = False

    def __init__(self, root):
        self.root = root

    def tool(self):
        return True

    def open(self, stop):
        pass

    def close(self):
        pass

    def at(self, path):
        return os.path.join(self.root, path.lstrip("/"))

    def info(self, path):
        f = self.at(path)
        if not os.path.lexists(f):
            return None
        st = os.lstat(f)
        kind = "dir" if os.path.isdir(f) and not os.path.islink(f) else "file" if os.path.isfile(f) else "other"
        return kind, st.st_uid, "%04o" % (st.st_mode & 0o7777)

    def link(self, path):
        f = self.at(path)
        return os.readlink(f) if os.path.islink(f) else None

    def isfile(self, path):
        f = self.at(path)
        return os.path.isfile(f) and (self.follow or not os.path.islink(f))

    def files(self):
        """Every regular file (no link), in os.walk order."""
        out = []
        for d, dirs, fs in os.walk(self.root):
            for n in fs:
                p = os.path.join(d, n)
                if os.path.islink(p) or not os.path.isfile(p):
                    continue
                out.append("/" + os.path.relpath(p, self.root))
        return out

    def names(self):
        """Every file name os.walk lists (links too), in its order."""
        out = []
        for d, dirs, fs in os.walk(self.root):
            out += ["/" + os.path.relpath(os.path.join(d, n), self.root) for n in fs]
        return out

    def bytes(self, path):
        if not self.isfile(path):
            return None
        with open(self.at(path), "rb") as f:
            return f.read()

    def digest(self, path):
        if not self.isfile(path):
            return None
        return sha_file(self.at(path)), os.path.getsize(self.at(path))

    def exists(self, path):
        return os.path.lexists(self.at(path))

    def has_mode(self, path, mode):
        st = self.info(path)
        return bool(st) and st[2] == mode

    def lines(self, path):
        if not self.isfile(path):
            return None
        with open(self.at(path), encoding="utf-8", errors="replace") as f:
            return list(f)

    def local(self, path):
        return self.at(path)


class Ext4(Tree):
    follow = True

    def __init__(self, img):
        Tree.__init__(self, None)
        self.img, self.dbg, self.tmp = img, None, None

    def tool(self):
        e2 = os.environ.get("E2FS")
        for c in ([os.path.join(e2, "debugfs")] if e2 else []) + ["/opt/homebrew/opt/e2fsprogs/sbin/debugfs"]:
            if os.access(c, os.X_OK):
                self.dbg = c
                return True
        self.dbg = shutil.which("debugfs")
        return bool(self.dbg)

    def open(self, stop):
        self.tmp = tempfile.mkdtemp(prefix="pubcheck.", dir=os.environ.get("TMPDIR"))
        self.root = os.path.join(self.tmp, "root")
        os.mkdir(self.root)
        r = subprocess.run([self.dbg, "-R", "rdump / " + self.root, self.img], capture_output=True, text=True)
        if not os.path.isfile(os.path.join(self.root, "system", "build.prop")):
            raise Stop(stop, stderr=r.stderr[-500:])

    def close(self):
        if self.tmp:
            shutil.rmtree(self.tmp, ignore_errors=True)

    def has_mode(self, path, mode):
        st = subprocess.run([self.dbg, "-R", "stat " + path, self.img], capture_output=True, text=True).stdout
        return ("Mode:  %s" % mode) in st


class Stop(Exception):
    """The run ends at once: TEMPLATE to stderr (exit 1), or to stdout with out=True."""

    def __init__(self, template, out=False, **values):
        Exception.__init__(self, template)
        self.template, self.out, self.values = template, out, values


# ---- the run
class Run:
    def __init__(self, model, root=ROOT, flags=(), room=None):
        self.root, self.flags, self.room = root, set(flags), room
        self.ctx = {"model": model, "root": root, "mode": "image", "n": 0}
        self.props, self.errors, self.report, self.msgs, self.marks, self.tables = {}, [], {}, {}, {}, {}
        self.rd, self.fsname, self.opened, self.dump = None, None, False, None
        self.rules = rules_of(root, model)

    # values and texts
    def value(self, spec, env):
        name, _, conv = spec.partition("!")
        if name.startswith("prop:"):
            v = self.props.get(name[5:])
        elif name.startswith("prop?:"):
            v = self.props.get(name[6:], "")
        elif name in env:
            v = env[name]
        else:
            v = self.ctx[name]
        return repr(v) if conv == "r" else re.escape(str(v)) if conv == "e" else v

    def text(self, s, raw=False, **env):
        if s is None:
            return None
        m = TOKEN.fullmatch(s)
        if raw and m and m.group(1) is not None:
            return self.value(m.group(1), env)
        return TOKEN.sub(lambda m: "{" if m.group(0) == "{{" else "}" if m.group(0) == "}}"
                         else str(self.value(m.group(1), env)), s)

    def tree(self, rel):
        return os.path.join(self.root, self.text(rel))

    def msg(self, group, event):
        return self.msgs.get(group + "." + event)

    def count(self, group):
        self.ctx["n_" + group] = self.ctx.get("n_" + group, 0) + 1

    # reporting
    def info(self, template, **env):
        if template is None:
            return
        m = self.text(template, **env)
        print(self.text(self.report.get("ok") or "{msg}", msg=m))

    def fail(self, template, **env):
        if template is None:
            raise Stop("check_public: a finding without a message (a msg row is missing)")
        m = self.text(template, **env)
        self.errors.append(m)
        self.ctx["n"] = len(self.errors)
        if self.report.get("fail"):
            print(self.text(self.report["fail"], msg=m))

    def finish(self):
        self.ctx["n"] = len(self.errors)
        if self.errors and self.report.get("head"):
            print(self.text(self.report["head"]))
        if self.report.get("each"):
            for e in self.errors:
                print(self.text(self.report["each"], msg=e))
        if self.report.get("after"):
            print(self.text(self.report["after"]))
        last = self.report.get("bad" if self.errors else "good")
        if last:
            print(self.text(last))
        return 1 if self.errors else 0

    @property
    def reader(self):
        if not self.opened:
            raise Stop("check_public: a row reads the image before its fs row")
        return self.rd

    def cond(self, text):
        ok = True
        for t in text.split(" "):
            neg = t.startswith("!")
            t = t[1:] if neg else t
            if t.startswith("mode="):
                v = self.ctx["mode"] == t[5:]
            elif t.startswith("prop:"):
                k, op, want = re.match(r"prop:([^!=]+)(!=|=)(.*)", t).groups()
                v = (self.props.get(k) == want) == (op == "=")
            elif t == "clean":
                v = not self.errors
            elif t.startswith("clean:"):
                v = len(self.errors) == self.marks[t[6:]]
            elif t.startswith("has:"):
                v = self.ctx.get(t[4:]) is not None
            else:
                raise Stop("check_public: unknown condition %s" % t)
            ok = ok and (v != neg)
        return ok

    def go(self, img, extra):
        self.ctx.update(img=img, name=os.path.basename(img), mode="tree" if extra else "image",
                        size=os.path.getsize(img) if os.path.isfile(img) else None)
        self.img, self.extra = img, extra
        stack = []
        try:
            for n, row in self.rules:
                op, args = row[0], row[1:]
                if op == "if":
                    up = all(f[1] for f in stack)
                    c = up and self.cond(args[0])
                    stack.append([up, c, c])
                elif op == "elif":
                    f = stack[-1]
                    c = f[0] and not f[2] and self.cond(args[0])
                    f[1], f[2] = c, f[2] or c
                elif op == "else":
                    f = stack[-1]
                    f[1], f[2] = f[0] and not f[2], True
                elif op == "end":
                    stack.pop()
                elif all(f[1] for f in stack):
                    getattr(self, "op_" + op.replace("-", "_"))(*args)
            return self.finish()
        except Stop as e:
            t = self.text(e.template, **e.values)
            if e.out:
                print(t)
                return 1
            sys.exit(t)
        finally:
            if self.rd:
                self.rd.close()

    # ---- report and flow
    def op_report(self, kind, template):
        self.report[kind] = template

    def op_msg(self, key, template):
        self.msgs[key] = template

    def op_since(self, mark):
        self.marks[mark] = len(self.errors)

    def op_say(self, template):
        self.info(template)

    def op_stop(self, template):
        raise Stop(template)

    def op_let(self, name, template):
        self.ctx[name] = self.text(template)

    # ---- input
    def op_fs(self, kind):
        self.fsname = kind
        self.rd = {"erofs": lambda: Erofs(self.img, self.dump), "ext4": lambda: Ext4(self.img),
                   "dir": lambda: Tree(self.img)}[kind]()
        self.opened = kind != "ext4"

    def op_tool(self, stop):
        if not self.rd.tool():
            raise Stop(stop)

    def op_open(self, stop):
        self.rd.open(stop)
        self.opened = True

    def op_name(self, stop, *rxs):
        ver = None
        for rx in rxs:
            m = re.fullmatch(rx, self.ctx["name"])
            if m:
                ver = m.group(1)
        if not ver:
            raise Stop(stop)
        self.ctx["version"] = ver

    def op_magic(self, offset, hexbytes, ok, bad, how):
        want = bytes.fromhex(hexbytes)
        with open(self.img, "rb") as f:
            f.seek(int(offset))
            got = f.read(len(want))
        if got == want:
            self.info(ok)
        elif how == "fatal":
            raise Stop(bad)
        else:
            self.fail(bad)

    def op_size(self, most, ok, bad):
        room = int(self.room) if self.room is not None else int(most)
        size = os.path.getsize(self.img)
        self.ctx["size"] = size
        if size > room:
            self.fail(bad, room=room)
        else:
            self.info(ok, room=room, left=(room - size) // 1048576)

    # ---- values
    def op_word(self, name, path):
        with open(self.tree(path)) as f:
            self.ctx[name] = f.read().split()[0]

    def op_confkey(self, name, path, key, stop):
        p = self.tree(path)
        self.ctx[name] = None
        # a descriptor through tools/devices/layered.py, the one reader (the file, else its table in the folder's TOML)
        with _layered(self.root).open_text(p) as f:
            for line in f:
                if line.startswith(key + "="):
                    self.ctx[name] = line.split("=", 1)[1].strip()
                    return
        if stop is not None:
            raise Stop(stop, file=p)

    def ota_conf(self):
        sys.path.insert(0, os.path.join(self.root, "release", "ota"))
        import ota_conf  # noqa: E402  the ota.conf reader and the version code
        return ota_conf

    def op_code(self, name, how, version):
        v = self.text(version)
        if how == "o1":
            self.ctx[name] = str(self.ota_conf().version_code(v))
        else:
            ma, mi, pa = (int(x) for x in v.split("-")[0].split("."))
            self.ctx[name] = str(ma * 10000 + mi * 100 + pa)

    def op_otaconf(self, how, arg, error):
        oc = self.ota_conf()
        self.ctx["ota"] = None
        try:
            c = oc.parse(self.tree(arg)) if how == "parse" else oc.device(self.root, self.text(arg))["ota"]
        except oc.OtaError as e:
            self.fail(error, error=e)
            return
        self.ctx.update(ota=c, wire_id=c["wire_id"], repo=c["repo"], manifest_tag=c["manifest_tag"],
                        ab_csv=",".join(c["ab_ota_partitions"]), last_copy_csv=",".join(c.get("last_copy", [])) or None)

    # ---- files
    def op_table(self, name, sha, what):
        self.tables.setdefault(name, {})[sha] = what
        self.ctx["n_" + name] = len(self.tables[name])

    def op_table_py(self, name, pyfile, attr):
        p = self.tree(pyfile)
        sys.path.insert(0, os.path.dirname(p))
        mod = __import__(os.path.basename(p)[:-3])
        v = getattr(mod, attr)
        self.tables.setdefault(name, {}).update(v if isinstance(v, dict) else {x: x for x in v})
        self.ctx["n_" + name] = len(self.tables[name])

    def op_scan(self, summary, *pairs):
        tabs = [(self.tables[pairs[i]], pairs[i + 1]) for i in range(0, len(pairs), 2)]
        nf = total = 0
        rd = self.reader
        for p in rd.files():
            h, size = rd.digest(p)
            nf, total = nf + 1, total + size
            for tab, t in tabs:
                if h in tab:
                    self.fail(t, path=p, what=tab[h])
        self.info(summary, files=nf, bytes=total)

    def op_same(self, group, path, src):
        self.count(group)
        p = self.tree(src)
        want = sha_file(p)
        owner = self.msg(group, "owner")
        st = self.reader.info(path) if owner or self.msg(group, "ok") else None
        got = self.reader.digest(path)
        env = dict(path=path, rel=path[1:], src=os.path.relpath(p, self.root), st=st)
        if got is None:
            self.fail(self.msg(group, "missing"), **env)
        elif got[0] != want:
            self.fail(self.msg(group, "differs"), **env)
        elif owner and (not st or st[1] != 0):
            self.fail(owner, **env)
        else:
            self.info(self.msg(group, "ok"), sha16=want[:16], mode=st[2] if st else None, **env)

    def op_repo_same(self, a, b, differs, same, missing):
        pa, pb = self.tree(a), self.tree(b)
        if os.path.isfile(pa):
            with open(pa, "rb") as fa, open(pb, "rb") as fb:
                if fa.read() != fb.read():
                    self.fail(differs)
                else:
                    self.info(same)
        else:
            self.info(missing)

    def op_absent(self, group, path):
        self.count(group)
        if self.reader.exists(path):
            self.fail(self.msg(group, "found"), path=path, rel=path[1:])

    def op_present(self, group, path):
        self.count(group)
        if not self.reader.isfile(path):
            self.fail(self.msg(group, "missing"), path=path, rel=path[1:])

    def op_named(self, match, join, template, *names):
        rd = self.reader
        paths = rd.names() if match == "base+links" else rd.files()
        if match == "suffix":
            hits = [p for p in paths if p.endswith(names)]
        else:
            hits = [p for p in paths if os.path.basename(p) in names]
        if join == "list":
            if hits:
                self.fail(template, list=", ".join(p[1:] for p in hits))
        else:
            for p in hits:
                self.fail(template, path=p, rel=p[1:])

    def op_mode(self, group, mode, path):
        self.count(group)
        if not self.reader.has_mode(path, mode):
            self.fail(self.msg(group, "bad"), path=path, rel=path[1:])

    def op_pin(self, group, path, want, base, absent, uid, mode):
        want, base = self.text(want), self.text(base)
        d = self.reader.digest(path)
        got = d[0] if d else absent
        st = self.reader.info(path) if uid is not None or mode is not None else None
        env = dict(path=path, rel=path[1:], got=got, want=want, base=base, st=st)
        if base is not None and got == base:
            self.fail(self.msg(group, "base"), **env)
        elif got != want:
            self.fail(self.msg(group, "differs"), **env)
        elif (uid is not None or mode is not None) and (not st or (uid is not None and st[1] != int(uid))
                                                       or (mode is not None and st[2] != mode)):
            self.fail(self.msg(group, "owner"), **env)
        else:
            self.info(self.msg(group, "ok"), sha16=got[:16], mode=st[2] if st else None, **env)

    def op_placeholder(self, group, path):
        self.count(group)
        b = self.reader.bytes(path)
        if b is None:
            self.fail(self.msg(group, "missing"), path=path, rel=path[1:])
        elif b:
            self.fail(self.msg(group, "big"), path=path, rel=path[1:], bytes=len(b))

    def op_apk(self, group, path, kind):
        b = self.reader.bytes(path)
        env = dict(path=path, rel=path[1:])
        if b is None:
            self.fail(self.msg(group, "missing"), **env)
            return
        if kind == "zip":
            try:
                names = zipfile.ZipFile(io.BytesIO(b)).namelist()
            except zipfile.BadZipFile:
                names = []
            good = "AndroidManifest.xml" in names
        else:
            good = b[:2] == b"PK"
        if not good:
            self.fail(self.msg(group, "notapk"), **env)
        else:
            self.info(self.msg(group, "ok"), sha16=sha_bytes(b)[:16], **env)

    def op_apk_libs(self, group, path, abi):
        apk = self.reader.bytes(path)
        env = dict(path=path, rel=path[1:])
        if apk is None:
            self.fail(self.msg(group, "missing"), **env)
            return
        try:
            libs = [i for i in zipfile.ZipFile(io.BytesIO(apk)).infolist()
                    if i.filename.startswith("lib/%s/" % abi) and i.filename.endswith(".so")]
        except zipfile.BadZipFile:
            libs = None
        if libs is None:
            self.fail(self.msg(group, "notapk"), **env)
        elif not libs or any(i.compress_type != zipfile.ZIP_STORED for i in libs):
            self.fail(self.msg(group, "nolibs"), **env)
        elif unaligned(apk, libs):
            self.fail(self.msg(group, "unaligned"), list=", ".join(unaligned(apk, libs)), **env)
        else:
            self.info(self.msg(group, "ok"), sha16=sha_bytes(apk)[:16], n=len(libs), **env)

    def op_applets(self, group, path, *rest):
        i = rest.index("--")
        opts, tools = [o.encode() for o in rest[:i]], rest[i + 1:]
        folder, target = os.path.dirname(path), os.path.basename(path)
        bad = [t for t in tools if self.reader.link(folder + "/" + t) != target]
        env = dict(path=path, rel=path[1:])
        if bad:
            self.fail(self.msg(group, "links"), list=", ".join(bad), **env)
        tb = self.reader.bytes(path) or b""
        miss = [o.decode() for o in opts if o not in tb]
        if not tb:
            self.fail(self.msg(group, "missing"), **env)
        elif miss:
            self.fail(self.msg(group, "lacks"), list=", ".join(miss), **env)
        if not bad and tb and not miss:
            self.info(self.msg(group, "ok"), n=len(tools), sha16=sha_bytes(tb)[:16], **env)

    def op_otacerts(self, path, device, names, foreign):
        device = self.text(device)
        env = dict(path=path, rel=path[1:], device=device)
        b = self.reader.bytes(path)
        if b is None:
            if self.msg("otacerts", "missing"):
                self.fail(self.msg("otacerts", "missing"), **env)
                return
            b = b""
        before, others = len(self.errors), {}
        with tempfile.TemporaryDirectory() as tmp:
            zp = os.path.join(tmp, "otacerts.zip")
            with open(zp, "wb") as f:
                f.write(b)
            if self.msg("otacerts", "notzip"):
                try:
                    z = zipfile.ZipFile(zp)
                    entries = [(n, z.read(n)) for n in z.namelist()]
                except zipfile.BadZipFile:
                    self.fail(self.msg("otacerts", "notzip"), **env)
                    return
                got = [n for n, _ in entries]
                if got != names.split(","):
                    self.fail(self.msg("otacerts", "names"), names=got, **env)
                for pat in foreign.split(","):
                    for f in glob.glob(os.path.join(self.root, pat)):
                        with open(f, "rb") as fh:
                            d = der(fh.read())
                        if d:
                            others.setdefault(d, os.path.relpath(f, self.root))
                for n, eb in entries:
                    if b"PRIVATE KEY" in eb:
                        self.fail(self.msg("otacerts", "privkey"), entry=n, **env)
                    d = der(eb)
                    if not d:
                        self.fail(self.msg("otacerts", "notcert"), entry=n, **env)
                    elif d in others:
                        self.fail(self.msg("otacerts", "foreign"), entry=n, cert=others[d], **env)
            r = subprocess.run([sys.executable, "-B", os.path.join(self.root, "release", "ota", "make_otacerts.py"),
                                "--root", self.root, "--device", device, "--check", zp], capture_output=True, text=True)
        if r.returncode:
            self.fail(self.msg("otacerts", "build"), tail=(r.stdout + r.stderr).strip().splitlines()[-1:], **env)
        elif len(self.errors) == before:
            self.info(self.msg("otacerts", "ok"), n=len(others), **env)

    def op_run(self, path, script, template):
        if not self.reader.isfile(path):
            return
        r = subprocess.run([sys.executable, "-B", self.tree(script), self.reader.local(path)],
                           capture_output=True, text=True)
        if r.returncode != 0:
            self.fail(template, path=path, rel=path[1:], out=(r.stdout + r.stderr).strip())

    def lumen_checks(self):
        sys.path.insert(0, os.path.join(self.root, "tools", "lumen"))
        import lumen_checks  # noqa: E402  oat_keys
        return lumen_checks

    def op_aot_ref(self, path, isa, flt):
        self.aot = (self.lumen_checks().oat_keys(self.reader.local(path)), isa, flt)

    def op_aot(self, group, apk):
        self.count(group)
        ref, isa, flt = self.aot
        d, nm = os.path.dirname(apk), os.path.basename(apk)[:-4]
        od, vd = "%s/oat/%s/%s.odex" % (d, isa, nm), "%s/oat/%s/%s.vdex" % (d, isa, nm)
        env = dict(path=apk, rel=apk[1:])
        if not (self.reader.isfile(od) and self.reader.isfile(vd)):
            self.fail(self.msg(group, "missing"), **env)
            return
        k = self.lumen_checks().oat_keys(self.reader.local(od))
        if k.get("compiler-filter") != flt or k.get("bootclasspath-checksums") != ref.get("bootclasspath-checksums") \
                or "dex2oat-cmdline" in k:
            self.fail(self.msg(group, "bad"), filter=k.get("compiler-filter"), sums=k.get("bootclasspath-checksums"),
                      base=ref.get("bootclasspath-checksums"), **env)

    def op_signers(self, script, bad, ok):
        if "no-signers" in self.flags:
            return
        apks = sorted(self.reader.local(p) for p in self.reader.files() if p.endswith(".apk"))
        r = subprocess.run([sys.executable, "-B", self.tree(script)] + apks, capture_output=True, text=True)
        out = r.stdout + r.stderr
        tail = out.strip().splitlines()[-2:]
        if r.returncode != 0:
            for line in out.splitlines():
                if "FAIL" in line or "ERROR" in line or "RED" in line:
                    print("     " + line)
            self.fail(bad, n=len(apks), rc=r.returncode)
        else:
            self.info(ok, n=len(apks), tail=" / ".join(tail))

    def op_stock_scan(self, least, prebuilt, dirs, file_t, entry_t):
        least = int(least)
        base, stock, cache = (self.extra + [None])[:3]
        stock_hashes = stock_set(stock, cache, dirs.split(","), least)
        image, pub = tree_files(self.img), tree_files(base)
        public = set()
        for rel, p in pub.items():
            public.add(sha_file(p))
            if rel.endswith(ZIPS):
                public.update(h for _, h in zip_entries(p, least))
        for name, pins in prebuilt_pins(self.tree(prebuilt)).items():
            rel = "system/app/%s/%s.apk" % (name, name)
            if rel in image and sha_file(image[rel]) in pins:
                public.update(h for _, h in zip_entries(image[rel], least))
        stock_new = stock_hashes - public
        new = []
        for rel, p in sorted(image.items()):
            h = sha_file(p)
            if rel in pub and sha_file(pub[rel]) == h:
                continue
            new.append(rel)
            if os.path.getsize(p) >= least and h in stock_new:
                self.fail(file_t, rel=rel, path="/" + rel, sha16=h[:16])
            if rel.endswith(ZIPS):
                for n, eh in zip_entries(p, least):
                    if eh in stock_new:
                        self.fail(entry_t, rel=rel, path="/" + rel, entry=n, sha16=eh[:16])
        self.ctx.update(files=len(image), new=len(new), stock=len(stock_hashes), stock_new=len(stock_new))

    # ---- props
    def op_props(self, strip, need, stop, missing, *files):
        rd = self.reader
        texts = {f: rd.bytes(f) for f in files}
        for f in (need.split(",") if need else []):
            if (texts[f] if f in texts else rd.bytes(f)) is None:
                raise Stop(stop, out=True)
        for f in files:
            t = texts[f]
            if t is None:
                if missing:
                    self.fail(missing, path=f, rel=f[1:])
                continue
            if strip == "kv":
                for line in t.decode(errors="replace").split("\n"):
                    if "=" in line and not line.lstrip().startswith("#"):
                        k, v = line.split("=", 1)
                        self.props[k.strip()] = v.strip()
            else:
                for ln in t.decode("utf-8", "replace").splitlines():
                    ln = ln.strip()
                    if ln and not ln.startswith("#") and "=" in ln:
                        k, v = ln.split("=", 1)
                        self.props[k] = v

    def op_prop(self, group, key, value):
        got, want = self.props.get(key), self.text(value, raw=True)
        if got != want:
            self.fail(self.msg(group, "bad"), key=key, got=got, want=want)

    def op_prop_re(self, key, rx, template):
        if not re.fullmatch(self.text(rx), self.props.get(key, "")):
            self.fail(template, key=key, got=self.props.get(key))

    def op_prop_in(self, key, template, *values):
        got = self.props.get(key)
        if got not in [self.text(v) for v in values]:
            self.fail(template, key=key, got=got)

    def op_prop_channel(self, key, rx, template):
        url = self.props.get(key, "")
        m = re.fullmatch(self.text(rx), url)
        if not m or m.group(1) in self.ota_conf().Z9X_CHANNELS:
            ch = re.search(r"/update-([^/]*)\.json$", url)
            self.fail(template, key=key, got=url, channel=ch.group(1) if ch else "?")

    def op_propis(self, key, value, template):
        if self.props.get(key) == value:
            self.fail(template, key=key, got=value)

    def op_noprop(self, key, template):
        if key in self.props:
            self.fail(template, key=key, got=self.props[key])

    def op_noprefix(self, prefix, template):
        for k in [k for k in self.props if k.startswith(prefix)]:
            self.fail(template, key=k, got=self.props[k])

    def op_grep(self, template, rx, *files):
        for f in files:
            for ln in self.reader.lines(f) or []:
                ln = ln.strip()
                if re.search(rx, ln):
                    self.fail(template, path=f, rel=f[1:], line=ln)

    def op_model_prop(self, key, rx, template):
        c = self.props.get(key, "")
        self.ctx["device"] = c
        if not re.fullmatch(self.text(rx), c) or not _layered(self.root).exists(os.path.join(self.root, "devices", c, "build.conf")):
            self.fail(template)

    def op_vcode(self, version, template, error):
        oc = self.ota_conf()
        v = self.text(version)
        try:
            vc = oc.version_code(v)
            if self.props.get("ro.lumen.version_code") != str(vc):
                self.fail(template, got=self.props.get("ro.lumen.version_code"), vc=vc)
        except oc.OtaError as e:
            self.fail(error, error=e)

    def op_show(self, template, *keys):
        self.info(template, list=", ".join("%s=%s" % (k, self.props.get(k)) for k in keys))


# ---- helpers
def unaligned(apk, infos, page=4096):
    """Stored members whose data does not start on a page boundary. With extractNativeLibs false the libraries
    are mapped straight from the APK, so each one must start at a multiple of 4096 (local header offset + 30 +
    name length + local extra length; the local extra is where zipalign puts its padding)."""
    bad = []
    for i in infos:
        h = apk[i.header_offset:i.header_offset + 30]
        if len(h) < 30 or h[:4] != b"PK\x03\x04":
            bad.append(i.filename)
            continue
        n, e = struct.unpack("<HH", h[26:30])
        if (i.header_offset + 30 + n + e) % page:
            bad.append(i.filename)
    return bad


def der(pem_bytes):
    r = subprocess.run(["openssl", "x509", "-outform", "DER"], input=pem_bytes, capture_output=True)
    return r.stdout if r.returncode == 0 else b""


def tree_files(root):
    """rel -> path of every regular file (no link) of a tree, in os.walk order."""
    out = {}
    for d, dirs, fs in os.walk(root):
        for f in fs:
            p = os.path.join(d, f)
            if os.path.islink(p) or not os.path.isfile(p):
                continue
            out[os.path.relpath(p, root)] = p
    return out


def zip_entries(p, least):
    try:
        with zipfile.ZipFile(p) as z:
            for i in z.infolist():
                if i.file_size >= least and not i.is_dir():
                    yield i.filename, sha_bytes(z.read(i))
    except (zipfile.BadZipFile, OSError, RuntimeError, NotImplementedError):
        return


def prebuilt_pins(path):
    """name -> the sha256 of its published APKs (one row per ABI); empty without the table."""
    pins = {}
    if os.path.isfile(path):
        for ln in open(path, encoding="utf-8"):
            f = ln.rstrip("\n").split("\t")
            if not ln.startswith("#") and len(f) >= 7:
                pins.setdefault(f[0], set()).add(f[6])
    return pins


def stock_set(dump, cache, dirs, least):
    if cache and os.path.isfile(cache):
        return {l.split()[0] for l in open(cache) if l.strip()}
    s, lines = set(), []
    for sub in dirs:
        top = os.path.join(dump, sub)
        if not os.path.isdir(top):
            continue
        for rel, p in tree_files(top).items():
            if os.path.getsize(p) >= least:
                h = sha_file(p)
                s.add(h)
                lines.append(h + " " + sub + "/" + rel)
            if p.endswith(ZIPS):
                for n, h in zip_entries(p, least):
                    s.add(h)
                    lines.append(h + " " + sub + "/" + rel + "!" + n)
    if cache:
        with open(cache, "w") as o:
            o.write("\n".join(lines) + "\n")
    return s


def _layered(root):
    """tools/devices/layered.py of the tree ROOT: every descriptor (devices/<c>/build.conf ...) is read through it."""
    d = os.path.join(root, "tools", "devices")
    if d not in sys.path:
        sys.path.insert(0, d)
    import layered  # noqa: E402
    return layered


def rules_of(root, model):
    """[(line number, [op, arg...])] of the model's rules file; SystemExit 2 when the model has none."""
    sys.path.insert(0, os.path.join(root, "tools", "devices"))
    import layered  # noqa: E402  the model's own file, else its nearest family's
    conf = os.path.join(root, "devices", model, "device.conf")
    path = layered.find(conf, RULES) if layered.exists(conf) else None
    if not path:
        print("check_public: no %s for model %s (devices/%s or a family folder of its device.conf)"
              % (RULES, model, model), file=sys.stderr)
        sys.exit(2)
    out = []
    with open(path, encoding="utf-8") as f:
        for n, line in enumerate(f, 1):
            line = line.rstrip("\n")
            if not line.strip() or line.startswith("#"):
                continue
            row = [None if a == "-" else a.replace("\\t", "\t").replace("\\n", "\n") for a in line.split("\t")]
            out.append((n, row))
    return out


def probe(model, path, got, root=ROOT):
    """What the model's pin rows of PATH say about a file there whose sha256 is GOT (None: no file), from the value
    rows of its rules (no image read): {"want": .., "base": .., "findings": [..], "info": [..]} (tests)."""
    class One(Tree):
        def digest(self, p):
            return (got, 0) if p == path and got is not None else None

        def info(self, p):
            return ("file", 0, "0755") if p == path and got is not None else None

    r = Run(model, root)
    r.rd, r.opened, out = One(None), True, {"findings": r.errors, "info": []}
    r.info = lambda t, **env: out["info"].append(r.text(t, **env)) if t is not None else None
    for n, row in r.rules:
        if row[0] in ("let", "word", "confkey", "msg"):
            getattr(r, "op_" + row[0])(*row[1:])
        elif row[0] == "pin" and row[2] == path:
            out["want"], out["base"] = r.text(row[3]), r.text(row[4])
            r.op_pin(*row[1:])
    return out


def main(a):
    model, dump, room, flags, pos = None, None, None, [], []
    i = 0
    while i < len(a):
        if a[i] in ("--model", "--dump", "--room") and i + 1 < len(a):
            if a[i] == "--model":
                model = a[i + 1]
            elif a[i] == "--dump":
                dump = a[i + 1]
            else:
                room = a[i + 1]
            i += 2
            continue
        if a[i] == "--no-signers":
            flags.append("no-signers")
        else:
            pos.append(a[i])
        i += 1
    if not model or len(pos) not in (1, 3, 4) or (room is not None and not room.isdigit()):
        print(USAGE, file=sys.stderr)
        return 2
    r = Run(model, flags=flags, room=room)
    r.dump = dump or os.environ.get("DUMP") or shutil.which("dump.erofs") or "/opt/homebrew/bin/dump.erofs"
    return r.go(pos[0], pos[1:])


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
