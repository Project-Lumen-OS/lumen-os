#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""lumen-hdmiports guard: one HDMI port state for every place that shows or uses it.

Rules (2026-11-24, X50 Ultra: Home chips said "Not connected" while the HDMI settings page said "connected"; again
2026-11-30 on X50 beta24 and HB beta34: the chips took the right state but worded it with the framework's input
state words, so a port with +5V and no CEC name said "Not connected"):
  1. Lumen Home decides no port state itself: no framework input state or CEC device list for our ports
     (one getInputState, for another TV input's inputs only), our ports' cards come from HdmiPorts.read alone, and it
     watches the port states while started.
  2. The Source key (lumen-source) and the menu (lumen-menu) read the port states through HdmiPorts; the only
     framework read left is SourceInputs' path for an older HDMI app without port states.
  3. The HDMI app has no settings screen of its own: SettingsActivity only redirects to the menu's HDMI page, and
     no projector menu opens it.
  4. One wording: every state is worded by HdmiPorts.words (HdmiPort.wordKey: shared texts of lumen-common-strings,
     which the module depends on); the menu's HDMI page and Home's chips call it, Home has no state words of its own,
     and a chip's second line is the card's line as PortChip.lines made it.
  5. One rule: the HDMI app's PortState hands the source and the audio system on the port to PortRule (state and
     name), and an ARC / eARC audio device event recomputes the states.
Run: python3 -B apps/core/lumen-hdmiports/test/check_one_state.py [GSI] [--mutants]
"""
import os
import re
import shutil
import sys
import tempfile

RULES = []


def rule(f):
    RULES.append(f)
    return f


def read(root, rel):
    with open(os.path.join(root, rel), encoding="utf-8") as fh:
        return fh.read()


def code(text):
    text = re.sub(r"/\*.*?\*/", "", text, flags=re.S)
    return re.sub(r"//[^\n]*", "", text)


def java_files(root, rel):
    out = []
    for d, _, fs in os.walk(os.path.join(root, rel)):
        out += [os.path.relpath(os.path.join(d, f), root) for f in fs if f.endswith(".java")]
    return sorted(out)


@rule
def home_reads_one_state(root):
    bad = []
    n = 0
    for f in java_files(root, "apps/home/src"):
        c = code(read(root, f))
        k = c.count("getInputState(")
        if k and not f.endswith("data/InputSource.java"):
            bad.append("%s: framework input state outside InputSource" % f)
        n += k
        if "getConnectedDevices(" in c:
            bad.append("%s: its own CEC device list" % f)
        if "hdmistate" in c and "lumen-hdmiports" not in c and "HdmiPorts" not in c:
            bad.append("%s: reads the HDMI app's provider by hand" % f)
    if n > 1:
        bad.append("Home reads the framework input state %d times (one: another TV input's inputs)" % n)
    src = code(read(root, "apps/home/src/org/lumen/home/data/InputSource.java"))
    if "HdmiPorts.read(" not in src:
        bad.append("InputSource does not take the ports from HdmiPorts")
    if "if (ports != null && ours) continue;" not in src:
        bad.append("InputSource joins our ports from the framework's input list again (cards: HdmiPorts.read only)")
    act = code(read(root, "apps/home/src/org/lumen/home/HomeActivity.java"))
    if "HdmiPorts.watch(" not in act:
        bad.append("HomeActivity does not watch the port states (chips stay as they were at the last load)")
    if "boolean off = org.lumen.home.data.PortChip.off(k.state);" not in act:
        bad.append("HomeActivity: its own rule for a greyed chip")
    return bad


@rule
def menu_and_source_read_one_state(root):
    bad = []
    for base in ("apps/core/lumen-menu/src", "apps/core/lumen-source/src"):
        for f in java_files(root, base):
            k = code(read(root, f)).count("getInputState(")
            allowed = 1 if f.endswith("SourceInputs.java") else 0
            if k > allowed:
                bad.append("%s: framework input state read %d times (allowed %d)" % (f, k, allowed))
    if "HdmiPorts.read(" not in code(read(root, "apps/core/lumen-source/src/org/lumen/source/SourceInputs.java")):
        bad.append("SourceInputs does not take the connected ports from HdmiPorts")
    page = code(read(root, "apps/core/lumen-menu/src/org/lumen/projector/panel/HdmiPage.java"))
    if "HdmiPorts.read(" not in page:
        bad.append("HdmiPage does not read HdmiPorts")
    return bad


@rule
def no_old_hdmi_screen(root):
    bad = []
    for rel in ("apps/LumenTvInput/src/org/lumen/tvinput/SettingsActivity.java",
                "apps/LumenTvInput/src/org/lumen/tvinput/InputPickerActivity.java",
                "apps/tvinput/src/org/lumen/tvinput/InputPickerActivity.java"):
        if os.path.exists(os.path.join(root, rel)):
            bad.append("%s: an old HDMI screen is back (the menu's HDMI page and the Source card replace it)" % rel)
    s = code(read(root, "apps/tvinput/src/org/lumen/tvinput/SettingsActivity.java"))
    for w in ("setContentView", "CheckBox", "LinearLayout", "TextView"):
        if w in s:
            bad.append("tvinput SettingsActivity builds a screen (%s): it must only redirect to the menu page" % w)
    for f in java_files(root, "apps") + java_files(root, "vendors"):
        if "/test/" in f or f.startswith("apps/tvinput/"):
            continue
        c = code(read(root, f))
        if '"org.lumen.tvinput.SettingsActivity"' in c and "/org/lumen/x50/projector/MenuActivity.java" not in f:
            bad.append("%s: opens the HDMI app's settings address instead of the menu's HDMI page" % f)
    mc = code(read(root, "apps/core/lumen-menu/src/org/lumen/projector/panel/MenuController.java"))
    if "FeatureId.SETTINGS_HDMI == f) { showHdmiPage()" not in mc:
        bad.append("MenuController does not open the HDMI page for settings.hdmi")
    return bad


@rule
def one_wording(root):
    bad = []
    port = code(read(root, "apps/core/lumen-hdmiports/src/org/lumen/hdmiports/HdmiPort.java"))
    m = re.search(r"WORDS = \{([^}]*)\}", port)
    keys = re.findall(r'"([^"]+)"', m.group(1)) if m else []
    if keys != ["lumen_not_connected", "lumen_connected", "lumen_asleep", "lumen_no_signal", "lumen_not_connected"]:
        bad.append("HdmiPort.WORDS is not unknown/on/asleep/no signal/disconnected -> the shared texts: %s" % keys)
    shared = ""
    for f in sorted(os.listdir(os.path.join(root, "apps/core/lumen-common-strings/res/values"))):
        shared += read(root, "apps/core/lumen-common-strings/res/values/" + f)
    for k in sorted(set(keys)):
        if '<string name="%s">' % k not in shared:
            bad.append("%s is not a text of lumen-common-strings" % k)
    conf = read(root, "apps/core/lumen-hdmiports/module.conf")
    if not re.search(r"^depends=.*\blumen-common-strings\b", conf, re.M):
        bad.append("lumen-hdmiports does not depend on lumen-common-strings (HdmiPorts.words needs its texts)")
    ports = code(read(root, "apps/core/lumen-hdmiports/src/org/lumen/hdmiports/HdmiPorts.java"))
    if "HdmiPort.wordKey(state)" not in ports:
        bad.append("HdmiPorts.words does not word by HdmiPort.wordKey")
    page = code(read(root, "apps/core/lumen-menu/src/org/lumen/projector/panel/HdmiPage.java"))
    one = r"static String stateText\(Context c, HdmiPort p\) \{\s*return HdmiPorts\.words\(c, p\.state\);\s*\}"
    if not re.search(one, page):
        bad.append("HdmiPage words a state itself (it must return HdmiPorts.words)")
    if re.search(r"R\.string\.lumen_(connected|asleep|no_signal|not_connected)\b", page):
        bad.append("HdmiPage takes a state word itself")
    loader = code(read(root, "apps/home/src/org/lumen/home/data/HomeLoader.java"))
    if "PortChip.lines(k, state -> HdmiPorts.words(c, state));" not in loader:
        bad.append("HomeLoader: the chips' lines are not PortChip.lines with HdmiPorts.words")
    act = code(read(root, "apps/home/src/org/lumen/home/HomeActivity.java"))
    if "t.setTitle(k.title, k.meta);" not in act:
        bad.append("HomeActivity: a chip's second line is not the card's line (its own state word?)")
    own = r"input_(?:on|standby|asleep|no_signal|not_connected|connected)|nothing_connected"
    common = r"lumen_(connected|asleep|no_signal|not_connected)"
    words = re.compile(r"\b(stateText|devText)\(|R\.string\.(%s|%s)\b" % (own, common))
    for f in java_files(root, "apps/home/src"):
        for w in sorted({x.group(0) for x in words.finditer(code(read(root, f)))}):
            bad.append("%s: words a port state itself (%s)" % (f, w))
    for d in sorted(os.listdir(os.path.join(root, "apps/home/res"))):
        f = "apps/home/res/%s/strings.xml" % d
        if d.startswith("values") and os.path.exists(os.path.join(root, f)):
            for n in re.findall(r'<string name="(%s)"' % own, read(root, f)):
                bad.append("%s: Home's own state word %s is back" % (f, n))
    return bad


@rule
def one_rule(root):
    bad = []
    tv = "apps/tvinput/src/org/lumen/tvinput/"
    st = code(read(root, tv + "PortState.java"))
    for want, why in (("PortRule.classify(", "its state"), ("PortRule.title(", "its name"),
                      ("CecHelper.audioFor(c, s.port)", "the audio system on the port")):
        if want not in st:
            bad.append("PortState does not hand %s to PortRule (%s)" % (why, want))
    for f in java_files(root, tv):
        if not f.endswith("/PortRule.java") and re.search(r"static int classify\(", code(read(root, f))):
            bad.append("%s: a second port state rule" % f)
    w = code(read(root, tv + "HdmiWatcher.java"))
    if "registerAudioDeviceCallback(mArcCallback" not in w or 'PortState.changed(mContext, "arc device "' not in w:
        bad.append("HdmiWatcher: an ARC / eARC audio device event does not recompute the port states")
    if "portText(" in code(read(root, tv + "HdmiInputs.java")):
        bad.append("HdmiInputs.portText is back (a third wording of the port states)")
    return bad


def check(root):
    bad = []
    for r in RULES:
        bad += ["%s: %s" % (r.__name__, b) for b in r(root)]
    return bad


MUTANTS = [
    ("Home reads the framework state again", "apps/home/src/org/lumen/home/HomeActivity.java",
     "mPorts = null;", "mPorts = null; getSystemService(android.media.tv.TvInputManager.class).getInputState(\"x\");"),
    ("Home stops watching", "apps/home/src/org/lumen/home/HomeActivity.java",
     "org.lumen.hdmiports.HdmiPorts.watch(this, mMain, () -> loadSoon(false))", "null"),
    ("Home's own CEC list", "apps/home/src/org/lumen/home/data/InputSource.java",
     "List<HdmiPort> ports = HdmiPorts.read(c);",
     "List<HdmiPort> ports = HdmiPorts.read(c); c.getSystemService(android.hardware.hdmi.HdmiControlManager.class).getConnectedDevices();"),
    ("Home joins our ports from the framework again", "apps/home/src/org/lumen/home/data/InputSource.java",
     "            if (ports != null && ours) continue;", "            if (false) continue;"),
    ("chip's own off rule", "apps/home/src/org/lumen/home/HomeActivity.java",
     "boolean off = org.lumen.home.data.PortChip.off(k.state);", "boolean off = k.state == 4;"),
    ("chip says not connected by itself (2026-11-30)", "apps/home/src/org/lumen/home/HomeActivity.java",
     "t.setTitle(k.title, k.meta);", "t.setTitle(k.title, off ? getString(R.string.input_not_connected) : k.meta);"),
    ("Home words a chip with the framework's words (2026-11-30)", "apps/home/src/org/lumen/home/data/HomeLoader.java",
     "PortChip.lines(k, state -> HdmiPorts.words(c, state));",
     "PortChip.lines(k, state -> InputSource.stateText(c, state));"),
    ("Home words a chip with its own texts", "apps/home/src/org/lumen/home/data/HomeLoader.java",
     "PortChip.lines(k, state -> HdmiPorts.words(c, state));",
     "PortChip.lines(k, state -> c.getString(state == 1 ? R.string.lumen_connected : R.string.lumen_not_connected));"),
    ("Home's own state word back in its texts", "apps/home/res/values/strings.xml",
     "<string name=\"input_wake_hint\">", "<string name=\"input_on\">On</string>\n    <string name=\"input_wake_hint\">"),
    ("Source key reads the framework", "apps/core/lumen-source/src/org/lumen/source/SourceInputs.java",
     "if (p.plugged()) s.connected.add(p.port);",
     "if (c.getSystemService(TvInputManager.class).getInputState(p.inputId) == 0) s.connected.add(p.port);"),
    ("menu opens the old screen", "vendors/xgimi/hal/hidl-gmpf/src/org/lumen/projector/panel/Z9xMenuPages.java",
     "if (menu != null) menu.showHdmiPage();",
     "app.startActivity(new Intent().setClassName(\"org.lumen.tvinput\", \"org.lumen.tvinput.SettingsActivity\"));"),
    ("old screen back", "apps/tvinput/src/org/lumen/tvinput/SettingsActivity.java",
     "Safe.run(TAG, \"redirect\", () -> openMenuPage(this));", "setContentView(new android.widget.TextView(this));"),
    ("page words ON itself", "apps/core/lumen-menu/src/org/lumen/projector/panel/HdmiPage.java",
     "        return HdmiPorts.words(c, p.state);",
     "        return p.state == HdmiPort.ON ? c.getString(R.string.lumen_connected) : HdmiPorts.words(c, p.state);"),
    ("menu row opens nothing", "apps/core/lumen-menu/src/org/lumen/projector/panel/MenuController.java",
     "if (FeatureId.SETTINGS_HDMI == f) { showHdmiPage(); return; }", ""),
    ("a state word that is not a shared text", "apps/core/lumen-hdmiports/src/org/lumen/hdmiports/HdmiPort.java",
     '"lumen_not_connected", "lumen_connected", "lumen_asleep"', '"lumen_not_connected", "lumen_on", "lumen_asleep"'),
    ("hdmiports without the shared texts", "apps/core/lumen-hdmiports/module.conf",
     "depends=lumen-common-strings", "depends="),
    ("words by something else than wordKey", "apps/core/lumen-hdmiports/src/org/lumen/hdmiports/HdmiPorts.java",
     "String key = HdmiPort.wordKey(state);", "String key = state == HdmiPort.ON ? \"lumen_connected\" : \"lumen_not_connected\";"),
    ("PortState decides without the audio system", "apps/tvinput/src/org/lumen/tvinput/PortState.java",
     "            s.audio = CecHelper.audioFor(c, s.port);\n", ""),
    ("a second port rule in the HDMI app", "apps/tvinput/src/org/lumen/tvinput/HdmiInputs.java",
     "    static String defaultLabel(Context c, int portId) {",
     "    static int classify(int x) { return x; }\n\n    static String defaultLabel(Context c, int portId) {"),
    ("no ARC device event", "apps/tvinput/src/org/lumen/tvinput/HdmiWatcher.java",
     "            if (am != null) am.registerAudioDeviceCallback(mArcCallback, mHandler);\n", ""),
]

def _copy(root, tmp):
    """The apps and vendors trees the rules read: sources, module files and string resources (no build output, images,
    fonts)."""
    def skip(d, names):
        return [n for n in names if n in ("build", "assets", "image")
                or n.endswith((".apk", ".png", ".jpg", ".webp", ".ttf"))
                or n.startswith(("drawable", "mipmap", "raw", "font", "anim", "xml", "layout", "color"))]
    shutil.copytree(os.path.join(root, "apps"), os.path.join(tmp, "apps"), ignore=skip)
    if os.path.isdir(os.path.join(root, "vendors")):
        shutil.copytree(os.path.join(root, "vendors"), os.path.join(tmp, "vendors"), ignore=skip)


def mutants(root):
    red = 0
    base = tempfile.mkdtemp(prefix="hdmiports_base.")
    try:
        _copy(root, base)
        if check(base):
            print("FAIL the unmutated copy is red, the mutants would prove nothing: %s" % check(base)[:3])
            return False
        for name, rel, old, new in MUTANTS:
            tmp = tempfile.mkdtemp(prefix="hdmiports_mut.")
            try:
                shutil.rmtree(tmp)
                shutil.copytree(base, tmp)
                p = os.path.join(tmp, rel)
                s = open(p, encoding="utf-8").read()
                if s.count(old) != 1:
                    print("FAIL mutant %s: anchor %d times in %s" % (name, s.count(old), rel))
                    continue
                open(p, "w", encoding="utf-8").write(s.replace(old, new, 1))
                if check(tmp):
                    red += 1
                    print("ok   mutant red: %s" % name)
                else:
                    print("FAIL mutant stays green: %s" % name)
            finally:
                shutil.rmtree(tmp, ignore_errors=True)
    finally:
        shutil.rmtree(base, ignore_errors=True)
    print("%d of %d mutants red" % (red, len(MUTANTS)))
    return red == len(MUTANTS)


def main():
    args = [a for a in sys.argv[1:] if not a.startswith("--")]
    root = args[0] if args else os.path.abspath(os.path.join(os.path.dirname(__file__), "../../../.."))
    bad = check(root)
    for b in bad:
        print("FAIL " + b)
    ok = not bad
    if ok:
        print("ok   lumen-hdmiports guard: one HDMI port state (%d rules)" % len(RULES))
    if "--mutants" in sys.argv:
        ok = mutants(root) and ok
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
