# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Device build descriptors: devices/<codename>/build.conf and the step list it names (tools/build/README.md).

build.conf is the strict key=value format of device.conf. A value may hold {NAME} references, resolved per variant:
  {v} {kind} {tag} {bid} {build_id} {vcode} {vname} {ota_channel} {base_sha256} {ts} {uuid} {utcmin} {utcday} {home}
  {bidepoch} (the UTC time of a YYYYMMDDHHMM bid in seconds, else now: epoch={bidepoch} dates every file at the build id)
  {in} {out} {t} {root} {sys} {mb} {mn} {img} and every var.NAME of the descriptor
  {env:NAME|DEFAULT}  the environment variable NAME, else DEFAULT (itself expanded)
A key with a condition, KEY.COND, is used when COND holds; conditions are flag expressions:
  a,b = a and b    a|b = a or b ("," binds first)    !a = not a
Flags: the version kind (first match of version=), the options of the variant, derive= rules.
"""
import calendar
import os
import re
import sys
import time

# layered.py: tools/devices in the tree, next to this file in a flat folder of staged inputs (<remote_dir>/in)
sys.path[:0] = [os.path.dirname(os.path.abspath(__file__)),
                os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "devices")]
import layered  # noqa: E402

KEY = re.compile(r"^[a-z_]+(\.[A-Za-z0-9_]+)?(\.[A-Za-z0-9_,|!]+)?$")
REF = re.compile(r"\{([A-Za-z_][A-Za-z0-9_]*|env:[A-Z_][A-Z0-9_]*\|[^{}]*)\}")
FLAG = re.compile(r"^!?[a-z][a-z0-9_]*$")

REQUIRED = ("codename model keys ota_channel base base_pin apps props overlays tools steps host remote_dir variants fs "
            "pack pack_tool version tag build_id").split()
OPTIONAL = ("root pack_runner budget runner runner_out built host_inputs flags_off samples release stage_dir options derive refuse vcode vname uuid epoch file_contexts info prebuilt blobs vendor_props framework gmsprops_off update_files").split()
LISTS = set("apps props overlays tools variants options derive refuse version tag_suffix info prebuilt blobs vendor_props update_files".split())
MULTI = ("tag", "vcode", "vname", "build_id", "ota_channel", "uuid", "epoch", "var")
BASE_KINDS = ("erofs", "ext4", "dir", "tar")
PACKS = ("erofs", "build_image", "erofs_tar")


class RecipeError(Exception):
    pass


def parse_conf(path):
    """build.conf with its family files (layered.py) -> {key: value}; refuses unknown keys, repeats and lines
    without '='."""
    out, origin, errs = {}, {}, []
    try:
        rows = layered.lines(path)
    except layered.LayerError as e:
        raise RecipeError(str(e))
    for src, n, line in rows:
        if not line.strip() or line.lstrip().startswith("#"):
            continue
        if "=" not in line:
            errs.append("%s:%d: not key=value" % (src, n))
            continue
        k, v = line.split("=", 1)
        base = k.split(".", 1)[0]
        if not KEY.match(k) or (base not in REQUIRED + OPTIONAL + list(MULTI) and base != "tag_suffix"):
            errs.append("%s:%d: unknown key %r" % (src, n, k))
        else:
            layered.put(out, origin, k, v.strip(), src, n, errs)
    if errs:
        raise RecipeError("; ".join(errs))
    return out


def holds(expr, flags):
    """Flag expression -> bool ("*" or empty = always)."""
    if expr in ("", "*"):
        return True
    for alt in expr.split("|"):
        if all((a[1:] not in flags) if a.startswith("!") else (a in flags) for a in alt.split(",")):
            return True
    return False


def expr_flags(expr):
    return {a.lstrip("!") for alt in expr.split("|") for a in alt.split(",") if a and a != "*"}


def read_steps(path):
    """steps.tsv -> [(line, when, op, [args])]; columns are TAB separated, # lines are comments."""
    rows = []
    with open(path, encoding="utf-8") as f:
        for n, line in enumerate(f, 1):
            line = line.rstrip("\n")
            if not line.strip() or line.startswith("#"):
                continue
            cols = line.split("\t")
            if len(cols) < 2:
                raise RecipeError("%s:%d: want WHEN<TAB>OP[<TAB>ARG...]" % (path, n))
            rows.append((n, cols[0], cols[1], cols[2:]))
    return rows


class Descriptor:
    """One device's build.conf, resolved for one variant."""

    def __init__(self, path, codename):
        self.path, self.codename = path, codename
        self.raw = parse_conf(path)
        missing = [k for k in REQUIRED if k not in self.raw]
        if missing:
            raise RecipeError("%s: missing %s" % (path, " ".join(missing)))

    def list(self, key):
        return self.raw.get(key, "").split()

    def pick(self, key, flags):
        """KEY.COND keys in file order, first true condition wins, then KEY itself."""
        for k, v in self.raw.items():
            if k.startswith(key + ".") and k.count(".") == key.count(".") + 1 and holds(k[len(key) + 1:], flags):
                return v
        return self.raw.get(key)

    def var_names(self):
        return sorted({k.split(".")[1] for k in self.raw if k.startswith("var.")})

    def kinds(self):
        out = []
        for v in self.list("version"):
            kind, _, pattern = v.partition(":")
            out.append((kind, re.compile("^(?:%s)$" % pattern)))
        return out

    def options(self):
        return dict(o.split(":", 1) for o in self.list("options"))

    def resolve(self, version, args, env=None, home=None, out=None, indir=None):
        """-> Variant for VERSION and the variant ARGS (option words); RecipeError on any refusal."""
        env = os.environ if env is None else env
        kind = next((k for k, rx in self.kinds() if rx.match(version)), None)
        if kind is None:
            raise RecipeError("%s: version %r matches none of %s" % (self.codename, version, self.raw["version"]))
        opts, flags, values = self.options(), {kind}, {}
        for a in args:
            name, eq, value = a.partition("=")
            key = name + "=" if eq else a
            if key not in opts:
                raise RecipeError("%s: unknown option %s" % (self.codename, a))
            flags.add(opts[key])
            if eq:
                values[opts[key]] = value
        for rule in self.list("derive"):
            name, _, expr = rule.partition(":")
            if holds(expr, flags):
                flags.add(name)
        for rule in self.raw.get("refuse", "").split(";"):
            if rule.strip():
                expr, _, msg = rule.strip().partition(":")
                if holds(expr, flags):
                    raise RecipeError("%s: %s" % (self.codename, msg.strip()))
        v = Variant(self, version, kind, flags, env, home or os.path.expanduser("~"), out, indir)
        v.vals.update(values)
        return v


def o1_code(version):
    """Decision O1: x*1000000 + y*10000 + z*100 + n, n = beta number, 50 + rc number, or 99 for the final."""
    m = re.match(r"^(\d+)\.(\d+)\.(\d+)(?:-(.+))?$", version)
    if not m:
        raise RecipeError("version %s is not x.y.z[-mark]" % version)
    x, y, z, mark = int(m.group(1)), int(m.group(2)), int(m.group(3)), m.group(4)
    if mark in ("adb", "stick", "release", "diag"):
        raise RecipeError("the version mark %s is a TAG word" % mark)
    if mark is None:
        n = 99
    elif re.match(r"^beta([1-9]|[1-4][0-9])$", mark):
        n = int(mark[4:])
    elif re.match(r"^rc([1-9]|[1-3][0-9]|4[0-8])$", mark):
        n = 50 + int(mark[2:])
    else:
        raise RecipeError("the version mark %s: betaN (N 1..49) or rcN (N 1..48), decision O1" % mark)
    return x * 1000000 + y * 10000 + z * 100 + n


def test_code(version):
    """tN -> N (a test build's code is below every release)."""
    return int(re.match(r"^t(\d+)", version).group(1))


Z9X_PUBLISHED = {"1.0.11-beta1": 10013}  # went out before the Z9X took design decision


def z9x_code(version):
    """The Z9X: major*10000 + minor*100 + patch + 1, + 2 since 1.0.8 (1.0.9 = 10011, 1.0.10 = 10012), design decision
    from 1.0.11 on (1.0.11-beta2 = 1001102, 1.0.11 = 1001199): the updater offers only a higher code, so every beta
    needs a slot of its own and the final must stay above the last beta."""
    if version in Z9X_PUBLISHED:
        return Z9X_PUBLISHED[version]
    x, y, z = (int(n) for n in version.split("-")[0].split("."))
    if (x, y, z) >= (1, 0, 11):
        return o1_code(version)
    base = x * 10000 + y * 100 + z
    return base + (2 if base >= 10008 else 1)


def xyz_code(version):
    """major*10000 + minor*100 + patch, the mark not counted (1.0.10-beta5 = 1.0.10 = 10010): the Play 6 releases
    (release/image/release_image.sh, play6-1.0.10-beta1 .. 1.0.10), whose image has no updater to compare codes."""
    m = re.match(r"^(\d+)\.(\d+)\.(\d+)(?:-[a-z0-9]+)?$", version)
    if not m:
        raise RecipeError("version %s is not x.y.z[-mark]" % version)
    return int(m.group(1)) * 10000 + int(m.group(2)) * 100 + int(m.group(3))


VCODES = {"o1": o1_code, "test": test_code, "xyz": xyz_code, "z9x": z9x_code}


class Variant:
    def __init__(self, desc, version, kind, flags, env, home, out, indir=None):
        self.d, self.v, self.kind, self.flags, self.env, self.home = desc, version, kind, flags, env, home
        self.lazy = set()
        self.vals = {"v": version, "kind": kind, "home": home, "codename": desc.codename,
                     "utcmin": env.get("LUMEN_UTCMIN") or time.strftime("%Y%m%d%H%M", time.gmtime()),
                     "utcday": time.strftime("%Y%m%d", time.gmtime())}
        self.vals["out"] = out or self.expand(env.get("LUMEN_IMAGE_DIR") or "{home}/" + desc.raw["remote_dir"])
        self.vals["in"] = indir or self.vals["out"] + "/in"
        tag = self.expand(desc.pick("tag", flags))
        for rule in desc.raw.get("tag_suffix", "").split():
            expr, _, suffix = rule.partition(":")
            if holds(expr, flags):
                tag += suffix
        if not re.match(r"^[A-Za-z0-9._-]+$", tag):
            raise RecipeError("tag %r may hold only letters, digits and . _ -" % tag)
        self.vals["tag"] = tag
        t = self.vals["out"] + "/" + tag
        self.vals.update(t=t, mb=t + "/mnt_base", mn=t + "/mnt_new")
        for k, dflt in (("root", "{t}/root"), ("sys", "{root}/system"), ("img", "{t}/system_{tag}.img")):
            self.vals[k] = self.expand(desc.pick("var." + k, flags) or dflt)
        vc = desc.pick("vcode", flags)
        if vc:
            if vc not in VCODES:
                raise RecipeError("vcode %s: not one of %s" % (vc, " ".join(sorted(VCODES))))
            self.vals["vcode"] = str(VCODES[vc](version))
        vn = desc.pick("vname", flags)
        if vn:
            self.vals["vname"] = self.expand(vn)
        self.vals["ota_channel"] = self.expand(desc.pick("ota_channel", flags))
        self.vals["build_id"] = self.expand(desc.pick("build_id", flags))
        for k, v in (("build_id", self.vals["build_id"]), ("bid", self.vals.get("bid", ""))):
            if v and not re.match(r"^[A-Za-z0-9._-]+$", v):
                raise RecipeError("%s may hold only letters, digits and . _ -" % k.upper())
        self.vals["pack_tool"] = self.expand(desc.pick("pack_tool", flags))
        self.vals["flags"] = ",".join(sorted(flags))
        b = self.vals.get("bid", "")
        self.vals["bidepoch"] = str(calendar.timegm(time.strptime(b, "%Y%m%d%H%M")) if re.match(r"^[0-9]{12}$", b)
                                    else int(time.time()))
        ep = desc.pick("epoch", flags)
        self.vals["ts"] = self.expand(env.get("SOURCE_DATE_EPOCH") or ep or str(int(time.time())))
        if not self.vals["ts"].isdigit():
            raise RecipeError("SOURCE_DATE_EPOCH must be digits only")

    def has(self, name):
        return name in self.vals

    def expand(self, s, extra=None):
        if s is None:
            return None
        vals = dict(self.vals, **(extra or {}))

        def one(m):
            ref = m.group(1)
            if ref.startswith("env:"):
                name, _, default = ref[4:].partition("|")
                return self.env.get(name) or self.expand(default, extra)
            if ref not in vals and ref not in self.lazy:
                tmpl = self.d.pick("var." + ref, self.flags)
                if tmpl is not None:
                    self.lazy.add(ref)
                    try:
                        vals[ref] = self.vals[ref] = self.expand(tmpl, extra)
                    finally:
                        self.lazy.discard(ref)
            if ref not in vals:
                raise RecipeError("{%s} is not defined for %s %s" % (ref, self.d.codename, self.v))
            return vals[ref]
        prev = None
        while prev != s:
            prev, s = s, REF.sub(one, s)
        return s.replace("~/", self.home + "/") if s.startswith("~/") else s

    def steps(self, steps_path=None):
        """The steps of this variant: [(line, op, [args])]; args are expanded when the step runs."""
        path = steps_path or os.path.join(os.path.dirname(self.d.path), os.path.basename(self.d.pick("steps", self.flags)))
        return [(n, op, args) for n, when, op, args in read_steps(path) if holds(when, self.flags)]
