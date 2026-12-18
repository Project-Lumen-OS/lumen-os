#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Lumen OS image builder: one front door for every projector (tools/build/README.md).
  build.py check [CODENAME...]                  validate every build descriptor (nothing is built or sent)
  build.py plan CODENAME VERSION [OPTION...]    the resolved variant: tag, version code, build id, steps
  build.py files CODENAME [--no-built]          every input the device stages (--no-built: not its built= outputs)
  build.py run CODENAME VERSION [NAME]          Mac: stage the inputs on the build host, compose each variant there
  build.py compose VERSION [OPTION...]          build host: compose from the staged inputs next to this file
  build.py self CODENAME [VERSION] [OPTION...]  a self-build (build.conf steps.self): composed here, from this tree
  build.py manifest IMAGE|DIR OUTDIR            content of an image (as root): files.tsv + props.txt
  build.py diff OUTDIR_A OUTDIR_B               two manifests: every differing path and prop
  build.py stats-apps [CODENAME...]            the ro.lumen.stats.apps of every plan: the consent apps it installs
Descriptor: devices/<codename>/build.conf (recipe.py), its steps file (engine.py ops), and device.conf (registry).
"""
import functools
import os
import re
import subprocess
import sys

sys.dont_write_bytecode = True
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import recipe  # noqa: E402
from recipe import RecipeError  # noqa: E402

ENGINE_FILES = ("build.py", "recipe.py", "engine.py", "tree.py", "manifest.py", "erofs_tar.sh", "prebuilt.py",
                "framework.py", "gmsprops.py")
# staged for every device without a build.conf line: the one composer and the one prop writer (build-logic/image),
# the one first-start setting of every image (language, time zone)
# and its apply and check script; every variant must run "first_start.py check" on its image (check_device); the
# problem report log helper of every image (apps/core/lumen-report/image), every variant must place it (REPORT_HELPER);
# the fixes of tools/base_patch and their check, every variant must run "base_fixes.py check" on its image; the Google
# sign-in helper's rc, data file and pins (tools/build/gmsprops.py), every image places it and checks it (gmsprops_rule)
COMMON_FILES = ("devices/_image/first_start_prop.txt", "devices/_image/checks/first_start.py", "devices/_image/prebuilt.tsv",
                "devices/_image/kept_apks.tsv",
                "build-logic/image/compose.sh", "build-logic/image/props.py", "build-logic/image/verify.py",
                "tools/devices/layered.py", "apps/core/lumen-report/image/lumen_report.rc",
                "apps/core/lumen-report/image/lumen_report.sh", "devices/_image/checks/base_fixes.py",
                "tools/base_patch/patches.tsv", "devices/_image/gmsprops/lumen_gmsprops.rc",
                "devices/_image/gmsprops/gms_props.conf", "devices/_image/gmsprops/gmsprops_arm.sha256",
                "devices/_image/gmsprops/gmsprops_arm64.sha256", "platform/image/lumen_migrate.rc",
                "platform/image/lumen_migrate.sh", "platform/image/lumen_legacy_names.tsv",
                "platform/image/lumen_core_watch.rc", "platform/image/lumen_core_watch.sh",
                "platform/image/lumen_nodes.rc", "platform/image/lumen_nodes.sh", "platform/image/lumen_device_config.rc")
# built outputs every device stages, as its built= ones (a folder whole, each checked against its pins before staging):
# the two builds of the Google sign-in helper (sh lineage/gmsprops/build.sh build/gmsprops on a build host)
COMMON_BUILT = ("build/gmsprops",)
# ops that put the Google sign-in helper into the image: ABI [SYSDIR]
GMSPROPS_OPS = ("gmsprops", "tar_gmsprops")
# the one way out of it: build.conf gmsprops_off=<why this family's image goes without it> (gmsprops_off_problem)
GMSPROPS_OFF, GMSPROPS_OFF_WORDS = "gmsprops_off", 4
# where every image carries the report log helper (file -> path under system/), checked by has_report_helper
REPORT_HELPER = {"lumen_report.rc": "etc/init/lumen_report.rc", "lumen_report.sh": "etc/lumen/lumen_report.sh"}
# where every image carries the move of a unit's saved state from the names of images before the round 2 rename
# (platform/image/lumen_migrate.rc, tools/rename/README.md "Compatibility"): the rc, its script and the one table of
# old names (kt rename compat --write); without them an update loses the user's settings under the old names
MIGRATE = {"lumen_migrate.rc": "etc/init/lumen_migrate.rc", "lumen_migrate.sh": "etc/lumen/lumen_migrate.sh",
           "lumen_legacy_names.tsv": "etc/lumen/legacy_names.tsv"}
# where every image carries the Lumen Core watchdog (platform/image/lumen_core_watch.rc, 2026-12-13: Core updates
# through the Store with an automatic rollback): without it the Store offers no Core update on that image
# and the generic root verbs of later Core updates (platform/image/lumen_nodes.rc: kernel nodes and Lumen properties the
# Core APK declares)
CORE_WATCH = {"lumen_core_watch.rc": "etc/init/lumen_core_watch.rc", "lumen_core_watch.sh": "etc/lumen/lumen_core_watch.sh",
              "lumen_nodes.rc": "etc/init/lumen_nodes.rc", "lumen_nodes.sh": "etc/lumen/lumen_nodes.sh"}
# where every image carries the DeviceConfig values of every image (platform/image/lumen_device_config.rc): without it
# the HDMI-CEC service of that image starts absolute volume over HDMI-CEC with a soundbar (2026-12-15: none)
DEVICE_CONFIG = {"lumen_device_config.rc": "etc/init/lumen_device_config.rc"}
KEY_NAMES = (".pk8", ".pem", ".jks", ".key", ".p12")
# ops that put a prebuilt app (devices/_image/prebuilt.tsv) into the image: NAME ABI DEST
PREBUILT_OPS = ("prebuilt", "tar_prebuilt")
# ops that put the base's services.jar fix (tools/build/framework.py, build.conf framework=BASE) into the image: BASE ...
FRAMEWORK_OPS = ("framework", "tar_framework")
# op -> positions of arguments that are staged input files ("*" = every argument)
INPUT_ARGS = {"need": "*", "sha": [0], "sums": [0], "line": [0], "noline": [0], "sh_n": [0], "dsu_rc": [0],
              "file_type": [0], "run": [0], "run_root": [0], "install": [1], "place": [0], "append": [0],
              "base_signed": [0], "keep_rules": [0], "remove": [0], "listed": [0], "tar_add": [1], "tar_sub": [1],
              "tar_same": [2], "same": [1], "out_eq": [1], "gone": [0]}


def repo_root():
    return os.path.dirname(os.path.dirname(HERE))


def registry(root):
    sys.path.insert(0, os.path.join(root, "tools", "devices"))
    import devices
    return devices


def descriptor(root, codename):
    p = os.path.join(root, "devices", codename, "build.conf")
    if not recipe.layered.exists(p):
        raise RecipeError("%s has no build.conf" % codename)
    d = recipe.Descriptor(p, codename)
    if d.raw.get("codename", codename) != codename:
        raise RecipeError("%s: codename=%s" % (p, d.raw.get("codename")))
    return d


def stage_files(root, d):
    """Repo paths staged flat into <remote_dir>/in, in this order (later ones never share a name)."""
    files = [os.path.join("tools", "build", f) for f in ENGINE_FILES] + list(COMMON_FILES)
    files += [os.path.relpath(p, root) for p in recipe.layered.sources(d.path)]
    files += [d.raw["steps"]] + ([d.raw["base_pin"]] if d.raw["base_pin"] != "none" else [])
    # vendor_props: the vendor's prop rows every image of that vendor takes (vendors/<vendor>/<vendor>.toml [build]);
    # update_files: the files of the update client and the install for good, staged like overlays (a family file names
    # them once, a model of the recipe without updates sets the key empty instead of restating the overlays)
    for k in ("props", "vendor_props", "overlays", "update_files", "blobs", "tools"):
        files += d.list(k)
    files += sorted({r["notice"] for r in prebuilt_rows(root, d)})
    return files


def prebuilt_rows(root, d, abi=None):
    """The rows of the device's prebuilt= apps (devices/_image/prebuilt.tsv), every ABI or only ABI."""
    import prebuilt
    names = d.list("prebuilt")
    if not names:
        return []
    try:
        rows = prebuilt.load(prebuilt.table_path(root))
    except prebuilt.PrebuiltError as e:
        raise RecipeError(str(e))
    for n in names:
        if not any(r["name"] == n for r in rows):
            raise RecipeError("prebuilt %s is not a row of devices/_image/prebuilt.tsv" % n)
    return [r for r in rows if r["name"] in names and (abi is None or r["abi"] == abi)]


def framework_files(root, d):
    """framework.tsv and build/base_patch/services/<base>/... of the device's framework=, each checked against its pin."""
    import framework
    try:
        return framework.staged(root, d.raw["framework"])
    except framework.FrameworkError as e:
        raise RecipeError(str(e))


def source_base_sets(root, d):
    """The patch sets of the [base] table the base pin names in its `source TABLE KEY` line (kt base-origin: a folder of
    lineage/bases or a model folder such as devices/g0155), else of the pin's own folder (lineage/bases/<table>/
    base.sha256); [] when the pin is no base this tree builds."""
    pin = d.raw.get("base_pin", "")
    table = os.path.dirname(pin)
    if pin and os.path.isfile(os.path.join(root, pin)):
        with open(os.path.join(root, pin)) as f:
            for line in f:
                w = line.split()
                if len(w) == 3 and w[0] == "source":
                    table = w[1]
                    break
    conf = os.path.join(root, table, "base.conf")
    if not pin or not recipe.layered.exists(conf):
        return []
    return str(recipe.layered.typed(conf).get("patches", "")).split()


def prebuilt_apks(root, d, abi):
    """build/prebuilt/<file> of the device's prebuilt apps for its ABI, each checked against its pin."""
    import prebuilt
    out = []
    for r in prebuilt_rows(root, d, abi):
        p = os.path.join(root, "build", "prebuilt", r["file"])
        why = prebuilt.check_file(r, p)
        if why:
            raise RecipeError(why)
        out.append(p)
    return out


def built_inputs(root, d):
    """The device's built= inputs (Mac build outputs: signed APKs, the Wi-Fi capex) and the ones of every device
    (COMMON_BUILT), staged flat into in/ next to the repository files, as (repo path, present). A folder with anything
    key-like stops it."""
    out = []
    for b in d.list("built") + list(COMMON_BUILT):
        p = os.path.join(root, b)
        if os.path.isdir(p):
            bad = key_like(p)
            if bad:
                raise RecipeError("something like a key file is in %s (%s): nothing sent" % (b, bad))
        out.append((b, os.path.exists(p)))
    return out


def missing_built(b):
    print("build: built input %s is not in the tree (build it on the Mac first)" % b, file=sys.stderr)


def present_built(root, d):
    """The built= inputs to stage: the present ones, each missing one named."""
    out = []
    for b, there in built_inputs(root, d):
        if there:
            out.append(os.path.join(root, b))
        else:
            missing_built(b)
    return out


def variants(d):
    out = []
    for v in d.list("variants"):
        name, _, args = v.partition(":")
        out.append((name, [a for a in args.split(",") if a]))
    return out


def steps_path(root, d):
    return os.path.join(root, d.raw["steps"]) if root else os.path.join(os.path.dirname(d.path), os.path.basename(d.raw["steps"]))


RUNTIME = ("base_sha256", "uuid", "size", "sha256")

# Flags no plan of any model may hold together. The planner refuses such a plan wherever one is resolved (resolve():
# plan_variant, and so plan, run and check; files over every plan of the device; compose on the build host; self) and build.py check reports every
# descriptor that has one for some version kind and option set (flag_conflicts()). A Lumen OS Live only plan
# (liveonly: it starts from stock and goes back to it) has no OTA client (ota) and no install for good (install).
EXCLUSIVE_FLAGS = (("liveonly", "ota"), ("liveonly", "install"))


class FlagConflict(RecipeError):
    """A resolved plan holds a pair of EXCLUSIVE_FLAGS."""


def exclusive_flags(d, v):
    """FlagConflict when the plan V of descriptor D holds a pair of EXCLUSIVE_FLAGS."""
    hit = ["%s with %s" % p for p in EXCLUSIVE_FLAGS if set(p) <= set(v.flags)]
    if hit:
        raise FlagConflict("%s %s: flag %s in one plan (flags %s): a Lumen OS Live only plan has no OTA client and no "
                           "install for good (build.py EXCLUSIVE_FLAGS)" % (d.codename, v.v, "; ".join(hit),
                                                                            ",".join(sorted(v.flags))))
    return v


def resolve(d, version, args, **kw):
    """d.resolve() and the planner's own refusals (exclusive_flags)."""
    return exclusive_flags(d, d.resolve(version, args, **kw))


def flag_conflicts(d):
    """The FlagConflict text of every plan of D that holds a pair of EXCLUSIVE_FLAGS: every sample version (one per
    kind) with every set of its options (a value option takes the value x); plans refused for another reason are
    not plans."""
    import itertools
    opts = sorted(d.options())
    out = []
    for s in d.raw.get("samples", "").split():
        for n in range(len(opts) + 1):
            for combo in itertools.combinations(opts, n):
                args = [o + "x" if o.endswith("=") else o for o in combo]
                try:
                    resolve(d, s, args, env={"LUMEN_UTCMIN": "UTCMIN"}, home="~", out="~/" + d.raw.get("remote_dir", "x"))
                except FlagConflict as e:
                    out.append("%s%s" % (e, (" (options: %s)" % " ".join(args)) if args else ""))
                except RecipeError:
                    continue
    return out


def plan_variant(d, version, args, root=None, stats=True):
    """(variant, planned steps) of one variant of the descriptor at VERSION. {stats_apps} is the image's consent app
    list (stats_apps_of: the consent apps the plan installs); stats=False leaves the placeholder <stats_apps>."""
    v = resolve(d, version, args, env={"LUMEN_UTCMIN": "UTCMIN"}, home="~", out="~/" + d.raw["remote_dir"])
    steps = v.steps(steps_path(root, d))
    for k in RUNTIME + tuple(a[0] for n, op, a in steps if op == "set"):
        v.vals.setdefault(k, "<%s>" % k)
    v.vals[STATS_VAR] = "<%s>" % STATS_VAR
    planned = [(n, op, [v.expand(a) for a in args_]) for n, op, args_ in steps]
    if stats:
        v.vals[STATS_VAR] = stats_apps_of(root or repo_root(), d, version, args, v, planned)
        planned = [(n, op, [v.expand(a) for a in args_]) for n, op, args_ in steps]
    return v, planned


# ---- check
def words(x):
    return x if isinstance(x, list) else x.split()


# A recipe never removes the base's dexpreopt files (system/framework/oat: boot and system server class path). On empty
# data the first start then compiles the jar on the projector, odsign holds odsign.key.done (init's post-fs-data) until
# dex2oat ends, early-boot (the vendor's pwm-mt5896.ko) comes after the vendor PWM wait and the Z9X restarts itself at
# ~20 s; on a slot not yet marked successful the userdata checkpoint drops that work, so every retry starts over
#. Ship rebuilt files instead (tools/base_patch/wifi_dexpreopt.sh).
DEXPREOPT_DIR = re.compile(r"(^|/)framework/oat(/|$)")


def removes_dexpreopt(rows):
    """[(line, op, path)] of the recipe rows (recipe.read_steps) that remove a base dexpreopt file or folder"""
    return [(n, op, x) for n, _, op, a in rows if op in ("rm", "tar_rm") for x in a[:1] if DEXPREOPT_DIR.search(x)]


def check_device(root, codename, dev, errs):
    def err(m):
        errs.append("devices/%s/build.conf: %s" % (codename, m))
    try:
        d = descriptor(root, codename)
    except RecipeError as e:
        errs.append(str(e))
        return 0
    import engine
    files = stage_files(root, d)
    names = {}
    for f in files:
        if not os.path.isfile(os.path.join(root, f)):
            err("%s does not exist" % f)
        b = os.path.basename(f)
        if b in names and names[b] != f:
            err("%s and %s share the file name %s (staged flat)" % (names[b], f, b))
        names.setdefault(b, f)
    if d.raw["fs"] != dev["image_fs"]:
        err("fs=%s, but device.conf says image_fs=%s" % (d.raw["fs"], dev["image_fs"]))
    if d.raw["keys"] != os.path.basename(dev["keys_dir"].rstrip("/")) and d.raw["keys"] != dev["keys_dir"]:
        err("keys=%s is not device.conf keys_dir %s" % (d.raw["keys"], dev["keys_dir"]))
    if not d.list("model") or set(d.list("model")) - set(words(dev["models"])):
        err("model=%s is not one of device.conf models %s" % (d.raw["model"], " ".join(words(dev["models"]))))
    kind, _, _ = d.raw["base"].partition(" ")
    if kind not in recipe.BASE_KINDS:
        err("base kind %s is not one of %s" % (kind, " ".join(recipe.BASE_KINDS)))
    if d.raw["pack"].split()[0] not in recipe.PACKS:
        err("pack %s is not one of %s" % (d.raw["pack"].split()[0], " ".join(recipe.PACKS)))
    sys.path.insert(0, os.path.join(root, "tools", "devices"))
    import assemble_app
    own = assemble_app.recipes(root, codename)   # devices/<c>/app/*.layers, then its family folders' recipes
    for a in d.list("apps"):
        src = assemble_app.app_dir(root, a)   # apps/<a>, or its row of apps/app_dirs.tsv
        if a not in own and not any(os.path.exists(os.path.join(root, p)) for p in (src, "devices/g0082/pins/%s.apk" % a)):
            err("app %s is neither %s, a recipe of devices/%s/app (or its family's) nor a pin of devices/g0082/pins"
                % (a, src, codename))
    sd = d.raw.get("stage_dir", "")
    if sd and (sd.startswith("/") or ".." in sd.split("/") or not re.match(r"^[A-Za-z0-9._/-]+$", sd)):
        err("stage_dir %r must be a plain relative path" % sd)
    known = ({k for k, _ in d.kinds()} | set(d.options().values()) | {r.partition(":")[0] for r in d.list("derive")}
             | set(d.list("flags_off")))
    rows = recipe.read_steps(os.path.join(root, d.raw["steps"])) if os.path.isfile(os.path.join(root, d.raw["steps"])) else []
    for n, op, x in removes_dexpreopt(rows):
        err("%s:%d: %s %s removes a base dexpreopt file: the first start would compile it before early-boot "
            "(the Z9X PWM watchdog); ship a rebuilt odex/vdex (tools/base_patch/wifi_dexpreopt.sh)" % (d.raw["steps"], n, op, x))
    for n, when, op, args in rows:
        if not hasattr(engine.Engine, "op_" + op):
            err("%s:%d: unknown op %s" % (d.raw["steps"], n, op))
        for f in recipe.expr_flags(when):
            if f not in known:
                err("%s:%d: unknown flag %s" % (d.raw["steps"], n, f))
    for k in d.raw:
        if "." in k and not k.startswith("var."):
            for f in recipe.expr_flags(k.split(".", 1)[1]):
                if f not in known:
                    err("%s: unknown flag %s" % (k, f))
    for e in flag_conflicts(d):
        err(e)
    check_self(root, d, err)
    channels = set(words(dev["channel"])) | {"none"}
    staged = set(names) | set(d.list("host_inputs")) | {os.path.basename(b) for b in d.list("built") + list(COMMON_BUILT)}
    try:
        pre = prebuilt_rows(root, d, dev["abi"])
    except RecipeError as e:
        err(str(e))
        pre = []
    staged |= {r["file"] for r in pre}
    for n in d.list("prebuilt"):
        if not any(r["name"] == n for r in pre):
            err("prebuilt %s has no row for abi %s in devices/_image/prebuilt.tsv" % (n, dev["abi"]))
        if not any(op in PREBUILT_OPS and a[:1] == [n] for _, _, op, a in rows):
            err("prebuilt %s: no prebuilt or tar_prebuilt step installs it" % n)
    # every image carries its base's services.jar fix: one swap step of tools/build/framework.py with the same base, or
    # none when the base is a build of this tree whose [base] table has the patch set hdmi (lineage/bases/<table>, the
    # folder of base_pin=)
    fw = d.raw.get("framework")
    if not fw:
        if "hdmi" not in source_base_sets(root, d):
            err("no framework= (the base's services.jar fix, tools/base_patch/framework.tsv) and the base is no build of "
                "this tree with the patch set hdmi")
    else:
        import framework
        try:
            framework.rows(os.path.join(root, "tools", "base_patch", framework.TABLE), fw)
        except framework.FrameworkError as e:
            err(str(e))
        if not any(op in FRAMEWORK_OPS and a[:1] == [fw] for _, _, op, a in rows):
            err("framework %s: no framework or tar_framework step puts it into the image" % fw)
    for n, _, op, a in rows:
        if op in FRAMEWORK_OPS and a[:1] != [fw]:
            err("%s:%d: %s %s, but build.conf says framework=%s" % (d.raw["steps"], n, op, a[0], fw))
    for n, _, op, a in rows:
        if op in PREBUILT_OPS and (a[0] not in d.list("prebuilt") or a[1] != dev["abi"]):
            err("%s:%d: %s %s %s, but build.conf says prebuilt=%s and device.conf abi=%s" % (
                d.raw["steps"], n, op, a[0], a[1], " ".join(d.list("prebuilt")), dev["abi"]))
        if (op in GMSPROPS_OPS or op in ("run", "run_root") and a[:2] == ["gmsprops.py", "check"]) \
                and (a[3:4] if op in ("run", "run_root") else a[:1]) != [dev["abi"]]:
            err("%s:%d: %s %s, but device.conf says abi=%s" % (d.raw["steps"], n, op, " ".join(a), dev["abi"]))
    samples = d.raw.get("samples", "").split()
    if not samples:
        err("no samples= (one version per kind, for this check)")
    built = 0
    helper = []                     # the newest sample's plans: does one of them (stage or full build) place the helper
    migrate = []                    # ... and the saved state move of the round 2 rename (MIGRATE)
    watch = []                      # ... and the Lumen Core watchdog (CORE_WATCH)
    dconf = []                      # ... and the DeviceConfig values of every image (DEVICE_CONFIG)
    gms = []                        # ... and the Google sign-in helper, with its image check
    for name, args in variants(d):
        ok = 0
        for s in samples:
            try:
                v, steps = plan_variant(d, s, args, root)
            except RecipeError as e:
                if "is not defined" in str(e):    # a FlagConflict plan is one of flag_conflicts(), reported above
                    err("variant %s, version %s: %s" % (name, s, e))
                continue
            ok += 1
            if v.vals["ota_channel"] not in channels:
                err("variant %s: ota channel %s is not in device.conf channel" % (name, v.vals["ota_channel"]))
            if not has_first_start_check(steps):
                err("variant %s, %s: no first_start.py check step (every image proves the one first-start setting, "
                    "devices/_image/first_start_prop.txt, tools/build/README.md)" % (name, s))
            if not has_base_fixes_check(steps):
                err("variant %s, %s: no base_fixes.py check step (every image proves its base APKs carry every fix of "
                    "tools/base_patch/patches.tsv, tools/build/README.md)" % (name, s))
            if not has_privapp_check(steps):
                err("variant %s, %s: no check_privapp.py step (every image proves each priv-app's privileged permissions "
                    "are allow-listed: a vendor with ro.control_privapp_permissions=enforce stops the boot otherwise, "
                    "tools/build/check_privapp.py)" % (name, s))
            for p in rc_path_problems(root, names, v, steps):
                err("variant %s, %s: %s" % (name, s, p))
            try:
                lack = gapps_reader_missing(plan_steps(root, names, v, steps))
            except RecipeError:
                lack = []
            if lack:
                err("variant %s, %s: the install for good without the Google services add-on reader (no %s): the "
                    "install from Lumen OS Live offers Google services only on an image that carries it "
                    "(release/ota/image/gapps_addon.tsv)" % (name, s, " ".join(lack)))
            if any(op in GMSPROPS_OPS for _, op, _ in steps) and gmsprops_rule(steps, dev["abi"]):
                err("variant %s, %s: the Google sign-in helper: %s" % (name, s, gmsprops_rule(steps, dev["abi"])))
            for p in stats_apps_problems(root, d, v, steps, packs_only(d, args)):
                err("variant %s, %s: the statistics app list ro.lumen.stats.apps: %s" % (name, s, p))
            if s == samples[-1]:
                helper.append(has_report_helper(steps))
                migrate.append(has_report_helper(steps, MIGRATE))
                watch.append(has_report_helper(steps, CORE_WATCH))
                dconf.append(has_report_helper(steps, DEVICE_CONFIG))
                gms.append(gmsprops_rule(steps, dev["abi"]) is None)
            for n, op, a in steps:
                pos = INPUT_ARGS.get(op, [])
                for i, x in enumerate(a):
                    if (pos == "*" or i in pos) and x != "-" and not x.startswith(("/", "~", "<")):
                        top = x.split("/")[0]
                        if x not in staged and top not in staged and top != os.path.basename(sd or "-") and "*" not in x:
                            err("variant %s, %s: step %d %s names %s, which is not staged" % (name, s, n, op, x))
        if not ok:
            err("variant %s resolves for none of the samples %s" % (name, " ".join(samples)))
        built += ok
    if migrate and not any(migrate):
        err("%s: no variant places the saved state move of the round 2 rename (%s, tools/rename/README.md)"
            % (samples[-1], ", ".join(sorted(MIGRATE.values()))))
    if watch and not any(watch):
        err("%s: no variant places the Lumen Core watchdog and node helper (%s, docs/architecture/LUMEN_STORE.md)"
            % (samples[-1], ", ".join(sorted(CORE_WATCH.values()))))
    if dconf and not any(dconf):
        err("%s: no variant places the DeviceConfig values of every image (%s: no absolute volume over HDMI-CEC)"
            % (samples[-1], ", ".join(sorted(DEVICE_CONFIG.values()))))
    if helper and not any(helper):
        err("%s: no variant places the problem report log helper (%s, apps/core/lumen-report/README.md)"
            % (samples[-1], ", ".join(sorted(REPORT_HELPER.values()))))
    off = gmsprops_off_problem(d.raw.get(GMSPROPS_OFF, ""), any(gms))
    if off:
        err(off)
    elif gms and not any(gms) and not d.raw.get(GMSPROPS_OFF):
        err("%s: no variant places the Google sign-in helper of abi %s and checks it on its image (one gmsprops or "
            "tar_gmsprops step, then gmsprops.py check where the last first_start.py check looks: tools/build/gmsprops.py)"
            % (samples[-1], dev["abi"]))
    return built


def cmd_check(argv):
    root = repo_root()
    devices = registry(root)
    all_ = devices.load(root)
    names = argv or sorted(c for c in all_ if recipe.layered.exists(os.path.join(root, "devices", c, "build.conf")))
    errs, total = [], 0
    for c in names:
        if c not in all_:
            errs.append("%s is not a supported device" % c)
            continue
        total += check_device(root, c, all_[c], errs)
    for c in sorted(all_):
        has = recipe.layered.exists(os.path.join(root, "devices", c, "build.conf"))
        if not has and all_[c].get("image") != "none":
            errs.append("%s has no devices/%s/build.conf" % (c, c))
        elif has and all_[c].get("image") == "none":
            errs.append("%s: image=none but devices/%s/build.conf exists" % (c, c))
    errs += first_start_lint(root)
    errs += glyph_lint(root)
    for e in errs:
        print("ERROR " + e)
    print("build.py check: %d descriptors, %d variant plans, %d errors" % (len(names), total, len(errs)))
    return 1 if errs else 0


def has_first_start_check(steps):
    """A variant's planned steps run first_start.py check (on the tree, the mounted image or the tar)."""
    return any(op in ("run", "run_root") and a[:2] == ["first_start.py", "check"] for _, op, a in steps)


def has_base_fixes_check(steps):
    """A variant's planned steps run base_fixes.py check (on the tree, the mounted image or the tar)."""
    return any(op in ("run", "run_root") and a[:2] == ["base_fixes.py", "check"] for _, op, a in steps)


# ---- the image's statistics consent app list (ro.lumen.stats.apps, read by apps/core/lumen-privacy StatisticsConsent)
# Never written by hand: stats_apps_of derives it from the apps a plan installs whose recipe takes a module that says
# consent=statistics in its module.conf (tools/devices/assemble_app.py consent_package: lumen-stats, lumen-report), and
# every recipe writes that value one way: the one edit file apps/core/lumen-privacy/image/stats_apps_prop.txt
# (+ro.lumen.stats.apps=@STATSAPPS@ with props.py apply/check STATSAPPS={stats_apps}), a props.tsv recipe's one line
# ro.lumen.stats.apps={stats_apps} (props.py write stats_apps={stats_apps}) or the self-build's product tail. build.py
# run hands the value to the compose as LUMEN_STATS_APPS (the build host has no tree to derive it from).
STATS_APPS = "stats_apps_prop.txt"
STATS_KEY = "ro.lumen.stats.apps"
STATS_VAR = "stats_apps"
STATS_WORD = "STATSAPPS"
STATS_ENV = "LUMEN_STATS_APPS"
STATS_ROW = "+%s=@%s@" % (STATS_KEY, STATS_WORD)
STATS_LINE = "%s={%s}" % (STATS_KEY, STATS_VAR)
PACKAGE_ID = re.compile(r"^[A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z][A-Za-z0-9_]*)+$")
APK_PATH = re.compile(r"(?:^|/)(?:priv-)?app/([^/]+)/\1\.apk$")
PROP_SOURCES = (".txt", ".tsv", ".prop")


def key_rows(path):
    """The lines of the file at PATH (comments and blank lines aside, stripped) that name ro.lumen.stats.apps."""
    with open(path, encoding="utf-8", errors="replace") as f:
        return [s for s in (ln.strip() for ln in f) if s and not s.startswith("#") and STATS_KEY in s]


@functools.lru_cache(maxsize=None)
def consent_package(root, codename, app):
    """The package of the device's APK APP when it takes part in the statistics consent, else None."""
    sys.path.insert(0, os.path.join(root, "tools", "devices"))
    import assemble_app
    try:
        return assemble_app.consent_package(root, codename, app)
    except assemble_app.RecipeError as e:
        raise RecipeError(str(e))


def consent_apps(root, codename, apks):
    """The sorted packages of the consent apps among the APK names APKS."""
    return sorted({p for p in (consent_package(root, codename, a) for a in apks) if p})


def installed_apks(root, d, v, steps):
    """The APK names the planned STEPS (includes expanded) put at /system/app/N/N.apk or /system/priv-app/N/N.apk."""
    names = {os.path.basename(f): f for f in stage_files(root, d)}
    try:
        sysv = v.expand("{sys}")
    except RecipeError:
        sysv = "/-"
    made = plan_made(sysv, plan_steps(root, names, v, steps))
    return sorted({m.group(1) for m in map(APK_PATH.search, made) if m})


def stats_apps_of(root, d, version, args, v, steps):
    """The image's ro.lumen.stats.apps (sorted, comma separated): the packages of the consent apps the planned STEPS
    install. A variant that only packs the tree of its stage variant (--image-only) takes the stage variant's."""
    if packs_only(d, args):
        opts = d.options()
        stage = [a for a in args if opts.get(a) != "image"] + [o for o, x in opts.items() if x == "stage" and o not in args]
        v, steps = plan_variant(d, version, stage, root, stats=False)
    return ",".join(consent_apps(root, d.codename, installed_apks(root, d, v, steps)))


def stats_list_diff(what, got, want):
    """Why the words GOT (the values of one step's list word) are not exactly the derived list WANT."""
    if len(got) != 1:
        return ["%s: %d list words, want one (the plan's {%s})" % (what, len(got), STATS_VAR)]
    have, listed = {x for x in want.split(",") if x}, {x for x in got[0].split(",") if x}
    out = ["%s lists %s, which the plan does not install (its consent apps: %s)" % (what, p, want or "none")
           for p in sorted(listed - have)]
    out += ["%s does not list %s, a consent app the plan installs" % (what, p) for p in sorted(have - listed)]
    if not out and got[0] != want:
        out.append("%s%s is not the list %s (sorted, each once)" % (what, got[0], want))
    return out


def stats_apps_problems(root, d, v, steps, packs=False):
    """Why the variant's image would not carry exactly its consent app list: the plan's {stats_apps} (stats_apps_of)
    is a list of package ids; the descriptor's props stage the one list file, whose only row of the key is
    +ro.lumen.stats.apps=@STATSAPPS@; no other prop source of the descriptor names the key (a second row would
    override the list); every props.py apply and check takes the list file as a MORE= file and one STATSAPPS= word that
    is exactly the list (each listed package installed by the plan, each installed consent app listed); a props.py
    write recipe that names the key has exactly the one line ro.lumen.stats.apps={stats_apps} and its step one
    stats_apps= word, again exactly the list; no other step names the key; and at least one step writes it (PACKS: the
    variant only packs the tree of its stage variant, --image-only, whose own plan writes it)."""
    want = v.vals.get(STATS_VAR, "")
    out = ["the plan's list %r holds %r, no package id" % (want, x) for x in want.split(",") if want and not PACKAGE_ID.match(x)]
    own = [p for p in d.list("props") if os.path.basename(p) == STATS_APPS]
    if len(own) != 1:
        return out + ["the descriptor's props stage %d files named %s, not exactly the one list file" % (len(own), STATS_APPS)]
    rows = key_rows(os.path.join(root, own[0]))
    if rows != [STATS_ROW]:
        out.append("%s: its rows of %s are %s, not exactly the one %s (a second row overrides the list)" % (
            own[0], STATS_KEY, rows, STATS_ROW))
    names = {os.path.basename(f): f for f in stage_files(root, d)}
    writers, recipes = 0, set()
    for n, op, a in plan_steps(root, names, v, steps):
        props = op in ("run", "run_root") and a[:1] == ["props.py"] and len(a) > 1
        if props and a[1] in ("apply", "check"):
            more = [m for x in a if x.startswith("MORE=") for m in x[len("MORE="):].split(",")]
            if not any(os.path.basename(m) == STATS_APPS for m in more):
                out.append("step %d: props.py %s without MORE=...%s" % (n, a[1], STATS_APPS))
                continue
            got = [x[len(STATS_WORD) + 1:] for x in a if x.startswith(STATS_WORD + "=")]
            out += stats_list_diff("step %d: props.py %s %s=" % (n, a[1], STATS_WORD), got, want)
            writers += a[1] == "apply"
        elif props and a[1] == "write" and len(a) > 2:
            src = names.get(os.path.basename(a[2]))
            rows = key_rows(os.path.join(root, src)) if src else []
            got = [x[len(STATS_VAR) + 1:] for x in a[3:] if x.startswith(STATS_VAR + "=")]
            if not rows and not got:
                continue
            recipes.add(src)
            if rows != ["*\tline\t" + STATS_LINE]:
                out.append("step %d: the props recipe %s names %s in %s, not exactly the one row *<TAB>line<TAB>%s" % (
                    n, src, STATS_KEY, rows, STATS_LINE))
            out += stats_list_diff("step %d: props.py write %s=" % (n, STATS_VAR), got, want)
            writers += 1
        elif any(STATS_KEY in x for x in a):
            out.append("step %d: %s names %s outside the one list (props.py apply %s=, a props.tsv line)" % (
                n, op, STATS_KEY, STATS_WORD))
    for f in d.list("props") + d.list("vendor_props") + d.list("update_files"):
        if f in own or f in recipes or not f.endswith(PROP_SOURCES) or not os.path.isfile(os.path.join(root, f)):
            continue
        if key_rows(os.path.join(root, f)):
            out.append("%s names %s: only %s sets it (a second row would override the list)" % (f, STATS_KEY, own[0]))
    if not writers and not packs:
        out.append("no step writes %s into the image (a props.py apply with MORE=...%s %s={%s}, or a props.py write "
                   "recipe with its line)" % (STATS_KEY, STATS_APPS, STATS_WORD, STATS_VAR))
    return out


def packs_only(d, args):
    """True when a variant's options make it pack the tree of its stage variant only (option value image,
    --image-only): it edits no build.prop itself."""
    return any(d.options().get(a) == "image" for a in args)


def self_stats_apps_of(root, d):
    """The self-build's ro.lumen.stats.apps: the consent apps of the APK set it installs (tools/lumen/lumen_checks.py
    APKS, every one with an install folder: lumen_checks.py apks refuses an APPS folder without one of them and the
    plan rows install each)."""
    sys.path.insert(0, os.path.join(root, "tools", "lumen"))
    import lumen_checks
    return ",".join(consent_apps(root, d.codename, [a[0] for a in lumen_checks.APKS if a[2]]))


SELF_PRODUCT = "system/product/etc/build.prop"


def self_stats_apps_problems(root, rows):
    """Why the self-build's steps (rows of (n, when, op, args)) would not write the list into the product build.prop:
    one join takes text:ro.lumen.stats.apps={stats_apps} (the product tail), a tar_resub of the product build.prop takes
    that tail (@file(TAIL)), a spec T row on the product build.prop checks the line, no other row names the key and no
    file of the tail names it (a second row would override the list)."""
    joins = [(n, a) for n, _, op, a in rows if op == "join" and "text:" + STATS_LINE in a]
    if len(joins) != 1:
        return ["%d join rows take text:%s (the product tail), want one" % (len(joins), STATS_LINE)]
    jn, ja = joins[0]
    out = []
    if not any(op == "tar_resub" and a[:1] == [SELF_PRODUCT] and len(a) > 2 and "@file(%s)" % ja[0] in a[2]
               for _, _, op, a in rows):
        out.append("no tar_resub of %s takes @file(%s): the product tail with the list never reaches the image" % (
            SELF_PRODUCT, ja[0]))
    spec = ["T", SELF_PRODUCT, STATS_LINE]
    if not any(op == "spec" and a == spec for _, _, op, a in rows):
        out.append("no spec %s row (the member check of the list)" % " ".join(spec))
    for n, _, op, a in rows:
        if n != jn and not (op == "spec" and a == spec) and any(STATS_KEY in x for x in a):
            out.append("%d: %s names %s outside the product tail's one text part" % (n, op, STATS_KEY))
    for x in ja[1:]:
        if not x.startswith("text:") and "{" not in x and os.path.isfile(os.path.join(root, x)) and key_rows(
                os.path.join(root, x)):
            out.append("%s, a part of the product tail, names %s (a second row would override the list)" % (x, STATS_KEY))
    return out


def has_privapp_check(steps):
    """A variant's planned steps run check_privapp.py's check (on the tree, the mounted image or the tar; gen alone is
    no check): every privileged permission a priv-app requests has its allow-list entry."""
    return any(op in ("run", "run_root") and a[:1] == ["check_privapp.py"] and a[1:2] != ["gen"] for _, op, a in steps)


def gmsprops_rule(steps, abi):
    """None when the planned STEPS put the Google sign-in helper of userspace ABI into the image with one gmsprops or
    tar_gmsprops step and run gmsprops.py check of ABI after it where the plan's last first_start.py check looks (the
    mounted image, the tar, the tree a packer labels); else why not."""
    def target(a, n):
        return [x for x in a[n:] if not x.startswith(">")]
    ops = [(i, op, a) for i, (_, op, a) in enumerate(steps) if op in GMSPROPS_OPS]
    if len(ops) != 1:
        return "%d gmsprops steps, want one" % len(ops)
    i, op, a = ops[0]
    if a[:1] != [abi]:
        return "%s %s, but device.conf says abi=%s" % (op, " ".join(a), abi)
    runs = [(j, a_) for j, (_, o, a_) in enumerate(steps) if o in ("run", "run_root")]
    fs = [target(a_, 3) for _, a_ in runs if a_[:2] == ["first_start.py", "check"]]
    chk = [(j, a_) for j, a_ in runs if a_[:2] == ["gmsprops.py", "check"]]
    if any(a_[3:4] != [abi] for _, a_ in chk):
        return "a gmsprops.py check of another abi than %s" % abi
    if not fs or not any(j > i and target(a_, 4) == fs[-1] for j, a_ in chk):
        return "no gmsprops.py check after the step on %s (the last first_start.py check's target)" % (
            " ".join(fs[-1]) if fs else "the image")
    return None


def gmsprops_off_problem(reason, places):
    """Why a descriptor's opt-out of the Google sign-in helper (build.conf gmsprops_off=REASON) is wrong, else None.
    Every image places the helper; a family leaves it out only with a written reason of a few words, and never while
    one of its variants still places it."""
    if not reason:
        return None
    if len(reason.split()) < GMSPROPS_OFF_WORDS:
        return "%s=%s: a written reason of at least %d words, please" % (GMSPROPS_OFF, reason, GMSPROPS_OFF_WORDS)
    if places:
        return "%s says the image goes without the Google sign-in helper, but a variant places it" % GMSPROPS_OFF
    return None


def built_problems(root):
    """Why the COMMON_BUILT outputs in the tree cannot be staged: the helper's builds against their pins."""
    import gmsprops
    p = os.path.join(root, gmsprops.BUILT)
    return gmsprops.check_built(p, os.path.join(root, gmsprops.DATA)) if os.path.isdir(p) else []


# An init file a plan puts into the image may name a Lumen path under /system/etc (a bind-mount source, a script it
# runs) only when a step of the same plan makes that path: the bases this tree builds carry no Lumen file. The 1.0.10
# betas of 2026-12-10 on the arm64 base lost /system/etc/empty_dir, which the older base had brought along: the
# compat rc's bind over /vendor/app and /vendor/priv-app failed, the vendor's own apps (its platform key, sharedUserId
# android.uid.system) reached PackageManager, system_server died on the signature mismatch at every start, and the OTA
# gate rolled the slot back after 4 starts (reboot,lumen-ota-rollback at ~45 s). Commands under a property condition
# are left to the image's props.
RC_PLACE = {"install": (1, 2), "place": (0, 1), "tar_add": (1, 0), "tar_replace": (1, 0)}   # op: (source, image path)
RC_REF = re.compile(r"(/system/etc/[^\s;]+)")


def plan_made(sysv, steps):
    """The image paths (/system/...) the planned STEPS make: mkdir, install, place, copy_dir, zip_empty, the tar ops,
    the Google sign-in helper's files (gmsprops, tar_gmsprops: tools/build/gmsprops.py layout) and a pinned prebuilt
    app's folder, APK and NOTICE.txt (prebuilt, tar_prebuilt)."""
    import gmsprops

    def img(x):
        if x.startswith(sysv + "/"):
            return "/system" + x[len(sysv):]
        return "/" + x if x.startswith("system/") else None
    made = set()
    for _, op, a in steps:
        if op == "mkdir":
            xs = a[1:]
        elif op in RC_PLACE:
            xs = a[RC_PLACE[op][1]:RC_PLACE[op][1] + 1]
        elif op in ("tar_mkdir", "zip_empty"):
            xs = a[:1]
        elif op == "copy_dir":
            xs = a[1:2]
        elif op in ("gmsprops", "tar_gmsprops") and a and a[0] in gmsprops.ABIS:
            xs = ["system/" + e.path for e in gmsprops.layout(a[0])]
        elif op in ("prebuilt", "tar_prebuilt") and len(a) >= 3:
            # a pinned prebuilt app folder: its APK and NOTICE.txt (its lib/<isa>/*.so are the APK's own entries)
            xs = [a[2], a[2] + "/" + a[0] + ".apk", a[2] + "/NOTICE.txt"]
        else:
            continue
        made |= {p.rstrip("/") for p in map(img, xs) if p}
    return made


def plan_steps(root, names, v, steps):
    """STEPS with every 'include FILE' row replaced by the FILE's rows that hold for the plan's flags (engine.op_include),
    FILE being a staged input of the tree (NAMES: staged name -> tree path); an include of a generated file stays."""
    out = []
    for n, op, a in steps:
        src = names.get(os.path.basename(a[0])) if op == "include" and a else None
        if src and os.path.isfile(os.path.join(root, src)):
            rows = [(m, op_, [v.expand(x) for x in a_]) for m, when, op_, a_ in recipe.read_steps(os.path.join(root, src))
                    if recipe.holds(when, v.flags)]
            out += plan_steps(root, names, v, rows)
        else:
            out.append((n, op, a))
    return out


def rc_path_problems(root, names, v, steps):
    """Why the init files the planned STEPS put into the image name a /system/etc path no step of the plan makes."""
    try:
        sysv = v.expand("{sys}")
    except RecipeError:
        return []
    steps = plan_steps(root, names, v, steps)
    made = plan_made(sysv, steps)
    out = []
    for n, op, a in steps:
        if op not in RC_PLACE or len(a) <= max(RC_PLACE[op]):
            continue
        src, dest = a[RC_PLACE[op][0]], a[RC_PLACE[op][1]]
        tree = names.get(os.path.basename(src))
        if not dest.endswith(".rc") or not tree or not os.path.isfile(os.path.join(root, tree)):
            continue
        sec = ""
        for ln in open(os.path.join(root, tree), encoding="utf-8", errors="replace"):
            ln = ln.split("#", 1)[0]
            if ln.strip().startswith(("on ", "service ", "import ")):
                sec = ln.strip()
            if sec.startswith("on ") and "property:" in sec:
                continue   # a command under a property condition: the image's props decide
            for p in RC_REF.findall(ln):
                p = p.rstrip("/")
                if p not in made and not any(m.startswith(p + "/") for m in made):
                    out.append("%s (%s, step %d) names %s, which no step of this plan makes (mkdir/place/install; the "
                               "base has no Lumen file): a bind mount or exec of it fails at boot" % (
                                   os.path.basename(dest), tree, n, p))
    return sorted(set(out))


# the install for good from Lumen OS Live (apps/live-installer/image/live_install.tsv) and the Google services add-on
# reader it offers Google services through (apps/live-installer Google.java: the image's allow-list and script; the
# shared include release/ota/image/gapps_addon.tsv, the HB recipe's own rows): staged name -> path under /system
INSTALL_FOR_GOOD = {"lumen_dsu_install.sh": "etc/lumen/lumen_dsu_install.sh"}
GAPPS_READER = {"lumen_gapps_addon.rc": "etc/init/lumen_gapps_addon.rc",
                "lumen_gapps_addon.sh": "etc/lumen/lumen_gapps_addon.sh",
                "gapps_allow.txt": "etc/lumen/gapps_allow.txt",
                "lumen-gapps-addon-sysconfig.xml": "etc/lumen/gapps/sysconfig/lumen-gapps-addon.xml"}


def gapps_reader_missing(steps):
    """The files of the Google services add-on reader that planned STEPS (includes expanded) which place the install
    for good do not place, sorted; [] for a plan without the install for good (a trial-only image)."""
    if not has_report_helper(steps, INSTALL_FOR_GOOD):
        return []
    return sorted(f for f, path in GAPPS_READER.items() if not has_report_helper(steps, {f: path}))


def has_report_helper(steps, files=REPORT_HELPER):
    """A variant's planned steps put every file of FILES (the report log helper, MIGRATE) at its system path: install
    MODE SRC DEST, place SRC DEST ..., tar_add DEST SRC MODE (the Z9X tar)."""
    placed = set()
    for _, op, a in steps:
        if op in ("install", "place", "tar_add"):
            src, dest = {"install": (1, 2), "place": (0, 1), "tar_add": (1, 0)}[op]
            if len(a) > max(src, dest) and a[src] in files:
                # {sys} is resolved in a plan: a tree path ends in /system/<path>, a tar member is system/<path>
                if ("/" + a[dest]).endswith("/system/" + files[a[src]]):
                    placed.add(a[src])
    return placed == set(files)


def first_start_lint(root):
    """No descriptor, recipe, prop file, init file or overlay of the tree sets a first-start key but
    devices/_image/first_start_prop.txt (devices/_image/checks/first_start.py lint)."""
    sys.path.insert(0, os.path.join(root, "devices", "_image", "checks"))
    import first_start
    return first_start.lint(root)[0]


def glyph_lint(root):
    """No Lumen app draws an icon with a text glyph (tools/icons/check_glyphs.py: the icons are apps/core/lumen-icons)."""
    sys.path.insert(0, os.path.join(root, "tools", "icons"))
    import check_glyphs
    return ["glyph icon %s %s (%s): use apps/core/lumen-icons" % (w, ch, r) for w, ch, r in check_glyphs.scan(root)]


def cmd_files(argv):
    """Every input a device stages (for the Mac-side recipes that stage them themselves): the repository files, the
    prebuilt APKs and the built= outputs. --no-built: without the built= outputs (tools/build/build_test.sh lists
    its own)."""
    root = repo_root()
    no_built = "--no-built" in argv
    argv = [a for a in argv if a != "--no-built"]
    d = descriptor(root, argv[0])
    # the inputs of every plan of the device: each one through the planner's refusals first (resolve(), the sweep of
    # flag_conflicts), so a descriptor with a refused plan stages nothing
    bad = flag_conflicts(d)
    if bad:
        raise FlagConflict("; ".join(bad))
    for f in stage_files(root, d):
        print(f)
    # the device's prebuilt APKs (git-ignored, tools/build/prebuilt.py fetch), checked against their pins
    abi = registry(root).load(root)[argv[0]]["abi"]
    rc = 0
    for r in prebuilt_rows(root, d, abi):
        rel = os.path.join("build", "prebuilt", r["file"])
        print(rel)
        why = __import__("prebuilt").check_file(r, os.path.join(root, rel))
        if why:
            print("build: ERROR %s" % why, file=sys.stderr)
            rc = 1
    if d.raw.get("framework"):
        try:
            for f in framework_files(root, d):
                print(os.path.relpath(f, root))
        except RecipeError as e:
            print("build: ERROR %s" % e, file=sys.stderr)
            rc = 1
    for b, there in [] if no_built else built_inputs(root, d):
        print(b)
        if not there:
            missing_built(b)
            rc = 1
    for why in [] if no_built else built_problems(root):
        print("build: ERROR %s" % why, file=sys.stderr)
        rc = 1
    return rc


def cmd_plan(argv):
    root = repo_root()
    d = descriptor(root, argv[0])
    v, steps = plan_variant(d, argv[1], argv[2:], root)
    vals = v.vals
    print("plan: %s %s tag=%s version=%s version_code=%s build_id=%s ota_channel=%s flags=%s" % (
        d.codename, argv[1], vals["tag"], vals.get("vname", argv[1]), vals.get("vcode", "-"), vals["build_id"],
        vals["ota_channel"], ",".join(sorted(v.flags))))
    for n, op, a in steps:
        print("  %4d %s %s" % (n, op, " ".join(a)))
    return 0


# ---- run (Mac) and compose (build host)
def key_like(top):
    for d, _, fs in os.walk(top):
        for f in fs:
            p = os.path.join(d, f)
            if f.endswith(KEY_NAMES):
                return p
            with open(p, "rb") as h:
                if re.search(rb"-----BEGIN [A-Z ]*PRIVATE KEY-----", h.read()):
                    return p
    return None


def builder(host):
    """host -> (ssh target, ssh options). builder.env: BUILDER and BUILDER_KEY from the environment or
    ~/.config/lumen/builder.env (personal, never in the repository)."""
    if host != "builder.env":
        return host, []
    vals = {}
    p = os.path.expanduser("~/.config/lumen/builder.env")
    if os.path.isfile(p):
        for line in open(p).read().split("\n"):
            k, eq, v = line.partition("=")
            if eq and k in ("BUILDER", "BUILDER_KEY"):
                vals[k] = os.path.expandvars(v.strip().strip('"'))
    vals.update({k: os.environ[k] for k in ("BUILDER", "BUILDER_KEY") if os.environ.get(k)})
    if not vals.get("BUILDER"):
        raise RecipeError("host=builder.env: set BUILDER=user@host (environment or ~/.config/lumen/builder.env)")
    key = vals.get("BUILDER_KEY")
    return vals["BUILDER"], (["-i", key, "-o", "IdentitiesOnly=yes"] if key else []) + ["-o", "BatchMode=yes"]


def ssh(host, cmd, opts=()):
    return subprocess.run(["ssh"] + list(opts) + [host, cmd]).returncode


def scp(opts, *args):
    return subprocess.run(["scp", "-q", "-r"] + list(opts) + list(args)).returncode


def cmd_run(argv):
    root = repo_root()
    c, version, only = argv[0], argv[1], (argv[2] if len(argv) > 2 else "")
    if cmd_check([c]):
        raise RecipeError("devices/%s/build.conf does not check" % c)
    # no image of a model with pins while pin inputs that landed wait for the Mac's pin record (gate.py pending)
    if subprocess.run([sys.executable, "-B", os.path.join(root, "tools", "release", "gate.py"), "--root", root, "pending",
                       "--model", c]).returncode:
        raise RecipeError("pin inputs of %s wait for their record (gate.py pending above): tools/kt/kt pins-pending drain "
                          "on the Mac first" % c)
    d = descriptor(root, c)
    if not re.match(r"^[A-Za-z0-9._-]+$", version):
        raise RecipeError("VERSION may hold only letters, digits and . _ -")
    run = [(n, a) for n, a in variants(d) if not only or n == only]
    if not run:
        raise RecipeError("no variant %s in devices/%s/build.conf (%s)" % (only, c, d.raw["variants"]))
    host = os.environ.get("IMAGE_HOST") or d.raw["host"]
    rd = d.raw["remote_dir"]
    if not re.match(r"^[A-Za-z0-9._/-]+$", rd) or rd.startswith("/") or ".." in rd:
        raise RecipeError("remote_dir %s must be a plain relative path" % rd)
    env = ["LUMEN_IMAGE_DIR=$HOME/" + rd]
    for k, rx in (("BUILD_ID", r"^[A-Za-z0-9._-]+$"), ("SOURCE_DATE_EPOCH", r"^[0-9]+$")):
        if os.environ.get(k):
            if not re.match(rx, os.environ[k]):
                raise RecipeError("%s=%s is not allowed" % (k, os.environ[k]))
            env.append("%s=%s" % (k, os.environ[k]))
    sd = d.raw.get("stage_dir", "")
    if sd:
        if not os.path.isdir(os.path.join(root, sd)):
            raise RecipeError("stage_dir %s does not exist (build and sign it on the Mac first)" % sd)
        bad = key_like(os.path.join(root, sd))
        if bad:
            raise RecipeError("something like a key file is in %s (%s): nothing sent" % (sd, bad))
    files = [os.path.join(root, f) for f in stage_files(root, d)]
    files += prebuilt_apks(root, d, registry(root).load(root)[c]["abi"])
    files += framework_files(root, d) if d.raw.get("framework") else []
    files += present_built(root, d)
    why = built_problems(root)
    if why:
        raise RecipeError("; ".join(why))
    if host == "local":
        return run_local(root, d, version, run, files, env)
    host, opts = builder(host)
    if ssh(host, "mkdir -p ~/%s/in" % rd, opts) or scp(opts, *files, "%s:%s/in/" % (host, rd)):
        raise RecipeError("staging on %s failed" % host)
    if sd:
        sdn = os.path.basename(sd)
        if ssh(host, "rm -rf ~/%s/in/%s" % (rd, sdn), opts) or \
                scp(opts, os.path.join(root, sd), "%s:%s/in/%s" % (host, rd, sdn)):
            raise RecipeError("staging %s failed" % sd)
        print("build: staged %s as ~/%s/in/%s" % (sd, rd, sdn))
    runner = d.raw.get("runner", "").replace("{home}", "~")
    inside = d.raw.get("runner_out") or "~/" + rd
    if runner:
        env[0] = "LUMEN_IMAGE_DIR=" + inside
    for name, args in run:
        # the image's consent app list, derived here from the tree (stats_apps_of): the build host has no tree
        stats = plan_variant(d, version, args, root)[0].vals[STATS_VAR]
        cmd = "set -o pipefail; %s env %s %s=%s python3 -I %s/in/build.py compose %s %s 2>&1 | tee ~/%s/build-%s-%s.log" % (
            runner, " ".join(env), STATS_ENV, stats, inside, version, " ".join(args), rd, version, name)
        if ssh(host, cmd, opts):
            raise RecipeError("compose %s %s failed on %s" % (version, name, host))
    return 0


def stage_local(files, indir):
    """Copy the staged inputs flat into indir, a folder (a built= one) whole under its name, as scp -r does."""
    import shutil
    for f in files:
        if os.path.isdir(f):
            dst = os.path.join(indir, os.path.basename(f.rstrip("/")))
            shutil.rmtree(dst, ignore_errors=True)
            shutil.copytree(f, dst)
        else:
            shutil.copy(f, indir)


def run_local(root, d, version, run, files, env):
    """host=local (the Z9X: its artifacts stay on the Mac): stage into ~/<remote_dir>/in here, compose here."""
    import shutil
    out = os.path.join(os.path.expanduser("~"), d.raw["remote_dir"])
    indir = os.path.join(out, "in")
    os.makedirs(indir, exist_ok=True)
    stage_local(files, indir)
    sd = d.raw.get("stage_dir", "")
    if sd:
        dst = os.path.join(indir, "stage")
        shutil.rmtree(dst, ignore_errors=True)
        shutil.copytree(os.path.join(root, sd), dst)
    e = dict(os.environ, LUMEN_IMAGE_DIR=out, LUMEN_REPO=root)
    for name, args in run:
        e[STATS_ENV] = plan_variant(d, version, args, root)[0].vals[STATS_VAR]
        if subprocess.run(["python3", "-I", os.path.join(indir, "build.py"), "compose", version] + args, env=e).returncode:
            raise RecipeError("compose %s %s failed" % (version, name))
    return 0


# the rootless compose (no sudo on a build host, rule): one fakeroot session over the whole compose, its state kept
# in the image folder between the --stage-only and --image-only runs; the tools come from ~/lumen-tools/sysroot (the
# Ubuntu packages fakeroot, libfakeroot, fuse2fs, erofsfuse, unpacked as the user) or the host's PATH
ROOTLESS_STATE = ".fakeroot.state"


def rootless_tool(name):
    sysroot = os.path.join(os.environ.get("LUMEN_TOOLS") or os.path.expanduser("~/lumen-tools"), "sysroot")
    for p in (os.path.join(sysroot, "usr", "bin", name), os.path.join("/usr/bin", name)):
        if os.access(p, os.X_OK):
            return p
    raise RecipeError("rootless compose: no %s (unpack the fakeroot, libfakeroot, fuse2fs and erofsfuse packages into %s)"
                      % (name, sysroot))


def rootless_state_keep(out, state):
    """The records of faked's state file (one line per record, dev=HEX,ino=N,mode=OCT,...) that the next session may
    load: only those of live entries of the image folder OUT (its file system, the same inode and type now). faked keys
    a record by (device, inode) and keeps it after its entry is gone when the session did not see it go: every FUSE
    mount of the last session (its device number goes back to the kernel and the next mount of another image gets it:
    that image's entries would read the old one's types, owners and labels) and anything removed outside a session.
    Rewrites STATE, returns (kept, dropped)."""
    import stat
    dev = os.lstat(out).st_dev
    live = {os.lstat(out).st_ino: stat.S_IFMT(os.lstat(out).st_mode)}
    for d, dirs, files in os.walk(out):
        for n in list(dirs):
            st = os.lstat(os.path.join(d, n))
            if st.st_dev != dev:          # a mount point still mounted
                dirs.remove(n)
                continue
            live[st.st_ino] = stat.S_IFMT(st.st_mode)
        for n in files:
            st = os.lstat(os.path.join(d, n))
            if st.st_dev == dev:
                live[st.st_ino] = stat.S_IFMT(st.st_mode)
    kept, dropped = [], 0
    for line in open(state).read().splitlines():
        if not line.strip():
            continue
        try:
            f = dict(kv.split("=", 1) for kv in line.split(","))
            key = (int(f["dev"], 16), int(f["ino"]), stat.S_IFMT(int(f["mode"], 8)))
        except (KeyError, ValueError):
            raise RecipeError("rootless compose: %s: a line of another format: %r" % (state, line))
        if key[0] == dev and live.get(key[1]) == key[2]:
            kept.append(line)
        else:
            dropped += 1
    with open(state + ".part", "w") as f:
        f.write("".join(l + "\n" for l in kept))
    os.replace(state + ".part", state)
    return len(kept), dropped


def rootless_exec(out, argv):
    """Not root and LUMEN_ROOTLESS is not 0: run this compose again inside one fakeroot session (engine.py rootless:
    owners, modes and labels live in faked, images are mounted with FUSE). Returns only when already inside."""
    if os.geteuid() == 0 or os.environ.get("LUMEN_ROOTLESS", "1") == "0" or os.environ.get("FAKEROOTKEY"):
        return
    # the TCP flavour: SysV messages cap the xattr data one call carries (labels of a whole image)
    fr = rootless_tool("fakeroot-tcp") if os.path.exists(os.path.join(
        os.environ.get("LUMEN_TOOLS") or os.path.expanduser("~/lumen-tools"), "sysroot", "usr", "bin", "fakeroot-tcp")) \
        else rootless_tool("fakeroot")
    lib = os.path.join(os.path.dirname(os.path.dirname(fr)), "lib", "x86_64-linux-gnu", "libfakeroot")
    os.makedirs(out, exist_ok=True)
    state = os.path.join(out, ROOTLESS_STATE)
    cmd = [fr] + (["-l", os.path.join(lib, "libfakeroot-tcp.so"), "-f", os.path.join(os.path.dirname(fr), "faked-tcp")]
                  if fr.endswith("-tcp") else [])
    if os.path.isfile(state):
        kept, dropped = rootless_state_keep(out, state)
        print("build: rootless state: %d records of live entries of %s kept, %d dropped (FUSE mounts, entries gone)"
              % (kept, out, dropped), flush=True)
    cmd += (["-i", state] if os.path.isfile(state) else []) + ["-s", state, "--", sys.executable, "-I",
                                                                  os.path.abspath(__file__), "compose"] + argv
    env = dict(os.environ, LUMEN_ROOTLESS="1", FAKEROOTDONTTRYCHOWN="1")
    if fr.endswith("-tcp") and os.path.isdir(lib):
        env["LD_LIBRARY_PATH"] = lib + (":" + env["LD_LIBRARY_PATH"] if env.get("LD_LIBRARY_PATH") else "")
    print("build: rootless compose (fakeroot session, state %s)" % state, flush=True)
    sys.exit(subprocess.run(cmd, env=env).returncode)


def cmd_compose(argv):
    import engine
    indir = HERE
    d = recipe.Descriptor(os.path.join(indir, "build.conf"), None)
    d.codename = d.raw.get("codename", "?")
    want = os.environ.get("LUMEN_CODENAME")
    if want and want != d.codename:
        raise RecipeError("the staged inputs are for %s, not %s" % (d.codename, want))
    out = os.environ.get("LUMEN_IMAGE_DIR") or os.path.dirname(indir)
    dry = "--dry-run" in argv
    argv = [a for a in argv if a != "--dry-run"]
    if not argv:
        raise RecipeError("usage: build.py compose VERSION [OPTION...]")
    env = dict(os.environ)
    v = resolve(d, argv[0], argv[1:], env=env, out=out, indir=indir)
    if "image" in v.flags and not env.get("BUILD_ID"):
        info = os.path.join(v.vals["t"], "STAGE_INFO.txt")
        if os.path.isfile(info):
            bid = next((l[4:] for l in open(info).read().split("\n") if l.startswith("bid=")), "")
            env["BUILD_ID"] = bid
            v = resolve(d, argv[0], argv[1:], env=env, out=out, indir=indir)
    # the consent app list build.py run derived from the tree (no value: a step that writes it stops, undefined)
    if STATS_ENV in env:
        if env[STATS_ENV] and not all(PACKAGE_ID.match(x) for x in env[STATS_ENV].split(",")):
            raise RecipeError("%s=%s is no list of package ids" % (STATS_ENV, env[STATS_ENV]))
        v.vals[STATS_VAR] = env[STATS_ENV]
    print("build: %s %s tag=%s version=%s version_code=%s build_id=%s ota_channel=%s" % (
        d.codename, argv[0], v.vals["tag"], v.vals.get("vname", argv[0]), v.vals.get("vcode", "-"),
        v.vals["build_id"], v.vals["ota_channel"]))
    if dry:
        return 0
    rootless_exec(out, argv)
    e = engine.Engine(v, indir)
    e.run(v.steps())
    print("build: OK %s" % v.vals["t"])
    return 0


def self_steps(d):
    """The steps file of a model's self-build (build.conf steps.self), or None."""
    st = d.pick("steps", {"self"})
    return st if st and st != d.raw["steps"] and "self" in d.options().values() else None


def check_self(root, d, err):
    """The self-build's steps: known ops and flags, and every plain tree path an op reads exists in this tree."""
    import engine
    st = self_steps(d)
    if not st:
        return
    if not os.path.isfile(os.path.join(root, st)):
        err("steps.self %s does not exist" % st)
        return
    known = {k for k, _ in d.kinds()} | set(d.options().values()) | {r.partition(":")[0] for r in d.list("derive")}
    rows = list(recipe.read_steps(os.path.join(root, st)))
    for p in self_stats_apps_problems(root, rows):
        err("%s: the statistics app list ro.lumen.stats.apps: %s" % (st, p))
    try:
        val = self_stats_apps_of(root, d)
        if not val or not all(PACKAGE_ID.match(x) for x in val.split(",")):
            err("%s: the self-build's consent app list %r is no list of package ids" % (st, val))
    except RecipeError as e:
        err("%s: the self-build's consent app list: %s" % (st, e))
    for n, when, op, args in rows:
        if not hasattr(engine.Engine, "op_" + op):
            err("%s:%d: unknown op %s" % (st, n, op))
        for f in recipe.expr_flags(when):
            if f not in known:
                err("%s:%d: unknown flag %s" % (st, n, f))
        if op in PREBUILT_OPS and len(args) > 1 and "{" not in args[0] + args[1]:
            import prebuilt   # a step names an app of the table (the public export's table has no rows)
            try:
                prebuilt.row(prebuilt.load(prebuilt.table_path(root)), args[0], args[1])
            except prebuilt.PrebuiltError as e:
                err("%s:%d: %s %s %s: %s" % (st, n, op, args[0], args[1], e))
        pos = INPUT_ARGS.get(op, [])
        for i, a in enumerate(args):
            if (pos == "*" or i in pos) and "{" not in a and not a.startswith("/") and "=" not in a \
                    and not os.path.exists(os.path.join(root, a)):
                err("%s:%d: %s %s: no %s in the tree" % (st, n, op, " ".join(args), a))


def cmd_self(argv):
    """The self-build of a model (build.conf steps.self, option self), composed on this host from this tree: the steps
    read the tree's files in place ({in} is the tree), the outputs go to $LUMEN_OUT/<tag> (default build/<tag>)."""
    import engine
    root = repo_root()
    if not argv:
        raise RecipeError("usage: build.py self CODENAME [VERSION] [OPTION...]")
    d = descriptor(root, argv[0])
    st = self_steps(d)
    if not st:
        raise RecipeError("devices/%s/build.conf has no self-build (steps.self and the option self)" % argv[0])
    rest = argv[1:]
    version = rest.pop(0) if rest and re.match(r"^[0-9]", rest[0]) else d.raw.get("release", "")
    if not version:
        raise RecipeError("devices/%s/build.conf has no release= (give VERSION)" % argv[0])
    errs = []
    check_self(root, d, errs.append)
    if errs:
        raise RecipeError("; ".join(errs))
    env = dict(os.environ, LUMEN_REPO=root)
    out = env.get("LUMEN_OUT") or os.path.join(root, "build")
    v = resolve(d, version, ["self"] + rest, env=env, out=out, indir=root)
    v.vals[STATS_VAR] = self_stats_apps_of(root, d)
    print("build: %s %s self tag=%s version_code=%s build_id=%s ota_channel=%s out=%s" % (
        d.codename, version, v.vals["tag"], v.vals.get("vcode", "-"), v.vals["build_id"], v.vals["ota_channel"],
        v.vals["t"]))
    engine.Engine(v, root).run(v.steps(os.path.join(root, st)))
    print("build: OK %s" % v.vals["t"])
    return 0


def cmd_stats_apps(argv):
    """CODENAME<TAB>VARIANT<TAB>VERSION<TAB>LIST of every variant plan (and self-build) of every descriptor, or of the
    named ones: the ro.lumen.stats.apps each image gets (stats_apps_of)."""
    root = repo_root()
    all_ = registry(root).load(root)
    for c in argv or sorted(c for c in all_ if recipe.layered.exists(os.path.join(root, "devices", c, "build.conf"))):
        d = descriptor(root, c)
        for name, args in variants(d):
            for s in d.raw.get("samples", "").split():
                try:
                    v, _ = plan_variant(d, s, args, root)
                except RecipeError as e:
                    if "is not defined" in str(e):
                        raise
                    continue
                print("%s\t%s\t%s\t%s" % (c, name, s, v.vals[STATS_VAR]))
        if self_steps(d):
            print("%s\tself\t-\t%s" % (c, self_stats_apps_of(root, d)))
    return 0


def cmd_manifest(argv):
    import manifest
    return manifest.main(argv)


def cmd_diff(argv):
    import manifest
    return manifest.diff(argv[0], argv[1])


def main(argv):
    cmds = {"check": cmd_check, "files": cmd_files, "plan": cmd_plan, "run": cmd_run, "compose": cmd_compose, "manifest": cmd_manifest,
            "diff": cmd_diff, "self": cmd_self, "stats-apps": cmd_stats_apps}
    if not argv or argv[0] not in cmds:
        sys.stdout.write(__doc__)
        return 2
    if argv[0] in ("check", "files", "plan", "run", "self"):
        # an old registry name (devices/ALIASES.tsv: goat_elegant) means its model code (g0130): every name of check,
        # the device of the others (their first word that is no option)
        resolve, names = registry(repo_root()).layered.resolve, 0
        for i in range(1, len(argv)):
            if not argv[i].startswith("-") and (argv[0] == "check" or names == 0):
                argv[i], names = resolve(repo_root(), argv[i]), names + 1
    try:
        return cmds[argv[0]](argv[1:])
    except RecipeError as e:
        print("build: ERROR %s" % e, file=sys.stderr)
        return 1
    except Exception as e:  # engine.BuildError and friends
        if type(e).__name__ == "BuildError":
            print("build: ERROR %s" % e, file=sys.stderr)
            return 1
        raise


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
