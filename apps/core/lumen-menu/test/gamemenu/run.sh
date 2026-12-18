#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Lumen game menu, design A (panel/GmModel is plain Java): sh test/gamemenu/run.sh
# GmModelTest covers the focus map, presets, stock mutex rules, console mapping, frame player timing, capability
# gating and timers. The checks below pin the wiring the tests assume: gear long press, auto show once, HAL calls
# only from GameMenu with the stock argument ranges and a read-back, controller frames, strings, licences, HB drops.
set -eu
T=$(cd "$(dirname "$0")" && pwd)                 # this suite (apps/core/lumen-menu/test/<suite>)
G=$(cd "$T/../../../../.." && pwd)                 # the source tree
# the suite runs against the ASSEMBLED app: lumen-menu + the device app (default the Z9X)
TREE=$(mktemp -d "${TMPDIR:-/tmp}/lumen_menu_tree.XXXXXX")
python3 -B "$G/tools/devices/assemble_app.py" --root "$G" --quiet --device "${MENU_DEVICE:-g0082}" \
  --app "${MENU_APP:-LumenProjector}" --out "$TREE/app" || { echo "FAIL: the app does not assemble"; rm -rf "$TREE"; exit 1; }
HERE=$TREE/app
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d)
trap 'rm -rf "$OUT" "$TREE"' EXIT
G=$(python3 -B "$G/tools/devices/menu_layers.py" --view "$G" "$OUT/menu_view")   # menu profiles as readers see them (devices/README.md)
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" \
  "$HERE/src/org/lumen/projector/panel/GmModel.java" "$T/GmModelTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.projector.panel.GmModelTest
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/layers" \
  "$HERE/src/org/lumen/projector/ui/LayerSet.java" "$T/LayerSetTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT/layers" org.lumen.projector.ui.LayerSetTest
# GmController (keys, redraws, device picture) on host stubs of android.* and of its panel neighbours; R from res/
mkdir -p "$OUT/ctl/gen/org/lumen/projector" "$OUT/ctl/classes"
python3 - "$HERE/res" "$OUT/ctl/gen/org/lumen/projector/R.java" <<'EOF'
import glob, os, sys, xml.etree.ElementTree as ET
names = sorted({e.get('name') for f in glob.glob(os.path.join(sys.argv[1], 'values', '*.xml'))
                for e in ET.parse(f).getroot().iter('string')})
body = ''.join('        public static final int %s = %d;\n' % (n, 0x7f100000 + i) for i, n in enumerate(names))
open(sys.argv[2], 'w').write('package org.lumen.projector;\npublic final class R {\n    public static final class string {\n'
                             + body + '    }\n}\n')
EOF
find "$T/stubs" -name '*.java' | sed 's/.*/"&"/' > "$OUT/ctl/stubs.txt"   # paths with spaces
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/ctl/classes" @"$OUT/ctl/stubs.txt" \
  "$OUT/ctl/gen/org/lumen/projector/R.java" \
  "$HERE/src/org/lumen/projector/panel/GmModel.java" "$HERE/src/org/lumen/projector/panel/GmController.java" \
  "$T/GmControllerTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT/ctl/classes" org.lumen.projector.panel.GmControllerTest
SRC="$HERE/src/org/lumen/projector"
GM="$SRC/panel/GameMenu.java"
IO="$SRC/panel/Z9xGameIo.java"      # the Z9X side of the shared game menu (its HAL calls)
CTL="$SRC/panel/GmController.java"
VIEW="$SRC/panel/GmView.java"
G2="$SRC/hal/Gmpf2Client.java"
B2="$SRC/hal/Gmpf2Base.java"         # the shared IGmpf2 body under it (vendors/xgimi/modules/lumen-gmpf)
HC="$SRC/hal/HalCodes.java"          # the named codes, generated from devices/g0082/hal/codes.tsv
bad=0
fail() { echo "FAIL $1"; bad=1; }
has() { grep -qF -- "$2" "$1" || fail "$3"; }
# game-theme: the stock MENU_THEME row is kept per HDMI port in the menu's preferences, the profile order is the dock order
has "$GM" 'return prefs.getString(themeKey(port), null);' "GameMenu: the menu theme is not read from the preferences"
has "$GM" 'prefs.edit().putString(themeKey(port), token).apply();' "GameMenu: the menu theme is not stored"
has "$GM" 'static String themeKey(int port) { return "theme_hdmi" + port; }' "GameMenu: the menu theme is not kept per HDMI port"
has "$GM" '            sThemes = prefThemes(c);' "GameMenu: install keeps the menu theme only in memory"
has "$VIEW" 'case "t:theme": return R.drawable.lumen_gm_ic_theme;' "GmView: no theme tile icon"
has "$VIEW" 'GmModel.isConsole(ctl.autoTheme) ? ' "GmView: the card's kind follows a picked theme instead of the device"
# a tile's value never runs past its tile: MENU_VALUE, smaller down to MENU_HINT where it needs (QpdLayout.fitSize), a
# value still too wide fades out at its end with a paint gradient (no layer per tile and frame) and stops at its box
has "$VIEW" 'float size = QpdLayout.fitSize(p.measureText(t), boxW, Theme.Text.MENU_VALUE.size, Theme.Text.MENU_HINT.size);' "GmView: a tile value does not fit its tile"
has "$VIEW" 'c.clipRect(x, base - 40, x + boxW, base + 12);' "GmView: a tile value too wide is drawn past its tile"
has "$VIEW" 'float valW = tr.width() - 15 - 8;' "GmView: a tile value's box is not the tile's inner width"
has "$VIEW" 'drawValue(c, ctl.pending.contains(k) ? val + " \u2026" : val, tValue, tr.left + 15, valW, valY);' "GmView: a tile value is drawn without its fit"
has "$VIEW" 'drawValue(c, val, tValueBold, tr.left + 15 + 9, w - 18, valY);' "GmView: a lit tile's value is drawn without its fit"
has "$VIEW" 'float w = Math.min(valW, tValueBold.measureText(val) + 18 + 1);' "GmView: a lit tile's chip is wider than its tile"
has "$VIEW" 'while (size > Theme.Text.MENU_HINT.size && p.measureText(t) > boxW) {' "GmView: a tile value's fit can land just over its box (and fade)"
python3 - "$HERE/src/org/lumen/menu/MenuProfile.java" "$HERE/src/org/lumen/projector/panel/GmModel.java" <<'EOF' || fail "MenuProfile.GAME_ITEMS differs from GmModel.ORDER"
import re, sys
p = re.search(r'GAME_ITEMS = Collections.unmodifiableList\(Arrays.asList\(([^)]*)\)', open(sys.argv[1]).read()).group(1)
g = re.search(r'String\[\] ORDER = \{([^}]*)\}', open(sys.argv[2]).read()).group(1)
names = dict(re.findall(r'(\b[A-Z]+) = "(\w+)"', open(sys.argv[2]).read()))
a = re.findall(r'"(\w+)"', p)
b = [names.get(x.strip(), '?') for x in g.split(',')]
sys.exit(0 if a == b else 1)
EOF
# rs30-menu: the VRR rule reaches GmModel (the unit's own stock value where the device's io reads it, else the profile's
# game_menu.vrr_top_speed), and its refusal has its own text
has "$GM" 'GmModel.setVrrTopSpeed(vrrTopSpeed(io, p.gameVrrTopSpeed()));' "GameMenu: the VRR rule is not installed"
has "$GM" '            unit = io.vrrTopSpeed();' "GameMenu: the unit's own VRR rule is never asked"
has "$GM" '        boolean on = GmModel.vrrRule(unit, profile);' "GameMenu: the VRR rule does not prefer the unit's own value"
has "$GM" '        default Boolean vrrTopSpeed() { return null; }' "GameMenu.Io: a device without its own VRR rule gives none"
has "$SRC/panel/GmController.java" 'case GmModel.R_VRR_SPEED: return app.getString(R.string.lumen_gm_rule_vrr_speed);' "GmController: no text for the VRR speed rule"
has "$SRC/panel/GmController.java" 'case GmModel.R_HDR_SIGNAL: return app.getString(R.string.lumen_gm_rule_hdr_signal);' "GmController: no text for the HDR signal rule"
# the Z9X wiring (its KeyReceiver, App, Z9xGameIo and IGmpf2 client) only on the Z9X; other devices check their own
# side in their suites (HB: apps/LumenProjector/core/test/menu, X50: apps/LumenProjector/host/activity/test)
Z9X=0; [ "${MENU_DEVICE:-g0082}" = g0082 ] && Z9X=1

if [ $Z9X = 1 ]; then
# ---- gear long press (KeyReceiver): the game menu while game mode runs, Android settings otherwise
K="$SRC/KeyReceiver.java"
n=$(grep -c 'Family.gearLong(ctx, () -> {' "$K" || true)
[ "$n" = 1 ] || fail "KeyReceiver: $n gear long press hooks (want 1)"
grep -A3 'Family.gearLong(ctx, () -> {' "$K" | grep -qF 'if (setupDone(ctx, "gear long press")) openTvSettings(ctx);' \
  || fail "KeyReceiver: Android settings no longer the fallback of the long press"
grep -qF 'if (GEAR.down(ev.getRepeatCount(), ev.getDownTime())) gearLong(ctx);' "$K" \
  || fail "KeyReceiver: game menu not on the first repeated DOWN of the gear"
grep -A2 -F 'if (code == Z9xKeys.GEAR_HOLD) {' "$K" | grep -qF 'gearLong(ctx);' \
  || fail "KeyReceiver: the remote's own gear hold (stock MENU 127 / 139) does not open the game menu"
grep -A2 -F 'private static void gearLong(Context ctx) {' "$K" | grep -qF 'Family.gearLong(ctx, () -> {' \
  || fail "KeyReceiver: gearLong is not the game menu"
grep -qF 'org.lumen.projector.panel.ProjectorMenu.gearLong(ctx, fallback);' "$SRC/Family.java" \
  || fail "Family: the gear long press of the Z9X is not the menu's gearLong"
fi
has "$GM" 'if (!hdmiPort(port)) { fallback.run(); return; }' "onGearLong: shows off HDMI"
has "$GM" 'static boolean hdmiPort(int port) { return port >= 1 && port <= (sIo == null ? 2 : sIo.hdmiPorts()); }' \
  "HDMI ports not from the device (Io.hdmiPorts)"
# the gear long press and the remote's game menu key both open only while game mode runs on the HDMI on screen
[ "$(grep -cF -- 'if (Boolean.TRUE.equals(running) && sIo.activePort() == port) show(app, port, false);' "$GM")" = 2 ] || \
  fail "onGearLong / the game menu key: shows without game mode running (55) on the HDMI on screen"
[ $Z9X = 1 ] && has "$IO" 'return p != null && p.length >= 1 && p[0] == 0;' "game mode running is not 55 state 0"
has "$GM" 'sHost.dismissAll();' "a second long press does not close the menu"
# ---- windows only through the PanelHost of install: the overlay host unless the device gives one
has "$GM" 'sHost = host != null ? host : OverlayPanelHost.get(c);' "install: no overlay host by default"
has "$GM" 'if (!sHost.show(p)) { sPanel = null; return; }' "the menu window not shown through the host"
has "$GM" 'CAPS.allow(items(p.gameItems(), sHost.hasStaticLayers()));' \
  "crosshair and frame counter tiles offered by a host without layers over the game"
has "$GM" 'if (out.remove(GmModel.AIM) | out.remove(GmModel.FPS)) {' "a host without layers keeps the crosshair or frame counter"
has "$GM" 'GmModel.setSounds(p.gameSounds().size());' "game sound values not from the profile (game_menu.sound)"
has "$GM" 'private final String[] logged = new String[sources.length];' "CEC log slots fewer than the HDMI ports"
grep -nE 'OverlayHost\.get\(' "$GM" "$SRC/panel/GmOverlays.java" && fail "game menu windows bypass the PanelHost"
awk '/c.scale\(k, k\);/{s=NR} /ctl.overlays.drawUnderMenu\(c\);/{if (s && NR == s + 1) ok=1} END{exit !ok}' "$SRC/panel/GmView.java" \
  || fail "the game layers are not the menu's bottom layer (stock menu covers them)"
has "$SRC/panel/GmOverlays.java" 'paint(c, GmModel.layerAim(menu, moving, aimOn()), GmModel.layerFps(menu, fpsPos()));' \
  "the layer window does not leave the crosshair and frame counter to the open menu"
has "$SRC/panel/GmOverlays.java" 'GameMenu.redraw();' "the menu does not redraw on a new frame rate"
# ---- auto show once on the first game mode entry, auto hide 30 s then, 10 s by the key
has "$GM" 'if (!prefs.getBoolean(K_FIRST_SHOWN, false)) firstPending = true;' "auto show not once"
has "$GM" 'prefs.edit().putBoolean(K_FIRST_SHOWN, true).apply();' "auto show not remembered"
has "$GM" 'if (firstPending && sHost.current() == null) {' "auto show over another panel"
has "$GM" 'show(app, port, true);' "auto show not marked first"
has "$GM" '@Override protected long autoHideMs() { return GmModel.autoHideMs(ctl.first); }' "auto hide not from GmModel"
has "$GM" 'if (!hdmiPort(port) || !screen) {' "watcher reads the HAL with no HDMI session or the screen off"
# the gmpf families' module list installs it (ONE_PROJECTOR step 5: App asks Family.startModules, they run GmpfModules)
[ $Z9X = 1 ] && has "$SRC/GmpfModules.java" 'org.lumen.projector.panel.ProjectorMenu.installGameMenu(app);' "App does not install the game menu"

if [ $Z9X = 1 ]; then
# ---- HAL: the new IGmpf2 calls only from GameMenu, with the stock ranges, each write read back
for m in getVrrState setVrrState getGamePicture setGamePicture getDarkScenes setDarkScenes getGameSound setGameSound; do
  users=$(grep -rlE "\\.$m\\(" "$SRC" --include=*.java | grep -v '/hal/' | sed "s|$SRC/||" | sort | tr '\n' ' ')
  [ "$users" = "panel/Z9xGameIo.java " ] || fail "$m called from: $users(want panel/Z9xGameIo.java only)"
done
has "$HC" 'static final int GMPF2_GET_GAMING_SOUND_EFFECT_MODE = 1;' "IGmpf2 1 code"
has "$HC" 'static final int GMPF2_SET_GAMING_SOUND_EFFECT_MODE = 2;' "IGmpf2 2 code"
has "$HC" 'static final int GMPF2_GET_DARK_BOOST_STATE = 296;' "IGmpf2 296 code"
has "$HC" 'static final int GMPF2_SET_DARK_BOOST_ONOFF = 297;' "IGmpf2 297 code"
has "$HC" 'static final int GMPF2_GET_GAME_PICTURE_MODE = 298;' "IGmpf2 298 code"
has "$HC" 'static final int GMPF2_SET_GAME_PICTURE_MODE = 299;' "IGmpf2 299 code"
has "$HC" 'static final int GMPF2_GET_VRR_ENABLE_STATE = 300;' "IGmpf2 300 code"
has "$HC" 'static final int GMPF2_SET_VRR_MODE_ENABLE = 301;' "IGmpf2 301 code"
# the ranges are in the shared IGmpf2 body (vendors/xgimi/modules/lumen-gmpf), the wire golden of test/wire sends every value
n=$(grep -c 'hdmi(hdmi))' "$B2" || true)
[ "$n" = 7 ] || fail "Gmpf2Base: $n HDMI source range checks (want 7: 310 and 296..301)"
has "$B2" 'private static int hdmi(int v) { return checkRange("hdmi source", v, HDMI_1, HDMI_2); }' "HDMI source not checked"
has "$B2" 'private static final int HDMI_1 = 1, HDMI_2 = 2;' "HDMI source outside 1..2"
n=$(grep -c 'gamePicture(\(mode\|gamePicture\)), hdmi(hdmi))' "$B2" || true)
[ "$n" = 3 ] || fail "Gmpf2Base: $n game picture range checks (want 3: 296, 297, 299)"
has "$B2" 'private static int gamePicture(int v) { return checkRange("game picture", v, 0, GAME_PICTURE_MAX); }' "game picture not checked"
has "$B2" 'public static final int GAME_PICTURE_MAX = 4;' "game picture outside 0..4"
has "$G2" 'checkRange("game sound", mode, GAME_SOUND_OFF, GAME_SOUND_STORY));' "IGmpf2 2 not checked"
has "$G2" 'private static final int GAME_SOUND_OFF = 190, GAME_SOUND_STORY = 192;' "IGmpf2 2 outside 190..192"
has "$B2" 'return wire.i32I32RetI32(key(SET_VRR_MODE_ENABLE), on ? ON : OFF, hdmi(hdmi));' "IGmpf2 301 state not 0/1"
has "$B2" 'private static final int ON = 1, OFF = 0;' "IGmpf2 301 state not 0/1"
has "$IO" 'int back = poll(() -> g2.getVrrState(port), GmModel.VRR, value);' "VRR write not read back"
has "$IO" 'int back = poll(() -> g2.getGamePicture(port), GmModel.PIC, value);' "game picture write not read back"
has "$IO" 'int back = poll(() -> g2.getDarkScenes(p, port) ? 1 : 0, GmModel.DARK, value);' "dark scenes write not read back"
has "$IO" 'int back = poll(g2::getGameSound, GmModel.SND, value);' "game sound write not read back"
has "$IO" 'if (g.getCurrentInputSource() != port) throw new IllegalStateException("696 is not HDMI " + port);' \
  "write without the 696 check"
n=$(grep -c 'if (g.getCurrentInputSource() != port) throw' "$IO" || true)
[ "$n" = 2 ] || fail "Z9xGameIo: $n write paths with the 696 check (want 2: speed and the others)"
has "$IO" 'if (back == value && o != null && o.isTopSpeed()) {' "207 not only after 647 reads top speed"
# the speed read back polls from the main thread (speedPoll): the one sleep of Z9xGameIo is the short read-back poll
# of the other values
n=$(grep -c 'SystemClock.sleep(' "$IO" || true)
{ [ "$n" = 1 ] && grep -qF 'SystemClock.sleep(READ_BACK_POLL_MS);' "$IO"; } \
  || fail "Z9xGameIo: $n sleeps on the HAL thread (want 1, the read-back poll): the speed read back sleeps again"
fi
grep -q 'SystemClock.sleep(100)' "$GM" && fail "GameMenu: the speed read back sleeps on the HAL thread again"
# only the HAL thread talks to the vendor: every client call in panel/Gm* sits inside Hal.query lambdas
grep -nE 'Gmpf(2)?Client\.(get|peek)|HalController' "$SRC"/panel/Gm*.java "$GM" && fail "game menu reaches the HAL outside Hal.query"
# ---- capability gating: a gated item is shown after a read in range, hidden on no answer or a bad read back
has "$CTL" 'c.onNoAnswer(k);' "no answer does not hide a gated item"
has "$CTL" 'c.onRead(k, raw);' "gated read not fed to the capability check"
has "$CTL" 'ok = back != GmModel.BAD && GameMenu.CAPS.onReadBack(key, value, back);' "gated write not checked by its read back"
has "$CTL" 'List<String> tiles() { return GmModel.visibleOrder(GameMenu.CAPS); }' "dock not from the visible items"
has "$VIEW" 'List<String[]> groups = GmModel.visibleGroups(GameMenu.CAPS);' "dock groups not from the visible items"
[ $Z9X = 1 ] && { grep -A1 -F 'if (port == 1 || port == 2) {' "$IO" | grep -qF 'try { s.vrr = g2.getVrrState(port); }' \
  || fail "gated reads without an HDMI port"; }

# ---- frame player: frames by GmModel.frameAt, consoles only; computers get a flat icon
has "$VIEW" 'int f = GmModel.frameAt(now - t0);' "frame player not on GmModel.frameAt"
has "$VIEW" 'try (InputStream in = am.open(GmModel.framePath(theme, f))) {' "frames not from GmModel.framePath"
has "$VIEW" 'Bitmap b = decodeFrame(am, theme, f);' "frame loader not on decodeFrame (the one the harness checks)"
has "$VIEW" 'if (!GmModel.isConsole(theme)) return;' "frames loaded for a computer"
has "$VIEW" 'QpdStyle.Icon i = icon("pc:" + ctl.theme);' "computer icon missing"
has "$VIEW" 'if (sLoader == null) sLoader = SafeHandler.newThread("lumen-gm-frames");' "one frame loader thread per menu"
has "$VIEW" 'String name = ctl.cecName != null ? ctl.cecName : "HDMI " + ctl.port;' "card name not the shown name"
for f in apple windows laptop; do [ -f "$HERE/res/drawable/lumen_gm_ic_$f.xml" ] || fail "no gm_ic_$f icon"; done
grep -q '<target' "$HERE/res/drawable/lumen_gm_ic_apple.xml" "$HERE/res/drawable/lumen_gm_ic_windows.xml" "$HERE/res/drawable/lumen_gm_ic_laptop.xml" \
  && fail "computer icons are animated (flat, no turntable)"
grep -qF 'static final String[] FRAME_THEMES = {TH_PS, TH_XBOX, TH_SWITCH, TH_PAD};' "$SRC/panel/GmModel.java" \
  || fail "GmModel.FRAME_THEMES is not ps, xbox, switch, pad"
[ "$(ls "$HERE/assets/gamemenu" | sort | tr '\n' ' ')" = "pad ps switch xbox " ] \
  || fail "assets/gamemenu holds $(ls "$HERE/assets/gamemenu" | tr '\n' ' ')(want pad ps switch xbox)"
# every frame of every theme: 30 turn + 24 sway, a static WebP (VP8X with alpha, no animation) of 600 x 360, and
# decoded (Pillow, when installed) with a visible controller in it; the same check runs on a built APK (apk_frames.py)
python3 "$T/apk_frames.py" --assets "$HERE/assets/gamemenu" || fail "controller frames"
if [ -n "${GM_APK:-}" ]; then python3 "$T/apk_frames.py" --assets "$HERE/assets/gamemenu" --apk "$GM_APK" || fail "frames in $GM_APK"; fi
# ---- the device picture follows the CEC list while the menu is open (PS5: placeholder first, its name later)
has "$GM" 'if (w != null) w.refreshCec(port);' "show does not read the CEC list again"
has "$GM" 'if (p != null && p.isShowing() && p.ctl.port == port) p.ctl.onSource(s);' "a CEC read does not reach the open menu"
has "$GM" 'if (now - cecAt > (isShowing() ? CEC_MENU_MS : CEC_EVERY_MS)) {' "CEC list not re-read while the menu is open"
has "$GM" 'org.lumen.menu.MenuProfile p = MenuController.profile(c);' "game menu not configured from the profile"
has "$GM" 'CAPS.allow(items(p.gameItems(), sHost.hasStaticLayers()));' "game menu items not limited to the profile"
has "$GM" 'CAPS.gate(p.gameGated());' "game_menu.gated of the profile not applied"
has "$SRC/panel/GmModel.java" 'return (allowed == null || allowed.contains(k)) && (!cap.containsKey(k) || get(k) == CAP_OK);' \
  "an item outside the profile can show"
has "$GM" 'marked = sIo.isConsolePort(port);' "the user's console mark is not a console hint"
[ $Z9X = 1 ] && has "$IO" 'return GameProfile.isConsolePort(app, port);' "the Z9X console mark is not GameProfile's"
has "$CTL" 'boolean hint = consolePort || (snap != null && Boolean.TRUE.equals(snap.allm));' "ALLM is not a console hint"

# ---- licences (CC BY 4.0 credit of the controller models and frames): every app that ships them shows the shared
#      Licences page of the menu from its General page (profile settings.licences -> LicencesPage, one readable row
#      per work), never an own screen
grep -qF '"settings.licences": {}' "$G/devices/${MENU_DEVICE:-g0082}/menu.json" \
  || fail "no Licences row: the profile has no settings.licences"
has "$SRC/panel/MenuController.java" 'if (FeatureId.SETTINGS_LICENCES == f) { push(LicencesPage.build(app)); return; }' \
  "the menu does not open its Licences page"
has "$SRC/panel/LicencesPage.java" 'page.add(new TextRow(app, part).readable());' "the Licences page has no readable credit rows"
! grep -rqF 'LicencesActivity' "$HERE/AndroidManifest.xml" "$HERE/src" "$SRC" || fail "an own Licences screen is back"
L="$SRC/panel/GmLicences.java"
for w in '"PS5 Controller\" by Taohid Animation' '"Xbox One Controller Free\" by paxillop' '"Nintendo Switch OLED\" by Wille Evensson' \
         'https://creativecommons.org/licenses/by/4.0/' 'ps5-controller-b7bb9c5102a04cb0b1966c6d02bad7d6' \
         'xbox-one-controller-free-97fb54c001f84a6896b6ce8eb7a1814d' 'nintendo-switch-oled-aa2c7d815a104accae7709eb39ac2184'; do
  grep -qF -- "$w" "$L" || fail "licences: missing $w"
done

# ---- strings: 17 locales + base, same keys, plain words (no em or en dash, no semicolon), same placeholders
python3 - "$HERE/res" <<'EOF' || bad=1
import os, re, sys, xml.etree.ElementTree as ET
res = sys.argv[1]
for d in (os.path.abspath(res), os.getcwd()):         # the tree of res, else the tree the test runs in
    while d != os.path.dirname(d) and not os.path.isfile(os.path.join(d, "tools/i18n/res_strings.py")):
        d = os.path.dirname(d)
    if os.path.isfile(os.path.join(d, "tools/i18n/res_strings.py")):
        break
sys.path.insert(0, os.path.join(d, "tools/i18n"))
import res_strings  # strings files as the APK resolves them (aliases of lumen-common-strings)
def load(p, all_=False):
    return {e.get('name'): ''.join(e.itertext()) for e in ET.fromstring(res_strings.text(p)).iter('string')
            if all_ or e.get('translatable') != 'false'}
base = load(os.path.join(res, 'values/lumen_strings_gm.xml'))
dirs = sorted(d for d in os.listdir(res) if d.startswith('values-') and os.path.isdir(os.path.join(res, d))
              and os.path.exists(os.path.join(res, d, 'strings.xml')))
bad = 0
if len(dirs) != 17:
    print('FAIL strings: %d locale dirs (want 17): %s' % (len(dirs), dirs)); bad = 1
for d in ['values'] + dirs:
    p = os.path.join(res, d, 'lumen_strings_gm.xml')
    if not os.path.exists(p):
        print('FAIL strings: no %s' % p); bad = 1; continue
    s = load(p, d == 'values')
    if d != 'values' and set(s) != set(base):
        print('FAIL strings: %s keys differ: %s' % (d, sorted(set(s) ^ set(base)))); bad = 1
    for k, v in s.items():
        if re.search('[\u2013\u2014;]', v) or ' - ' in v:
            print('FAIL strings: %s %s has a dash or a semicolon: %r' % (d, k, v)); bad = 1
        if k in base and sorted(re.findall(r'%\d\$[sd]', v)) != sorted(re.findall(r'%\d\$[sd]', base[k])):
            print('FAIL strings: %s %s placeholders differ' % (d, k)); bad = 1
        if not v.strip():
            print('FAIL strings: %s %s empty' % (d, k)); bad = 1
sys.exit(bad)
EOF

# the real-time controller (test/gm3d: reader, framing, motion, the model/strip gate; GM_APK: its assets in the APK)
sh "$T/../gm3d/run.sh" || fail "gm3d"
[ $bad = 0 ] && echo "game menu wiring: ok"
exit $bad
