#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""verify.py: the one image check of every model. A composed tree (staged root or mounted image) is held against the
base image it was made from and the composer's inputs, or a composed image file is checked on its own, by the model's
recipe (devices/<code>/image/verify.tsv, or its family's): no model is named here.

  python3 -I verify.py RECIPE KEY=VALUE...      run as root (labels, owners, the image mount)

The recipe is one op per row, WHEN<TAB>OP<TAB>ARGS. WHEN is * or terms joined by ',' (all must hold, !term = not):
the terms are set by the flag ops. {name} in an argument is a KEY of the command line or a let/descriptor value.
Ops, by group:
  setup     include FILE (the rows of that IN file run here: a model's own rows, e.g. devices/<c>/image/
            model_verify.tsv), need KEY..., let NAME TEXT, flag NAME KEY REGEX (fullmatch), flag-line NAME FILE LINE (a line of the IN
            file), flag-prop NAME FILE KEY REGEX (the last value in the new tree), flag-all NAME TERM..., cut KEY SUFFIX,
            o1 NAME KEY (the O1 version code), labels raw|text (labels compared with or without their NUL)
  stops     die MSG, die-unless KEY REGEX MSG, die-lacks FILE LINE MSG, die-prefix / die-noprefix FILE P1|P2 MSG
  tree      scan SUB (base= and new= below SUB); then what may differ: gone-list FILE below|top (top: a * line, every base path of its depth it matches), gone-path PATH,
            gone-area PREFIX -EXCL..., gone-oat, keep PATH, swap-capex, add PATH UID:GID MODE LABEL SRC (SRC: an IN
            file, '-' a 0-byte placeholder, '/' a folder, '=SHA' pinned, '=@FILE' pinned by the first word of an IN
            file, '*' any content), add-prebuilt, add-gmsprops, replace PATH SRC, replace-framework, change PATH...,
            change-module MODULE ATTR DIR, append PATH, signed FILE strict|plain, unsign PATH..., mode-free PATH,
            free PATH..., banned WORD...; diff [addressed] [nobase] [types] [differ] [signed-base] [signed-old]
            [gone-ok] [mode-free-suffix=S] [summary=TEXT]
  checks    over the new tree (FILE = a path below new=; IN files are named as staged): see the op_ functions below
            (rc, props, apps, blobs, the HAL apps, the image file; vendor-props LABEL FILE SRC: the vendor's prop rows)
            own-apks REGEX TABLE DIR...: every APK of Lumen's own packages is this tree's build (op_own_apks)
            version-code FILE VERSION: the release VERSION says its O1 version code in FILE (op_version_code)
Prints notes (verify: TEXT) as it goes, then every finding (verify: ERROR TEXT) and verify: OK or verify: FAILED (N);
exit 0 = OK, 1 = findings or a stop (verify: STOP TEXT).
"""
import base64
import fnmatch
import hashlib
import json
import os
import re
import shutil
import stat
import subprocess
import sys
import tempfile
import zipfile

EMPTY = hashlib.sha256(b"").hexdigest()


class Stop(Exception):
    pass


_SHA = {}
_ST = {}


def sha(p):
    if p not in _SHA:
        h = hashlib.sha256()
        with open(p, "rb") as f:
            for b in iter(lambda: f.read(1 << 20), b""):
                h.update(b)
        _SHA[p] = h.hexdigest()
    return _SHA[p]


def lst(p):
    if p not in _ST:
        _ST[p] = os.lstat(p)
    return _ST[p]


def xattr(p, k):
    try:
        return os.getxattr(p, k, follow_symlinks=False)
    except OSError:
        return None


def under(p, roots):
    return any(p == r or p.startswith(r + "/") for r in roots)


def ident_lines(path):
    return {ln.strip() for ln in open(path, encoding="utf-8") if ln.strip() and not ln.startswith("#")}


def list_lines(path):
    return [ln.split("\t", 1)[0].strip() for ln in open(path, encoding="utf-8") if ln.strip() and not ln.startswith("#")]


def props_first(path):
    out = {}
    for raw in open(path, encoding="utf-8", errors="replace"):
        if "=" in raw and not raw.startswith("#"):
            out.setdefault(raw.split("=", 1)[0], raw.rstrip("\n").split("=", 1)[1])
    return out


def props_last(path):
    out = {}
    for line in open(path, encoding="utf-8", errors="replace").read().split("\n"):
        if "=" in line and not line.startswith("#"):
            k, v = line.split("=", 1)
            out[k] = v
    return out


def props_strip(path):
    out = {}
    for raw in open(path, encoding="utf-8", errors="replace"):
        s = raw.strip()
        if s and not s.startswith("#") and "=" in s:
            k, v = s.split("=", 1)
            out[k.strip()] = v.strip()
    return out


PROPS = {"first": props_first, "last": props_last, "strip": props_strip}


def o1(v):
    m = re.fullmatch(r"(\d+)\.(\d+)\.(\d+)(?:-(beta|rc)(\d+))?", v)
    if not m:
        return None
    k = {"beta": 0, "rc": 50}
    return (int(m.group(1)) * 1000000 + int(m.group(2)) * 10000 + int(m.group(3)) * 100
            + (k[m.group(4)] + int(m.group(5)) if m.group(4) else 99))


def oat_value(path, key):
    with open(path, "rb") as f:
        data = f.read(1 << 20)   # the oat header and its key-value store are at the start of .rodata
    i = data.find(key + b"\x00")
    if i < 0:
        return None
    j = data.find(b"\x00", i + len(key) + 1)
    return data[i + len(key) + 1:j].decode("ascii", "replace") if j > 0 else None


def pem_der_sha(path):
    b64 = "".join(ln.strip() for ln in open(path, encoding="ascii") if ln.strip() and not ln.startswith("-----"))
    return hashlib.sha256(base64.b64decode(b64)).hexdigest()


def opts(args):
    """KEY=VALUE and bare words of an op's arguments"""
    out = {}
    for a in args:
        k, _, v = a.partition("=")
        out[k] = v if _ else True
    return out


class Verify:
    def __init__(self, recipe, words):
        self.recipe = recipe
        self.v = {}
        for w in words:
            k, eq, val = w.partition("=")
            if not eq:
                raise SystemExit("verify: STOP argument %r is not KEY=VALUE" % w)
            self.v[k] = val
        self.t = set()
        self.bad, self.mark = [], 0
        self.B, self.N = {}, {}
        self.label_raw = False
        self.gone, self.must, self.areas, self.oat, self.capex = set(), set(), [], False, False
        self.tops = []
        self.added, self.replaced, self.changed, self.append = {}, {}, set(), set()
        self.signed, self.swap, self.unsigned, self.mode_ok, self.free, self.words = {}, {}, set(), set(), [], []
        self.blob, self.apex, self.halapps, self.apk = {}, {}, {}, None
        self.stats = {}
        self.rows = []
        for n, raw in enumerate(open(recipe, encoding="utf-8"), 1):
            line = raw.rstrip("\n")
            if not line.strip() or line.startswith("#"):
                continue
            f = line.split("\t")
            if len(f) < 2:
                raise SystemExit("verify: STOP %s:%d: not WHEN<TAB>OP[<TAB>ARGS]" % (recipe, n))
            self.rows.append((n, f[0], f[1], f[2:]))

    # ---- basics
    def when(self, w):
        return w == "*" or all((t[1:] not in self.t) if t.startswith("!") else (t in self.t) for t in w.split(","))

    def x(self, s):
        def one(m):
            if m.group(1) not in self.v:
                raise Stop("%s: {%s} is not set" % (self.recipe, m.group(1)))
            return self.v[m.group(1)]
        return re.sub(r"\{([A-Za-z_][A-Za-z0-9_]*)\}", one, s)

    def inp(self, name):
        return os.path.join(self.v["in"], name)

    def nf(self, rel):
        """the new tree's file REL, or None"""
        return self.N.get(rel) if self.N else (os.path.join(self.v["new"], rel)
                                               if os.path.lexists(os.path.join(self.v["new"], rel)) else None)

    def label(self, p):
        v = xattr(p, "security.selinux")
        if v is None:
            return None
        return v if self.label_raw else v.rstrip(b"\0")

    def want_label(self, text):
        return text.encode() + b"\0" if self.label_raw else text.encode()

    def note(self, text):
        print("verify: " + text)

    def op_include(self, name):
        """The rows of the IN file NAME, run here as if they stood in the recipe (a model's own data rows)."""
        path = self.inp(name)
        for n, raw in enumerate(open(path, encoding="utf-8"), 1):
            line = raw.rstrip("\n")
            if not line.strip() or line.startswith("#"):
                continue
            f = line.split("\t")
            if len(f) < 2 or f[1] == "include":
                raise Stop("%s:%d: not WHEN<TAB>OP[<TAB>ARGS] (no nested include)" % (name, n))
            if not self.when(f[0]):
                continue
            fn = getattr(self, "op_" + f[1].replace("-", "_"), None)
            if fn is None:
                raise Stop("%s:%d: unknown op %s" % (name, n, f[1]))
            fn(*[self.x(a) for a in f[2:]])

    def die(self, msg):
        raise Stop(msg)

    def module(self, name):
        if self.v["in"] not in sys.path:
            sys.path.insert(0, self.v["in"])
        sys.dont_write_bytecode = True   # IN belongs to the build user; this runs as root
        return __import__(name)

    def run(self):
        try:
            for n, w, op, args in self.rows:
                if not self.when(w):
                    continue
                fn = getattr(self, "op_" + op.replace("-", "_"), None)
                if fn is None:
                    raise Stop("%s:%d: unknown op %s" % (self.recipe, n, op))
                fn(*[self.x(a) for a in args])
        except Stop as e:
            print("verify: STOP %s" % e)
            return 1
        finally:
            if getattr(self, "_mnt", None):
                subprocess.run(["umount", self._mnt])
                os.rmdir(self._mnt)
            if getattr(self, "_tmp", None):
                shutil.rmtree(self._tmp, ignore_errors=True)
        for b in self.bad:
            print("verify: ERROR " + b)
        print("verify: %s" % ("OK" if not self.bad else "FAILED (%d)" % len(self.bad)))
        return 1 if self.bad else 0

    # ---- setup
    def op_need(self, *keys):
        miss = [k for k in keys if k not in self.v]
        if miss:
            self.die("%s needs %s on the command line" % (os.path.basename(self.recipe), " ".join(miss)))

    def op_let(self, name, text=""):
        self.v[name] = text

    def op_flag(self, name, key, regex):
        if re.fullmatch(regex, self.v.get(key, "")):
            self.t.add(name)

    def op_flag_line(self, name, path, line):
        if line in ident_lines(self.inp(path)):
            self.t.add(name)

    def op_flag_prop(self, name, rel, key, regex):
        p, val = os.path.join(self.v["new"], rel), ""
        if os.path.exists(p):
            for ln in open(p, encoding="utf-8", errors="replace").read().split("\n"):
                if ln.startswith(key + "="):
                    val = ln.split("=", 1)[1].strip()
        if re.fullmatch(regex, val):
            self.t.add(name)

    def op_flag_all(self, name, *terms):
        if self.when(",".join(terms)):
            self.t.add(name)

    def op_flag_file(self, name, rel):
        if self.nf(rel):
            self.t.add(name)

    def op_let_re(self, name, key, regex):
        m = re.fullmatch(regex, self.v.get(key, ""))
        self.v[name] = m.group(1) if m else ""

    def op_fail(self, msg):
        self.bad.append(msg)

    def op_cut(self, key, suffix):
        if self.v[key].endswith(suffix):
            self.v[key] = self.v[key][:-len(suffix)]

    def op_o1(self, name, key):
        self.v[name] = str(o1(self.v[key]))

    def op_labels(self, mode):
        self.label_raw = mode == "raw"

    # ---- stops
    def op_die(self, msg):
        self.die(msg)

    def op_die_unless(self, key, regex, msg):
        if not re.fullmatch(regex, self.v.get(key, "")):
            self.die(msg)

    def op_die_lacks(self, path, line, msg):
        if line not in ident_lines(self.inp(path)):
            self.die(msg)

    def op_die_prefix(self, path, prefixes, msg):
        if any(ln.startswith(tuple(prefixes.split("|"))) for ln in ident_lines(self.inp(path))):
            self.die(msg)

    def op_die_noprefix(self, path, prefixes, msg):
        if not any(ln.startswith(tuple(prefixes.split("|"))) for ln in ident_lines(self.inp(path))):
            self.die(msg)

    # ---- the tree and what may differ from the base
    def op_scan(self, sub):
        for side, out in (("base", self.B), ("new", self.N)):
            root = self.v[side]
            for d, dirs, files in os.walk(os.path.join(root, sub) if sub != "." else root):
                for n in dirs + files:
                    p = os.path.join(d, n)
                    out[os.path.relpath(p, root)] = p

    def op_gone_list(self, path, mode):
        for r in list_lines(self.inp(path)):
            if mode == "top":
                # a * line names every base path of that depth it matches (tools/build/tree.py remove, the same list)
                rs = [r] if "*" not in r else \
                    sorted(k for k in self.B if k.count("/") == r.count("/") and fnmatch.fnmatchcase(k, r))
                if not rs:
                    self.bad.append("%s names %s, which matches nothing in the base" % (path, r))
                self.tops.extend(rs)
                self.must.update(rs)
                continue
            if r not in self.B:
                self.bad.append("%s names %s, which is not in the base" % (path, r))
            below = {k for k in self.B if k == r or k.startswith(r + "/")}
            self.gone |= below
            self.must |= below

    def op_gone_path(self, path):
        below = {k for k in self.B if k == path or k.startswith(path + "/")}
        self.gone |= below
        self.must |= below

    def op_gone_area(self, prefix, *excl):
        self.areas.append((prefix, tuple(e.lstrip("-") for e in excl)))

    def op_gone_oat(self):
        self.oat = True

    def op_keep(self, path):
        self.gone.discard(path)
        self.must.discard(path)

    def op_swap_capex(self):
        self.capex = True

    def op_add(self, path, owner, mode, label, src):
        uid, gid = (int(x) for x in owner.split(":"))
        if src.startswith("=@"):
            src = "=" + open(self.inp(src[2:])).read().split()[0]
        self.added[path] = (uid, gid, int(mode, 8), label, src)

    def op_add_prebuilt(self):
        for k, (kind, mode, want) in self.module("prebuilt").expected(self.v["in"]).items():
            self.added[k] = (0, 0, mode, "u:object_r:system_file:s0", "/" if kind == "dir" else "=%s" % want)

    def op_add_gmsprops(self):
        g = self.module("gmsprops")
        for k, (mode, uid, gid, label, _, src) in g.expected(self.v["in"], g.abi_of(os.path.join(self.v["base"], "system"))).items():
            self.added[k] = (uid, gid, mode, label, src)

    def op_replace(self, path, src):
        self.replaced[path] = src

    def op_replace_framework(self):
        for k, (src, want) in self.module("framework").expected(self.v["in"]).items():
            self.replaced[k] = src

    def op_change(self, *paths):
        self.changed |= set(paths)

    def op_change_module(self, name, attr, top):
        self.changed |= {top + "/" + n for n in getattr(self.module(name), attr)}

    def op_append(self, path):
        self.append.add(path)

    def op_signed(self, path, mode):
        for raw in open(self.inp(path), encoding="utf-8"):
            if raw.startswith("#") or not raw.strip():
                continue
            f = raw.rstrip("\n").split("\t")
            if mode == "strict" and (len(f) != 5 or f[1] not in ("apk", "apex", "mac_permissions")):
                self.bad.append("base_signed.tsv: bad row %r" % raw)
                continue
            k, kind, old, new, rep = (f + [""] * 5)[:5]
            self.signed[k] = (kind, old, new, rep)
            if mode != "strict":
                if mode == "reps" and rep:
                    self.gone.add(rep)   # each base file a row replaces may go
                continue
            if rep == k:
                self.changed.add(k)
            elif kind == "apex" and rep.endswith(".capex") and k == rep[:-len(".capex")] + ".apex":
                self.gone.add(rep)
                self.must.add(rep)
                self.swap[k] = rep
            else:
                self.bad.append("base_signed.tsv: %s replaces %s" % (k, rep))

    def op_unsign(self, *paths):
        self.unsigned |= set(paths)

    def op_mode_free(self, path):
        self.mode_ok.add(path)

    def op_free(self, *paths):
        self.free += list(paths)

    def op_banned(self, *words):
        self.words += list(words)

    def removable(self, p, removed_capex):
        if p in self.gone or (self.capex and p in removed_capex) or under(p, self.tops):
            return True
        if any(p.startswith(pre) and not p.startswith(ex) for pre, ex in self.areas):
            return True
        if self.oat and "/oat" in p:
            app = p.split("/oat", 1)[0]
            return app in self.N and (p.endswith("/oat") or "/oat/" in p)
        return False

    def meta(self, p, content=True):
        st = lst(p)
        m = {"type": stat.S_IFMT(st.st_mode), "uid": st.st_uid, "gid": st.st_gid, "mode": stat.S_IMODE(st.st_mode),
             "label": self.label(p), "cap": xattr(p, "security.capability")}
        if stat.S_ISLNK(st.st_mode):
            del m["mode"]   # Linux ignores a symlink's permission bits and cannot set them
            m["link"] = os.readlink(p)
        elif stat.S_ISREG(st.st_mode) and content:
            m["sha"] = sha(p)
        return m

    def op_diff(self, *args):
        o = opts(args)
        B, N = self.B, self.N
        removed = sorted(set(B) - set(N))
        capex = [r for r in removed if r.startswith("system/apex/") and r.endswith(".capex")] if self.capex else []
        for p in removed:
            if not self.removable(p, set(capex)):
                self.bad.append("removed but not allowed: " + p)
        for p in sorted(self.must):
            if p in N:
                self.bad.append("removed path still there: " + p)
        if "addressed" in o:
            self.addressed(o, removed)
        else:
            self.listed(o, removed, capex)
        for k, (kind, old, new, rep) in sorted(self.signed.items()):
            if "signed-base" in o and rep in B and sha(B[rep]) != old:
                self.bad.append("base_signed.tsv: %s is not the base file the Mac signed" % rep)
            if "signed-old" in o:
                if k in N and stat.S_ISREG(lst(N[k]).st_mode) and sha(N[k]) == old:
                    self.bad.append("still on the base's platform certificate: " + k)
                continue
            if k in self.unsigned or ("gone-ok" in o and k not in N and k in B):
                continue
            if k not in N or sha(N[k]) != new:
                self.bad.append("not the file base_signed.tsv signed: " + k)
        if "summary" in o:
            self.note(o["summary"] % self.stats if "%(" in o["summary"] else o["summary"])

    def listed(self, o, removed, capex):
        B, N = self.B, self.N
        added = sorted(set(N) - set(B))
        for p in added:
            if p in self.added or p in self.swap or (self.capex and p.startswith("system/apex/") and p.endswith(".apex")
                                                     and p[:-5] + ".capex" in capex):
                continue
            self.bad.append("added path not allowed: " + p)
        for c in capex:
            a = c[:-6] + ".apex"
            if a not in N:
                self.bad.append("capex without its .apex: " + c)
                continue
            sb, sn = lst(B[c]), lst(N[a])
            if self.label(B[c]) != self.label(N[a]) or (sb.st_uid, sb.st_gid) != (sn.st_uid, sn.st_gid) \
                    or stat.S_IMODE(sn.st_mode) != 0o644:
                self.bad.append("%s: owner, mode or label differ from its .capex" % a)
        for k, rep in sorted(self.swap.items()):
            if k not in N or rep not in B:
                self.bad.append("signed APEX %s (for %s) missing" % (k, rep))
            elif self.meta(B[rep], False) != self.meta(N[k], False):
                self.bad.append("signed APEX %s does not keep the owner, mode and label of %s" % (k, rep))
        for p, (uid, gid, mode, label, src) in self.added.items():
            if "nobase" in o and p in B:
                self.bad.append("added %s is already in the base" % p)
            if p not in N:
                self.bad.append("added file missing: " + p)
                continue
            st, got = lst(N[p]), self.label(N[p])
            kind = stat.S_IFDIR if src == "/" else stat.S_IFREG
            if ("types" in o and stat.S_IFMT(st.st_mode) != kind) or (st.st_uid, st.st_gid) != (uid, gid) \
                    or stat.S_IMODE(st.st_mode) != mode or got != self.want_label(label):
                self.bad.append("added %s: %d:%d %o %r, not %d:%d %o %s" % (p, st.st_uid, st.st_gid, stat.S_IMODE(st.st_mode),
                                                                        got, uid, gid, mode, label))
            if src in ("/", "*"):
                continue
            want = src[1:] if src.startswith("=") else EMPTY if src == "-" else sha(self.inp(src))
            if not stat.S_ISREG(st.st_mode) or sha(N[p]) != want:
                self.bad.append("added %s is not %s" % (p, "the pinned file (sha256 %s)" % want if src.startswith("=") else
                                                       "a 0-byte placeholder" if src == "-" else "the staged " + src))
        free = self.changed | set(self.replaced) | set(self.append) | set(self.signed) \
            | {k for k, v in self.added.items() if v[4] not in ("/", "*")}
        same, n = sorted(set(B) & set(N)), 0
        for k in same:
            mb, mn = self.meta(B[k], k not in free), self.meta(N[k], k not in free)
            if k in self.mode_ok:
                mb.pop("mode", None), mn.pop("mode", None)
            if mb != mn:
                diff = sorted(x for x in set(mb) | set(mn) if mb.get(x) != mn.get(x))
                self.bad.append("differs from the base: %s (%s)" % (k, ", ".join(diff)))
            elif k not in free:
                n += 1
            if k in self.append and stat.S_ISREG(lst(N[k]).st_mode):
                with open(B[k], "rb") as f1, open(N[k], "rb") as f2:
                    ob, on = f1.read(), f2.read()
                if not on.startswith(ob):
                    self.bad.append(k + ": the base content is not kept as the start of the file")
                self.note("%s: %d bytes appended" % (k, len(on) - len(ob)))
        if "differ" in o:
            for k in sorted(self.changed | set(self.replaced)):
                if k in N and k in B and stat.S_ISREG(lst(N[k]).st_mode) and sha(N[k]) == sha(B[k]):
                    self.bad.append("expected a change, but the file is the base's: " + k)
        for k, src in sorted(self.replaced.items()):
            path = src if os.path.isabs(src) else self.inp(src)
            if k not in N:
                if not ("gone-ok" in o and k in B):
                    self.bad.append("replaced file missing: " + k)
            elif sha(N[k]) != sha(path):
                self.bad.append("%s is not the staged %s" % (k, os.path.basename(src)))
        self.stats.update(base=len(B), new=len(N), removed=len(removed), added=len(added), common=len(same),
                          identical=n, capex=len(capex), changed=len(self.changed), listed=len(self.added))

    def addressed(self, o, removed):
        B, N = self.B, self.N
        ins = set()
        for d, _, files in os.walk(self.v["in"]):
            for f in files:
                p = os.path.join(d, f)
                if os.path.isfile(p) and not os.path.islink(p):
                    ins.add(sha(p))
        suffix = o.get("mode-free-suffix")
        changed = added = 0
        for p in sorted(N):
            st, base = lst(N[p]), (lst(B[p]) if p in B else None)
            if any(w in p for w in self.words):
                self.bad.append("banned name: " + p)
            if stat.S_ISDIR(st.st_mode):
                if base is None:
                    added += 1
                    if (st.st_uid, st.st_gid) != (0, 0) or not self.label(N[p]):
                        self.bad.append("new folder owner or label: " + p)
                continue
            if stat.S_ISLNK(st.st_mode):
                if base is None or not stat.S_ISLNK(base.st_mode) or os.readlink(N[p]) != os.readlink(B[p]):
                    self.bad.append("symlink new or changed: " + p)
                continue
            if base is not None and stat.S_ISREG(base.st_mode) and base.st_size == st.st_size and sha(N[p]) == sha(B[p]):
                continue
            if base is None:
                added += 1
            else:
                changed += 1
                if (st.st_uid, st.st_gid, stat.S_IMODE(st.st_mode)) != (base.st_uid, base.st_gid, stat.S_IMODE(base.st_mode)) \
                        and not (suffix and p.endswith(suffix)):
                    self.bad.append("owner or mode differs from the base: " + p)
                if self.label(N[p]) != self.label(B[p]):
                    self.bad.append("label differs from the base: " + p)
            if under(p, self.free):
                continue
            if p in self.added and self.added[p][4] == "-":
                if st.st_size:
                    self.bad.append("0-byte placeholder is not empty: " + p)
            elif sha(N[p]) not in ins:
                self.bad.append("file not from the inputs: " + p)
            if (st.st_uid, st.st_gid) != (self.added[p][:2] if p in self.added else (0, 0)) or not self.label(N[p]):
                self.bad.append("owner or label: " + p)
        for p in sorted(self.added):
            if p not in N:
                self.bad.append("added file missing: " + p)
        self.stats.update(base=len(B), new=len(N), removed=len(removed), changed=changed, added=added,
                          signed=len(self.signed))

    # ---- checks of files of the new tree
    def lines_of(self, rel, comments=True):
        p = self.nf(rel)
        if p is None:
            return None
        out = open(p, encoding="utf-8", errors="replace").read().splitlines()
        return out if comments else [ln for ln in out if not ln.lstrip().startswith("#")]

    def op_section(self):
        self.mark = len(self.bad)

    def op_section_note(self, text):
        if len(self.bad) == self.mark:
            self.note(text)

    def op_rc_on(self, rel, mode, regex, msg):
        """every trigger line (on ...) of REL fullmatches (each) or contains (all, at least one) REGEX"""
        rc = self.lines_of(rel) or []
        ons = [ln for ln in rc if ln.startswith("on ")]
        if mode == "each":
            for ln in ons:
                if not re.fullmatch(regex, ln):
                    self.bad.append(msg + ln)
        elif not ons or any(regex not in ln for ln in ons):
            self.bad.append(msg + str(ons))
        self.v["triggers"] = str(len(ons))

    def op_rc_services(self, rel, n, msg, *rules):
        """REL has N services; a rule 'count:LINE=K' wants LINE exactly K times, any other rule is the ending of the
        service line at its place"""
        rc = self.lines_of(rel) or []
        svc = [ln for ln in rc if ln.startswith("service ")]
        counts = [r[6:].rpartition("=") for r in rules if r.startswith("count:")]
        ends = [r for r in rules if not r.startswith("count:")]
        if len(svc) != int(n) or any(not ln.endswith(s) for ln, s in zip(svc, ends)) \
                or any(rc.count(line) != int(k) for line, _, k in counts):
            self.bad.append(msg + repr(svc))

    def op_rc_count(self, rel, how, text, n, msg):
        rc = self.lines_of(rel) or []
        got = sum(1 for ln in rc if (ln.strip() if how == "strip" else ln) == text)
        if got != int(n):
            self.bad.append(msg)

    def op_rc_block(self, rel, msg, *want):
        nr = self.lines_of(rel, False) or []
        at = [i for i, ln in enumerate(nr) if ln == want[1]]
        if len(at) != 1 or nr[at[0] - 1:at[0] - 1 + len(want)] != list(want):
            self.bad.append(msg)

    def op_rc_service(self, rel, line, msg, *options):
        nr = self.lines_of(rel, False) or []
        if line not in nr or nr[nr.index(line) + 1:nr.index(line) + 1 + len(options)] != list(options):
            self.bad.append(msg)
        elif nr[nr.index(line) + 1 + len(options):nr.index(line) + 2 + len(options)] not in ([], [""]):
            self.bad.append(rel + ": %r takes no other option (no seclabel: init's logcat_exec -> logpersist transition)" % line)

    def op_rc_only(self, rel, word, n, msg):
        nr = self.lines_of(rel, False) or []
        if sum(1 for ln in nr if ln.startswith("service ")) != int(n) \
                or any(ln.startswith("service ") and word not in ln for ln in nr):
            self.bad.append(msg)

    def op_no_line(self, rel, regex, msg):
        """no (non-comment) line of REL matches REGEX at its start"""
        nr = self.lines_of(rel, False)
        if nr is not None and any(re.match(regex, ln) for ln in nr):
            self.bad.append(msg)

    def op_rc_scan(self, top, regex, trigger):
        """no rc file below TOP runs a line matching REGEX under an 'on' trigger naming TRIGGER"""
        for rc in sorted(k for k in self.N if k.startswith(top) and k.endswith(".rc")):
            trig = None
            for ln in open(self.N[rc], encoding="utf-8", errors="replace").read().splitlines():
                if ln.lstrip().startswith("#"):
                    continue
                if ln.startswith("on "):
                    trig = ln
                elif ln.startswith("service ") or ln.startswith("import "):
                    trig = None
                elif trig and re.match(regex, ln) and trigger in trig:
                    self.bad.append("%s: %r under %r would undo the log buffer sizes" % (rc, ln.strip(), trig))

    def op_bytes_has(self, rel, msg, *words):
        p = self.nf(rel)
        data = open(p, "rb").read() if p else b""
        if any(w.encode() not in data for w in words):
            self.bad.append(msg)

    def op_text_has(self, rel, msg, *texts):
        """REL (empty when absent) contains each TEXT; MSG with {0} = the text"""
        p = self.nf(rel)
        data = open(p, encoding="utf-8", errors="replace").read() if p else ""
        for t in texts:
            if t not in data:
                self.bad.append(msg.replace("@0@", t))

    def op_lines_all(self, rel, msg, *lines):
        """REL (none when absent) has every LINE; one finding otherwise"""
        p = self.nf(rel)
        have = open(p, encoding="utf-8", errors="replace").read().split("\n") if p else []
        if any(ln not in have for ln in lines):
            self.bad.append(msg)

    def op_text_all(self, rel, msg, *regexes):
        """REL (empty when absent) matches every REGEX (re.M); one finding otherwise"""
        p = self.nf(rel)
        text = open(p, encoding="utf-8", errors="replace").read() if p else ""
        if any(not re.search(r, text, re.M) for r in regexes):
            self.bad.append(msg)

    def op_text_re(self, rel, regex, msg):
        """REL, when present, has a line matching REGEX (re.M)"""
        p = self.nf(rel)
        if p and not re.search(regex, open(p, encoding="utf-8").read(), re.M):
            self.bad.append(msg)

    def op_bytes_re_absent(self, rel, regex, msg):
        p = self.nf(rel)
        if p and re.search(regex.encode(), open(p, "rb").read(), re.M):
            self.bad.append(msg)

    def op_findall(self, rel, regex, how, values, msg):
        p = self.nf(rel)
        if p is None:
            return
        got = re.findall(regex, open(p, encoding="utf-8").read())
        if (sorted(got) if how == "sorted" else got) != values.split(","):
            self.bad.append(msg)

    def op_file_is(self, rel, src, msg):
        """REL, when present, is byte for byte the IN file SRC"""
        p = self.nf(rel)
        if p and sha(p) != sha(self.inp(src)):
            self.bad.append(msg)

    def op_absent(self, msg, *rels):
        for r in rels:
            if self.nf(r):
                self.bad.append(msg.replace("@0@", r))

    def op_absent_any(self, msg, *rels):
        if any(self.nf(r) for r in rels):
            self.bad.append(msg)

    def op_names(self, how, words, msg):
        """no path of the new tree ends with (end) one of WORDS (|), no regular file has a basename starting with
        one (file); MSG with @0@ is one finding per path, else one finding"""
        ws = tuple(words.split("|"))
        for k in sorted(self.N):
            hit = k.endswith(ws) if how == "end" else \
                os.path.basename(k).startswith(ws) and stat.S_ISREG(lst(self.N[k]).st_mode)
            if hit:
                self.bad.append(msg.replace("@0@", k))
                if "@0@" not in msg:
                    return

    # ---- build.prop files
    def props(self, rel, how):
        p = self.nf(rel)
        return PROPS[how](p) if p else {}

    def op_prop_is(self, rel, how, key, value, msg):
        got = self.props(rel, how).get(key)
        if got != value:
            self.bad.append(msg.replace("@got@", repr(got)))

    def op_prop_none(self, rel, how, msg, *keys):
        p = self.props(rel, how)
        for k in keys:
            if k in p:
                self.bad.append(msg.replace("@0@", k))

    def op_prop_prefix_none(self, rel, how, prefix, msg):
        for k in self.props(rel, how):
            if k.startswith(prefix):
                self.bad.append(msg.replace("@0@", k))

    def op_prop_in(self, rel, how, key, values, msg):
        got = self.props(rel, how).get(key, "")
        if got not in values.split("|"):
            self.bad.append(msg.replace("@got@", repr(got)))

    def op_prop_re(self, rel, how, key, regex, msg):
        got = self.props(rel, how).get(key, "")
        if not re.fullmatch(regex, got):
            self.bad.append(msg.replace("@got@", got))

    def op_prop_starts(self, rel, how, key, prefix, msg):
        got = self.props(rel, how).get(key)
        if not (got or "").startswith(prefix):
            self.bad.append(msg.replace("@got@", repr(got)))

    def op_version_code(self, rel, version):
        """the image of the release VERSION (x.y.z, x.y.z-betaN, x.y.z-rcN) says its O1 version code (x*1000000 +
        y*10000 + z*100 + n, n = N, 50 + N or 99 for the release) as the last ro.lumen.version_code of REL, the product
        build.prop init reads last. Lumen Core hands it to the Store, which keeps every module build whose min_os_code
        is above it from the unit, and the updater compares it: 0 or no code would hide every module for good. The
        recipe's WHEN names the release images; a VERSION without an O1 code is a finding."""
        want = o1(version)
        got = self.props(rel, "last").get("ro.lumen.version_code")
        if want is None:
            self.bad.append("version code: %s is no release version (x.y.z, x.y.z-betaN, x.y.z-rcN)" % version)
        elif got != str(want):
            self.bad.append("%s: ro.lumen.version_code=%r, the release %s needs its O1 code %d (0 or none keeps every "
                            "Store module from the unit)" % (rel, got, version, want))
        else:
            self.note("version code %s = the O1 code of %s" % (got, version))

    def op_prop_lines(self, rel, key, value, msg):
        """the lines of REL that set KEY are exactly KEY=VALUE, once"""
        p = self.nf(rel)
        got = [ln for ln in open(p, encoding="utf-8", errors="replace").read().split("\n") if ln.startswith(key + "=")] \
            if p else []
        if got != [key + "=" + value]:
            self.bad.append(msg.replace("@got@", str(got)))

    def op_vendor_props(self, label, rel, src):
        """every KEY=VALUE row of the vendor's prop rows SRC (vendors/<vendor>/image/vendor_log_prop.txt as staged; comment
        lines skipped) is the value init keeps for KEY in REL, its last line (below sys= when the recipe sets it, else
        the new tree): props.py VENDOR= and the rows op of a props.tsv recipe put them there; @0@ = the rows that miss"""
        p = self.s(rel) if "sys" in self.v else self.nf(rel)
        have = props_last(p) if p and os.path.isfile(p) else {}
        rows = [ln.strip() for ln in open(src, encoding="utf-8") if ln.strip() and not ln.lstrip().startswith("#")]
        miss = [r for r in rows if "=" not in r or have.get(r.split("=", 1)[0]) != r.split("=", 1)[1]]
        self.chk(label.replace("@0@", " ".join(miss) or "none"), bool(rows) and not miss)

    def op_line_in(self, rel, msg, *lines):
        have = (self.lines_of(rel) or [])
        for want in lines:
            if want not in have:
                self.bad.append(msg + want)

    def op_adb_public(self, prop, sysprop):
        props, sysprops = self.props(prop, "first"), self.props(sysprop, "first")
        for k in ("service.adb.tcp.port", "persist.adb.tcp.port"):
            if k in props or k in sysprops:
                self.bad.append("public image sets %s" % k)
        if props.get("ro.adb.secure", sysprops.get("ro.adb.secure", "1")) == "0":
            self.bad.append("public image sets ro.adb.secure=0")
        if "test" in sysprops.get("ro.build.display.id", "").split(", ")[-1]:
            self.bad.append("public image is called a test build: %r" % sysprops.get("ro.build.display.id"))

    def op_run(self, how, msg, script, *args):
        """IN/SCRIPT ARGS (python) exits 0; its output: print (all), last (last line), quiet; MSG + output on failure"""
        r = subprocess.run([sys.executable, "-I", self.inp(script)] + list(args), capture_output=True, text=True)
        out = r.stdout.strip()
        if how == "print":
            print(out)
        elif how == "last":
            print(out.splitlines()[-1] if out else "%s: no output" % os.path.splitext(script)[0])
        if r.returncode:
            text = (r.stdout + r.stderr).strip()
            self.bad.append(msg + (text[-600:] if how == "quiet" else text))

    def op_art(self, regex, *rels):
        """the ART / dexopt / zygote properties (keys matching REGEX) of each build.prop are the base's"""
        rx = re.compile(regex)
        for f in rels:
            pb = {k: v for k, v in props_strip(self.B[f]).items() if rx.search(k)}
            pn = {k: v for k, v in props_strip(self.N[f]).items() if rx.search(k)}
            if pb != pn:
                self.bad.append("%s: ART / dexopt / zygote properties differ from the base: %s"
                                % (f, ", ".join("%s %r -> %r" % (k, pb.get(k), pn.get(k)) for k in sorted(set(pb) | set(pn))
                                                if pb.get(k) != pn.get(k))))

    def op_oat_gc(self, prop, sysprop, *oats):
        """ro.dalvik.vm.enable_uffd_gc matches the GC every boot image file was compiled for"""
        uffd = props_strip(self.N[prop]).get("ro.dalvik.vm.enable_uffd_gc", props_strip(self.N[sysprop]).get("ro.dalvik.vm.enable_uffd_gc"))
        ccs = {}
        for f in oats:
            cc = oat_value(self.N[f], b"concurrent-copying") if f in self.N else None
            ccs[f] = cc
            if cc not in ("true", "false"):
                self.bad.append("%s: no concurrent-copying key in its oat header (%r)" % (f, cc))
            elif (cc == "false") != (uffd == "true"):
                self.bad.append("%s is compiled for the %s GC (concurrent-copying=%s), but ro.dalvik.vm.enable_uffd_gc=%s: odrefresh "
                                "would compile the boot classpath at the first boot" % (f, "userfaultfd" if cc == "false" else
                                                                                     "read-barrier", cc, uffd))
        self.note("ART ro.dalvik.vm.enable_uffd_gc=%s, boot image and services.odex concurrent-copying=%s"
                  % (uffd, "/".join(sorted({str(v) for v in ccs.values()}))))

    def op_zip_nocode(self, rel, msg):
        try:
            with zipfile.ZipFile(self.N[rel]) as z:
                if any(n.endswith(".dex") or n.endswith(".so") for n in z.namelist()):
                    self.bad.append(msg)
        except Exception as e:
            self.bad.append("%s: %s" % (os.path.basename(rel), e))

    def op_zip_names(self, rel, names, msg):
        try:
            got = zipfile.ZipFile(self.N[rel]).namelist() if rel in self.N else None
        except zipfile.BadZipFile:
            got = None
        if got != ([n for n in names.split(",") if n] if names != "-" else []):
            self.bad.append(msg.replace("@got@", str(got)))

    def op_zip_pems(self, rel, notcert):
        try:
            with zipfile.ZipFile(self.N[rel]) as z:
                for n in z.namelist():
                    pem = z.read(n).decode("ascii", "replace")
                    if not pem.startswith("-----BEGIN CERTIFICATE-----") or pem == open(self.inp(notcert)).read():
                        self.bad.append("otacerts.zip: %s is not an OTA certificate of %s" % (n, self.v.get("codename")))
        except Exception as e:
            self.bad.append("otacerts.zip: %s" % e)

    def op_size_max(self, rel, n, msg):
        p = self.nf(rel)
        if p and os.path.getsize(p) > int(n):
            self.bad.append(msg)

    def op_cert(self, path, key, msg):
        """the IN certificate PATH (PEM) is the descriptor's KEY (sha256 of the DER)"""
        if pem_der_sha(self.inp(path)) != self.v[key]:
            self.bad.append(msg)

    # ---- blobs: files an image never carries, by sha256
    def op_blob(self, digest, name):
        self.blob[digest] = name

    def op_blob_list(self, minimum, *files):
        """the sha256 of every blob of these allow-lists (base: = a base path, else an IN file)"""
        before = len(self.blob)
        for f in files:
            path = self.B[f[5:]] if f.startswith("base:") else self.inp(f)
            for raw in open(path, encoding="utf-8"):
                m = re.match(r"^([0-9a-f]{64}) ", raw)
                hits = ([m.group(1)] if m else []) + re.findall(r"from=([0-9a-f]{64})", raw) \
                    + re.findall(r"alt=v[0-9.]+:([0-9a-f]{64})", raw)
                for h in hits:
                    self.blob.setdefault(h, "the blob set")
        if len(self.blob) - before < int(minimum):
            self.bad.append("the two blobs allow-lists give only %d sha256" % (len(self.blob) - before))

    def op_blob_rule(self, path, prefix, need, n):
        for raw in open(self.inp(path), encoding="utf-8"):
            if raw.startswith("set=") and not raw.startswith(prefix):
                self.bad.append("%s has the set id %s" % (path, raw.strip()))
        if sum(1 for raw in open(self.inp(path), encoding="utf-8") if re.match(r"^[0-9a-f]{64} ", raw) and need in raw) != int(n):
            self.bad.append("%s does not have exactly the two%s lines (nativeui and its library)" % (path, need))

    def op_blob_scan(self, *args):
        o, nf = opts(args), 0
        for k, p in sorted(self.N.items()):
            st = lst(p)
            if not stat.S_ISREG(st.st_mode):
                continue
            nf += 1
            if (st.st_size or "empty" in o) and sha(p) in self.blob:
                self.bad.append("%s: a file of the blob set (%s) is in the image" % (k, self.blob[sha(p)]))
        self.v["hashed"] = str(nf)

    # ---- signers, APKs and the HAL apps (x50_apk_check.py reads signing blocks and dex)
    def signers(self, p):
        return self.module("x50_apk_check").signers(open(p, "rb").read())

    def alone(self, p, cert):
        s = self.signers(p)
        return s and not any(set(c) != {cert} for c in s.values()), s

    def op_apex_certs(self, path, n):
        for raw in open(self.inp(path), encoding="utf-8"):
            f = raw.split()
            if len(f) == 5 and f[1] == "container" and f[3] == "payload" and re.fullmatch(r"[0-9a-f]{64}", f[2]):
                self.apex[f[0]] = f[2]
        if len(self.apex) != int(n):
            self.bad.append("IN/%s names %d APEX container certificates, not the %s of x50_apex_modules.txt" % (path, len(self.apex), n))
        for k, (kind, old, new, rep) in sorted(self.signed.items()):
            if kind == "apex" and k in self.N and k not in self.unsigned and sha(self.N[k]) == new:
                mod = os.path.basename(k)[:-len(".apex")]
                certs = self.signers(self.N[k])
                if mod not in self.apex or not certs or any(set(c) != {self.apex.get(mod)} for c in certs.values()):
                    self.bad.append("%s: container not signed by its %s APEX certificate (%s)" % (k, self.v.get("codename"), certs))

    def op_must_sign(self, *paths):
        for k in paths:
            if k not in self.signed:
                self.bad.append("base_signed.tsv lacks %s: not the %s platform set" % (k, self.v.get("codename")))

    def op_own_apks(self, pkgre, table, *dirs):
        """Every APK of the new tree (APEX contents aside) whose manifest package fully matches PKGRE is this tree's
        build: byte for byte an APK directly in one of the IN folders DIRS (the staged Gradle apps, signed on the Mac) or
        a prebuilt pin (prebuilt.tsv, the add-prebuilt files). Anything else is a copy the image took from its base (an
        old Lumen app re-signed with the platform set): allowed only by a row of the IN file TABLE (PATH<TAB>CODENAME
        REGEX<TAB>why) for this path and model; a row of this model that matches no such copy fails too, so the table
        only shrinks."""
        built = {}
        for d in dirs:
            top = self.inp(d)
            for n in sorted(os.listdir(top)) if os.path.isdir(top) else []:
                f = os.path.join(top, n)
                if n.endswith(".apk") and os.path.isfile(f):
                    built.setdefault(sha(f), d + "/" + n)
        if not built:
            self.die("own-apks: no APK in IN/%s" % ", IN/".join(dirs))
        pins = {want for k, (kind, mode, want) in self.module("prebuilt").expected(self.v["in"]).items()
                if kind != "dir" and k.endswith(".apk")}
        kept = {}
        for n, raw in enumerate(open(self.inp(table), encoding="utf-8"), 1):
            if not raw.strip() or raw.startswith("#"):
                continue
            f = raw.rstrip("\n").split("\t")
            if len(f) != 3 or not f[2].strip():
                raise Stop("%s:%d: not PATH<TAB>CODENAME REGEX<TAB>why" % (table, n))
            if re.fullmatch(f[1], self.v.get("codename", "")):
                kept[f[0]] = f[2]
        facts, counts, used = self.module("apkinfo"), {"built": 0, "pin": 0}, set()
        for rel in sorted(self.N):
            p = self.N[rel]
            if not rel.endswith(".apk") or "/apex/" in "/" + rel or os.path.islink(p) or not os.path.isfile(p):
                continue
            try:
                with zipfile.ZipFile(p) as z:
                    m = facts.manifest_facts(z.read("AndroidManifest.xml"))
            except (zipfile.BadZipFile, KeyError, ValueError, IndexError) as e:
                self.bad.append("%s: no readable manifest (%s)" % (rel, e))
                continue
            pkg = m.get("package") or ""
            if not re.fullmatch(pkgre, pkg):
                continue
            h = sha(p)
            if h in built:
                counts["built"] += 1
            elif h in pins:
                counts["pin"] += 1
            elif rel in kept:
                used.add(rel)
            else:
                self.bad.append("%s (%s, version %s) is not this tree's build: no APK of IN/%s and no prebuilt pin has "
                                "its bytes (a base copy?)" % (rel, pkg, m.get("versionCode"), ", IN/".join(dirs)))
        for rel in sorted(set(kept) - used):
            self.bad.append("%s: the row %s of %s matches no base copy in the image: delete it" % (
                table, rel, self.v.get("codename")))
        self.note("own apks: %d this tree's build, %d prebuilt, %d kept base copies (%s)" % (
            counts["built"], counts["pin"], len(used), table) + "".join(
            "\nverify:   kept %s: %s" % (r, kept[r]) for r in sorted(used)))

    def op_apk(self, rel, staged, why):
        """an APK block: REL is byte for byte IN/STAGED; the apk-* rows below check it in order, the first failure ends
        the block (apk-note prints only when every row held)"""
        p = self.N.get(rel)
        self.apk = None
        if p is None or sha(p) != sha(self.inp(staged)):
            self.bad.append("%s is not IN/%s (%s)" % (rel, staged, why))
            return
        self.apk = rel

    def apk_fail(self, msg):
        self.bad.append(msg.replace("@0@", self.apk))
        self.apk = None

    def apk_dex(self, which):
        with zipfile.ZipFile(self.N[self.apk]) as z:
            if which == "classes.dex":
                return z.read("classes.dex")
            return b"".join(z.read(n) for n in z.namelist() if re.fullmatch(r"classes\d*\.dex", n))

    def op_apk_signer(self, key):
        if self.apk:
            ok, s = self.alone(self.N[self.apk], self.v[key])
            if not ok:
                self.apk_fail("@0@ is not signed by the %s platform certificate alone: %s" % (self.v.get("codename"), s))

    def op_apk_package(self, pkg, msg):
        if self.apk:
            with zipfile.ZipFile(self.N[self.apk]) as z:
                got = self.module("apkinfo").manifest_facts(z.read("AndroidManifest.xml")).get("package")
            if got != pkg:
                self.apk_fail(msg.replace("{got}", repr(got)))

    def op_apk_dex(self, which, msg, *words):
        """all WORDS in the dex (classes.dex or all); a word starting with ! must be absent"""
        if self.apk:
            dex = self.apk_dex(which)
            if any((w[1:].encode() in dex) if w.startswith("!") else (w.encode() not in dex) for w in words):
                self.apk_fail(msg)

    def op_apk_libs(self, suffix, msg):
        if self.apk:
            with zipfile.ZipFile(self.N[self.apk]) as z:
                libs = [n for n in z.namelist() if n.startswith("lib/") and n.endswith(suffix)]
            if not libs:
                self.apk_fail(msg)
            self.v["libs"] = str(len(libs))

    def op_apk_note(self, text):
        if self.apk:
            self.note(text.replace("@sha@", sha(self.N[self.apk])).replace("@libs@", self.v.get("libs", "")))

    def op_check(self, name, func, *args):
        """IN module NAME, FUNC(paths): b:REL / n:REL = a base / new tree path, i:NAME = an IN file, base / new = the
        roots; FUNC returns its findings, or (findings, note)"""
        vals = []
        for a in args:
            if a.startswith("i:"):
                vals.append(self.inp(a[2:]))
            elif a.startswith(("b:", "n:")):
                tree = self.B if a[0] == "b" else self.N
                if a[2:] not in tree:
                    self.bad.append("%s missing in the base or the image" % a[2:])
                    return
                vals.append(tree[a[2:]])
            else:
                vals.append(self.v[a])
        r = getattr(self.module(name), func)(*vals)
        if isinstance(r, tuple):
            self.bad.extend(r[0])
            if r[1]:
                self.note(r[1])
        else:
            self.bad.extend(r)

    def op_check_pair(self, name, func, rel, prefix=""):
        """FUNC(new REL, base REL) of IN module NAME -> (findings, summary), both paths present"""
        if rel in self.N and rel in self.B:
            ba_bad, ba_sum = getattr(self.module(name), func)(self.N[rel], self.B[rel])
            self.bad += ["%s: %s" % (rel, e) for e in ba_bad]
            if not ba_bad:
                self.note(prefix.replace("@sha@", sha(self.N[rel])) + ba_sum)

    def op_signed_by(self, key, msg, *rels):
        for k in rels:
            ok, s = self.alone(self.N[k], self.v[key]) if k in self.N else (False, {})
            if not ok:
                self.bad.append(msg.replace("@0@", k).replace("@got@", str(s)))

    def op_not_signed_by(self, cert, note):
        bad, n = [], 0
        for k, p in sorted(self.N.items()):
            if k.endswith((".apk", ".apex", ".capex")) and stat.S_ISREG(lst(p).st_mode):
                try:
                    s = self.signers(p)
                except Exception as e:
                    s = {}
                    if k.endswith(".apk"):
                        self.bad.append("%s: signing block unreadable (%s)" % (k, e))
                n += 1
                if any(cert in c for c in s.values()):
                    bad.append(k)
        for k in bad:
            self.bad.append("signed by the Z9X release platform certificate: " + k)
        self.note(note.replace("@n@", str(n)).replace("@z@", str(len(bad))).replace("@signed@", str(len(self.signed))))

    def op_hal_app(self, name, data, label):
        """an APK that may name the vendor HAL (hal-scan): NAME of the JSON file DATA (path, staged, ifaces, calls: x50_apk_check.py
        expect_from), its cert the descriptor's pcert"""
        exp = json.load(open(self.inp(data), encoding="utf-8"))[name]
        exp["cert"] = self.v["pcert"]
        self.halapps[exp["path"]] = (label, exp)

    def op_hal_scan(self, hal, *regexes):
        """no APK, jar, dex or ELF names the vendor HAL HAL (REGEXES: its names) but the HAL apps (each exactly its calls,
        signer, interfaces)"""
        pat = [re.compile(r.encode()) for r in regexes]
        x = self.module("x50_apk_check")
        hits, nfiles, seen = [], 0, {}
        for k, p in sorted(self.N.items()):
            st = lst(p)
            if not stat.S_ISREG(st.st_mode):
                continue
            nfiles += 1
            name = k.lower()
            if k in self.halapps:
                label, exp = self.halapps[k]
                try:
                    rep = x.report(p)
                    errs = x.problems(rep, exp)
                except Exception as e:  # a damaged APK is refused, never skipped
                    rep, errs = None, ["cannot be read: %s" % e]
                for e in errs:
                    self.bad.append("%s (%s): %s" % (k, label, e))
                seen[k] = not errs and rep
                continue
            if name.endswith((".apk", ".jar", ".apex", ".capex")):
                try:
                    with zipfile.ZipFile(p) as z:
                        for zi in z.infolist():
                            if zi.filename.endswith(".dex") or zi.filename.endswith(".so"):
                                if any(r.search(z.read(zi)) for r in pat):
                                    hits.append("%s!%s" % (k, zi.filename))
                except zipfile.BadZipFile:
                    pass
            if st.st_size < (64 << 20):
                with open(p, "rb") as f:
                    if f.read(4) == b"\x7fELF" or name.endswith((".dex", ".odex", ".vdex", ".oat", ".art", ".so")):
                        f.seek(0)
                        if any(r.search(f.read()) for r in pat):
                            hits.append(k)
        for h in hits:
            self.bad.append("names the %s HAL: %s" % (hal, h))
        for k, (label, exp) in self.halapps.items():
            ok = seen.get(k)
            if ok:
                rows = ", ".join("%s %d %s" % r[:3] for r in sorted(ok["rows"], key=str)) if label == "the one HAL app" \
                    else "%d calls" % len(ok["rows"])
                self.note("%s %s sha256 %s, signer %s, %s%s" % ("HAL app" if label == "the one HAL app" else "menu HAL app",
                                                                 k, ok["sha256"], exp["cert"][:16],
                                                                 "calls " if label == "the one HAL app" else "", rows))
            elif ok is None:
                self.bad.append("the %s %s is not in the image" % ("HAL app" if label == "the one HAL app" else "menu HAL app", k))
        self.v["scanned"] = str(nfiles)

    def op_text_scan(self, top, word, limit, msg, *allowed):
        for k, p in sorted(self.N.items()):
            if k.startswith(top) and k not in allowed and stat.S_ISREG(lst(p).st_mode) and lst(p).st_size < int(limit):
                if word.encode() in open(p, "rb").read():
                    self.bad.append(msg.replace("@0@", k))

    def op_adb_keys(self, allow_term, *files):
        """no adb key in the image; only the image with term ALLOW_TERM carries FILES"""
        for r in sorted(self.N):
            if (r.rsplit("/", 1)[-1] == "adb_keys" or r in files) and not (allow_term in self.t and r in files):
                self.bad.append("adb: %s is in the image (only a DSU test image, --dsu-test, carries an adb key)" % r)

    def op_key_line(self, rel, regex, msg):
        p = self.nf(rel)
        if p and not re.fullmatch(regex, open(p, "rb").read().decode("ascii", "replace")):
            self.bad.append(msg)

    def op_note(self, text):
        self.note(text)

    def op_print(self, text):
        print(text)

    # ---- a composed image file on its own (mounted read-only), with the host's Android tools
    def chk(self, label, ok):
        if label == "+":   # part of the next chk-end
            self.pend = getattr(self, "pend", True) and bool(ok)
            return
        print(("ok   " if ok else "FAIL ") + label)
        if not ok:
            self.bad.append(label)

    def op_chk_end(self, label):
        self.chk(label, getattr(self, "pend", True))
        self.pend = True

    def op_var_set(self, label, name):
        self.chk(label, bool(self.v.get(name, "").strip()))

    def op_default(self, key, value):
        self.v.setdefault(key, value)

    def op_git(self, name, tree):
        self.v[name] = subprocess.run(["git", "-C", tree, "rev-parse", "--short=8", "HEAD"], capture_output=True,
                                      text=True).stdout.strip()

    def op_ok_show(self, label, *cmd):
        r = subprocess.run(list(cmd), capture_output=True, text=True, errors="replace")
        self.chk(label, r.returncode == 0)
        for ln in (r.stdout + r.stderr).splitlines():
            print("     " + ln)

    def tool(self, *a):
        return subprocess.run([os.path.join(self.v["tools"], a[0])] + list(a[1:]), capture_output=True, text=True,
                              errors="replace")

    def op_descriptor(self, tree, conf, prefix):
        """KEY=VALUE of TREE's layered descriptor CONF as vars PREFIX_KEY (dots as _)"""
        out = subprocess.run([sys.executable, "-B", "tools/devices/layered.py", conf], cwd=tree, check=True,
                             capture_output=True, text=True).stdout
        for ln in out.splitlines():
            k, _, val = ln.partition("=")
            self.v[prefix + "_" + k.replace(".", "_")] = val

    def op_word(self, name, text, n):
        self.v[name] = text.split()[int(n)]

    def op_pick(self, name, words, suffix):
        """the first of WORDS ending with SUFFIX"""
        self.v[name] = [w for w in words.split() if w.endswith(suffix)][0]

    def op_grep(self, name, path, regex, msg):
        """NAME = group 1 of REGEX in the file PATH"""
        m = re.search(regex, open(path, encoding="utf-8").read())
        if not m:
            self.die(msg)
        self.v[name] = m.group(1)

    def op_consts(self, name, path, names, valre):
        """NAME = the values of the string constants NAMES (comma list) of PATH that fullmatch VALRE, space-joined"""
        consts = dict(re.findall(r'static final String (\w+) = "([^"]+)"', open(path, encoding="utf-8").read()))
        self.v[name] = " ".join(consts[a.strip()] for a in names.split(",") if re.fullmatch(valre, consts.get(a.strip(), "")))

    def op_profile(self, name, tree, menu):
        """NAME = a file with the model's effective menu profile (tools/devices/menu_layers.py)"""
        self._tmp = self._tmp if getattr(self, "_tmp", None) else tempfile.mkdtemp(prefix="verify.")
        p = os.path.join(self._tmp, "menu.json")
        with open(p, "w", encoding="utf-8") as f:
            f.write(subprocess.run([sys.executable, "-B", "tools/devices/menu_layers.py", menu], cwd=tree, check=True,
                                   capture_output=True, text=True).stdout)
        json.load(open(p, encoding="utf-8"))
        self.v[name] = p

    def op_die_neq(self, a, b, msg):
        if a != b:
            self.die(msg)

    def op_mount(self, image, dsu):
        if not (os.path.isfile(image) and os.path.isfile(dsu)):
            print("verify: no %s or %s" % (image, dsu))
            raise SystemExit(2)
        self._tmp = self._tmp if getattr(self, "_tmp", None) else tempfile.mkdtemp(prefix="verify.")
        self._mnt = tempfile.mkdtemp(prefix="verify-mnt.")
        subprocess.run(["mount", "-t", "erofs", "-o", "loop,ro", image, self._mnt], check=True)
        self.v.update(new=self._mnt, sys=os.path.join(self._mnt, "system"), apks=self._tmp,
                      imgsize=str(os.path.getsize(image)), imgsha=sha(image))

    def op_first(self, name, *paths):
        """NAME = the first of PATHS that is a file (else the last)"""
        self.v[name] = next((p for p in paths if os.path.isfile(p)), paths[-1])

    def op_echo(self, text):
        print(text)

    def op_buildinfo(self, info, image, label):
        got = [ln[7:].strip() for ln in open(info, encoding="utf-8", errors="replace") if ln.startswith("sha256=")] \
            if os.path.isfile(info) else []
        self.chk(label, got == [sha(image)])

    def op_ok_run(self, label, *cmd):
        """CMD exits 0 (a word {tools}/X runs a host tool); output hidden"""
        r = subprocess.run(list(cmd), capture_output=True)
        self.chk(label, r.returncode == 0)

    def s(self, rel):
        return os.path.join(self.v["sys"], rel)

    def op_none_named(self, label, top, *globs):
        hit = []
        for d, dirs, files in os.walk(self.s(top) if top != "." else self.v["sys"]):
            for n in dirs + files:
                if any(re.fullmatch(g, n) for g in globs):
                    hit.append(n)
        self.chk(label, not hit)

    def op_gone(self, label, *rels):
        for r in rels:
            self.chk(label.replace("@0@", r), not os.path.lexists(self.s(r)))

    def op_kept(self, label, *rels):
        for r in rels:
            self.chk(label.replace("@0@", r), os.path.lexists(self.s(r)))

    def op_nonempty(self, label, *rels):
        for r in rels:
            p = self.s(r)
            self.chk(label.replace("@0@", r), os.path.isfile(p) and os.path.getsize(p) > 0)

    def op_ls_none(self, label, top, word):
        self.chk(label, not any(word in n for n in os.listdir(self.s(top))))

    def op_has_line(self, label, rel, *lines):
        have = open(self.s(rel), encoding="utf-8", errors="replace").read().split("\n")
        for ln in lines:
            self.chk(label.replace("@0@", ln), ln in have)

    def op_no_line_re(self, label, regex, *rels):
        hit = False
        for rel in rels:
            p = self.s(rel)
            if os.path.isfile(p) and re.search(regex, open(p, encoding="utf-8", errors="replace").read(), re.M):
                hit = True
        self.chk(label, not hit)

    def op_echo_prop(self, rel, key):
        hit = [ln for ln in open(self.s(rel), encoding="utf-8", errors="replace").read().split("\n") if ln.startswith(key + "=")]
        print("   build id: %s" % "\n".join(hit))

    def op_mtime(self, label, prop, key, floor, *rels):
        du = props_last(self.s(prop)).get(key, "")
        self.chk(label.replace("@du@", du), du.isdigit() and int(du) > int(floor)
                 and all(str(int(os.lstat(self.s(r)).st_mtime)) == du for r in rels))

    def op_abi(self, label, rel, line, absent):
        have = open(self.s(rel), encoding="utf-8", errors="replace").read().split("\n")
        self.chk(label, line in have and not os.path.lexists(self.s(absent)))

    def op_count(self, label, rel, n):
        self.chk(label, len([f for f in os.listdir(self.s(rel)) if not f.startswith(".")]) == int(n))

    def kl_rows(self, top):
        rows = []
        for f in sorted(os.listdir(self.s(top))):
            if f.endswith(".kl"):
                for ln in open(os.path.join(self.s(top), f), encoding="utf-8", errors="replace"):
                    rows.append(ln.split("#", 1)[0].split())
        return rows

    def op_kl(self, label, rel, sc, *key):
        rx = re.compile(r"^key\s+%s\s+%s(\s|$)" % (sc, r"\s+".join(key)))
        self.chk(label, any(rx.match(ln) for ln in open(self.s(rel), encoding="utf-8", errors="replace").read().split("\n")))

    def op_kl_only(self, label, top, code, *scs):
        self.chk(label, not [r for r in self.kl_rows(top) if len(r) > 2 and r[0] == "key" and r[2] == code and r[1] not in scs])

    def op_kl_flag(self, label, top, code, flag):
        self.chk(label, not [r for r in self.kl_rows(top) if len(r) > 2 and r[0] == "key" and r[2] == code
                             and (r[3] if len(r) > 3 else "") != flag])

    def op_kl_known(self, label, top, labels):
        known = set(re.findall(r"DEFINE_KEYCODE\(([A-Z0-9_]+)\)", open(labels, encoding="utf-8").read()))
        used = set()
        for r in self.kl_rows(top):
            if len(r) > 2 and r[0] == "key" and re.fullmatch(r"[0-9]+", r[1]):
                used.add(r[2])
            elif len(r) > 3 and r[0] == "key" and r[1] == "usage":
                used.add(r[3])
        self.chk(label, not (used - known))

    def copy(self, rel):
        p = self.s(rel)
        if not (os.path.isfile(p) and os.path.getsize(p) > 0):
            return None
        q = os.path.join(self._tmp, os.path.basename(rel))
        shutil.copyfile(p, q)
        return q

    def op_apk_cert(self, label, rels, pem):
        want = pem_der_sha(pem)
        for rel in rels.split():
            q = self.copy(rel)
            if q is None:
                self.chk("%s missing" % rel, False)
                continue
            out = self.tool("apksigner", "verify", "--print-certs", q).stdout
            got = re.findall(r"^Signer #1 certificate SHA-256 digest: (\S+)", out, re.M)
            self.chk(label.replace("@0@", os.path.basename(rel)[:-4]), got[:1] == [want])

    def apkfile(self, name):
        return os.path.join(self._tmp, name + ".apk")

    def op_aapt(self, label, name, what, regex, *more):
        """aapt2 dump WHAT (packagename, badging, xmltree FILE, resources) of the copied APK NAME matches REGEX (and the
        regexes MORE; !REGEX = must not match)"""
        a = what.split(":")
        out = self.tool("aapt2", "dump", a[0], *(["--file", a[1]] if len(a) > 1 else []), self.apkfile(name)).stdout
        ok = all((re.search(r[1:], out, re.M) is None) if r.startswith("!") else (re.search(r, out, re.M) is not None)
                 for r in (regex,) + more)
        self.chk(label, ok)

    def op_dex(self, label, name, *words):
        """the classes*.dex of the copied APK NAME carry every WORD (!WORD: never)"""
        try:
            with zipfile.ZipFile(self.apkfile(name)) as z:
                dex = b"".join(z.read(n) for n in sorted(z.namelist()) if re.fullmatch(r"classes.*\.dex", n))
        except (OSError, zipfile.BadZipFile):
            dex = b""
        self.chk(label, all((w[1:].encode() not in dex) if w.startswith("!") else (w.encode() in dex) for w in words if w))

    def op_dex_all(self, label, name, words):
        self.op_dex(label, name, *words.split())

    def op_copy(self, *rels):
        for rel in rels:
            self.copy(rel)

    def op_asset_json(self, label, name, asset, path, word):
        try:
            got = json.loads(zipfile.ZipFile(self.apkfile(name)).read(asset))
            ok = got == json.load(open(path, encoding="utf-8")) and word in open(path, encoding="utf-8").read()
        except Exception:
            ok = False
        self.chk(label, ok)

    def op_asset_features(self, label, name, asset, key, value, also):
        try:
            f = json.loads(zipfile.ZipFile(self.apkfile(name)).read(asset))["features"]
            ok = f.get(key) == json.loads(value) and also in f
        except Exception:
            ok = False
        self.chk(label, ok)

    def op_echo_asset(self, text, name, asset, key, sub):
        try:
            got = json.loads(zipfile.ZipFile(self.apkfile(name)).read(asset))["features"].get(key, {}).get(sub, "none")
        except Exception:
            got = "none"
        print(text.replace("@0@", str(got)))

    def op_global_keys(self, label, name, component, *codes):
        out = self.tool("aapt2", "dump", "xmltree", "--file", "res/xml/global_keys.xml", self.apkfile(name)).stdout
        keys, cur = {}, None
        for ln in out.splitlines():
            if "E: key" in ln:
                cur = {}
                keys.setdefault("_", []).append(cur)
            elif cur is not None and "A: keyCode=" in ln:
                cur["k"] = ln.split('"')[1]
            elif cur is not None and "A: component=" in ln:
                cur["c"] = ln.split('"')[1]
            elif cur is not None and "A: dispatchWhenNonInteractive=" in ln:
                cur["d"] = "true"
        rows = {r.get("k", ""): r for r in keys.get("_", []) if r.get("k")}
        for c in codes:
            if c.startswith("!"):
                self.chk(label, rows.get(c[1:], {}).get("d", "-") == "-")
            else:
                self.chk(label.replace("@0@", c), rows.get(c, {}).get("c") == component)

    def op_same(self, label, rel, path):
        p = self.s(rel)
        self.chk(label, os.path.isfile(p) and os.path.isfile(path) and sha(p) == sha(path))

    def op_readlink(self, label, rel, target):
        p = self.s(rel)
        self.chk(label, os.path.islink(p) and os.readlink(p) == target)

    def op_sysconfig(self, label, top, *pkgs):
        text = "".join(open(os.path.join(self.s(top), f), encoding="utf-8", errors="replace").read()
                       for f in sorted(os.listdir(self.s(top))) if f.endswith(".xml"))
        for p in pkgs:
            self.chk(label.replace("@0@", p), 'initial-package-state package="%s" stopped="false"' % p in text)

    def op_homes(self, label, allow, *need):
        homes = []
        for d, _, files in os.walk(self.v["sys"]):
            for f in files:
                p = os.path.join(d, f)
                rel = os.path.relpath(p, self.v["sys"])
                if re.search(r"priv-app/[^/]+/[^/]+\.apk$", rel):
                    q = os.path.join(self._tmp, "h.apk")
                    shutil.copyfile(p, q)
                    if "android.intent.category.HOME" in self.tool("aapt2", "dump", "xmltree", "--file",
                                                                   "AndroidManifest.xml", q).stdout:
                        homes.append(rel)
        print("   HOME filters:" + "".join(" " + h for h in homes))
        self.chk(label, all(re.match(allow, h) for h in homes) and all(n in homes for n in need))

    def op_last_prop(self, label, rel, *kvs):
        """KEY:VALUE: the last line setting KEY says VALUE (no line: empty); +KEY: a line sets KEY (a check names no
        KEY=VALUE cell: first_start.py lint reads such a recipe cell as a setting)"""
        lines = open(self.s(rel), encoding="utf-8", errors="replace").read().split("\n")
        ok = True
        for kv in kvs:
            if kv.startswith("+"):
                ok = ok and any(ln.startswith(kv[1:] + "=") for ln in lines)
                continue
            k, _, v = kv.partition(":")
            vals = [ln.split("=", 1)[1] for ln in lines if ln.startswith(k + "=")]
            ok = ok and (vals[-1] if vals else "") == v
        self.chk(label, ok)

    def op_grep_none(self, label, regex, *tops):
        hit = False
        for top in tops:
            for d, _, files in os.walk(self.s(top)):
                for f in files:
                    p = os.path.join(d, f)
                    if os.path.isfile(p) and not os.path.islink(p):
                        try:
                            if re.search(regex.encode(), open(p, "rb").read()):
                                hit = True
                        except OSError:
                            pass
        self.chk(label, not hit)

    def op_prop_files_none(self, label, namerx, keyrx):
        """no file below the system root whose name fullmatches NAMERX (a prop file) sets a key that fullmatches KEYRX"""
        hit = []
        for d, _, files in os.walk(self.v["sys"]):
            for f in files:
                p = os.path.join(d, f)
                if not re.fullmatch(namerx, f) or os.path.islink(p) or not os.path.isfile(p):
                    continue
                for ln in open(p, encoding="utf-8", errors="replace"):
                    s = ln.strip()
                    if "=" in s and not s.startswith("#") and re.fullmatch(keyrx, s.split("=", 1)[0].strip()):
                        hit.append("%s: %s" % (os.path.relpath(p, self.v["sys"]), s))
        for h in hit:
            print("     " + h)
        self.chk(label, not hit)

    def op_no_app_dir(self, label, depth, table, own, *sources):
        """no_dir of every APK name of the IN file TABLE (APK name<TAB>source folder, apps/app_dirs.tsv) whose source
        is one of SOURCES, OWN aside"""
        names = sorted({c[0] for c in (ln.rstrip("\n").split("\t") for ln in open(self.inp(table), encoding="utf-8")
                                       if not ln.startswith("#")) if len(c) >= 2 and c[1] in sources and c[0] != own})
        if not names:
            self.die("%s names no app of %s" % (table, " ".join(sources)))
        self.op_no_dir(label, depth, *names)

    def op_no_dir(self, label, depth, *names):
        """no folder named NAME within DEPTH levels below the system root (find -maxdepth DEPTH -type d)"""
        top = self.v["sys"]
        for n in names:
            hit = False
            for d, dirs, _ in os.walk(top):
                level = 0 if d == top else os.path.relpath(d, top).count(os.sep) + 1
                if n in dirs and level + 1 <= int(depth):
                    hit = True
                if level + 1 >= int(depth):
                    dirs[:] = []
            self.chk(label.replace("@0@", n), not hit)

    def op_identity(self, label, key, value):
        vals = set()
        for d, _, files in os.walk(self.v["sys"]):
            for f in files:
                if f == "build.prop":
                    for ln in open(os.path.join(d, f), encoding="utf-8", errors="replace").read().split("\n"):
                        if ln.startswith(key + "="):
                            vals.add(ln)
        self.chk(label, vals == {key + "=" + value})

    def op_zip_word_none(self, label, rel, word):
        p = self.s(rel)
        ok = True
        if os.path.exists(p):
            try:
                ok = not any(word in n for n in zipfile.ZipFile(p).namelist())
            except zipfile.BadZipFile:
                ok = True
        self.chk(label, ok)

    def op_umount(self):
        subprocess.run(["umount", self._mnt], check=True)
        os.rmdir(self._mnt)
        self._mnt = None

    def op_dsu(self, image, dsu):
        n = os.path.getsize(image)
        h = hashlib.sha256()
        with open(dsu, "rb") as f:
            left = n
            while left:
                b = f.read(min(1 << 20, left))
                if not b:
                    break
                h.update(b)
                left -= len(b)
        self.chk("DSU copy starts with the image (%d B)" % n, h.hexdigest() == sha(image))
        link = os.path.join(self._tmp, "system.img")
        os.symlink(dsu, link)
        self.chk("DSU hashtree verifies (avbtool verify_image)", self.tool("avbtool", "verify_image", "--image", link).returncode == 0)
        info = self.tool("avbtool", "info_image", "--image", dsu)
        for ln in (info.stdout + info.stderr).splitlines():
            if re.search(r"Image size|Original image size|Partition Name|Hash Algorithm|Algorithm:", ln):
                print("     " + ln)
        print("   dsu %d B %s" % (os.path.getsize(dsu), sha(dsu)))


def main(a):
    if len(a) < 1 or a[0].startswith("-"):
        print(__doc__.split("\n\n")[1])
        return 2
    return Verify(a[0], a[1:]).run()


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
