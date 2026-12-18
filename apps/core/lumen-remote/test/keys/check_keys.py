#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Data and wiring checks of "Remote buttons" (apps/core/lumen-remote keys, README.md), no device:

  python3 apps/core/lumen-remote/test/keys/check_keys.py REPO PROBE_OUT

1. The tables (vendors/xgimi/remotes/keys.tsv, fixed_keys.tsv) against the Lumen key layouts: every row with a key code is
   a line of that remote's layout in vendors/xgimi/image/keylayout (the layouts every image installs, X50 and RS30 through
   devices/g0111/image/x50_power_keys.py, tested there).
2. Every remote key a user may change is a global key of the projector app in each framework overlay, and no
   key of the tables or the overlays is one the Android 14 PhoneWindowManager eats before the global keys.
3. The texts: every lumen_remote_keys_* string in every locale of the module, the same %1$d arguments, no dash and no
   semicolon, and a KeyNames case for every key and action name of the tables.
   The projector actions (key_actions.tsv): each action's key is a global key of every framework overlay, and an
   intent action (3D) is declared by the projector apps wherever a device profile offers it.
3b. The icons: every icon KeyIcons draws is a row of tools/icons/icons.tsv and a drawable of apps/core/lumen-icons,
    each action its icon.
4. The wiring: the one handler in each KeyReceiver after its guards and before its own key actions, the screen and
   the key filter in each projector manifest, the settings rows next to the remote pairing, no old app-slot choice.
PROBE_OUT: the output of KeyCodesProbe (KEYCODE values of the platform headers), compared with gen_catalog KEYCODES.
"""
import os
import re
import sys

sys.dont_write_bytecode = True
G = os.path.abspath(sys.argv[1])
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "..", "..", "..", "tools", "devices"))
import menu_layers  # noqa: E402  (menu profiles have one reader, devices/README.md)
sys.path.insert(0, os.path.join(G, "tools", "remotes"))
import gen_catalog  # noqa: E402

bad = []
n = 0


def ok(what, cond):
    global n
    n += 1
    if not cond:
        bad.append(what)


def read(rel):
    return menu_layers.read_text(os.path.join(G, rel))


remotes = {r["id"]: r for r in gen_catalog.read_table()}
fixed = gen_catalog.read_fixed()
keys = gen_catalog.read_keys(remotes=list(remotes.values()), fixed=fixed)
actions = gen_catalog.read_actions(keys=keys)

# 0. key code values: the generator's table = the platform headers (apps/sdk/framework-full-headers.jar)
probe = {}
for line in open(sys.argv[2], encoding="utf-8"):
    name, _, value = line.strip().partition(" ")
    probe[name] = int(value)
for name, value in gen_catalog.KEYCODES.items():
    ok("KEYCODE_%s is %s in the platform headers, %d in gen_catalog" % (name, probe.get(name), value), probe.get(name) == value)

# 1. the tables against the layouts
LINE = re.compile(r"^key\s+(\d+)\s+(\S+)", re.M)
for r in keys:
    if r["remote"] == "keyboard" or r["keycode"] == "-":
        continue
    row = remotes[r["remote"]]
    vid, _, pid = row["vid_pid"].partition(":")
    path = "vendors/xgimi/image/keylayout/Vendor_%s_Product_%s.kl" % (vid, pid)
    if not os.path.isfile(os.path.join(G, path)):
        ok("%s: %s has no Lumen layout %s" % (r["remote"], r["scancode"], path), False)
        continue
    lines = {int(m.group(1)): m.group(2) for m in LINE.finditer(re.sub(r"#.*", "", read(path)))}
    ok("%s %s: %s maps %s to %s (keys.tsv says %s)" % (r["remote"], r["stock_label"], path, r["scancode"],
                                                       lines.get(int(r["scancode"])), r["keycode"]),
       lines.get(int(r["scancode"])) == r["keycode"])
for r in keys:
    if r["bind"] == "no" and r["keycode"] != "-":
        ok("%s %s: a fixed or system key is not offered" % (r["remote"], r["keycode"]),
           all(x["keycode"] != r["keycode"] or x["bind"] == "no" for x in keys))
offered = sorted({r["keycode"] for r in keys if r["bind"] == "app"})
ok("the maintainer's fixed keys are all in fixed_keys.tsv", {"DPAD_UP", "DPAD_DOWN", "DPAD_LEFT", "DPAD_RIGHT", "DPAD_CENTER",
   "HOME", "BACK", "SETTINGS", "TV_MEDIA_CONTEXT_MENU", "SEARCH", "FOCUS", "TV_CONTENTS_MENU", "POWER", "STB_POWER",
   "VOLUME_UP", "VOLUME_DOWN", "VOLUME_MUTE"} <= {r["keycode"] for r in fixed})
ok("keyboard rows offer only F1..F12 and launch keys", all(
    re.fullmatch(r"F([1-9]|1[0-2])", r["keycode"]) or r["keycode"] in ("EXPLORER", "ENVELOPE", "MUSIC", "CALCULATOR",
                                                                        "CONTACTS", "CALENDAR", "BOOKMARK")
    for r in keys if r["remote"] == "keyboard"))
for remote in ("xgimi_rc_3840", "xgimi_rc_3841", "xgimi_rc_3842"):
    ok("%s: its five app keys are offered" % remote, sum(1 for r in keys if r["remote"] == remote and r["bind"] == "app"
                                                        and r["stock_label"].startswith("VIDEO")) == 5)
ok("the stock custom keys 1..4 of the pro remote are offered (stock X50 / RS30 / Titan parity)",
   [r["keycode"] for r in keys if r["remote"] == "xgimi_rc_s3r" and r["bind"] == "app"] == ["MACRO_1", "MACRO_2", "MACRO_3", "MACRO_4"])

# 2. global keys
remote_codes = sorted({r["keycode"] for r in keys if r["bind"] == "app" and r["remote"] != "keyboard"})
# the key routing of the one framework RRO (Z9X, HB, Play 6: feature projector-keys) and the X50 family's own
GLOBAL_OVERLAYS = {"apps/overlays/framework/res/xml/global_keys.xml": "org.lumen.projector/.KeyReceiver",
                   "vendors/xgimi/platforms/mt9681/overlays/framework/res/xml/global_keys.xml": "org.lumen.x50.projector/.KeyReceiver"}
for path, comp in GLOBAL_OVERLAYS.items():
    text = read(path)
    for code in remote_codes:
        ok("%s routes KEYCODE_%s to %s" % (path, code, comp),
           '<key keyCode="KEYCODE_%s" component="%s"' % (code, comp) in text)
    for a in actions:
        if a["keycode"] == "-":
            continue
        ok("%s routes the key of action %s (KEYCODE_%s): the action works on this model" % (path, a["id"], a["keycode"]),
           re.search(r'^\s*<key keyCode="KEYCODE_%s" component="[^"]+"' % a["keycode"], text, re.M) is not None)
# 2b. keys the Android 14 policy eats: PhoneWindowManager.interceptSystemKeysAndShortcuts (LineageOS 21 services.jar of
# the images, read from HB 1.0.10-beta24 on 2026-11-25) returns "consumed" for these key codes before it hands a key to
# the global keys, so a key mapped to one never reaches the projector app nor the app in front. The XGIMI Shortcut key
# was FEATURED_APP_1 and did nothing on any model: the Remote buttons screen never saw it.
POLICY_EATS = {"ALL_APPS", "RECENT_APPS", "SCREENSHOT", "KEYBOARD_BACKLIGHT_DOWN", "KEYBOARD_BACKLIGHT_UP",
               "KEYBOARD_BACKLIGHT_TOGGLE", "STYLUS_BUTTON_PRIMARY", "STYLUS_BUTTON_SECONDARY", "STYLUS_BUTTON_TERTIARY",
               "STYLUS_BUTTON_TAIL"} | {"%s_APP_%d" % (k, i) for k in ("FEATURED", "DEMO") for i in range(1, 5)} \
    | {"VIDEO_APP_%d" % i for i in range(1, 9)}
for r in keys:
    ok("%s %s: KEYCODE_%s is eaten by PhoneWindowManager before the global keys" % (r["remote"], r["scancode"], r["keycode"]),
       r["bind"] != "app" or r["keycode"] not in POLICY_EATS)
for path in GLOBAL_OVERLAYS:
    for code in re.findall(r'^\s*<key keyCode="KEYCODE_([A-Z0-9_]+)"', read(path), re.M):
        ok("%s: global key KEYCODE_%s is eaten by PhoneWindowManager before the global keys" % (path, code),
           code not in POLICY_EATS)

# an intent action: the 3D window of branch quick-3d answers it. Until that merge no app declares it and no device
# profile has its feature, so the action is offered nowhere (KeysTest threeD). After it, both must be there together.

def hb_manifest():
    """The HB manifest: the core one plus its patch (tools/devices/patch_file.py)."""
    import importlib.util
    sp = importlib.util.spec_from_file_location("patch_file", os.path.join(G, "tools/devices/patch_file.py"))
    pf = importlib.util.module_from_spec(sp)
    sp.loader.exec_module(pf)
    return pf.apply(read("apps/LumenProjector/core/AndroidManifest.xml"),
                    read("vendors/xgimi/lines/hb/app/LumenProjector.manifest.diff"))


def manifest(m):
    if m == "apps/LumenProjector":    # the Play 6 manifest is model data of its recipe
        return read("devices/g0058/app/LumenProjector.manifest.xml")
    return hb_manifest() if m == "apps/LumenProjector" else read(m + "/AndroidManifest.xml")

for a in actions:
    if a["intent"] == "-":
        continue
    declared = [m for m in ("apps/LumenProjector/core", "apps/LumenProjector", "apps/LumenProjector", "apps/LumenProjector/host/activity")
                if a["intent"] in manifest(m)]
    profiles = [c for c in sorted(os.listdir(os.path.join(G, "devices")))
                if os.path.isfile(os.path.join(G, "devices", c, "menu.json")) and a["feature"] != "-"
                and '"%s"' % a["feature"] in read("devices/%s/menu.json" % c)]
    ok("action %s: an app that offers it (profiles %s) answers %s (manifests %s)" % (a["id"], profiles, a["intent"], declared),
       not profiles or declared)
    ok("action %s: an intent action is offered only where a device profile says so (feature column)" % a["id"],
       a["feature"] != "-")

# 3. texts
M = os.path.join(G, "apps", "core", "lumen-remote")
STR = re.compile(r'<string name="(lumen_remote_keys_[a-z0-9_]+)">(.*?)</string>', re.S)
base = dict(STR.findall(read("apps/core/lumen-remote/res/values/lumen_strings_keys.xml")))
names = sorted({gen_catalog.key_name(r)[0] for r in keys if r["bind"] == "app"})
for nm in names:
    ok("string lumen_remote_keys_name_%s exists" % nm, "lumen_remote_keys_name_" + nm in base)
src = read("apps/core/lumen-remote/src/org/lumen/remote/keys/KeyNames.java")
for nm in names:
    ok("KeyNames.id has case %s" % nm, 'case "%s": return R.string.lumen_remote_keys_name_%s;' % (nm, nm) in src)
for nm in sorted({gen_catalog.key_name(a)[0] for a in actions}):
    ok("string lumen_remote_keys_do_%s exists" % nm, "lumen_remote_keys_do_" + nm in base)
    ok("KeyNames.actionId has case %s" % nm, 'case "%s": return R.string.lumen_remote_keys_do_%s;' % (nm, nm) in src)
used = set(re.findall(r"R\.string\.(lumen_remote_keys_[a-z0-9_]+)", "".join(
    read(os.path.join("apps/core/lumen-remote/src/org/lumen/remote/keys", f))
    for f in os.listdir(os.path.join(M, "src/org/lumen/remote/keys")))))
ok("every text the code names is in values/", used <= set(base))
for d in sorted(os.listdir(os.path.join(M, "res"))):
    if not d.startswith("values"):
        continue
    got = dict(STR.findall(read("apps/core/lumen-remote/res/%s/lumen_strings_keys.xml" % d)))
    ok("%s has every Remote buttons text" % d, set(got) == set(base))
    for k, v in got.items():
        ok("%s %s: no dash, no semicolon" % (d, k), not re.search("[\u2013\u2014;]", v))
        ok("%s %s: the same arguments as English" % (d, k), re.findall(r"%\d\$d", v) == re.findall(r"%\d\$d", base.get(k, "")))
ru = dict(STR.findall(read("apps/core/lumen-remote/res/values-ru/lumen_strings_keys.xml")))
for k, v in (("title", "Кнопки пульта"), ("assign", "Назначить кнопку"), ("press", "Нажмите кнопку на пульте"),
             ("fixed", "Эту кнопку переназначить нельзя"), ("as_before", "Как было"), ("reset_all", "Сбросить все")):
    ok("Russian %s is the maintainer's text '%s'" % (k, v), ru.get("lumen_remote_keys_" + k) == v)
for k, v in (("youku", "Кнопка Youku"), ("tencent", "Кнопка Tencent Video"), ("iqiyi", "Кнопка iQIYI"),
             ("mango", "Кнопка Mango TV"), ("bilibili", "Кнопка bilibili")):
    ok("Russian name_%s says what is printed on the key: '%s'" % (k, v), ru.get("lumen_remote_keys_name_" + k) == v)
for r in keys:
    if r["bind"] == "app" and r["stock_label"].startswith("VIDEO"):
        ok("%s %s: a logo key's note names what is printed" % (r["remote"], r["stock_label"]), r["note"].startswith("printed: "))

# 3b. icons: the Lumen vector icons the screen draws come from the shared set (apps/core/lumen-icons, its table
# tools/icons/icons.tsv, generated by tools/icons/gen_icons.py); the module keeps no copy of its own
PIN = "10ecc14790612ca8fd164e3f4ffe9c16fc50d5b7"
icon_rows = {}
for line in read("tools/icons/icons.tsv").splitlines():
    if line.strip() and not line.startswith("#"):
        f = line.split("\t")
        ok("tools/icons/icons.tsv row %r has its 5 columns" % line, len(f) == 5 and f[2] in ("0", "1"))
        icon_rows[f[0]] = f
DR = os.path.join(M, "res", "drawable")
ok("no lumen_ic_ copy in the module (the icons come from apps/core/lumen-icons)",
   not [n for n in os.listdir(DR) if n.startswith("lumen_ic_")])
ok("no icon tint copy in the module (res/color of apps/core/lumen-icons)", not os.path.isdir(os.path.join(M, "res", "color")))
icons_src = read("apps/core/lumen-remote/src/org/lumen/remote/keys/KeyIcons.java")
used = sorted(set(re.findall(r"R\.drawable\.lumen_ic_([a-z0-9_]+)", icons_src)))
for name in used:
    ok("KeyIcons names lumen_ic_%s, which is in tools/icons/icons.tsv" % name, name in icon_rows)
    t = read("apps/core/lumen-icons/res/drawable/lumen_ic_%s.xml" % name)
    f = icon_rows.get(name, ["", "", "", "", ""])
    ok("lumen_ic_%s: header names Material Symbols Rounded %s, fill %s, the pin and sha256 %s" % (name, f[1], f[2], f[3]),
       ('Material Symbols Rounded "%s" (weight 400, fill %s)' % (f[1], f[2])) in t and PIN in t and ("sha256 %s." % f[3]) in t)
    ok("lumen_ic_%s: one plain path in the 960 unit box, tinted by lumen_icon_tint" % name,
       t.count("android:pathData=") == 1 and 'android:viewportWidth="960"' in t and "@color/lumen_icon_tint" in t)
for c in ("lumen_icon_tint", "lumen_icon_tint_on"):
    ok("res/color/%s.xml of lumen-icons is there" % c,
       os.path.isfile(os.path.join(G, "apps", "core", "lumen-icons", "res", "color", c + ".xml")))
for a in actions:
    ok("action %s: its icon lumen_ic_%s exists" % (a["id"], a["icon"]), a["icon"] in icon_rows and a["icon"] in used)
    ok("KeyIcons.id has case %s" % a["icon"], 'case "%s": return R.drawable.lumen_ic_%s;' % (a["icon"], a["icon"]) in icons_src)
hdmi_actions = [a for a in actions if a["icon"] == "hdmi"]
for a in hdmi_actions:
    ok("action %s presses the key of its own port (TV_INPUT_HDMI_%s)" % (a["id"], a["hdmi"]),
       a["keycode"] == "TV_INPUT_HDMI_" + a["hdmi"] and a["id"] == "hdmi_" + a["hdmi"])
ok("every action but the HDMI ones has its own icon, the HDMI ones share the port", len(hdmi_actions) == 3
   and len({a["icon"] for a in actions}) == len(actions) - len(hdmi_actions) + 1)

# 4. wiring
HOOK = re.compile(r"org\.lumen\.remote\.keys\.KeyBind\.onGlobalKey\((ctx|c), (ev|e), (isSetupComplete\(ctx\)|true)\)\) return;")
for app, guards, first_action in (
        ("apps/LumenProjector/core/src/org/lumen/projector/KeyReceiver.java",
         ("Family.installing()", "Family.powerKey(", "Family.eyeKey(ev)) return;", "AkOverlay.isActive()"), "handleMic("),
        ("apps/LumenProjector/host/activity/src/org/lumen/x50/projector/KeyReceiver.java",
         ("EXTRA_BEGAN_FROM_NON_INTERACTIVE, false);", "X50Power.key(c, e, beganAsleep);", "        if (beganAsleep) return;"),
         "switch (e.getKeyCode())")):
    text = read(app)
    hooks = list(HOOK.finditer(text))
    ok("%s calls KeyBind.onGlobalKey once" % app, len(hooks) == 1)
    if len(hooks) != 1:
        continue
    at = hooks[0].start()
    for g in guards:
        ok("%s: %s comes before the Remote buttons handler" % (app, g), g in text and text.index(g) < at)
    ok("%s: the handler comes before the key actions (%s)" % (app, first_action), first_action in text and at < text.index(first_action))
for man in ("apps/LumenProjector/core", "apps/LumenProjector", "apps/LumenProjector", "apps/LumenProjector/host/activity"):
    text = manifest(man)
    ok("%s declares KeyBindActivity" % man, 'android:name="org.lumen.remote.keys.KeyBindActivity"' in text)
    svc = re.search(r'<service\s+android:name="org\.lumen\.remote\.keys\.KeyFilterService".*?</service>', text, re.S)
    ok("%s declares KeyFilterService behind BIND_ACCESSIBILITY_SERVICE with its config" % man, svc is not None
       and 'android:permission="android.permission.BIND_ACCESSIBILITY_SERVICE"' in svc.group(0)
       and '@xml/lumen_remote_key_filter' in svc.group(0))
    ok("%s may turn the key filter on (WRITE_SECURE_SETTINGS)" % man, "android.permission.WRITE_SECURE_SETTINGS" in text)
    ok("%s may press an action's key (INJECT_EVENTS)" % man, '<uses-permission android:name="android.permission.INJECT_EVENTS"' in text)
# Pair remote and Remote buttons: two module rows of the shared menu on every model (lumen-menu ModuleScreens), one
# place for every model, no device copy (the X50 family had them on a page of its own until 2026-11-24)
rows = read("apps/core/lumen-menu/src/org/lumen/projector/panel/ModuleScreens.java")
row = rows.find("org.lumen.remote.keys.KeyBindActivity.class")   # through ScreenReturnActivity: BACK comes back to the page
pair = rows.find("org.lumen.remote.RemotePairing.startPairing(c)")
ok("every model: the shared menu opens Remote buttons next to the pairing (lumen-menu ModuleScreens)", 0 <= pair < row and row - pair < 400)
for prof in menu_layers.models(G):
    ok("%s: the profile has Remote buttons" % prof, '"settings.remote_keys": {}' in read("devices/%s/menu.json" % prof))
for f in ("apps/LumenProjector/core/src/org/lumen/projector/panel/SettingsRows.java",
          "apps/LumenProjector/host/activity/src/org/lumen/x50/projector/X50MenuPages.java"):
    ok("%s opens no Remote buttons or pairing of its own" % f, "KeyBindActivity.open(" not in read(f)
       and "RemotePairing.startPairing(" not in read(f))
for f in ("apps/LumenProjector/core/src/org/lumen/projector/AppSlots.java",):
    ok("%s keeps no user choice (Remote buttons owns it)" % f, "chosenPackage" not in read(f) and "setPackage(Context" not in read(f))
ok("module.conf lists the keys package", "packages=org.lumen.remote.keys" in read("apps/core/lumen-remote/module.conf"))
ok("the key filter config filters keys only", 'android:accessibilityFlags="flagRequestFilterKeyEvents"' in
   read("apps/core/lumen-remote/res/xml/lumen_remote_key_filter.xml"))

hook = re.search(r'OK_HOLD = "([a-z_]+)"', read("apps/core/lumen-remote/src/org/lumen/remote/keys/KeyHook.java"))
home = read("apps/home/src/org/lumen/home/HomeActivity.java")
ok("Lumen Home reads the card hold flag KeyHook writes, before its tile menu", hook is not None
   and ('CARD_OK_HOLD = "%s"' % hook.group(1)) in home and "if (!cardHoldsOk()) menuForFocus();" in home)
ok("the key filter writes the card hold flag with the hook", "Settings.Secure.putInt(c.getContentResolver(), KeyHook.OK_HOLD, on ? 1 : 0)"
   in read("apps/core/lumen-remote/src/org/lumen/remote/keys/KeyFilter.java"))

# 5. the remotes' low battery report (lumen-remote LowBattery). With weak batteries an XGIMI BT remote sends scancode 88
#    (HID F12) right after almost every key release and now and then alone (TITAN Noir Max, 000d:3843: after 61 of 64
#    keys in getevent -lt), the IR remote 81. Stock consumes it before any window (XgimiWindowManager: RC_LOW_BATTERY
#    2109 logged only; an unmapped scancode = keyCode 0, consumed by XgimiWindowManagerDomestic; Z9X, HB, X50, TITAN,
#    RS30 services.jar). On Lumen an unmapped scancode reached the window as KEYCODE_UNKNOWN and closed the manual focus
#    overlay after every step. The replay: the user's key, then the report, through every family's layouts (the X50
#    and RS30 images edit them with devices/g0111/image/x50_power_keys.py) and framework overlay: only the user's key may
#    reach the window in front, the report must be a global key of the projector app.
LOW_BATTERY = {"vendors/xgimi/image/keylayout/Vendor_000d_Product_3838.kl": 88,
               "vendors/xgimi/image/keylayout/Vendor_000d_Product_3840.kl": 88,
               "vendors/xgimi/image/keylayout/Vendor_000d_Product_3841.kl": 88,
               "vendors/xgimi/image/keylayout/Vendor_000d_Product_3842.kl": 88,
               "vendors/xgimi/image/keylayout/Vendor_000d_Product_3843.kl": 88,
               "vendors/xgimi/image/keylayout/Vendor_1d5a_Product_c081.kl": 88,
               "vendors/xgimi/image/keylayout/Vendor_3697_Product_0001.kl": 81,
               "devices/g0058/image/keylayout/Vendor_000d_Product_3841.kl": 88}
sys.path.insert(0, os.path.join(G, "devices", "g0111", "image"))
import x50_power_keys  # noqa: E402  (the X50 / RS30 edit of the same layouts)


def kl_map(text):
    m = {}
    for line in text.split("\n"):
        w = line.split("#")[0].split()
        if len(w) >= 3 and w[0] == "key" and w[1].isdigit():
            m[int(w[1])] = w[2]
    return m


def globals_of(path, comp):
    return set(re.findall(r'<key keyCode="KEYCODE_([A-Z0-9_]+)" component="%s"' % re.escape(comp), read(path)))


for kl, sc in sorted(LOW_BATTERY.items()):
    base = read(kl)
    x50 = not kl.startswith("devices/g0058/") and os.path.basename(kl) in x50_power_keys.FILES   # the Play 6 copy: gmpf only
    edited, problems = x50_power_keys.edit(base, os.path.basename(kl)) if x50 else (base, [])
    ok("%s: the X50 edit takes the layout as it is (%s)" % (kl, "; ".join(problems)), not problems)
    ok("%s: no line says the low battery report is dropped (an unmapped scancode is KEYCODE_UNKNOWN to the window)" % kl,
       not re.search(r"(?m)^#\s*key\s+%d\s+(RC|IR)_LOW_BATTERY" % sc, base))
    for path, comp in GLOBAL_OVERLAYS.items():
        if kl.startswith("devices/g0058/") and "mt9681" in path:
            continue                                            # the Play 6 image has the gmpf overlay only
        layout = kl_map(edited if "mt9681" in path else base)
        glob = globals_of(path, comp)
        # the user's LEFT on the manual focus overlay, the remote's report 1 ms after the release, one report alone
        left = min([s for s, k in layout.items() if k == "DPAD_LEFT"] or [105])
        replay = [(left, "down"), (left, "up"), (sc, "down"), (sc, "up"), (sc, "down"), (sc, "up")]
        to_window = []
        for scan, what in replay:
            key = layout.get(scan)
            if key is None or key not in glob:
                to_window.append("%s %s" % (key or "UNKNOWN", what))
        ok("%s on %s: only the user's key reaches the window (%s)" % (kl, path, ", ".join(to_window)),
           to_window == ["DPAD_LEFT down", "DPAD_LEFT up"])
for app, first_rule in (("apps/LumenProjector/core/src/org/lumen/projector/KeyReceiver.java", "Family.motorStop(ctx);"),
                        ("apps/LumenProjector/host/activity/src/org/lumen/x50/projector/KeyReceiver.java", "X50Power.key(")):
    text = read(app)
    at = text.find("org.lumen.remote.keys.LowBattery.take(")
    ok("%s: the low battery report is dropped before every other rule (%s)" % (app, first_rule),
       0 <= at < text.find(first_rule) and text.find("KeyBind.onGlobalKey(") > at)

for b in bad:
    print("FAIL " + b)
print("check_keys: %d checks, %d failed" % (n, len(bad)))
sys.exit(1 if bad else 0)
