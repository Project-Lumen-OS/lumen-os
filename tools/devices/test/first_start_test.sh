#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# first_start_test.sh: the first start of every model (devices/_image/first_start_prop.txt): English, the time and the time zone from
# the network, no fixed zone. The plan of every model writes that and asks the finished image for it, which has tests of its own
# (LayerEditsArmTest in image-plan). Then Lumen Setup: the order of its steps (the remote first, the language next, as the stock
# wizard pairs the remote right after its welcome animation and has no language page) and the language of its first screen (FirstLocale, with javac).
#   bash tools/devices/test/first_start_test.sh
set -u
G=$(cd "$(dirname "$0")/../../.." && pwd)
W=$(mktemp -d "${TMPDIR:-/tmp}/first_start.XXXXXX") || exit 2
trap 'rm -rf "$W"' EXIT
python3 -B - "$G" "$W" <<'EOF'
import io, os, shutil, subprocess, sys, tarfile, zipfile
G, W = sys.argv[1], sys.argv[2]
PROP = os.path.join(G, "devices", "_image", "first_start_prop.txt")
bad = []


def ok(name, cond, detail=""):
    print(("ok   " if cond else "FAIL ") + name + ("" if cond else "  | " + str(detail)[-400:]))
    if not cond:
        bad.append(name)


# ---- the decision and the repository
want = dict(l.split("=", 1) for l in open(PROP, encoding="utf-8").read().splitlines() if l and not l.startswith("#"))
ok("decision_english", want.get("ro.product.locale") == "en-US", want)
ok("decision_no_fixed_zone", want.get("persist.sys.timezone") == "", want)
# stock SurfaceFlinger runs without content detection (A14 QPR3 turns it on): the display mode stays the default
ok("decision_sf_content_detection_off", want.get("ro.surface_flinger.use_content_detection_for_refresh_rate") == "false", want)
# stock UI density on every image (2026-11-30: every stock vendor sets ro.sf.lcd_density=240, 1280x720 dp)
ok("decision_density_stock_240", want.get("ro.config.density_override") == "240", want)
ok("decision_vendor_pair_emptied", all(want.get(k) == "" for k in
                                      ("persist.sys.locale", "persist.sys.language", "persist.sys.country",
                                       "persist.sys.localevar")), want)
# every plan of the new build writes the setting and asks the finished image for it. How often is said in image-plan/layer/questions.tsv
plans = sorted(os.listdir(os.path.join(G, "image-plan", "layer", "plans")))
for p in plans:
    rows = [l.split("\t") for l in open(os.path.join(G, "image-plan", "layer", "plans", p), encoding="utf-8").read().splitlines()]
    ok("asked_" + p, any(r[1:2] == ["first-start-asked"] for r in rows) and any(r[1:2] == ["first-start"] for r in rows), p)
devs = [p[:-4] for p in plans]
ok("every_model_has_a_plan", {"g0082", "g0130", "g0058", "g0111", "g0100", "g0155"} <= set(devs), devs)

# ---- the shared stock-data block of the Z9X family empties, it sets nothing of its own
rcs = open(os.path.join(G, "vendors/xgimi/image/first_boot.rc")).read()
ok("z9x_setup_rc_empties", 'setprop persist.sys.locale ""' in rcs and 'setprop persist.sys.timezone ""' in rcs
   and "Europe/Moscow" not in rcs.split("on load_bpf_programs && property:persist.lumen.firstrun=1")[1], rcs[-400:])

# ---- Lumen Setup: the order of the steps and the language of the first screen
import re
SETUP = os.path.join(G, "apps", "setup")
FL = os.path.join(SETUP, "src", "org", "lumen", "setup", "FirstLocale.java")
JT = os.path.join(W, "jt")
os.makedirs(os.path.join(JT, "src"))
open(os.path.join(JT, "src", "FirstLocaleTest.java"), "w").write(r"""
import org.lumen.setup.FirstLocale;
public class FirstLocaleTest {
    static int bad = 0;
    static void eq(String name, String got, String want) {
        boolean ok = want == null ? got == null : want.equals(got);
        System.out.println((ok ? "ok   " : "FAIL ") + "setup_first_locale_" + name + (ok ? "" : "  | got " + got + " want " + want));
        if (!ok) bad++;
    }
    public static void main(String[] a) {
        eq("fresh_russian_data", FirstLocale.toApply(null, "ru-RU", "en-US"), "en-US");
        eq("fresh_vendor_chinese", FirstLocale.toApply(null, "zh-CN", "en-US"), "en-US");
        eq("fresh_empty_step", FirstLocale.toApply("", "ru-RU", "en-US"), "en-US");
        eq("fresh_already_default", FirstLocale.toApply(null, "en-US", "en-US"), null);
        eq("fresh_case_and_underscore", FirstLocale.toApply(null, "en_us", "en-US"), null);
        eq("fresh_trimmed", FirstLocale.toApply(null, "de-DE", " en-US "), "en-US");
        eq("step_shown_keeps_user", FirstLocale.toApply("remote", "ru-RU", "en-US"), null);
        eq("later_step_keeps_user", FirstLocale.toApply("network", "zh-CN", "en-US"), null);
        eq("no_product_locale_no_own_language", FirstLocale.toApply(null, "ru-RU", ""), null);
        eq("null_product_locale", FirstLocale.toApply(null, "ru-RU", null), null);
        eq("null_current", FirstLocale.toApply(null, null, "en-US"), "en-US");
        System.exit(bad == 0 ? 0 : 1);
    }
}
""")
javac = shutil.which("javac")
if javac is None:
    ok("setup_first_locale_javac", False, "no javac (run the suite on a builder)")
else:
    r = subprocess.run([javac, "-encoding", "UTF-8", "-nowarn", "-d", os.path.join(JT, "out"), FL,
                        os.path.join(JT, "src", "FirstLocaleTest.java")], capture_output=True, text=True)
    ok("setup_first_locale_compiles", r.returncode == 0, r.stderr)
    if r.returncode == 0:
        r = subprocess.run([shutil.which("java") or "java", "-cp", os.path.join(JT, "out"), "FirstLocaleTest"],
                           capture_output=True, text=True)
        print(r.stdout.rstrip())
        ok("setup_first_locale_cases", r.returncode == 0, r.stdout + r.stderr)
fl = open(FL).read()
ok("setup_first_locale_no_own_language", not re.search(r'"[a-z]{2,3}[-_][A-Za-z]{2}"', fl), "a language tag literal in FirstLocale.java")


def method(src, sig):
    i = src.index(sig)
    j = src.index("{", i)
    depth, k = 0, j
    while True:
        if src[k] == "{":
            depth += 1
        elif src[k] == "}":
            depth -= 1
            if depth == 0:
                return src[j:k + 1]
        k += 1


# every SetupActivity an image can get: the base and any layer on top of it (devices/*/app/*.layers "top")
acts = [os.path.join(SETUP, "src", "org", "lumen", "setup", "SetupActivity.java")]
import os, sys  # noqa: E401
sys.path.insert(0, os.path.join(G, "tools", "apps"))
import lumen_apps  # noqa: E402  (one reader of recipes and menus, tools/apps/app)
for c in devs:
    for f in sorted(set(lumen_apps.recipes(G, c).values())):
        if f.endswith(".layers"):
            for line in open(f):
                p = line.split()
                if len(p) == 2 and p[0] == "top":
                    a = os.path.join(G, p[1], "src", "org", "lumen", "setup", "SetupActivity.java")
                    if os.path.isfile(a) and a not in acts:
                        acts.append(a)
for a in acts:
    rel = os.path.relpath(a, G)
    src = open(a).read()
    create = method(src, "protected void onCreate(")
    start = method(src, "private void startSteps(")
    order = re.findall(r"mSteps\.add\(new (\w+)\(", start)
    ok("setup_order_remote_then_language %s" % rel, order[:2] == ["RemoteStep", "WelcomeStep"], order)
    gate = create.find("FirstLocale.toApply(state.step()")
    ok("setup_first_locale_gate %s" % rel, gate >= 0 and 'Sys.prop("ro.product.locale"' in create
       and "setLocale(Locale.forLanguageTag(first), this::startSteps)" in create, create[-900:])
    calls = [m.start() for m in re.finditer(r"\bstartSteps\(\);", create)]
    ok("setup_steps_after_gate %s" % rel, calls and all(c > gate for c in calls), calls)
    outside = src.replace(start, "")
    ok("setup_full_steps_only_in_startSteps %s" % rel,
       re.findall(r"mSteps\.add\(new (\w+)\(", outside) == ["LauncherStep"],
       re.findall(r"mSteps\.add\(new (\w+)\(", outside))
    ok("setup_late_start_resumes %s" % rel, "startAfterFirstFrame();" in start and "mResumed" in start, start[-400:])
# the first screen has a text in the default (English) resources for every string it shows
rs = open(os.path.join(SETUP, "src", "org", "lumen", "setup", "steps", "RemoteStep.java")).read()
used = sorted(set(re.findall(r"R\.string\.(\w+)", rs)))
vals = "".join(open(os.path.join(SETUP, "res", "values", f)).read()
               for f in os.listdir(os.path.join(SETUP, "res", "values")) if f.endswith(".xml"))
miss = [n for n in used if '<string name="%s"' % n not in vals]
ok("setup_remote_step_english_strings", used and not miss, miss)

print("first_start_test: %d failed" % len(bad))
sys.exit(1 if bad else 0)
EOF
rc=$?
echo "first_start_test: $([ $rc = 0 ] && echo PASS || echo FAIL)"
exit $rc
