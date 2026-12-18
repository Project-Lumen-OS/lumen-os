#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""props.py: the one prop writer of every image. What a model's build.prop files get is model data; this file names
no model.

Edits of a base image's two build.prop files (the images composed on another model's base):
  props.py apply  EDITS MODEL SYSTEM_PROP PRODUCT_PROP V BID      edit both files in place
  props.py check  EDITS MODEL BASE_SYSTEM BASE_PRODUCT NEW_SYSTEM NEW_PRODUCT V BID [FIRST_START]
                  the new files are exactly the base files with the edits; with FIRST_START (first_start_prop.txt)
                  the product file then went through first_start.py apply (the one first-start setting of every
                  image)
  props.py apply|check ... KEY=VALUE ...    trailing words fill @KEY@ in EDITS (one prop file for a family of
                  models names the model so); MARK= is the comment line above the MODEL lines, else the staged
                  descriptor's var.PROPMARK (build.conf next to this file); VENDOR= names the vendor's prop rows
                  (vendors/<vendor>/image/vendor_log_prop.txt): each KEY=VALUE row is one more product edit
                  +KEY=VALUE, after the edits of EDITS (the same rows a props.tsv recipe takes with its rows op);
                  MORE=FILE[,FILE...] names more edit files in the EDITS format, applied after EDITS (a capability's own
                  edits for a recipe whose models differ in it: release/ota/image/update_client_prop.txt of an image
                  with updates); they never set the release name, the About row or the source commit
  props.py model  MODEL STOCK_MODEL_PROP    MODEL is exactly the rule's subset of the stock file (the dump)
EDITS: KEY=VALUE edits under [system] / [product] (+KEY=VALUE adds a key the base lacks, -KEY drops one), with @V@,
@BID@, @VC@ (the O1 version code of a release V), @UTC@ / @DATE@ (the build id's minute) and @KEY@ of the words.
MODEL: the stock model's KEY=VALUE lines, appended to the product file under the MARK line.

The blocks a model appends to (or puts in place of the tail of) its build.prop files:
  props.py write  RECIPE KEY=VALUE ...      root= is the folder the recipe's files are read from (the staged input
                  folder, or the repository); every other word is a {placeholder} of the recipe; flags= (comma
                  separated) are the variant's flags, exps= (N[,N...] or -) its experiments
RECIPE (devices/<model>/image/props.tsv) is one op per row, WHEN<TAB>OP<TAB>ARGS. WHEN is * or terms joined by
"," (all must hold), a term is atoms joined by "|" (one must hold), an atom a flag or !flag; the experiments are the
flags exp<N> and exps. The rows build one text block, then emit it:
  let NAME TEXT               {NAME} = TEXT
  head NAME TEXT N            {NAME} = the first N characters of TEXT
  var NAME FILE KEY           {NAME} = the value of the KEY= line of FILE
  about NAME VERSION          {NAME} = the Settings > About row of VERSION (about_version.py, one rule)
  experiments LOW-HIGH        exps= may name only experiments LOW..HIGH (one digit each)
  line [TEXT]                 one line (an empty one without TEXT)
  rows FILE [DROP]            the lines of FILE that are no comment, not empty and do not match DROP
  text FILE                   FILE as it is, with "#exp<N> " taken off the lines of the chosen experiments
  textstrip FILE              FILE without its trailing newlines, then one newline
  sub PATTERN TEXT COUNT      replace in the block the last op added ({placeholders} of PATTERN taken literally),
                              exactly COUNT times (* = any)
  ota FILE CHANNEL            the OTA lines ota_props.py (next to the recipe's files) makes of FILE for CHANNEL
  require LINE [MESSAGE]      the block has LINE
  forbid PATTERN [MESSAGE]    no line of the block matches PATTERN
  unique OP [MESSAGE]         every line the op OP added is in the block, its key exactly once
  emit write|append PATH      write the block to PATH, or append it ({nkv} = its KEY=VALUE lines)
  emit retail PATH BASE START END   PATH = BASE up to its one START line, then the block (BASE ends with END)
  grab NAME PATH KEY          {NAME} = the value of the first KEY= line of PATH
  setline PATH PATTERN TEXT COUNT   replace the matching lines of PATH by TEXT, exactly COUNT of them
  install FILE PATH MODE      FILE (experiment lines as in text) to PATH with MODE, its folder made 0755
  forbid-in PATTERN MESSAGE PATH...   no line of an existing PATH matches PATTERN
  explines                    every chosen experiment has a "#exp<N> " line in a file of the text/install rows
  diff OLD NEW NAME           print the unified diff OLD -> NEW
  print TEXT                  print TEXT
Standard library only.
"""
import difflib
import os
import re
import subprocess
import sys

sys.dont_write_bytecode = True
# about_version.py and first_start.py: next to this file when staged (flat), devices/_image/checks in the repository
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [HERE, os.path.join(HERE, "..", "..", "devices", "_image", "checks")]
KEY = re.compile(r"^[A-Za-z0-9_.\-]+$")


def die(msg):
    print("props: ERROR " + msg, file=sys.stderr)
    sys.exit(1)


# ---- the edits of a base image's build.prop files

def bid_time(bid):
    """(epoch seconds, build.prop date text) of the build id's leading UTC minute yyyymmddHHMM"""
    import calendar
    import time
    m = re.match(r"^(\d{12})", bid)
    if not m:
        die("build id %r does not start with a UTC minute yyyymmddHHMM (@UTC@ / @DATE@ need it)" % bid)
    try:
        tm = time.strptime(m.group(1), "%Y%m%d%H%M")
    except ValueError:
        die("build id %r does not start with a valid UTC minute" % bid)
    utc = calendar.timegm(tm)
    g = time.gmtime(utc)
    text = "%s %s %2d %02d:%02d:%02d UTC %d" % (("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")[g.tm_wday],
                                                ("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct",
                                                 "Nov", "Dec")[g.tm_mon - 1], g.tm_mday, g.tm_hour, g.tm_min,
                                                g.tm_sec, g.tm_year)
    return str(utc), text


VERSION = re.compile(r"(\d+)\.(\d{1,2})\.(\d{1,2})(?:-(beta|rc)(\d{1,2}))?")


def version_code(v):
    """@VC@: the O1 version code of a release version (x*1000000 + y*10000 + z*100 + n; betaN n = N, rcN n = 50 + N,
    the release 99), as release/ota/ota_conf.py version_code and the shared updater read it"""
    m = VERSION.fullmatch(v)
    if not m:
        die("@VC@ needs a release version (x.y.z, x.y.z-betaN, x.y.z-rcN), not %r" % v)
    x, y, z, kind, n = m.group(1), m.group(2), m.group(3), m.group(4), m.group(5)
    if kind == "beta" and not 1 <= int(n) <= 49 or kind == "rc" and not 1 <= int(n) <= 48:
        die("@VC@: %s has no O1 code (beta 1..49, rc 1..48)" % v)
    k = int(n) if kind == "beta" else 50 + int(n) if kind == "rc" else 99
    return int(x) * 1000000 + int(y) * 10000 + int(z) * 100 + k


def read_edits(path, v, bid, subs=None, main=True):
    """the edits of PATH by section; main=False: a MORE= file (no About row, no source commit row: the release name
    and the build id are the model's prop file's)"""
    out = {"system": [], "product": []}
    sec = None
    for n, raw in enumerate(open(path, encoding="utf-8"), 1):
        line = raw.rstrip("\n")
        if not line.strip() or line.lstrip().startswith("#"):
            continue
        if line in ("[system]", "[product]"):
            sec = line[1:-1]
            continue
        if sec is None:
            die("%s:%d: an edit before [system] or [product]" % (path, n))
        if "@VC@" in line:
            line = line.replace("@VC@", str(version_code(v)))
        line = line.replace("@V@", v).replace("@BID@", bid)
        for k, val in (subs or {}).items():
            line = line.replace("@%s@" % k, val)
        if "@UTC@" in line or "@DATE@" in line:
            utc, text = bid_time(bid)
            line = line.replace("@UTC@", utc).replace("@DATE@", text)
        if "@" in line:
            die("%s:%d: unknown @...@ placeholder" % (path, n))
        op = "set"
        if line[0] in "+-":
            op, line = ("add" if line[0] == "+" else "del"), line[1:]
        k, eq, val = line.partition("=")
        if not KEY.match(k) or (op == "del") == bool(eq):
            die("%s:%d: bad edit %r" % (path, n, raw.rstrip()))
        out[sec].append((op, k, val))
    if not main:
        import about_version
        own = (about_version.KEY, about_version.VERSION_KEY, SOURCE_COMMIT_KEY, BUILD_ID_KEY)
        for _, k, _ in out["system"] + out["product"]:
            if k in own:
                die("%s sets %s: only the model's prop file does" % (path, k))
        return out
    about_row(out, path)
    source_commit_row(out, path)
    return out


def more_edits(subs):
    """MORE=FILE[,FILE...] (popped from the words): the edit files applied after EDITS"""
    return [p for p in subs.pop("MORE", "").split(",") if p]


def add_more(e, paths, v, bid, subs):
    for p in paths:
        m = read_edits(p, v, bid, subs, main=False)
        for sec in ("system", "product"):
            e[sec] += m[sec]


# the public commit an image is built from (2026-12-16: every image names it, the release is tagged on it)
SOURCE_COMMIT_KEY = "ro.lumen.source_commit"
BUILD_ID_KEY = "ro.lumen.build_id"


def source_commit():
    """LUMEN_SOURCE_COMMIT: the commit of the public repository a release build is made from (the export of its source,
    tools/release/README.md "Source"); None in a developer build. Anything but a full commit id stops the build."""
    p = os.environ.get("LUMEN_SOURCE_COMMIT", "")
    if not p:
        return None
    if not re.fullmatch(r"[0-9a-f]{40}", p):
        die("LUMEN_SOURCE_COMMIT=%r is not a full commit id" % p)
    return p


def source_commit_row(edits, path):
    """ro.lumen.source_commit right after the edit that writes ro.lumen.build_id, in the same file; never from a prop
    file (only the release build's LUMEN_SOURCE_COMMIT names it)"""
    if any(k == SOURCE_COMMIT_KEY for s in edits.values() for _, k, _ in s):
        die("%s sets %s: only LUMEN_SOURCE_COMMIT of a release build does" % (path, SOURCE_COMMIT_KEY))
    p = source_commit()
    if p is None:
        return
    for s in edits.values():
        for i, (op, k, _) in enumerate(s):
            if k == BUILD_ID_KEY and op != "del":
                s.insert(i + 1, ("add", SOURCE_COMMIT_KEY, p))
                return


def source_commit_lines(text):
    """A props block with ro.lumen.source_commit after its ro.lumen.build_id line (LUMEN_SOURCE_COMMIT set), else as
    it is; a block that names it already stops the build"""
    lines = text.split("\n")
    if any(l.startswith(SOURCE_COMMIT_KEY + "=") for l in lines):
        die("a props block sets %s: only LUMEN_SOURCE_COMMIT of a release build does" % SOURCE_COMMIT_KEY)
    p = source_commit()
    if p is None:
        return text
    at = [i for i, l in enumerate(lines) if l.startswith(BUILD_ID_KEY + "=")]
    if not at:
        return text
    lines.insert(at[0] + 1, "%s=%s" % (SOURCE_COMMIT_KEY, p))
    return "\n".join(lines)


def about_row(edits, path):
    """the Lumen OS version row of Settings > About shows the release name of the edits (about_version.py, one rule
    for every image): set in the system file over the base's \"1.0.9 (kmuradoff)\", never written by a prop file"""
    import about_version
    rows = [e for s in edits.values() for e in s]
    if any(k == about_version.KEY for _, k, _ in rows):
        die("%s sets %s: the About row follows %s (about_version.py)" % (path, about_version.KEY, about_version.VERSION_KEY))
    names = [v for op, k, v in rows if k == about_version.VERSION_KEY and op != "del"]
    if len(names) != 1:
        die("%s: %d %s edits, the About row needs exactly one" % (path, len(names), about_version.VERSION_KEY))
    edits["system"].append(("set", about_version.KEY, about_version.value(names[0])))


def vendor_rows(subs):
    """VENDOR=FILE (popped from the words): FILE's KEY=VALUE rows as product adds, the vendor-wide lines of every image
    of that vendor (comment and empty lines skipped)"""
    path = subs.pop("VENDOR", None)
    if path is None:
        return []
    out = []
    for n, raw in enumerate(open(path, encoding="utf-8"), 1):
        line = raw.rstrip("\n")
        if not line.strip() or line.lstrip().startswith("#"):
            continue
        k, eq, val = line.partition("=")
        if not eq or not KEY.match(k):
            die("%s:%d: not KEY=VALUE" % (path, n))
        out.append(("add", k, val))
    if not out:
        die("%s: no KEY=VALUE row" % path)
    return out


def read_model(path):
    lines = []
    for n, raw in enumerate(open(path, encoding="utf-8"), 1):
        line = raw.rstrip("\n")
        if not line.strip() or line.startswith("#"):
            continue
        k, eq, _ = line.partition("=")
        if not eq or not KEY.match(k):
            die("%s:%d: not KEY=VALUE" % (path, n))
        lines.append(line)
    return lines


def keyof(line):
    s = line.strip()
    if not s or s.startswith("#") or "=" not in s:
        return None
    return s.split("=", 1)[0].strip()


def edited(base_lines, edits, model=None, mark=None):
    lines = list(base_lines)
    for op, k, val in edits:
        idx = [i for i, l in enumerate(lines) if keyof(l) == k]
        if op == "add":
            if idx:
                die("+%s: the key is already in the file" % k)
            lines.append("%s=%s" % (k, val))
            continue
        if len(idx) != 1:
            die("%s%s: the key is %d times in the file, not once" % ("-" if op == "del" else "", k, len(idx)))
        if op == "del":
            del lines[idx[0]]
        else:
            lines[idx[0]] = "%s=%s" % (k, val)
    if model is not None:
        have = {keyof(l) for l in lines}
        lines.append(mark)
        for m in model:
            if keyof(m) in have:
                die("model prop %s is already in the product file" % keyof(m))
            lines.append(m)
    return lines


def load(path):
    return open(path, encoding="utf-8").read().split("\n")


def dump(lines):
    s = "\n".join(lines)
    return s if s.endswith("\n") else s + "\n"


# the identity keys of the stock file: Lumen keeps its own (ro.product.unique is a codec id, not identity)
IDENTITY = {"ro.product.device", "ro.product.model", "ro.product.brand", "ro.product.manufacturer",
            "ro.product.board", "ro.product.name", "ro.build.product"}


# the first-start keys (devices/_image/first_start_prop.txt) never come from a stock model file: the language and time
# zone are one setting of every image (the overseas TITAN files and a stock file such as H0046's set ro.product.locale)
FIRST_START = ("ro.product.locale", "ro.localization.")


def model_rule(line):
    k = keyof(line)
    return k is not None and k not in IDENTITY and not k.startswith(("persist.sys.",) + FIRST_START)


SUB = re.compile(r"^([A-Z][A-Z0-9_]*)=(.*)$")


def split_subs(a):
    """(args, {KEY: value}): trailing KEY=VALUE words fill @KEY@ in the edits (one prop file for a family of models)"""
    subs = {}
    while a and SUB.match(a[-1]) and a[0] in ("apply", "check"):
        k, val = SUB.match(a[-1]).groups()
        subs[k] = val
        a = a[:-1]
    return a, subs


def descriptor_text(path):
    """A descriptor's key=value text through tools/devices/layered.py, the one reader (its file, else its table in the
    folder's TOML): layered.py staged next to this file, else the tree's."""
    for d in (HERE, os.path.join(os.path.dirname(os.path.dirname(HERE)), "tools", "devices")):
        if os.path.isfile(os.path.join(d, "layered.py")):
            sys.path.insert(0, d)
            import layered
            return layered.read_text(path)
    with open(path, encoding="utf-8") as f:
        return f.read()


def model_mark(subs):
    """the comment line above the model lines: MARK=, else var.PROPMARK of the staged descriptor next to this file"""
    if "MARK" in subs:
        return subs.pop("MARK")
    conf = os.path.join(HERE, "build.conf")
    if os.path.isfile(os.path.join(HERE, "recipe.py")):   # staged: the descriptor is its file or its folder's TOML
        import recipe
        mark = recipe.layered.exists(conf) and recipe.Descriptor(conf, None).raw.get("var.PROPMARK")
        if mark:
            return mark
    die("no MARK= word and no var.PROPMARK in a staged build.conf: the comment line above the model lines is data")


# ---- the blocks of a model's props recipe

class Recipe:
    def __init__(self, path, words):
        self.path = path
        self.vals = dict(words)
        self.root = self.vals.get("root") or die("write: no root= (the folder of the recipe's files)")
        self.flags = {f for f in self.vals.get("flags", "").split(",") if f}
        exps = self.vals.get("exps", "-")
        self.exps = "" if exps == "-" else exps
        self.vals["exps"] = self.exps
        self.nums = set(self.exps.split(",")) if self.exps else set()
        self.flags |= {"exp" + e for e in self.nums} | ({"exps"} if self.exps else set())
        self.live = re.compile(r"^#exp(%s) " % self.exps.replace(",", "|")) if self.exps else None
        self.buf, self.added, self.last = [], {}, None
        self.rows = []
        for n, raw in enumerate(open(path, encoding="utf-8"), 1):
            line = raw.rstrip("\n")
            if not line.strip() or line.startswith("#"):
                continue
            cols = line.split("\t")
            if len(cols) < 2:
                die("%s:%d: not WHEN<TAB>OP[<TAB>ARGS]" % (path, n))
            self.rows.append((n, cols[0], cols[1], cols[2:]))

    def when(self, w):
        return w == "*" or all(any((a[1:] not in self.flags) if a.startswith("!") else (a in self.flags)
                                   for a in term.split("|")) for term in w.split(","))

    def expand(self, s, literal=False):
        def one(m):
            if m.group(1) not in self.vals:
                die("%s: unknown placeholder {%s}" % (self.path, m.group(1)))
            v = self.vals[m.group(1)]
            return re.escape(v) if literal else v
        return re.sub(r"\{([A-Za-z_][A-Za-z0-9_]*)\}", one, s)

    def file(self, name):
        return os.path.join(self.root, self.expand(name))

    def exp_text(self, name):
        text = open(self.file(name), encoding="utf-8").read()
        return "".join(self.live.sub("", l) for l in text.splitlines(True)) if self.live else text

    def add(self, op, lines):
        self.last = (op, len(self.buf))
        self.added.setdefault(op, []).extend(lines)
        self.buf.extend(lines)

    def text_lines(self):
        return "".join(self.buf).split("\n")

    def run(self):
        for n, w, op, a in self.rows:
            if not self.when(w):
                continue
            getattr(self, "op_" + op.replace("-", "_"), None) or die("%s:%d: unknown op %s" % (self.path, n, op))
            getattr(self, "op_" + op.replace("-", "_"))(*a)

    def op_let(self, name, text=""):
        self.vals[name] = self.expand(text)

    def op_head(self, name, text, n):
        self.vals[name] = self.expand(text)[:int(n)]

    def op_var(self, name, path, key):
        m = re.search(r"^%s=(\S+(?: \S+)*)$" % re.escape(key), descriptor_text(self.file(path)), re.M)
        self.vals[name] = m.group(1) if m else die("%s has no %s= line" % (path, key))

    def op_about(self, name, version):
        import about_version
        self.vals[name] = about_version.line(self.expand(version))

    def op_experiments(self, span):
        lo, hi = span.split("-")
        if self.exps and not re.match(r"^(,[%s-%s])+,$" % (lo, hi), "," + self.exps + ","):
            die("--exp=N[,N...] takes experiments %s to %s, not '%s'" % (lo, hi, self.exps))

    def op_line(self, text=""):
        self.add("line", [self.expand(text) + "\n"])

    def op_rows(self, name, drop=None):
        d = re.compile(drop) if drop else None
        text = open(self.file(name), encoding="utf-8").read().split("\n")
        self.add("rows", [l + "\n" for l in text if not l.startswith("#") and l != "" and not (d and d.match(l))])

    def op_text(self, name):
        self.add("text", [self.exp_text(name)])

    def op_textstrip(self, name):
        self.add("textstrip", [open(self.file(name)).read().rstrip("\n") + "\n"])

    def op_sub(self, pattern, text, count):
        if self.last is None:
            die("%s: sub before any block" % self.path)
        op, i = self.last
        block = "".join(self.buf[i:])
        rep = self.expand(text)
        block, k = re.subn(self.expand(pattern, literal=True), lambda m: rep, block, flags=re.M)
        if count != "*" and k != int(count):
            die("sub %s: %d replacements, not %s" % (pattern, k, count))
        self.buf[i:] = [block]
        self.added[op] = [block]

    def op_ota(self, name, channel):
        tmp = self.vals.get("out", os.path.join(self.root, "props")) + ".ota"
        subprocess.run([sys.executable, "-I", os.path.join(self.root, "ota_props.py"), self.file(name),
                        self.expand(channel), tmp], check=True)
        lines = open(tmp).read().rstrip("\n").split("\n")
        os.unlink(tmp)
        self.add("ota", [l + "\n" for l in lines])

    def op_require(self, line, msg=None):
        line = self.expand(line)
        if line not in self.text_lines():
            die(self.expand(msg) if msg else "the props lack " + line)

    def op_forbid(self, pattern, msg=None):
        if any(re.match(pattern, l) for l in self.text_lines()):
            die(self.expand(msg) if msg else "a line matches " + pattern)

    def op_unique(self, op, msg=None):
        lines = self.text_lines()
        mine = "".join(self.added.get(op, []))
        for l in mine.rstrip("\n").split("\n") if mine else []:
            if sum(x.startswith(l.split("=", 1)[0] + "=") for x in lines) != 1 or l not in lines:
                die((self.expand(msg) if msg else "the props lack the line %s (once)") % l)

    def op_emit(self, mode, path, base=None, start=None, end=None):
        path = self.expand(path)
        text = source_commit_lines("".join(self.buf))
        self.vals["nkv"] = str(sum("=" in l for l in text.split("\n")[:-1]))
        if mode == "retail":
            s = open(self.expand(base)).read()
            start = self.expand(start)
            if not s.endswith(self.expand(end) + "\n") or s.count("\n" + start + "\n") != 1:
                die("%s does not end with %r or has not one line %r" % (base, end, start))
            text = s[:s.index("\n" + start + "\n") + 1] + text
        elif mode not in ("write", "append"):
            die("emit %s: write, append or retail" % mode)
        os.makedirs(os.path.dirname(path) or ".", exist_ok=True)
        with open(path, "a" if mode == "append" else "w") as f:
            f.write(text)
        self.buf, self.added, self.last = [], {}, None

    def op_grab(self, name, path, key):
        m = re.search(r"^%s=(.*)$" % re.escape(key), open(self.expand(path)).read(), re.M)
        self.vals[name] = m.group(1) if m else die("%s has no %s= line" % (path, key))

    def op_setline(self, path, pattern, text, count):
        path = self.expand(path)
        s, k = re.subn(pattern, lambda m: self.expand(text), open(path).read(), flags=re.M)
        if k != int(count):
            die("setline %s in %s: %d lines, not %s" % (pattern, path, k, count))
        open(path, "w").write(s)

    def op_install(self, name, path, mode):
        path = self.expand(path)
        os.makedirs(os.path.dirname(path), mode=0o755, exist_ok=True)
        with open(path, "w") as f:
            f.write(self.exp_text(name))
        os.chmod(path, int(mode, 8))

    def op_forbid_in(self, pattern, msg, *paths):
        for p in (self.expand(x) for x in paths):
            if os.path.exists(p) and re.search(pattern, open(p).read(), re.M):
                die(self.expand(msg))

    def op_explines(self):
        files = [a[0] for _, _, op, a in self.rows if op in ("text", "install")]
        for e in sorted(self.nums):
            if not any(re.search(r"^#exp%s " % e, open(self.file(n)).read(), re.M)
                       for n in files if os.path.exists(self.file(n))):
                die("--exp: EXP-%s has no lines" % e)

    def op_diff(self, old, new, name):
        a, b = self.expand(old), self.expand(new)
        sys.stdout.writelines(difflib.unified_diff(open(a).read().splitlines(True), open(b).read().splitlines(True),
                                                   name, name, n=0))

    def op_print(self, text):
        print(self.expand(text))


def main(a):
    a, subs = split_subs(list(a))
    if len(a) == 7 and a[0] == "apply":
        _, ed, mo, sp, pp, v, bid = a
        mark = model_mark(subs)
        ven = vendor_rows(subs)
        more = more_edits(subs)
        e = read_edits(ed, v, bid, subs)
        add_more(e, more, v, bid, subs)
        e["product"] += ven
        m = read_model(mo)
        for path, sec, mod in ((sp, "system", None), (pp, "product", m)):
            base = load(path)
            if base and base[-1] == "":
                base = base[:-1]
            open(path, "w", encoding="utf-8").write(dump(edited(base, e[sec], mod, mark)))
        print("props: applied %d system and %d product edits and %d model props"
              % (len(e["system"]), len(e["product"]), len(m)))
        return 0
    if len(a) in (9, 10) and a[0] == "check":
        _, ed, mo, bs, bp, ns, np_, v, bid = a[:9]
        mark = model_mark(subs)
        ven = vendor_rows(subs)
        more = more_edits(subs)
        e = read_edits(ed, v, bid, subs)
        add_more(e, more, v, bid, subs)
        e["product"] += ven
        m = read_model(mo)
        bad = 0
        for b, n, sec, mod in ((bs, ns, "system", None), (bp, np_, "product", m)):
            base = load(b)
            if base and base[-1] == "":
                base = base[:-1]
            lines = edited(base, e[sec], mod, mark)
            if sec == "product" and len(a) == 10:
                import first_start
                prop = first_start.read_prop(a[9])
                lines = first_start.transform(lines, first_start.block_lines(a[9]), first_start.all_keys(prop))
            want = dump(lines)
            got = open(n, encoding="utf-8").read()
            if want != got:
                bad = 1
                print("props: ERROR %s is not the base %s with the %s edits" % (n, b, sec))
        if not bad:
            print("props: both build.prop files are exactly the base files with the edits")
        return bad
    if len(a) == 3 and a[0] == "model":
        _, mo, stock = a
        m = read_model(mo)
        st = [l.strip() for l in open(stock, encoding="utf-8", errors="replace")]
        want = [l for l in st if model_rule(l)]
        if m != want:
            for l in sorted(set(want) - set(m)):
                print("props: ERROR stock line not in %s: %s" % (mo, l))
            for l in sorted(set(m) - set(want)):
                print("props: ERROR %s line not in the stock file: %s" % (mo, l))
            if set(m) == set(want):
                print("props: ERROR same lines, other order")
            return 1
        print("props: %d model props = the stock file's lines by the rule, in its order" % len(m))
        return 0
    if len(a) >= 2 and a[0] == "write":
        words = []
        for w in a[2:]:
            k, eq, val = w.partition("=")
            if not eq or not re.match(r"^[A-Za-z_][A-Za-z0-9_]*$", k):
                die("write: %r is not KEY=VALUE" % w)
            words.append((k, val))
        Recipe(a[1], words).run()
        return 0
    print(__doc__)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
