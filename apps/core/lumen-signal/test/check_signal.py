#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""lumen-signal checks that need the files, not the JVM (test/run.sh runs it):
1. texts: res/values and res/values-ru hold exactly the SignalText keys, with the same %N$s arguments; plain words
   (no semicolon, no long dash, never DSU, vbmeta or slot); the frame rate row's label apart from the menu's MEMC one;
2. data: every devices/*/signal.tsv names only known HAL items, once each, never the banned vendor calls
   (IGmpf 194 isPlayingHDRVideo, IGmpf 275 light sensor, IGmpf2 252 laser current); every app recipe with module
   lumen-signal ships its model's signal.tsv as assets/lumen_signal/items.tsv; every profile with signal.panel has
   a signal.tsv;
3. readers: the projector apps' SignalReader adapters never name a banned call.
"""
import glob
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
MOD = os.path.dirname(HERE)
G = os.path.abspath(os.path.join(MOD, "..", "..", ".."))
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "..", "..", "tools", "devices"))
import menu_layers  # noqa: E402  (menu profiles have one reader, devices/README.md)
bad = []


def ok(what, cond):
    if cond:
        print("ok   " + what)
    else:
        print("FAIL " + what)
        bad.append(what)


def read(p):
    return menu_layers.read_text(p)


src = read(os.path.join(MOD, "src/org/lumen/signal/SignalText.java"))
all_block = src[src.index("ALL = {"):src.index("};", src.index("ALL = {"))]
names = re.findall(r"\b([A-Z][A-Z0-9_]+)\b", all_block)
consts = dict(re.findall(r"\b([A-Z][A-Z0-9_]+) = \"([a-z0-9_]+)\"", src))
keys = {consts[n] for n in names if n in consts}
ok("SignalText.ALL names every key constant (%d)" % len(consts), keys == set(consts.values()))

texts = {}
for loc in ("values", "values-ru"):
    x = read(os.path.join(MOD, "res", loc, "lumen_signal_strings.xml"))
    texts[loc] = dict(re.findall(r'<string name="lumen_signal_([a-z0-9_]+)">([^<]*)</string>', x))
    ok("%s: exactly the SignalText keys" % loc, set(texts[loc]) == keys)
    for k, v in texts[loc].items():
        if ";" in v or "\u2014" in v or "\u2013" in v or re.search(r"\b(dsu|vbmeta|slot)\b", v, re.I):
            bad.append("%s %s: not plain: %r" % (loc, k, v))
for k in keys & set(texts["values"]) & set(texts["values-ru"]):
    a = sorted(re.findall(r"%\d\$s", texts["values"][k]))
    b = sorted(re.findall(r"%\d\$s", texts["values-ru"][k]))
    if a != b:
        bad.append("arguments differ for %s: %s / %s" % (k, a, b))
ok("texts: plain words, same arguments in English and Russian", not [b for b in bad if "not plain" in b or "arguments" in b])

# the frame rate row (source rate against the chip rate) stands next to the menu's motion smoothing (MEMC) row: two
# labels starting with the same word (Плавность / Плавность движения) read as one setting
for loc in ("values", "values-ru"):
    m = re.search(r'<string name="lumen_m_panel_memc">([^<]*)</string>',
                  read(os.path.join(G, "apps/core/lumen-menu/res", loc, "lumen_strings_menu.xml")))
    cad = texts[loc].get("r_cadence", "")
    ok("%s: frame rate row %r apart from the MEMC row %r" % (loc, cad, m.group(1) if m else None),
       m is not None and cad != "" and cad.split()[0].lower() != m.group(1).split()[0].lower())

items_src = read(os.path.join(MOD, "src/org/lumen/signal/SignalItem.java"))
hal = {t for t, h, b in re.findall(r'\("([a-z_]+)", (true|false), ReadSpeed\.[A-Z_]+, (?:true|false)(?:, (true|false))?\)',
                                   items_src) if h == "true" or b == "true"}
ok("SignalItem: HAL items found (%d)" % len(hal), len(hal) >= 9)
BANNED = re.compile(r"IGmpf 194|IGmpf 275|IGmpf2 252|isPlayingHDRVideo|getCurHwCurrent|LightSensor", re.I)
sys.path.insert(0, os.path.join(G, "tools", "devices"))
import layered  # noqa: E402  (a model's data: its own file, else its family's, devices/README.md)
models = sorted(c for c in os.listdir(os.path.join(G, "devices")) if layered.exists(os.path.join(G, "devices", c, "device.conf")))
have = {c: layered.find(os.path.join(G, "devices", c, "device.conf"), "signal.tsv") for c in models}
ok("signal.tsv of 8 models (%d)" % len([c for c in have if have[c]]), len([c for c in have if have[c]]) >= 8)
devs = sorted(set(p for p in have.values() if p))
for p in devs:
    c = os.path.relpath(os.path.dirname(p), os.path.join(G, "devices"))
    rows = [l.split("\t") for l in read(p).splitlines() if l and not l.startswith("#") and not l.startswith("item\t")]
    toks = [r[0] for r in rows]
    ok("%s: known HAL items, once each" % c, all(t in hal for t in toks) and len(toks) == len(set(toks)) and toks)
    ok("%s: no banned vendor call" % c, not BANNED.search(read(p)))
for j in glob.glob(os.path.join(G, "devices/*/menu.json")):
    c = os.path.basename(os.path.dirname(j))
    if '"signal.panel"' in read(j):
        ok("%s: profile has signal.panel and a signal.tsv" % c, bool(have.get(c)))
sys.path.insert(0, os.path.join(G, "tools", "devices"))
import assemble_app  # noqa: E402
for c, _, rec in assemble_app.all_recipes(G):
    r = assemble_app.recipe_text(G, c, rec)
    if not re.search(r"^module\s+lumen-signal\s*$", r, re.M):
        continue
    want = r"^file\s+%s\s+assets/lumen_signal/items\.tsv\s*$" % re.escape(os.path.relpath(have[c], G) if have.get(c) else "devices/%s/signal.tsv" % c)
    ok("%s: ships devices/%s/signal.tsv" % (os.path.relpath(rec, G), c), re.search(want, r, re.M) is not None)
    ok("%s: names lumen-icons (dependency)" % os.path.relpath(rec, G), re.search(r"^module\s+lumen-icons", r, re.M) is not None)
    ok("%s: names lumen-ui (dependency)" % os.path.relpath(rec, G), re.search(r"^module\s+lumen-ui\s*$", r, re.M) is not None)

#   every class of the apps that implements SignalReader is checked, and each is a *SignalReader.java file; how many
#   the tree decides (the source tree: Z9X and HB, X50 family, Play 6; the public export has no X50 port yet)
IMPL = re.compile(r"\bclass\s+\w+[^{]*\bimplements\b[^{]*\bSignalReader\b")
IFACE = "apps/core/lumen-signal/src/org/lumen/signal/SignalReader.java"
APP_ROOTS = ("apps", "vendors", "support/apps")   # the product apps, the vendor layer, the developer apps (LumenInfo)
readers = sorted(p for a in APP_ROOTS for p in glob.glob(os.path.join(G, a, "**/src/**/*.java"), recursive=True)
                 if "/test/" not in "/" + os.path.relpath(p, G) and IMPL.search(read(p)))
named = sorted(p for a in APP_ROOTS for p in glob.glob(os.path.join(G, a, "**/src/**/*SignalReader.java"), recursive=True)
               if "/test/" not in "/" + os.path.relpath(p, G) and os.path.relpath(p, G) != IFACE)
ok("every SignalReader implementation is a checked *SignalReader.java: %d (%s)"
   % (len(readers), " ".join(os.path.basename(p) for p in readers)), bool(readers) and readers == named)
for p in readers:
    s = read(p)
    calls = re.sub(r"/\*.*?\*/|//[^\n]*", "", s, flags=re.S)
    ok("%s: no banned call" % os.path.relpath(p, G),
       not BANNED.search(calls) and not re.search(r"\b(194|275|252)\b", calls))
# a tester's X50 Ultra with a signal generator (2026-12-01): its input read rounds to 0.1 Hz (23.976 Hz reads 24.0), its
# chip read (179, the receiver's mHz cut to whole Hz) says 23; the X50 family reader reads both at the same moment
hal_reader = read(os.path.join(G, "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/X50SignalReader.java"))
ok("X50 family reader: the input rate narrowed by the chip read of the same moment (SteadyRate.narrowed)",
   "v.rateCenti = SteadyRate.narrowed(s[RATE], v.rateStepCenti, chipCenti(g), SignalValues.STEP_WHOLE_HZ);" in hal_reader
   and "v.rateCenti = s[RATE]" not in hal_reader)
# the apps' video rate is mHz, the HDMI one 1/100 Hz (2026-12-18): the local reads never run with an input on screen
ok("the MT9681 reader reads the local video and panel timing only over the apps (port < 1)",
   re.search(r"case VIDEO: \{[^}]*?if \(port >= 1\) break;", hal_reader, re.S) is not None
   and re.search(r"case PANEL: \{\s*if \(port >= 1\) break;", hal_reader) is not None)
ok("the apps-only items are exactly the two local reads",
   re.search(r"appsOnly\(\) \{ return this == VIDEO \|\| this == PANEL; \}", items_src) is not None)

for b in bad:
    if "not plain" in b or "arguments" in b:
        print("FAIL " + b)
# who has the keys (2026-11-21: OK on the gear of the quick menu over the full panel switched the panel's option)
def src(rel):
    return read(os.path.join(G, rel))


def body(text, start):
    i = text.index(start)
    j, depth = text.index("{", i), 0
    for k in range(j, len(text)):
        depth += {"{": 1, "}": -1}.get(text[k], 0)
        if depth == 0:
            return text[i:k + 1]
    return text[i:]


# HB live audit 2026-11-24: a signal.tsv row the model's HAL client refuses is polled every 2 s for nothing (the HB
# GmpfClient throws NotOnHbException for getOutputTimingInfo, so its chip row never showed and the log filled)
hbc = open(os.path.join(G, "vendors/xgimi/hal/aidl-gmpf/src/org/lumen/projector/hal/GmpfClient.java"), encoding="utf-8").read()
m = re.search(r"OutputTimingInfo getOutputTimingInfo\(\)[^{]*\{([^}]*)\}", hbc)
hb_refuses = bool(m) and "NotOnHbException" in m.group(1)
hbsig = open(os.path.join(G, "vendors/xgimi/lines/hb/signal.tsv"), encoding="utf-8").read()
ok("HB signal.tsv has a chip row only when LumenProjector reads getOutputTimingInfo",
   bool(m) and (not hb_refuses or not re.search(r"^chip\t", hbsig, re.M)))
ok("signal.tsv notes carry no unmeasured picture stall (2026-11-18: UNVERIFIED)",
   not any(re.search(r"stall the picture about", open(f, encoding="utf-8").read())
           for f in glob.glob(os.path.join(G, "devices", "*", "signal.tsv"))))

SIG = "apps/core/lumen-signal/src/org/lumen/signal/"
SEN = "apps/core/lumen-sensors/src/org/lumen/sensors/"
ch = src(SIG + "CardHold.java")
shown_now = body(ch, "private static OkHold.Shown shownNow(boolean askHome)")
ok("CardHold asks who has the keys: OkHold.shown(mode, the panel's own focus, a window of this app, the home screen)",
   "OkHold.shown(card.mode(), card.hasKeys(), KeyHook.appHasKeys(), askHome && HomeScreen.inFront(sApp))" in shown_now
   and "Shown.SHEET" not in shown_now)
# 2026-11-30 (X50 beta24, the sensor card stayed on Home): BACK over the home screen closes the card; the task list
# is read only at the first DOWN of a BACK press, never for the other keys or the long press timer
hook = body(ch, "private static final KeyHook.Hook HOOK = e -> {")
ok("CardHold: the home screen is asked only at a BACK press's first DOWN",
   "shownNow(k == OkHold.Key.BACK && down && e.getRepeatCount() == 0)" in hook
   and "HOLD.timer(shownNow(false), now)" in ch and ch.count("HomeScreen.inFront(") == 1)
ok("CardHold: BACK over the home screen closes the card at once (the filter took the press, no CardKeys)",
   "case CLOSE: card.close(); break;" in ch)
hs = src(SIG + "HomeScreen.java")
ok("HomeScreen: the activity in front (task list) is the default home activity, an alias as its target",
   "getRunningTasks(1)" in hs and "top.equals(home(c))" in hs and "Intent.CATEGORY_HOME" in hs
   and "ri.activityInfo.targetActivity != null ? ri.activityInfo.targetActivity : ri.activityInfo.name" in hs
   and "catch (Throwable e) {\n            return false;" in hs)
ok("CardHold follows the activities of the app at start",
   "followActivities(sApp);" in body(ch, "public static void start(Context c)"))
ok("CardHold: the long press timer never before the filter saw the press",
   "postAtTime(TIMER, OkHold.timerAt(s.due, SystemClock.uptimeMillis()))" in ch)
ok("CardHold: BACK is followed, a held BACK dismisses the card",
   "KeyEvent.KEYCODE_BACK ? OkHold.Key.BACK" in ch and "case HIDE: card.dismiss();" in ch
   and "OkHold.Key k = key(e.getKeyCode());" in hook and "HOLD.key(k, down, e.getRepeatCount()," in hook)
ow = src(SIG + "OverlayWindow.java")
ok("OverlayWindow: the one key rule, only the full sheet takes keys and never while a Lumen panel is in front",
   "private boolean takesKeys() { return shownMode == PanelMode.DETAIL && !folding && !KeyHook.appHasKeys(); }" in ow)
ok("OverlayWindow: the sheet has the keys only with its own window focus and by the rule",
   "public boolean hasKeys() { return shown() && takesKeys() && root.hasWindowFocus(); }" in ow)
ok("OverlayWindow: a sheet is added not focusable while a Lumen panel is in front, asks the focus only by the rule",
   "focusFlags(flags, takesKeys()));" in body(ow, "private WindowManager.LayoutParams params(boolean detail)")
   and "if (takesKeys()) root.requestFocus();" in body(ow, "private boolean add(PanelMode mode)"))
ok("OverlayWindow: a Lumen panel coming or going makes every sheet give up or take back the keys",
   "KeyHook.watch(OverlayWindow::panelsChanged);" in ow
   and "int flags = focusFlags(p.flags, takesKeys());" in body(ow, "private void refreshKeys()")
   and "if (takesKeys()) root.requestFocus();" in body(ow, "private void refreshKeys()"))
ok("OverlayWindow: a held BACK on the card takes the keys through CardKeys", "CardKeys.take(wm, root, gone)" in ow)
ok("OverlayWindow: the card hint always, real icons for hold OK and hold BACK",
   "R.drawable.lumen_ic_radio_on, R.drawable.lumen_ic_arrow_back" in body(ow, "public View cardHint(SignalLook look)"))
for name, panel, window in (("signal", SIG + "SignalPanel.java", SIG + "SignalWindow.java"),
                            ("sensor", SEN + "SensorPanel.java", SEN + "SensorWindow.java")):
    p_, w = src(panel), src(window)
    ok("%s window: no window code of its own, it draws into the shared OverlayWindow" % name,
       "new OverlayWindow(c, " in w and "WindowManager" not in w and "addView(root" not in w
       and "boolean hasKeys() { return w.hasKeys(); }" in w and "void takeKeys(Runnable gone) { w.takeKeys(gone); }" in w)
    ok("%s card: hasKeys is the window's, a held BACK takes the keys then dismisses" % name,
       "public boolean hasKeys() { return sWindow != null && sWindow.hasKeys(); }" in p_
       and re.search(r"sWindow\.takeKeys\(\(\) -> \w+\(TOGGLE\.dismiss\(\)\)\)", p_) is not None)
    ok("%s card: BACK over the home screen closes it as a held BACK would, without taking the keys" % name,
       re.search(r"public void close\(\) \{ \w+\(TOGGLE\.dismiss\(\)\); \}", p_) is not None)
    ok("%s card: the hint always" % name,
       "box.addView(w.cardHint(look)" in w and "boolean hint" not in w and "sHint" not in p_ and "CardHold.hint" not in p_)
ck = src(SIG + "CardKeys.java")
ok("CardKeys: the card window becomes focusable, goes on the press's UP or after GONE_MS",
   "p.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE" in ck and "KeyEvent.ACTION_UP) once.run()" in ck
   and "postDelayed(once, GONE_MS)" in ck)
sw = src(SIG + "SignalWindow.java")
ok("signal card: the pin mark when the option keeps it on screen",
   "if (pinned) top.addView(w.icon(R.drawable.lumen_ic_pin" in sw
   and "sWindow.show(mode, s, popupOn(sApp), pinned, held)" in src(SIG + "SignalPanel.java")
   and "boolean pinned = TOGGLE.pinned()" in src(SIG + "SignalPanel.java"))
ok("signal card: the pin mark follows the option while the card shows",
   "else if (now.visible() && sWindow != null) draw(true);" in body(src(SIG + "SignalPanel.java"), "private static void pinChanged"))
fa = body(ch, "private static void followActivities(Context c)")
oh = src("apps/LumenProjector/core/src/org/lumen/projector/ui/OverlayHost.java")
ok("CardHold: every activity of the app reports its window focus to KeyHook, gone on stop and destroy",
   "addOnWindowFocusChangeListener(" in fa and "has -> KeyHook.windowFocus(a, has)" in fa
   and "onActivityStopped(Activity a) { KeyHook.windowFocus(a, false); }" in fa
   and "KeyHook.windowFocus(a, false);\n            }" in fa)
ok("CardHold: a resumed activity of the app is a Lumen panel in front (KeyHook.front), gone on pause and destroy",
   "onActivityResumed(Activity a) { KeyHook.front(a, true); }" in fa
   and "onActivityPaused(Activity a) { KeyHook.front(a, false); }" in fa
   and "onActivityDestroyed(Activity a) {\n                KeyHook.front(a, false);" in fa)
ok("OverlayHost: a panel with the keys is in front from its show (before its focus) to its dismiss or aside",
   "if ((lp.flags & WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) == 0) KeyHook.front(p, true);" in body(oh, "public boolean show(Panel p)")
   and "KeyHook.front(p, false);" in body(oh, "void dismiss(Panel p, boolean animate)")
   and "KeyHook.front(p, !on && (asideFlags" in body(oh, "public void aside(boolean on)"))
# every overlay window: the shared developer OverlayWindow, a Lumen panel that reports itself in front (KeyHook.front),
# or a window that never takes a key. A new overlay window must be added here with its reason.
OVERLAY_WINDOWS = {
    "apps/core/lumen-signal/src/org/lumen/signal/OverlayWindow.java": "private boolean takesKeys()",
    "apps/LumenProjector/core/src/org/lumen/projector/ui/OverlayHost.java": "KeyHook.front(p, true);",
    "apps/core/lumen-wallcolor/src/org/lumen/wallcolor/WallColorWindows.java": "if (focusable) KeyHook.front(host, true);",
    "apps/LumenProjector/core/src/org/lumen/projector/game/PlayCueView.java": "OverlayHost.passive(ctx,",
    # another app: the Lumen Info overlay is a passive theme window (never a key), since an earlier change
    "support/apps/LumenInfo/src/org/lumen/info/OverlayService.java": "lp = Overlays.passive(this,",
    # the theme's overlay builder: passive windows (notice, signal and source cards) are never focusable, a panel
    # window (Overlays.panel) is a Lumen panel that reports itself in front when it takes the keys (PANEL_WINDOWS)
    "apps/core/lumen-ui/src/org/lumen/ui/theme/Overlays.java":
        "return extra | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE",
    # another app: its own phone prompt, a theme panel only while it asks (the PIN and a note are passive)
    "apps/miracast/src/org/lumen/miracast/PromptOverlay.java":
        "focusable ? Overlays.panel(w, w, flags) : Overlays.passive(",
    # another app: the HDMI plug tip as the stock HDMITipWindowManager, a theme panel only while the tip asks (Back
    # cancels), the open Lumen panels closed first (stock menu hide); the "switch cancelled" card never takes a key
    "apps/tvinput/src/org/lumen/tvinput/PlugTipWindow.java":
        "mLp = Overlays.panel(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,",
    # another app: the updater's "Finishing the update" notice of the last install step (Finish), a theme panel that
    # holds every key a window gets for the seconds of the last copy, then goes (the power key stays the system's)
    "apps/core/lumen-updater/src/org/lumen/updater/FinishScreen.java":
        "WindowManager.LayoutParams lp = Overlays.panel(WindowManager.LayoutParams.MATCH_PARENT,",
    # the autofocus card of an app without an OverlayHost (the MT9681 app): a theme panel while the card is up, it
    # reports itself in front (the HalController apps put the same card into their OverlayHost)
    "apps/LumenProjector/core/src/org/lumen/projector/AfCardWindow.java": "KeyHook.front(card, true);",
}
found = set()
# followlinks: a mutator scratch tree links the modules it does not copy (test/mutate_keys.py)
for dp, _dn, fn in (w for a in APP_ROOTS for w in os.walk(os.path.join(G, a), followlinks=True)):
    for f in fn:
        if f.endswith(".java") and "/test" not in "/" + os.path.relpath(dp, G):
            rel = os.path.relpath(os.path.join(dp, f), G)
            t = open(os.path.join(dp, f), encoding="utf-8").read()
            if re.search(r"(?<!\* )WindowManager\.LayoutParams\.TYPE_APPLICATION_OVERLAY\s*,", t):
                found.add(rel)
ok("every overlay window is the shared OverlayWindow, a panel in front or never focusable: " + str(sorted(found - set(OVERLAY_WINDOWS))),
   found <= set(OVERLAY_WINDOWS))
ok("the listed overlay windows keep their reason in the code: " + str([r for r, n in OVERLAY_WINDOWS.items() if n and n not in src(r)]),
   all(n is None or n in src(r) for r, n in OVERLAY_WINDOWS.items()))
panel_users = sorted(os.path.relpath(os.path.join(dp, f), G)
                     for a in APP_ROOTS for dp, _dn, fn in os.walk(os.path.join(G, a), followlinks=True)
                     for f in fn if f.endswith(".java") and "/test" not in "/" + os.path.relpath(dp, G)
                     and not f == "Overlays.java"
                     and "Overlays.panel(" in open(os.path.join(dp, f), encoding="utf-8").read())
# the key-taking theme overlays (Overlays.panel): OverlayHost (panels in front), the MT9681 app's autofocus card
# window, the developer OverlayWindow, the wall colour windows (a focusable one reports itself in front:
# KeyHook.front), the Miracast prompt of its own app while it asks, the HDMI plug tip of the input app while it asks
# and the updater's finishing notice while the last copy runs, each keeping its reason above
PANEL_WINDOWS = ["apps/LumenProjector/core/src/org/lumen/projector/AfCardWindow.java",
                 "apps/LumenProjector/core/src/org/lumen/projector/ui/OverlayHost.java",
                 "apps/core/lumen-signal/src/org/lumen/signal/OverlayWindow.java",
                 "apps/core/lumen-updater/src/org/lumen/updater/FinishScreen.java",
                 "apps/core/lumen-wallcolor/src/org/lumen/wallcolor/WallColorWindows.java",
                 "apps/miracast/src/org/lumen/miracast/PromptOverlay.java",
                 "apps/tvinput/src/org/lumen/tvinput/PlugTipWindow.java"]   # sorted, as panel_users
ok("only OverlayHost, the MT9681 autofocus card window, OverlayWindow, the wall colour windows, the Miracast prompt, "
   "the HDMI plug tip and the updater's finishing notice build a key-taking theme overlay (Overlays.panel): %s"
   % panel_users,
   panel_users == PANEL_WINDOWS and all(OVERLAY_WINDOWS[r] in src(r) for r in PANEL_WINDOWS))
# the finishing notice (2026-12-02): every key a window gets is held while it is up, Back too (the step cannot
# be left), it asks the focus when added and is removed when the step ends; it starts no activity
fs = src("apps/core/lumen-updater/src/org/lumen/updater/FinishScreen.java")
ok("finishing notice: holds every key while it is up and goes when the step ends",
   "root.setOnKeyListener((v, code, e) -> true);" in body(fs, "private void add()")
   and "root.requestFocus();" in body(fs, "private void add()")
   and "removeView(view);" in body(fs, "private void remove()")
   and "startActivity" not in fs)
# the HDMI plug tip takes the keys as the stock XRMService HDMITipWindowManager does: the open menus close before the
# tip (stock sendXgimiMenuHide: Lumen's OverlayHost panels on the close-system-dialogs broadcast, the activity host on
# the focus loss), only the tip itself is focusable, the "switch cancelled" card is not (stock FLAG_NOT_FOCUSABLE)
pt = src("apps/tvinput/src/org/lumen/tvinput/PlugTipWindow.java")
pt_show = body(pt, "void show(String inputId, Switcher s)")
ok("HDMI plug tip: the open Lumen panels close before the tip takes the keys (stock menu hide)",
   0 <= pt_show.find("hideMenus();") < pt_show.find("mTip.show(")
   and "new Intent(Intent.ACTION_CLOSE_SYSTEM_DIALOGS).putExtra(\"reason\", REASON_MENU_HIDE)"
   in body(pt, "private void hideMenus()")
   and "onCloseSystemDialogs(i.getStringExtra(\"reason\"));" in body(oh, "BroadcastReceiver close = new BroadcastReceiver()")
   and "if (current != null) dismissAll(false);" in body(oh, "void onCloseSystemDialogs(String reason)"))
ok("HDMI plug tip: only the tip takes the keys, the cancelled card never (stock FLAG_NOT_FOCUSABLE)",
   "mLp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;" in body(pt, "public void tip(String name)")
   and "mLp.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;" in body(pt, "public void cancelled()")
   and "requestFocus" not in body(pt, "public void cancelled()"))
ok("no developer overlay keeps a window of its own (SignalWindow, SensorWindow draw into OverlayWindow)",
   not [r for r in found if r.endswith(("SignalWindow.java", "SensorWindow.java"))])
kh = src("apps/core/lumen-remote/src/org/lumen/remote/keys/KeyHook.java")
ok("KeyHook: the keys are a Lumen panel's while a window of the app has the focus or a panel is in front",
   "return !FOCUSED.isEmpty() || !FRONT.isEmpty();" in kh
   and "if (put(FOCUSED, window, focused)) changed();" in kh and "if (put(FRONT, panel, on)) changed();" in kh)
oh = src("apps/LumenProjector/core/src/org/lumen/projector/ui/OverlayHost.java")
root = body(oh, "private final class PanelRoot extends FrameLayout")
ok("OverlayHost: every panel window reports its focus (gained, attached with it, detached)",
   "KeyHook.windowFocus(this, hasFocus);" in body(root, "public void onWindowFocusChanged(boolean hasFocus)")
   and "if (hasWindowFocus()) KeyHook.windowFocus(this, true);" in body(root, "protected void onAttachedToWindow()")
   and "KeyHook.windowFocus(this, false);" in body(root, "protected void onDetachedFromWindow()"))
ok("KeyFilterService asks the module hook first", "KeyHook.take(event) ||" in
   src("apps/core/lumen-remote/src/org/lumen/remote/keys/KeyFilterService.java"))
left = [r for r in (SIG + "OkHold.java", SIG + "CardHold.java", SIG + "SignalPanel.java", SIG + "SignalReceiver.java",
                    SEN + "SensorPanel.java", SEN + "SensorReceiver.java",
                    "apps/core/lumen-remote/src/org/lumen/remote/keys/KeyActions.java")
        if re.search(r"HINT_TIMES|hold_hint_seen|hold_learned|EXTRA_BY_KEY|byKey", src(r))]
ok("no hint counters left (the hint shows always): %s" % left, not left)
for loc in ("values", "values-ru"):
    x = read(os.path.join(MOD, "res", loc, "lumen_signal_strings.xml"))
    hints = re.findall(r'name="lumen_signal_hint_(?:hold|more|gone)">([^<]*)<', x)
    ok("%s: card hint words, no symbol glyphs (icons draw the keys)" % loc,
       len(hints) == 3 and all(re.match(r"^[\w ]+$", h) for h in hints))
# the apps card's three rates, each in its own unit and own words: the film's frames per second, Android's hertz and
# the panel timing's hertz (a Russian card reads "кадр/с" for the film, "Гц" for the two screens, never one for the other)
ru, en = texts["values-ru"], texts["values"]
ok("values-ru: the Video row counts frames, the screen rows hertz",
   ru["fps"] == "%1$s кадр/с" and ru["hz"] == "%1$s Гц" and "fps" in en["fps"] and "Hz" in en["hz"])
ok("values-ru: Video, Android screen and Panel timing are three different words",
   ru["r_video"] == "Видео" and ru["r_screen"] == "Экран Android" and ru["r_panel"] == "Тайминг панели"
   and len({ru["r_video"], ru["r_screen"], ru["r_panel"]}) == 3)
ok("values: Video, Android screen and Panel timing are three different words",
   len({en["r_video"], en["r_screen"], en["r_panel"]}) == 3 and "Android" in en["r_screen"])
# the evidence of the Video row: public APIs only, no vendor call and no audio-manager fallback
ev = src("apps/core/lumen-signal/src/org/lumen/signal/PlaybackEvidence.java")
code = re.sub(r"/\*.*?\*/|//[^\n]*", "", ev, flags=re.S)
ok("PlaybackEvidence: the app in front's own playing session, never the audio manager's players",
   "getActivePlaybackConfigurations" not in code and "AudioManager" not in code and "HomeScreen.top" in code
   and "getActiveSessions" in code)
ok("PlaybackEvidence: no hidden API, no reflection, no vendor call",
   not re.search(r"getClientUid|getPlayerInterfaceId|forName|getDeclaredMethod|Gmpf|DisplayManager|HwBinder|android\.os\.ServiceManager", code))
print(("ok   " if not bad else "FAIL ") + "check_signal: %d problem(s)" % len(bad))
sys.exit(1 if bad else 0)
