#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""adb_release_guard.py: no release image of any model is an adb shell for the whole LAN.

    python3 -B tools/devices/test/adb_release_guard.py [--root GSI] [--quiet]     exit 0 green, 1 red

For every model with a build descriptor (devices/<c>/build.conf: its [build] table of model.toml and the family TOMLs
it extends, tools/devices/layered.py), every release version its version= takes (a kind
whose pattern takes x.y.z or x.y.z-betaN: the kind a published beta is built from) and every variant that resolves for
it, the planned steps (tools/build/build.py plan) must give an image that:
  1. EXISTS: a model whose descriptor knows only a test kind (tN) ships its test image as the beta; up to an earlier change
     the RS30 recipe (G0155, G0170, G0171, RS30 old line, MIRA, AURA 3) did, with network adb open (a release made by a
     converter of the test image names it in CONVERTERS, with the line the converter must write);
  2. places no network adb init file (lumen_netadb_logsize.rc, lumen_netadb.rc: any file named *netadb*);
  3. never sets ro.adb.secure=0, and says ro.adb.secure=1 in the file init reads last: /system/product/etc/build.prop.
     Every stock vendor/build.prop of these firmware lines sets ro.adb.secure=0 and the GSI base's system_ext says 0 too;
     init (Android 14 PropertyLoadBootDefaults) reads system, system_ext, vendor, odm and product in that order and a
     later file wins, so a 1 in /system/build.prop alone loses to the vendor. The product value comes from the plan's
     prop edits (build-logic/image/props.py apply: [product], with its MORE= files; props.py write: the block appended to the product file;
     else the descriptor's props= files), or from its base when the plan proves the base is a Lumen image (a base_line
     or base_prefix step naming a Lumen build: the Z9X 1.0.9 image, whose product file the Z9X self-build checks for
     ro.adb.secure=1, devices/g0082/image/selfbuild.tsv) when the plan says nothing. A product value other than 1
     that the plan's edits write is reported once, as that edit (the one problem a recorded exception may excuse).
  4. starts with adb off (maintainer promise 2026-12-15: nothing listens on the network by default, adb off on every family):
     the product file says persist.sys.usb.config without adb (none, mtp), read the same way as 3 plus the plan's own
     line steps into the product file (the RS30 recipe's persist.sys.usb.config=mtp), because the GSI base's system_ext
     says persist.sys.usb.config=adb;
  5. never presets adb as root or adb on the network for good: no service.adb.root=1, lineage.service.adb.root=1 or
     persist.lineage.service.adb.root=1 (LineageOS keeps adb root behind Developer options, Rooted debugging, off),
     no ro.secure=0, no persist.adb.tcp.port. Every image is userdebug (ro.debuggable=1), so these props are all that
     stands between a fresh unit and a root shell;
  6. presets no network adb (2026-12-16: USB debugging opens USB adb only, network adb is its own switch, off by
     default, on every family, as Android's Wireless debugging): service.adb.tcp.port in the product file and the
     plan's prop edits is absent, -1 or 0. Stock HB, Play 6 and Z9X open TCP 5555 together with debugging (stock
     system_ext props, which a Lumen image replaces); the approved this difference from stock;
  7. carries the memory of that switch: some variant of the release places lumen_adb_net.rc in /system/etc/init (the
     Network debugging row of the Lumen menu, apps/core/lumen-system NetworkAdb, sets the non-persistent port; the rc
     keeps the user's choice across restarts), so the switch behaves the same on every family; and never presets that
     memory: persist.lumen.adb_net in the product file and the plan's prop edits is absent or off (a 1 makes the rc open
     TCP 5555 at every boot, the user never turned it on).
The steps of a file the plan includes (include model_steps.tsv: a model's own rows) count as the plan's own.
One release may carry open adb (1 and 3 fail) only by a row of adb_release_exceptions.tsv next to this file (the
maintainer's OK for that one release): its model, version and descriptor kind, and that kind's pattern takes exactly that
version and nothing else. A row that matches no planned release is red too (a stale or mistyped OK).
Mutants: tools/devices/test/adb_release_mutate.py.
"""
import argparse
import os
import re
import sys

sys.dont_write_bytecode = True
RELEASE_SAMPLES = ("1.0.10-beta1", "1.0.11-beta1", "1.0.10", "1.0.10-rc1")
# the models whose release is a converted test image: codename -> (converter, a line it must hold). None since
# 2026-12-07: the Play 6 release, which release/image/release_image.sh made of a test image, is its recipe's release
# variant (devices/g0058/model.toml, props.tsv flag rel), checked like every other plan.
CONVERTERS = {}
PLACE_OPS = {"place": (0, 1), "install": (1, 2), "tar_add": (1, 0), "append": (0, 1), "copy_dir": (0, 1)}
NETADB = re.compile(r"netadb", re.I)
KEY = "ro.adb.secure"
USB = "persist.sys.usb.config"
LUMEN_BASE = re.compile(r"(=lumen-|Lumen OS )")
EXCEPTIONS = os.path.join("tools", "devices", "test", "adb_release_exceptions.tsv")
# the problems a recorded exception excuses: open adb itself, nothing else
OPEN_ADB = re.compile(r"^places a network adb file: |sets (%s=0|%s=\S*adb\S*|service\.adb\.root=1|persist\.adb\.tcp\.port=\S+|"
                      r"service\.adb\.tcp\.port=\S+)$"
                      % (re.escape(KEY), re.escape(USB)))


def is_one(v):
    return v == "1"


def no_adb(v):
    return "adb" not in v.split(",")


def not_on(v):
    return v not in ("1", "true")


def never(v):
    return False


def no_port(v):
    """service.adb.tcp.port: absent (""), -1 or 0 is no network adb; a port number opens TCP with debugging on"""
    return v.strip() in ("", "-1", "0")


# key, the values a release may hold, whether the product file must say it (else the base's or the vendor's wins)
RULES = (
    (KEY, is_one, True),
    (USB, no_adb, True),
    ("service.adb.root", not_on, False),
    ("lineage.service.adb.root", not_on, False),
    ("persist.lineage.service.adb.root", not_on, False),
    ("ro.secure", is_one, False),
    ("persist.adb.tcp.port", never, False),
    ("service.adb.tcp.port", no_port, False),
    ("persist.lumen.adb_net", not_on, False),
)
# the memory of the Network debugging switch (rule 7): the rc every release image places in /system/etc/init
ADB_NET_RC = "lumen_adb_net.rc"


def load(root):
    sys.path[:0] = [os.path.join(root, "tools", "build"), os.path.join(root, "build-logic", "image")]
    import build  # noqa: E402  # pyright: ignore[reportMissingImports]
    import props  # noqa: E402  # pyright: ignore[reportMissingImports]
    import recipe  # noqa: E402  # pyright: ignore[reportMissingImports]
    return build, props, recipe


def release_versions(d):
    """[(kind, version)] of the descriptor's release kinds: one sample per kind (samples= first, else a made one)"""
    out = []
    for kind, rx in d.kinds():
        cands = [s for s in d.list("samples") if rx.match(s)] + list(RELEASE_SAMPLES)
        rel = [c for c in cands if re.fullmatch(r"\d+\.\d+\.\d+(-(beta|rc)\d+)?", c) and rx.match(c)]
        if rel:
            out.append((kind, rel[0]))
    return out


def exceptions(root):
    """{(model, version): (kind, release, tag, owner_ok)} of adb_release_exceptions.tsv"""
    out = {}
    p = os.path.join(root, EXCEPTIONS)
    if not os.path.isfile(p):
        return out
    for raw in open(p, encoding="utf-8"):
        line = raw.rstrip("\n")
        if not line.strip() or line.startswith("#"):
            continue
        c = line.split("\t")
        out[(c[0], c[1] if len(c) > 1 else "")] = tuple((c + [""] * 7)[2:6])
    return out


def exact_pattern(rx, version):
    """the kind's pattern is the version itself (its dots escaped), so it takes no other version"""
    return rx.pattern == "^(?:%s)$" % version.replace(".", "\\.")


def with_includes(recipe, files, steps, flags):
    """the plan's steps with the rows of every file it includes (include model_steps.tsv) in their place"""
    out = []
    for n, op, a in steps:
        if op == "include" and a:
            p = files.get(os.path.basename(a[0]))
            if p and os.path.isfile(p):
                out += [(n, o, x) for _, when, o, x in recipe.read_steps(p) if recipe.holds(when, flags)]
                continue
        out.append((n, op, a))
    return out


def staged_paths(build, root, d):
    """{basename: repository path} of what the descriptor stages (flat, so a step names a file by its basename)"""
    return {os.path.basename(f): os.path.join(root, f) for f in build.stage_files(root, d)}


def placed_netadb(steps):
    hits = []
    for n, op, a in steps:
        if op in PLACE_OPS:
            s, t = PLACE_OPS[op]
            for i in (s, t):
                if i < len(a) and NETADB.search(os.path.basename(a[i])):
                    hits.append("step %d %s %s" % (n, op, " ".join(a)))
                    break
    return hits


def places_adb_net_rc(steps):
    """some place-like step puts lumen_adb_net.rc (by its source name) into an etc/init folder"""
    for _, op, a in steps:
        if op in PLACE_OPS:
            s, t = PLACE_OPS[op]
            src = os.path.basename(a[s]) if s < len(a) else ""
            dst = a[t] if t < len(a) else ""
            if src == ADB_NET_RC and "/etc/init/" in dst:
                return True
    return False


def prop_lines(path):
    for raw in open(path, encoding="utf-8"):
        line = raw.strip()
        if line and not line.startswith("#"):
            yield line


def kv(line):
    k, eq, v = line.lstrip("+").partition("=")
    return (k, v) if eq else (None, None)


def apply_rule(props, files, a, key=KEY, ok=is_one):
    """props.py apply EDITS MODEL ... V BID [K=V...]: (product value of KEY or None, [problems])"""
    a, subs = props.split_subs(["apply"] + list(a))
    subs.pop("MARK", None)
    more = props.more_edits(subs)
    ed, mo, v = a[1], a[2], a[5]
    ep, mp = files.get(os.path.basename(ed)), files.get(os.path.basename(mo))
    bad = []
    if not ep or not os.path.isfile(ep):
        return None, ["prop edits %s are not staged" % os.path.basename(ed)]
    try:
        e = props.read_edits(ep, v, "202601010000", subs)
    except SystemExit:
        return None, ["props.py cannot read %s" % os.path.basename(ed)]
    # MORE=: the edits a recipe adds after the model's file (the update props of an image with updates), read the same way
    for m in more:
        mf = files.get(os.path.basename(m))
        if not mf or not os.path.isfile(mf):
            return None, ["prop edits %s (MORE=) are not staged" % os.path.basename(m)]
        try:
            me = props.read_edits(mf, v, "202601010000", subs, main=False)
        except SystemExit:
            return None, ["props.py cannot read %s" % os.path.basename(m)]
        for sec in ("system", "product"):
            e[sec] += me[sec]
    prod = None
    for sec in ("system", "product"):
        for op, k, val in e[sec]:
            if k == key and op != "del" and not ok(val):
                bad.append("%s [%s] sets %s=%s" % (os.path.basename(ep), sec, key, val))
            if k == key and sec == "product":
                prod = None if op == "del" else val
    sys_only = [op for op, k, _ in e["system"] if k == key and op != "del"]
    if sys_only and prod is None:
        bad.append("%s sets %s only in [system]: the stock vendor's %s wins over it (product is read last)"
                   % (os.path.basename(ep), key, "%s=0" % key if key == KEY else "or the base's value"))
    if mp and os.path.isfile(mp):   # the model's stock props, appended to the product file
        for line in prop_lines(mp):
            k, val = kv(line)
            if k == key:
                prod = val
                if not ok(val):
                    bad.append("%s sets %s=%s" % (os.path.basename(mp), key, val))
    return prod, bad


def write_rule(recipe, files, a, flags, key=KEY, ok=is_one):
    """props.py write RECIPE ...: the block of the rows that hold for FLAGS (line, rows, text, textstrip)"""
    rp = files.get(os.path.basename(a[0]))
    if not rp:
        return None, ["props recipe %s is not staged" % os.path.basename(a[0])]
    block = []
    # the KEY=VALUE arguments of the props.py write step fill the recipe's {KEY} placeholders, as props.py expands
    # them (a recipe row may name its file through one: the HB line's {PROPF}); an unknown one stays as it is and
    # finds no staged file
    vals = dict(x.split("=", 1) for x in a[1:] if "=" in x)
    fill = lambda s: re.sub(r"\{([A-Za-z_][A-Za-z0-9_]*)\}", lambda m: vals.get(m.group(1), m.group(0)), s)
    for _, when, op, args in recipe.read_steps(rp):
        if not recipe.holds(when, flags):
            continue
        if op == "line" and args:
            block.append(fill(args[0]))
        elif op in ("rows", "text", "textstrip") and args:
            src = files.get(os.path.basename(fill(args[0])))
            if not src:
                return None, ["%s names %s, which is not staged" % (os.path.basename(rp), args[0])]
            drop = re.compile(args[1]) if op == "rows" and len(args) > 1 else None
            block += [l for l in prop_lines(src) if not (drop and drop.search(l))]
    prod, bad = None, []
    for line in block:
        k, val = kv(line)
        if k == key:
            prod = val
            if not ok(val):
                bad.append("%s (flags %s) writes %s=%s" % (os.path.basename(rp), ",".join(sorted(flags)), key, val))
    return prod, bad


def conf_rule(root, d, key=KEY, ok=is_one):
    """no prop step in the plan: the descriptor's props= files are its prop sources"""
    prod, bad = None, []
    for f in d.list("props"):
        p = os.path.join(root, f)
        if not os.path.isfile(p):
            bad.append("props= %s does not exist" % f)
            continue
        for line in prop_lines(p):
            k, val = kv(line)
            if k == key:
                if not ok(val):
                    bad.append("%s sets %s=%s" % (f, key, val))
                elif "product" in os.path.basename(f):
                    prod = val
    return prod, bad


def line_rule(steps, key, ok):
    """the plan's own line steps into the product build.prop (the RS30 recipe's persist.sys.usb.config=mtp)"""
    prod, bad = None, []
    for n, op, a in steps:
        if op == "line" and len(a) > 1 and a[0].endswith("/product/etc/build.prop"):
            k, val = kv(a[1])
            if k == key:
                prod = val
                if not ok(val):
                    bad.append("step %d line into the product build.prop sets %s=%s" % (n, key, val))
    return prod, bad


def prop_steps(steps):
    return [(op, a) for _, op, a in steps if op in ("run", "run_root") and a[:1] == ["props.py"] and a[1:2] in (["apply"], ["write"])]


def lumen_base(steps):
    return any(op in ("base_line", "base_prefix") and len(a) > 1 and LUMEN_BASE.search(a[1]) for _, op, a in steps)


def product_value(mods, root, d, files, v, steps, ps, key, ok):
    """(the product file's value of KEY by the plan or None, the problems of its sources, where it was read)"""
    build, props, recipe = mods
    prod, why, src = None, [], "props= files"
    if not ps:
        prod, why = conf_rule(root, d, key, ok)
    for op, a in ps:
        if a[1] == "apply":
            p, w = apply_rule(props, files, a[2:], key, ok)
        else:
            p, w = write_rule(recipe, files, a[2:], v.flags, key, ok)
        prod, why = (p if p is not None else prod), why + w
        src = "props.py %s %s" % (a[1], os.path.basename(a[2]))
    if key == KEY:   # rule 3 reads the prop sources only, as it always did
        return prod, why, src
    p, w = line_rule(steps, key, ok)
    if p is not None:
        prod, src = p, "a line step"
    return prod, why + w, src


def check_plan(mods, root, d, files, v, steps, others_write):
    bad = ["places a network adb file: %s" % h for h in placed_netadb(steps)]
    ps = prop_steps(steps)
    if not ps and others_write:
        return bad, "props written by another variant"
    notes = []
    for key, ok, required in RULES:
        prod, why, src = product_value(mods, root, d, files, v, steps, ps, key, ok)
        bad += why
        if not required:
            continue
        if prod is not None and ok(prod):
            notes.append("%s: product %s=%s" % (src, key, prod))
        elif prod is not None:
            # the plan's own prop edits set another value: the rule that read it reported it ("sets ro.adb.secure=V"),
            # which only a recorded exception excuses (open adb itself), never a Lumen base
            notes.append("%s: product %s=%s" % (src, key, prod))
        elif lumen_base(steps):
            notes.append("%s: product %s from the Lumen base" % (src, key))
        elif key == KEY:
            bad.append("the product build.prop does not say %s=1 (%s; the base is no Lumen image), so the stock vendor's "
                       "%s=0 wins" % (KEY, src, KEY))
            notes.append(src)
        else:
            bad.append("the product build.prop does not turn adb off with %s (%s; the base is no Lumen image), so the "
                       "base's %s=adb wins and the first boot starts adbd" % (key, src, key))
            notes.append(src)
    return bad, ", ".join(notes)


def main(argv):
    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default=os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "..")))
    ap.add_argument("--quiet", action="store_true")
    a = ap.parse_args(argv)
    root = os.path.abspath(a.root)
    mods = load(root)
    build, _, recipe = mods
    models = sorted(c for c in os.listdir(os.path.join(root, "devices"))
                    if recipe.layered.exists(os.path.join(root, "devices", c, "build.conf")))
    red, plans = [], 0
    exc, used = exceptions(root), set()
    for c in models:
        d = build.descriptor(root, c)
        files = staged_paths(build, root, d)
        rels = release_versions(d)
        live = recipe.layered.effective(os.path.join(root, "devices", c, "device.conf")).get("install_flow") == "live"
        if not rels and live and d.raw.get("ota_channel") == "none":
            if not a.quiet:
                print("ok   %s: Lumen OS Live test images only (install_flow live, ota_channel none)" % c)
            continue
        if not rels:
            conv = CONVERTERS.get(c)
            if conv and os.path.isfile(os.path.join(root, conv[0])) and conv[1] in open(os.path.join(root, conv[0]), encoding="utf-8").read():
                if not a.quiet:
                    print("ok   %s: releases converted by %s (%s)" % (c, conv[0], conv[1]))
                continue
            red.append("%s: no release version kind in %s (version=%s): its betas would be test images"
                       % (c, "devices/%s/build.conf" % c, d.raw["version"]))
            continue
        kinds = dict(d.kinds())
        for kind, ver in rels:
            ex = exc.get((c, ver))
            excused = ex is not None and ex[0] == kind and exact_pattern(kinds[kind], ver)
            if ex is not None and not excused:
                red.append("%s %s (%s): the exception of %s names kind %s, or that kind takes more than %s"
                           % (c, ver, kind, EXCEPTIONS, ex[0], ver))
            planned = []
            for name, args in build.variants(d):
                try:
                    v, steps = build.plan_variant(d, ver, args, root)
                except recipe.RecipeError:
                    continue   # refused: no such image of this version
                planned.append((name, v, with_includes(recipe, files, steps, v.flags)))
            if not planned:
                red.append("%s %s (%s): no variant resolves" % (c, ver, kind))
            elif not any(places_adb_net_rc(s) for _, _, s in planned):
                red.append("%s %s (%s): no variant places %s in /system/etc/init: the Network debugging switch would "
                           "forget the user's choice at every restart" % (c, ver, kind, ADB_NET_RC))
            writes = any(prop_steps(s) for _, _, s in planned)
            for name, v, steps in planned:
                plans += 1
                bad, note = check_plan(mods, root, d, files, v, steps, writes)
                opened = []
                if excused:
                    used.add((c, ver))
                    opened = [b for b in bad if OPEN_ADB.search(b)]
                    bad = [b for b in bad if not OPEN_ADB.search(b)]
                    if opened and not a.quiet:
                        print("ok   %s %s %s (%s): OPEN adb by the recorded exception (approved %s, %s): %s"
                              % (c, ver, name, kind, ex[3], ex[2], "; ".join(opened)))
                for b in bad:
                    red.append("%s %s %s: %s" % (c, ver, name, b))
                if not bad and not (excused and opened) and not a.quiet:
                    print("ok   %s %s %s (%s): no network adb file, %s" % (c, ver, name, kind, note))
    for key in sorted(set(exc) - used):
        red.append("%s %s: the row of %s matches no release plan of an exact kind (stale or mistyped)"
                   % (key[0], key[1], EXCEPTIONS))
    for r in red:
        print("FAIL " + r)
    print("adb_release_guard: %d models, %d release plans, %d failed" % (len(models), plans, len(red)))
    return 1 if red else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
