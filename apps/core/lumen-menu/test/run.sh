#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# lumen-menu host tests: sh apps/core/lumen-menu/test/run.sh [--update]
#  1. every devices/*/menu.json is a valid profile whose adapter names every feature it declares;
#  2. the menu snapshot of every profile equals test/snapshots/<codename>.txt (--update rewrites them: review the diff);
#  3. MenuSpecTest: removing any feature of any profile removes exactly its tiles/rows/hints, broken profiles show
#     no menu at all.
set -eu
HERE=$(cd "$(dirname "$0")/.." && pwd)
G=$(cd "$HERE/../../.." && pwd)
JAVA_HOME=${JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)}
OUT=$(mktemp -d "${TMPDIR:-/tmp}/lumen_menu.XXXXXX")
trap 'rm -rf "$OUT"' EXIT
LAYERS_ROOT=$G   # the layer files themselves (the view below has them merged)
. "$G/apps/core/lumen-testkit/javac_cache.sh"   # jc: javac, reused by the mutators (LUMEN_JAVAC_CACHE)
sh "$G/tools/apps/app" --root "$G" menu-view "$OUT/menu_view"; G=$OUT/menu_view   # the tree with the finished menu of each model
jc "$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" \
  "$HERE"/src/org/lumen/menu/*.java "$HERE"/src/org/lumen/menu/utils/*.java "$HERE/test/MenuSpecTest.java" "$HERE/test/MenuSnapshot.java" \
  "$HERE/test/GearPressTest.java" "$HERE/test/MenuValuesTest.java" "$HERE/test/LampOffTest.java" "$HERE/test/PowerPressTest.java" "$HERE/test/BootKeysTest.java" "$HERE/test/SignalRuleTest.java" "$HERE/test/HdrFormatTest.java" "$HERE/test/HeaderTest.java" "$HERE/test/SliderOffTest.java" \
  "$HERE/test/IrisRuleTest.java" "$HERE/test/FocusGuideTest.java" "$HERE/test/ElderColorRuleTest.java" "$HERE/test/ChoiceStepTest.java" "$HERE/test/OffersTest.java" "$HERE/test/KeystoneStepTest.java" \
  "$HERE/test/GeneralChoicesTest.java" "$HERE/test/chart/ChartTest.java" \
  "$HERE/test/PictureSettingsRuleTest.java" "$HERE/test/LockedRowTest.java" "$HERE/test/HdmiRangeRuleTest.java" "$HERE/test/CustomModesTest.java" "$HERE/test/TitanUxMenuTest.java" "$HERE/test/InputCopyTest.java" \
  "$HERE/test/ProKeyRuleTest.java" "$HERE/test/KeyEntryTest.java" "$HERE/test/BtPairStepTest.java" "$HERE/test/UnlistedValueTest.java" "$HERE/test/TileGateTest.java" "$HERE/test/BesideTest.java" \
  "$HERE"/src/org/lumen/menu/quick/*.java "$HERE/test/quick/QuickTest.java" "$HERE/test/quick/FullLayoutTest.java"
bad=0
# a red check: the summary says RED; with LUMEN_FAIL_FAST=1 (the mutators: test/mutate.py) the run ends at the first one
red() { bad=1; [ "${LUMEN_FAIL_FAST:-}" != 1 ] || { echo "lumen-menu: RED (LUMEN_FAIL_FAST: stopped at the first red check)"; exit 1; }; }
n=0
for j in "$G"/devices/*/menu.json; do
  [ -f "$j" ] || continue
  c=$(basename "$(dirname "$j")")
  n=$((n + 1))
  exp="$HERE/test/snapshots/$c.txt"
  "$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.MenuSnapshot "$j" > "$OUT/$c.txt" || { echo "FAIL $c: invalid profile"; cat "$OUT/$c.txt"; red; continue; }
  if [ "${1:-}" = "--update" ]; then
    cp "$OUT/$c.txt" "$exp"; echo "updated $exp"
  elif [ ! -f "$exp" ]; then
    echo "FAIL $c: no expected snapshot $exp (run with --update and commit it after review)"; red
  elif ! cmp -s "$OUT/$c.txt" "$exp"; then
    echo "FAIL $c: menu snapshot differs from $exp"; diff "$exp" "$OUT/$c.txt" || true; red
  else
    echo "ok   $c: menu snapshot equal"
  fi
done
[ "$n" -gt 0 ] || { echo "FAIL no devices/*/menu.json found"; exit 1; }
# the check of every build (tools/apps/rules.py): every profile names only FeatureId ids, a typo fails it
IDS="$HERE/tools/menu_ids.py"; FID="$HERE/src/org/lumen/menu/FeatureId.java"
if python3 "$IDS" "$FID" "$G"/devices/*/menu.json; then echo "ok   menu_ids: every profile id is a FeatureId"; else red; fi
sed 's/"keystone.ak_now"/"keystone.ak_nwo"/' "$G/devices/g0082/menu.json" > "$OUT/typo.json"
if python3 "$IDS" "$FID" "$OUT/typo.json" 2>/dev/null; then echo "FAIL menu_ids: a typo id passed"; red; else echo "ok   menu_ids: a typo id fails"; fi
sed 's/{"rows": \["keystone.realtime", /{"rows": ["keystone.realtme", /' "$G/devices/g0082/menu.json" > "$OUT/typo2.json"
if cmp -s "$G/devices/g0082/menu.json" "$OUT/typo2.json" || python3 "$IDS" "$FID" "$OUT/typo2.json" 2>/dev/null; then
  echo "FAIL menu_ids: a typo in a stock order row passed"; red
else echo "ok   menu_ids: a typo in a stock order row fails"; fi
sed 's/"picture.black_tuning", "picture.keep_contrast"\]/"picture.black_tunng", "picture.keep_contrast"]/' "$G/devices/g0111/menu.json" > "$OUT/typo3.json"
if cmp -s "$G/devices/g0111/menu.json" "$OUT/typo3.json" || python3 "$IDS" "$FID" "$OUT/typo3.json" 2>/dev/null; then
  echo "FAIL menu_ids: a typo in a row of a stock sub page passed"; red
else echo "ok   menu_ids: a typo in a row of a stock sub page fails"; fi
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.MenuSpecTest "$G" "$G"/devices/*/menu.json || red
# the quick menu editor (pencil): default parity, catalogue snapshot per profile (test/snapshots/quick), storage, repair,
# capacity, every look of every item kind, moves
if [ "${1:-}" = "--update" ]; then "$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.quick.QuickTest "$G" --update || red
else "$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.quick.QuickTest "$G" || red; fi
# a Store module's row beside the stock rows it names (Beside, 2026-12-15): the rule, and where the places of two made-up
# modules put their rows on every model (test/snapshots/places/modules.txt, --update rewrites it: review the diff)
UP=; [ "${1:-}" != "--update" ] || UP=--update
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.BesideTest "$G" "$HERE/test/fixtures/modules" "$HERE/test/snapshots/places/modules.txt" ${UP:+"$UP"} || red
# ...and the menu runs it on every family: the anchors' pages, a family page's shown hook, a section anchor's ride, the
# professional page's keys offering a module row under its one value, no source of remote actions dropping another,
# module rows named by their key (lumen-core ModuleMenu)
BMC="$HERE/src/org/lumen/projector/panel/MenuController.java" BPK="$HERE/src/org/lumen/projector/panel/ProKeys.java"
for w in '            for (Placed x : e.getValue()) place(e.getKey(), x);' \
         '        rowPages.putIfAbsent(row, p);                     // an anchor of rows other modules add (place)' \
         '        if (p != null && hooked.add(p)) p.alsoOnShown(() -> extensionsShown(p, f.id));' \
         '            rec.ride(a.feature, at < 0 ? list.size() : at, views);' \
         '        p.setOnShown(() -> { refresh(); watchSignal(); extensionsShown(p, page.id); });'; do
  grep -qxF -- "$w" "$BMC" || { echo "FAIL beside: MenuController lost: $w"; red; }
done
for w in '        KeyActions.addMore(MORE);' \
         '            keys.add(k != null && AddOnRows.isKey(k) && !AddOnRows.keysAllowed(k) ? null : k);' \
         '        return AddOnRows.isKey(key) ? AddOnRows.keyAction(key) : "do:" + PREFIX + key;'; do
  grep -qxF -- "$w" "$BPK" || { echo "FAIL beside: ProKeys lost: $w"; red; }
done
if grep -q 'KeyActions\.removeMore\|KeyActions\.setMore' "$BPK" "$HERE/src/org/lumen/projector/panel/AddOnRows.java"; then
  echo "FAIL beside: a source of remote actions drops another"; red
fi
grep -qxF '                if (v instanceof Row) ((Row) v).setKey(r.key(module.pkg));' \
  "$G/apps/core/lumen-core/src/org/lumen/core/android/ModuleMenu.java" || { echo "FAIL beside: module rows carry no key"; red; }
# the gear key: one shared press rule (GearPress); that every app runs it is checked by tools/devices/test/keylayout_gear_test.py
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.GearPressTest "$G" || red   # with every profile: the settings button
# BACK on a place a remote key opened closes the menu at once, as stock (KeyEntry, MenuRequest.KEY); the menu window and
# every family's receiver carry it (key_entry_wiring.py); test/ui/key_back_walk.py proves it with keys on the emulator
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.KeyEntryTest || red
if [ -d "$G/vendors/xgimi/hal" ]; then python3 "$HERE/test/key_entry_wiring.py" "$LAYERS_ROOT" || red; fi
# its short press goes to the user's choice (General, Short press of the settings button): the card, or All settings on
# Picture with the focus in its list; a second press closes either; the choice is stored by the menu's own module row
# (test/ui/gear_walk.py proves it with keys on the emulator)
GMC="$HERE/src/org/lumen/projector/panel/MenuController.java" GMS="$HERE/src/org/lumen/projector/panel/ModuleScreens.java"
for w in '        if (GearKeyPrefs.choice(app) == GearKeyChoice.PICTURE) togglePicture();' '        else toggle();'; do
  grep -qxF -- "$w" "$GMC" || { echo "FAIL gear: MenuController.onGearShort lost: $w"; red; }
done
tp=$(awk '/^    private void togglePicture\(\) \{$/ { on = 1 } on { print } on && /^    }$/ { exit }' "$GMC")
for w in '        if (ours() && !panel.isBar()) {' '            host.dismiss(panel);' '        if (refusedPage(MenuSpec.PICTURE)) return;' \
         '        openAll(MenuSpec.PICTURE, rows.isEmpty() ? null : rows.get(0));'; do
  printf '%s\n' "$tp" | grep -qxF -- "$w" || { echo "FAIL gear: Picture settings (togglePicture) lost: $w"; red; }
done
for w in '        if (f == FeatureId.SETTINGS_GEAR_KEY) return true;             // GearKeyPrefs: every app has the gear' \
         '        if (f == FeatureId.SETTINGS_GEAR_KEY) return GearKeyPrefs.get(c);' \
         '            return GearKeyPrefs.set(c, value) && value.equals(GearKeyPrefs.get(c));'; do
  grep -qxF -- "$w" "$GMS" || { echo "FAIL gear: ModuleScreens lost: $w"; red; }
done
grep -qF 'c -> c.token, MenuProfile::gearShortChoice, GearKeyChoice.QUICK_MENU);' \
  "$HERE/src/org/lumen/projector/panel/GearKeyPrefs.java" || { echo "FAIL gear: GearKeyPrefs does not start on the profile's choice"; red; }
# the removed Lumen option Allow picture mode in game mode (game.picture_free): no row, its old file deleted at the
# app's start (GamePictureFreePrefs.forget)
grep -qF 'c.getApplicationContext().createDeviceProtectedStorageContext().deleteSharedPreferences(PREFS);' \
  "$HERE/src/org/lumen/projector/panel/GamePictureFreePrefs.java" || { echo "FAIL game picture option: its old file is not deleted"; red; }
! grep -qF 'picture_free' "$HERE/src/org/lumen/menu/FeatureId.java" || { echo "FAIL game picture option: the row is back"; red; }
# Don't ask to reconnect the remote (settings.remote_quiet, 2026-12-15): the menu's own row on every model, on
# until the user turns it off (lumen-remote RemotePairing.askToReconnect, unset = no prompt as stock; the prompt rule
# itself is proven by lumen-remote's scenarios S39 to S41)
for w in '        if (f == FeatureId.SETTINGS_REMOTE_QUIET) return true;         // RemotePairing: every app with the remote module' \
         '        if (f == FeatureId.SETTINGS_REMOTE_QUIET) return org.lumen.remote.RemotePairing.askToReconnect(c) ? OFF : ON;' \
         '            return org.lumen.remote.RemotePairing.setAskToReconnect(c, OFF.equals(value))' \
         '                    && org.lumen.remote.RemotePairing.askToReconnect(c) == OFF.equals(value);'; do
  grep -qxF -- "$w" "$GMS" || { echo "FAIL remote prompt option: ModuleScreens lost: $w"; red; }
done
# Animation speed (settings.anim_speed, approved 2026-12-15): the menu's own row on every model over Android's three
# animation scales (lumen-system AnimationSpeed, proven by its AnimationSpeedTest), written then read back
for w in '        if (f == FeatureId.SETTINGS_ANIM_SPEED) return true;           // AnimationSpeed: Android settings, every app' \
         '        if (f == FeatureId.SETTINGS_ANIM_SPEED) return AnimationSpeed.get(c);' \
         '            return AnimationSpeed.set(c, value) && value.equals(AnimationSpeed.get(c));'; do
  grep -qxF -- "$w" "$GMS" || { echo "FAIL animation speed: ModuleScreens lost: $w"; red; }
done
# The one statistics row reads and writes device-wide consent, never a family adapter's store.
for w in '        if (f == FeatureId.SETTINGS_STATS) return true;' \
         '        if (f == FeatureId.SETTINGS_STATS) return StatisticsConsent.on(c) ? ON : OFF;' \
         '            return StatisticsConsent.set(c, ON.equals(value)) && StatisticsConsent.on(c) == ON.equals(value);'; do
  grep -qxF -- "$w" "$GMS" || { echo "FAIL statistics consent: ModuleScreens lost: $w"; red; }
done
# No contact with Lumen servers (settings.no_contact, 2026-12-15, promised on AVS): the menu's own row on every
# model over lumen-privacy NoContact (Settings.Global lumen_no_contact; its rule is proven by PrivacyTest), written then
# read back; every Lumen client asks NoContact before it calls a Lumen server (docs/privacy/endpoints.tsv)
for w in '        if (f == FeatureId.SETTINGS_NO_CONTACT) return true;           // NoContact: one Android setting, every app' \
         '        if (f == FeatureId.SETTINGS_NO_CONTACT) return NoContact.on(c) ? ON : OFF;' \
         '            return NoContact.set(c, ON.equals(value)) && NoContact.on(c) == ON.equals(value);'; do
  grep -qxF -- "$w" "$GMS" || { echo "FAIL no contact: ModuleScreens lost: $w"; red; }
done
# Picture HUD (picture.hud, 2026-12-15): the menu's own row on every model in the professional settings, off until
# the user turns it on (HudSwitch); Lumen Core reads it at its start and follows every write (LumenCore, OverlayCaps)
for w in '        if (f == FeatureId.PICTURE_HUD) return true;                   // HudSwitch: the HUD of Lumen Core, every app' \
         '        if (f == FeatureId.PICTURE_HUD) return HudSwitch.get(c);' \
         '            return HudSwitch.set(c, value) && value.equals(HudSwitch.get(c));'; do
  grep -qxF -- "$w" "$GMS" || { echo "FAIL picture HUD: ModuleScreens lost: $w"; red; }
done
for w in '        return prefs(c).getBoolean(KEY, false);' \
         '        if (!"on".equals(token) && !"off".equals(token)) return false;'; do
  grep -qxF -- "$w" "$HERE/src/org/lumen/projector/panel/HudSwitch.java" \
    || { echo "FAIL picture HUD: HudSwitch is not off by default or stores junk: $w"; red; }
done
# a write that was taken is told to Lumen Core, as a write to the device is (FeatureWatch; the behaviour itself:
# test/robolectric MenuReadsTest)
for w in '        if (!write(c, f, value)) return false;' '        FeatureWatch.changed(f, value);'; do
  grep -qxF -- "$w" "$GMS" || { echo "FAIL settings of the menu: ModuleScreens lost: $w"; red; }
done
# a Bluetooth pairing request while a panel of ours is on screen (a tester, Z9X HB beta38: Android's Pair / Cancel prompt
# opened BEHIND the menu window): the menu's own page as stock's own window, a code to type in goes to Android's prompt
# with our panel closed (BtPairStep; the pages of every variant: test/snapshots/bt/bt_pair.txt, --update rewrites it)
if [ "${1:-}" = "--update" ]; then "$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.BtPairStepTest "$HERE" --update || red
else "$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.BtPairStepTest "$HERE" || red; fi
# ...and the menu runs it: one listener for the life of the menu, after lumen-remote's (it takes its own remote first),
# the broadcast stopped only for the menu's page, our panel closed for Android's prompt, a page left unanswered cancels
BPM="$HERE/src/org/lumen/projector/panel/MenuController.java" BPP="$HERE/src/org/lumen/projector/panel/BtPairing.java"
for w in '        new BtPairing(app, pairingHost()).listen();            // a pairing request never opens behind the menu' \
         '            @Override public boolean menuShown() { return ours() && !panel.isBar(); }' \
         '            @Override public boolean otherPanelShown() { return host.current() != null && !menuShown(); }' \
         '            @Override public void closePanels() { host.dismissAll(); }' \
         '        if (panel != null && panel.isShowing() && panel.currentPage() == from) panel.pop();'; do
  grep -qxF -- "$w" "$BPM" || { echo "FAIL bt pairing: MenuController lost: $w"; red; }
done
for w in '    static final int PRIORITY = IntentFilter.SYSTEM_HIGH_PRIORITY - 1;' \
         '            app.registerReceiver(requests, f, Manifest.permission.BLUETOOTH_PRIVILEGED, null, Context.RECEIVER_EXPORTED);' \
         '                BtPairStep.Way w = BtPairStep.way(host.menuShown(), host.otherPanelShown(), variant, key);' \
         '                    if (isOrderedBroadcast()) abortBroadcast();          // no prompt behind the menu' \
         '                    host.closePanels();                                  // Android'"'"'s prompt in front, with the keys' \
         '            p.left(bond);                  // BACK, HOME, auto-hide: unanswered = cancelled' \
         '        pg.setOnShown(() -> p.shown(bond));' \
         '                if (p.pair(bond)) close(p);' \
         '                if (d == null || p == null || !p.ends(d.getAddress(), state)) return;' \
         '                    Log.i(TAG, "confirm " + d.getAddress() + ": " + d.setPairingConfirmation(true));' \
         '                    Log.i(TAG, "cancel " + d.getAddress() + ": " + d.cancelBondProcess());'; do
  grep -qxF -- "$w" "$BPP" || { echo "FAIL bt pairing: BtPairing lost: $w"; red; }
done
awk '/if \(w == BtPairStep.Way.MENU\) \{/ { m = 1 } m && /abortBroadcast/ { print "ok"; exit } /else if \(w == BtPairStep.Way.CLOSE_PANEL\)/ { exit }' "$BPP" \
  | grep -qx ok || { echo "FAIL bt pairing: the broadcast is not stopped in the menu's branch alone"; red; }
if grep -q 'abortBroadcast' "$HERE/src/org/lumen/projector/panel/BtPage.java"; then echo "FAIL bt pairing: the search page stops pairing broadcasts"; red; fi
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.quick.FullLayoutTest || red
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.ElderColorRuleTest || red
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.GeneralChoicesTest || red
# the focus page's remote picture: the model's own remote (vendors/xgimi/remotes/focus_guide.tsv, stock RemoteFocusCell)
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.FocusGuideTest "$G" || red
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.ChartTest "$G" || red
python3 -B "$HERE/test/chart/chart_wiring.py" "$LAYERS_ROOT" > "$OUT/chart_wiring.txt" || { cat "$OUT/chart_wiring.txt"; red; }
# the zoom and shift screen: the stock dial scale, the picture in the panel, the families' wiring
sh "$HERE/test/zoomstage/run.sh" > "$OUT/zoomstage.txt" 2>&1 || { cat "$OUT/zoomstage.txt"; red; }
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.utils.MenuValuesTest || red
# a choice value outside the options it lists names itself (the vendor's game picture, TITAN Noir Max beta25 "..."):
# UnlistedValue, MenuController's placeholder of every choice row, ProBar reads the row
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.UnlistedValueTest "$HERE" || red
# a tile's OK in the window on screen always does its job (TITAN Noir Max beta25: tiles dead until a restart):
# TileGate, MenuController.onTile, QpdPanel; the host side is test/keytools (a waiting window tells its owner)
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.TileGateTest "$HERE" || red
# a stepped choice the device refused shows its value at once (ChoiceStep, HB output row 2026-11-14), a slider step too
# (Z9X HB 2026-11-30: a refused sharpness stayed at 13 under the finger, then fell back to 50 when brightness moved;
# emulator proof with remote keys on one model of every family: test/ui/run_pq.sh)
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.ChoiceStepTest || red
# the step of the four-corner keystone screens: stock per model, 1-pixel steps on demand (KeystoneStep)
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.KeystoneStepTest || red
# the iris moves once per sweep as stock (a test RS30 Flagship 2026-12-06: a click per stop): the page row and the
# quick menu's iris slider rest by ChoiceStep.commitMs, a slider keeps the read-back off until its own commit went
MCF="$HERE/src/org/lumen/projector/panel/MenuController.java"
grep -qxF '                cr.setCommitDelay(ChoiceStep.commitMs(f, CHOICE_COMMIT_MS));   // the iris: one move per sweep' "$MCF" \
  && sed -n '/    private QpdSliderRow choiceSlider(/,/^    }/p' "$MCF" \
    | grep -qxF '        r.setCommitDelay(ChoiceStep.commitMs(f, r.commitDelay()));   // the iris: one move per sweep, as the page row' \
  || { echo "FAIL iris rest: a page row or the quick menu's iris slider does not rest by ChoiceStep.commitMs"; red; }
sed -n '/    private static boolean sliderBusy(SliderRow r) {/,/^    }/p' "$MCF" | grep -qF 'r.commitDelay() + ANSWER_MS' \
  || { echo "FAIL iris rest: a read-back moves the iris slider before its own commit went"; red; }
MC_AFTER=$(sed -n '/    private void after(FeatureId f, String value, ProjectorFeatures.Result r) {/,/^    }/p' \
  "$HERE/src/org/lumen/projector/panel/MenuController.java")
printf '%s\n' "$MC_AFTER" | grep -qxF '        if (ChoiceStep.forget(r.kind)) {                              // a step the device did not take: its value at once' \
  && printf '%s\n' "$MC_AFTER" | grep -qxF '            steppedAt.remove(f);' \
  || { echo "FAIL choice step: MenuController keeps a refused step on the row"; red; }
printf '%s\n' "$MC_AFTER" | grep -qxF '            forgetSlide(f);' \
  || { echo "FAIL slider step: MenuController keeps a refused slider value under the finger"; red; }
sed -n '/    private void forgetSlide(FeatureId f) {/,/^    }/p' "$HERE/src/org/lumen/projector/panel/MenuController.java" \
  | grep -qF 'if (e.getValue() == f && e.getKey() instanceof SliderRow) e.getKey().setTag(null);' \
  || { echo "FAIL slider step: forgetSlide leaves the sliders of the row busy"; red; }
# a list with no order of its own goes round, an ordered one stops (TITAN user 2026-12-01; menu.json "ordered",
# MenuProfile.wraps, ChoiceStep.next; MenuSpecTest checks every profile's lists): every choice row of a profile takes
# the profile's kind, the shared row steps, draws its arrows and lets a held key rest by ChoiceStep, the quick menu's
# row frame draws the arrows of the row's keys (LEFT the previous choice in every language, test/qpd/run.sh rtl)
grep -qxF '                cr.setWraps(profile.wraps(f));                     // named modes go round, levels stop (menu.json "ordered")' \
  "$HERE/src/org/lumen/projector/panel/MenuController.java" \
  || { echo "FAIL choice order: MenuController's choice rows do not take the profile's ordered or going round"; red; }
CR="$LAYERS_ROOT/apps/LumenProjector/core/src/org/lumen/projector/ui/ChoiceRow.java"
sed -n '/    protected boolean onStep(int dir, int repeatCount) {/,/^    }/p' "$CR" \
  | grep -qxF '        changeTo(ChoiceStep.next(index, options.length, dir, ChoiceStep.round(wraps, repeatCount)));' \
  && grep -qxF '    public boolean canStep(int dir) { return ChoiceStep.arrow(index, options.length, dir, wraps); }' "$CR" \
  && grep -qxF '        drawChevronLeft(c, left, cy, focused, !canStep(-1));' "$CR" \
  && grep -qxF '        drawChevronRight(c, right, cy, focused, !canStep(1));' "$CR" \
  || { echo "FAIL choice order: ChoiceRow does not step, draw its arrows or rest a held key by ChoiceStep"; red; }
QRF="$HERE/src/org/lumen/projector/panel/QpdRowFrame.java"
grep -qxF '                drawChevron(c, left, cy, s, true, ch.canStep(-1) ? 1f : 0.3f, f);' "$QRF" \
  && grep -qxF '                drawChevron(c, right - s, cy, s, false, ch.canStep(1) ? 1f : 0.3f, f);' "$QRF" \
  || { echo "FAIL choice order: the quick menu's choice arrows are not those of the row's LEFT and RIGHT"; red; }
# the factory option (menu.json "stock", 2026-12-04): every list the user picks from names it as the factory
# setting, in every language, and the eye tile's switch goes to it when no mode was used yet
for w in '            CheckRow cr = p.add(new CheckRow(app, listLabel(f, o), false, () -> safe("mode " + f, () -> choose(f, o))));' \
         '                        CheckRow cr = p.add(new CheckRow(app, listLabel(f, o), false, () -> safe("radio " + f, () -> choose(f, o))));' \
         '            list.add(p.add(new CheckRow(app, listLabel(f, o), o.equals(cur), () -> safe("radio " + f, () -> choose(f, o)))));' \
         '        return token.equals(profile.stockOption(f)) ? app.getString(R.string.lumen_m_option_factory, l) : l;' \
         '                prefs.getString(KEY_EYE_ON, null), profile.stockOption(FeatureId.EYE));'; do
  grep -qxF -- "$w" "$HERE/src/org/lumen/projector/panel/MenuController.java" || { echo "FAIL factory option: MenuController lost: $w"; red; }
done
for d in "$HERE"/res/values*; do
  grep -qE '<string name="lumen_m_option_factory">%1\$s[^<]+</string>' "$d/lumen_strings_menu.xml" \
    || { echo "FAIL factory option: $(basename "$d") has no lumen_m_option_factory with the option's name"; red; }
done
# a picture slider passes an adapter's gate by its picture.pq row (ProjectorFeatures.offers, FeatureId.row)
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.OffersTest "$G" || red
# section headers never stand without rows: MenuSpec.headerShown, the rule MenuController.apply runs
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.HeaderTest "$G" || red
SMC="$HERE/src/org/lumen/projector/panel/MenuController.java"
for w in '            boolean shown = above == null ? spec.headerShown(e.getValue(), st) : spec.lineShown(above, e.getValue(), st);' \
         '            if (ok) e.getKey().setVisibility(shown ? View.VISIBLE : View.GONE);'; do
  grep -qxF -- "$w" "$SMC" || { echo "FAIL headers: MenuController shows headers by a rule of its own (lost: $w)"; red; }
done
# the Keystone section in each model's stock order (sections.keystone = its stock tree, test/stock/projection_screen.json)
python3 -B "$HERE/test/stock_order.py" "$G" || red
# the Picture section of the X50 family in each model's stock image page order, with its picture settings page
# (sections.picture = its stock tree, test/stock/picture_image.json), the tuning range and the Boost step per tree
# the layers themselves: a row one of them has off with the reason is not part of the shown order
python3 -B "$HERE/test/stock_picture.py" "$LAYERS_ROOT" || red
python3 -B "$HERE/test/stock_modes.py" "$LAYERS_ROOT" || red     # picture mode list per content kind = stock
# the stock line between two groups: no text, drawn as the frame's divider, never opening a page or popup
for w in '        if (MenuSpec.LINE.equals(id)) return "";' \
         '                if (MenuSpec.LINE.equals(g.header)) lineAbove.put(hr, new ArrayList<>(above));' \
         '            if (lineAbove.containsKey(v) && !rowAbove) continue;                // a line never opens the popup' \
         '            if (f != null) rowAbove = true;'; do
  grep -qxF -- "$w" "$SMC" || { echo "FAIL line: MenuController lost: $w"; red; }
done
grep -qxF '                f.setDivider(prev == QpdRowFrame.RADIO && f.kind == QpdRowFrame.NAV || f.isLine());' \
  "$HERE/src/org/lumen/projector/panel/QpdPanel.java" || { echo "FAIL line: the row frames do not draw a line header"; red; }
grep -qxF '        return kind == HEADER && PageAccess.headerText((HeaderRow) row).length() == 0' \
  "$HERE/src/org/lumen/projector/panel/QpdRowFrame.java" \
  && grep -qxF '                && ((HeaderRow) row).getState().length() == 0;' "$HERE/src/org/lumen/projector/panel/QpdRowFrame.java" \
  || { echo "FAIL line: QpdRowFrame.isLine is not the header without text and without a state (signal format)"; red; }
# options that follow the content (stock support lists)
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.SignalRuleTest "$G" || red
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.HdrFormatTest "$G" || red
for w in 'want.removeAll(SignalRule.greyed(profile, f, st));' \
         'pr.get(i).setRowEnabled(!greyed.contains(opts.get(i)));' \
         '}))).setRowEnabled(!greyed.contains(o));' \
         'r.setRowEnabled(val != null && !greyed.contains(opts.get(i)));' \
         'if (SignalRule.greyed(profile, f, state).contains(token)) { refresh(); return; }' \
         'this.signal = new SignalWatch(dev, this::ours, () -> state, this::refresh);'; do
  grep -qF -- "$w" "$SMC" || { echo "FAIL signal rule: MenuController lost: $w"; red; }
done
# picture2: a PAGE row opens a page of the menu's own rows, only when it has a row, after the adapter's refusal check;
# greyed and hidden like a SCREEN row
for w in '                if (sub.rows().isEmpty()) return;                // no row of it the adapter implements: no row' \
         '                row = p.add(new NavRow(app, title, () -> safe("page " + f, () -> openPage(f, sub))));' \
         '            boolean opens = f.kind == FeatureKind.SCREEN || f.kind == FeatureKind.PAGE;' \
         '            if (opens) ((NavRow) v).setRowEnabled(st == null || !st.disabled(f));'; do
  grep -qF -- "$w" "$SMC" || { echo "FAIL pages: MenuController lost: $w"; red; }
done
[ "$(awk '/private void openPage\(FeatureId f, Page page\) \{/ {getline; print; exit}' "$SMC")" = '        Note n = dev.blocked(f, null, state);' ] \
  || { echo "FAIL pages: openPage does not ask the adapter first"; red; }
# sections, popups and the pages of the menu's own rows (picture2: the HDR page follows the content)
[ "$(grep -c 'watchSignal();' "$SMC")" = 3 ] || { echo "FAIL signal rule: the watch does not start on every shown page and popup"; red; }
SW="$HERE/src/org/lumen/projector/panel/SignalWatch.java"
grep -qF 'if (now != null && open.getAsBoolean() && st != null && now != st.format()) reread.run();' "$SW" \
  && grep -qF 'if (!open.getAsBoolean()) return;' "$SW" \
  || { echo "FAIL signal watch: no re-read on a content change, or it polls with the menu closed"; red; }
# the lens iris row and its light level rule (IrisRule): the slider step asks the rule before the device
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.IrisRuleTest "$G" || red
# the stock picture settings page refusal (game mode, AI 10, Performance) every adapter asks (PictureSettingsRule)
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.PictureSettingsRuleTest "$G" || red
for w in '            Note n = feat == null ? null : IrisRule.blocked(profile, feat, state);' \
         '            if (n == null && feat != null) n = dev.blocked(feat, null, state);'; do
  grep -qxF -- "$w" "$SMC" || { echo "FAIL iris rule: MenuController lost: $w"; red; }
done
# while the iris holds the light (TITAN tester 2026-11-30) every light row shows no level and is drawn closed: the
# card and bar slider, the All settings rows and a light tile the user put on the card
for w in '        boolean ok = st != null, held = IrisRule.holdsLight(profile, st), boost = boostOn() && !held;' \
         '            else if (held) r.setRange(lampMin(), lampMax()).setBlank();' \
         '            else r.setRange(lampMin(), IrisRule.lampTop(st, lampMin(), lampMax())).setValue(IrisRule.shownLevel(profile, st));' \
         '                    if (boostOn() || value > IrisRule.lampTop(state, lampMin(), lampMax()) || value < lampMin()) return;' \
         '        if (r.isRowEnabled()) r.setAlpha(LockedRow.alpha(LockedRow.locked(dev, profile, FeatureId.LAMP, st)));' \
         '        for (SliderRow r : pageLamps) applyLampRow(r, st);' \
         '        applyLampRow(lamp, st);' \
         '                boolean held = IrisRule.holdsLight(profile, st);' \
         '                t.setUsable(!held);' \
         '                shown = held ? null : boostOn() ? s(R.string.lumen_m_panel_boost) : v;' \
         '        if (v instanceof Row && ((Row) v).isRowEnabled()) v.setAlpha(LockedRow.alpha(LockedRow.locked(dev, profile, f, st)));'; do
  grep -qxF -- "$w" "$SMC" || { echo "FAIL iris light rows: MenuController lost: $w"; red; }
done
# held, the row's value is blank as stock BrightFactory's setStateText(""), never the dots of a level not read yet:
# in the row, in a tile that shows the row and in the adjustment strip
grep -qxF '        if (r.isBlank()) return "";' "$HERE/src/org/lumen/projector/ui/PageAccess.java" \
  || { echo "FAIL iris light rows: PageAccess.sliderLabel lost the blank value"; red; }
grep -qxF '            if (s.isBlank()) return AdjustStrip.Item.slider(s.getTitle(), s.getMin(), s.getMax(), s.getMin(), true, "", false);' \
  "$HERE/src/org/lumen/projector/panel/AdjustMode.java" || { echo "FAIL iris light rows: the strip lost the blank value"; red; }
# a locked row never shows a value the device did not take (a tester's HB, beta15, AI mode: the colour temperature row
# stepped Standard / Movie under the refusal): a slider or choice step asks the adapter BEFORE the row moves, a refusal
# at the commit drops the step and the slider's touch at once
for w in '        if (step && (f instanceof SliderRow || f instanceof ChoiceRow)) {' \
         '            steppedAt.remove(f);                              // a refused step shows the device value at once' \
         '                    if (n != null) { row.setTag(null); note(n, f); refresh(); return; }   // the device value back at once'; do
  grep -qxF -- "$w" "$SMC" || { echo "FAIL locked row: MenuController lost: $w"; red; }
done
[ "$(awk '/private void choose\(FeatureId f, String token\) \{/ { on = 1 } on && /dev.blocked\(f, token, state\)/ { getline; getline; print; exit }' "$SMC")" \
  = '            steppedAt.remove(f);                              // a refused step shows the device value at once' ] \
  || { echo "FAIL locked row: choose does not drop the refused step first"; red; }
# ...and looks closed (2026-11-15: the rows looked fully active in AI): every enabled row of the menu takes the
# stock disabled alpha while the adapter's locked hook (the shared PictureSettingsRule) closes it, keeps its focus
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.LockedRowTest || red
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.HdmiRangeRuleTest || red
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.CustomModesTest || red
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.InputCopyTest || red
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.TitanUxMenuTest "$G" || red
# remote keys given one professional picture setting (2026-11-30): the rule, every row of each profile page
# (PRO_KEYS_TABLE=path keeps the per-model table), the device pages through test/prokeys/pages.py
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.ProKeyRuleTest "$G" ${PRO_KEYS_TABLE:+"$PRO_KEYS_TABLE"} || red
python3 -B "$HERE/test/prokeys/pages.py" "$LAYERS_ROOT" || red
grep -qxF '        if (v instanceof Row && ((Row) v).isRowEnabled()) v.setAlpha(LockedRow.alpha(LockedRow.locked(dev, profile, f, st)));' "$SMC" \
  || { echo "FAIL locked row: MenuController.apply does not draw closed rows dimmed"; red; }
# (one row's look in applyRow, called for every row and every twin of a row moved onto a second page)
grep -qxF '        for (Map.Entry<FeatureId, View> e : rows.entrySet()) applyRow(e.getKey(), e.getValue(), st);' "$SMC" \
  && [ "$(awk '/    private void applyRow\(FeatureId f, View v, MenuState st\) \{/ { on = 1 } on && /LockedRow.alpha\(/ { print "in"; exit } on && /^    }$/ { exit }' "$SMC")" = in ] \
  || { echo "FAIL locked row: the closed look is not in the loop over every row"; red; }
# the stock "Turn off screen" (LampOff): one key and recovery rule for every app that offers lamp.off
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.LampOffTest || red
# the remote power key an app receives (X50 family): one shared rule (PowerPress) and the stock power menu items
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.PowerPressTest || red
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.BootKeysTest "$HERE/test" || red
# its hold is the Z9X HB one (one behaviour everywhere): PowerPress.HOLD_MS = LumenProjector PowerKey.LONG_PRESS_MS
ZPK="$G/apps/LumenProjector/core/src/org/lumen/projector/power/PowerKey.java"
if [ -f "$ZPK" ]; then
  z=$(sed -n 's/.*static final long LONG_PRESS_MS = \([0-9]*\);.*/\1/p' "$ZPK")
  m=$(sed -n 's/.*public static final long HOLD_MS = \([0-9]*\);.*/\1/p' "$HERE/src/org/lumen/menu/PowerPress.java")
  if [ -n "$z" ] && [ "$z" = "$m" ]; then echo "ok   power hold = the Z9X HB hold ($m ms)"
  else echo "FAIL power hold '$m' ms, the Z9X HB PowerKey holds '$z' ms"; red; fi
fi
# the shortest wake is the Z9X HB wake echo: PowerPress.WAKE_ECHO_MS = PowerKey.WAKE_GUARD_MS
if [ -f "$ZPK" ]; then
  z=$(sed -n 's/.*static final long WAKE_GUARD_MS = \([0-9]*\);.*/\1/p' "$ZPK")
  m=$(sed -n 's/.*public static final long WAKE_ECHO_MS = \([0-9]*\);.*/\1/p' "$HERE/src/org/lumen/menu/PowerPress.java")
  if [ -n "$z" ] && [ "$z" = "$m" ]; then echo "ok   wake echo = the Z9X HB wake echo ($m ms)"
  else echo "FAIL wake echo '$m' ms, the Z9X HB PowerKey guards '$z' ms"; red; fi
fi
# the brightness slider: LEFT at its minimum asks like Boost (SliderOff), LEFT again while the hint is up goes the
# "Turn off screen" row's own way (menu closes first), lamp.off only. Boost asks through the same PressAgain
# lamp.off is a row of the base profile: every model with a light level offers it unless one of its layers switches it
# off with the reason, so the models that must ask come from the layers, not from a list here
LAMP_OFF_MODELS=$(python3 -B - "$LAYERS_ROOT" <<'PY'
import glob, os, sys
sys.path.insert(0, os.path.join(sys.argv[1], "tools", "apps"))
import lumen_apps
out = []
for p in sorted(glob.glob(os.path.join(sys.argv[1], "devices", "*", "menu.json"))):
    if not lumen_apps.is_menu(p):
        continue
    layers = lumen_apps.chain(p)
    if "lamp.off" not in (layers[0][1].get("features") or {}):
        sys.exit("lamp.off is not a row of the base profile %s" % layers[0][0])
    off = [why for _, d in layers for r, why in (d.get("off") or {}).items() if r == "lamp.off"]
    if "lamp" in lumen_apps.menu(p).get("features", {}) and not (off and all(off)):
        out.append(os.path.basename(os.path.dirname(p)))
print(" ".join(out))
PY
) || { echo "FAIL lamp.off models: $LAMP_OFF_MODELS"; red; }
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.menu.SliderOffTest "$G" "$LAMP_OFF_MODELS" || red
# the options Lumen adds (Full frame to black, Dynamic laser) ship off on every model (2026-12-10):
# a profile lists them only where the projector app is the MT9681 family build, whose adapter reads them from
# the picture store as off when nothing is stored and keeps the user's stored choice across app starts
# (TitanUxTest blackFrame / dynamicLight on every MT9681 model, BlackFrameTest); every other family has no such row
# and its adapter names neither option
python3 -B - "$LAYERS_ROOT" <<'PY' || red
import glob, os, sys
root = sys.argv[1]
sys.path.insert(0, os.path.join(root, "tools", "apps"))
import lumen_apps
projector = {m: f for m, a, f in lumen_apps.all_recipes(root) if a == "LumenProjector"}
OPTIONS = ("picture.black_frame", "picture.dynamic_light")
ENGINE = "vendors/xgimi/platforms/mt9681/app/LumenProjector.layers"
bad, fams = 0, {}
for p in sorted(glob.glob(os.path.join(root, "devices", "*", "menu.json"))):
    if not lumen_apps.is_menu(p):
        continue
    code = os.path.basename(os.path.dirname(p))
    rows = [o for o in OPTIONS if o in lumen_apps.menu(p).get("features", {})]
    rcp = projector.get(code, "")
    fam = os.path.relpath(rcp, root) if rcp else "no projector app"
    fams.setdefault(fam, []).append(code)
    if rows and fam != ENGINE:
        print("FAIL %s: %s in the profile, but its projector app is %s (no off-by-default engine)" % (code, " ".join(rows), fam))
        bad = 1
for d in ("vendors/xgimi/hal/hidl-gmpf", "vendors/xgimi/hal/aidl-gmpf", "vendors/xgimi/hal/play6-hidl", "vendors/jmgo/hal/jmgo-hidl"):
    for f in glob.glob(os.path.join(root, d, "**", "*.java"), recursive=True):
        if "PICTURE_BLACK_FRAME" in open(f, encoding="utf-8").read() or "PICTURE_DYNAMIC_LIGHT" in open(f, encoding="utf-8").read():
            print("FAIL %s names a Lumen option the menu of its family does not offer" % os.path.relpath(f, root))
            bad = 1
for fam, codes in sorted(fams.items()):
    print("ok   Lumen options off by default: %s (%d models)%s" % (fam, len(codes), "" if fam == ENGINE else ": no such row"))
sys.exit(bad)
PY
LMC="$HERE/src/org/lumen/projector/panel/MenuController.java"
lw() { grep -qxF -- "$1" "$LMC" || { echo "FAIL lamp slider: MenuController lost: $2"; red; }; }
lw '            switch (sliderOff.edge(has(FeatureId.LAMP_OFF), row.isKnown() ? row.getValue() : null, row.getMin(), dir, 0,' \
  "the edge asks SliderOff with the profile's lamp.off"
lw '                case HINT: host.note(IconText.keys(app, s(R.string.lumen_m_lamp_off_press_again))); return true;' "the first LEFT shows the hint"
lw '                case OFF: safe("lamp off", () -> action(FeatureId.LAMP_OFF)); return true;' "the second LEFT runs lamp.off"
lw '            FeatureId.LAMP_OFF);' "lamp.off closes the menu first"
lw '    private final SliderOff sliderOff = new SliderOff(Theme.Motion.XGIMI_NOTIFY_SLIDE + Theme.Motion.XGIMI_NOTIFY_HOLD);' \
  "the second LEFT counts while the hint is on screen"
lw '        if (down) sliderOff.key(onLamp && k == towardsStart);    // any other key drops the light-off question' \
  "any other key drops the question"
lw '    private final PressAgain boostAsk = new PressAgain(BOOST_PRESS_WINDOW_MS);' "Boost asks through PressAgain"
lw '        int sliderDir = !onLamp ? 0 : k == towardsEnd ? 1 : k == towardsStart ? -1 : 0;' \
  "the Boost question's keys: towards the end enters, towards the start leaves"
lw '        if (down) boostAsk.key(sliderDir);    // any other key drops the Boost question too' \
  "any other key drops the Boost question"
# a device top below the profile's top (f/5.5 and f/7 under Allow lowering brightness) is the stock
# light: the Boost step never follows it (IrisRule.boostPastEnd, IrisRuleTest)
lw '                    && IrisRule.boostPastEnd(state, lampMin(), lampMax())) {' \
  "the Boost step only past the profile's own top, never past a device top"
# x50fam-parity: the TITAN rainbow reduction mode is the stock page's two radio rows under the switch, so Enhanced stays
# listed and grey in Boost (a stepping row drops a greyed option); choosing the mode shown sends nothing
grep -qxF '    static final Set<FeatureId> INLINE_RADIOS = set(FeatureId.PROJECTION_MODE, FeatureId.PICTURE_ANTI_RBE_MODE);' "$LMC" \
  || { echo "FAIL rainbow mode: not the stock radio rows (MenuController.INLINE_RADIOS)"; red; }
grep -qxF '            FeatureId.PICTURE_3D, FeatureId.PICTURE_ANTI_RBE_MODE);' "$LMC" \
  || { echo "FAIL rainbow mode: the mode shown is sent again (MenuController.SKIP_SAME)"; red; }
# x50-picture-stock: the light level row of a section page (the stock image page starts with it) is the card slider's
# twin: the same steps, light-off edge and Boost step, one key rule for both
lw '                    addLampRow(p);                            // the light slider (the lamp page: its tile look opens it)' "a page's light level row is the slider's twin"
lw '        boolean onLamp = isLamp(f);' "the keys ask whether the focus is on a light slider"
lw '    private boolean isLamp(View v) { return v != null && (v == lamp || pageLamps.contains(v)); }' "the page twins are light sliders"
[ "$(grep -cxF '        wireLamp(r);' "$LMC")" = 1 ] && [ "$(grep -cxF '                wireLamp(lamp);' "$LMC")" = 1 ] \
  || { echo "FAIL lamp slider: the card slider and its page twins are not wired by one method"; red; }
[ "$(grep -cxF '        for (SliderRow r : pageLamps) applyLampRow(r, st);' "$LMC")" = 1 ] && [ "$(grep -cxF '        applyLampRow(lamp, st);' "$LMC")" = 1 ] \
  || { echo "FAIL lamp slider: the page twins do not show the card slider's value"; red; }
# a slider whose profile range goes below 0 is two-way (stock TwoTowardProgressComponent, the dynamic black level
# tuning -40..40): its value shows its sign, the fill grows from 0 (apps/LumenProjector/core SliderRow)
lw '                if (lo < 0) sr.setFormatter(v -> v > 0 ? "+" + v : Integer.toString(v));   // a two-way slider, 0 in the middle' \
  "a two-way slider shows the sign of its value"
SRW="$G/apps/LumenProjector/core/src/org/lumen/projector/ui/SliderRow.java"
if [ -f "$SRW" ]; then
  for w in '            if (min < 0 && max > 0) {                 // a two-way slider (stock TwoTowardProgressComponent): from 0' \
           '                r.left = Math.min(zero, at);' '                r.right = Math.max(zero, at);'; do
    grep -qxF -- "$w" "$SRW" || { echo "FAIL two-way slider: SliderRow lost: $w"; red; }
  done
  for w in '        if (blank) return "";' '        blank = false;'; do
    grep -qxF -- "$w" "$SRW" || { echo "FAIL blank slider: SliderRow lost: $w"; red; }
  done
fi
first=$(awk '/private boolean onKey\(KeyEvent ev\) \{/ { on = 1 } on && /boostAsk\.key\(/ { print "key"; exit } on && /return / { print "return"; exit }' "$LMC")
[ "$first" = key ] || { echo "FAIL boost: a key can leave onKey before it drops the Boost question"; red; }
lw '        if (boostAsk.press(dir, SystemClock.uptimeMillis())) {' "Boost answers through PressAgain"
first=$(awk '/private boolean onKey\(KeyEvent ev\) \{/ { on = 1 } on && /sliderOff\.key\(/ { print "key"; exit } on && /return / { print "return"; exit }' "$LMC")
[ "$first" = key ] || { echo "FAIL lamp slider: a key can leave onKey before it drops the light-off question"; red; }
[ "$(grep -A1 -xF '            boostAsk.cancel();' "$LMC" | tail -1)" = '            sliderOff.cancel();' ] \
  || { echo "FAIL lamp slider: a closed menu keeps the Boost or the light-off question"; red; }
# the slider's hints in every language: the arrow of the key towards the slider's start (light off, leaving Boost) or
# its end (Boost); Arabic mirrors the slider (Row swaps LEFT and RIGHT), so its arrows point the other way
if python3 - "$HERE/res" <<'PY'
import glob, os, sys
import xml.etree.ElementTree as ET
HINTS = {"lumen_m_lamp_off_press_again": ("lumen_strings_v3.xml", "start"),
         "lumen_m_panel_boost_leave_press_again": ("lumen_strings_v3.xml", "start"),
         "lumen_m_panel_boost_press_again": ("lumen_strings_v3.xml", "end"),
         "lumen_m_panel_lamp_hint": ("lumen_strings_menu.xml", "end")}
bad = []
dirs = sorted(glob.glob(os.path.join(sys.argv[1], "values*")))
for d in dirs:
    loc = os.path.basename(d)
    for name, (f, towards) in HINTS.items():
        p = os.path.join(d, f)
        t = [e.text or "" for e in ET.parse(p).getroot() if e.get("name") == name] if os.path.isfile(p) else []
        left = (towards == "start") != (loc == "values-ar")
        arrow, wrong = ("\u2190", "\u2192") if left else ("\u2192", "\u2190")
        if len(t) != 1 or arrow not in t[0] or wrong in t[0]:
            bad.append(loc + ": " + name + " without " + arrow)
        elif any(c in t[0] for c in "\u2014\u2013;\uff1b"):
            bad.append(loc + ": " + name + " has a dash or a semicolon")
if len(dirs) != 18:
    bad.append("%d values dirs, want 18 (17 languages, pt and pt-rBR)" % len(dirs))
for b in bad: print("FAIL lamp slider hint " + b)
sys.exit(1 if bad else 0)
PY
then echo "ok   lamp slider: the light-off and Boost hints in every language"; else red; fi
# every label of the menu in every language: each translatable name of res/values in all 17 locales
if python3 - "$HERE/res" <<'PY'
import os
import sys
import xml.etree.ElementTree as ET
res = sys.argv[1]
for d in (os.path.abspath(res), os.getcwd()):         # the tree of res, else the tree the test runs in
    while d != os.path.dirname(d) and not os.path.isfile(os.path.join(d, "tools/i18n/res_strings.py")):
        d = os.path.dirname(d)
    if os.path.isfile(os.path.join(d, "tools/i18n/res_strings.py")):
        break
sys.path.insert(0, os.path.join(d, "tools/i18n"))
import res_strings  # strings files as the APK resolves them (aliases of lumen-common-strings)
def names(d, all_=False):
    out = set()
    for f in os.listdir(os.path.join(res, "values")):
        if f.endswith(".xml"):
            for e in ET.fromstring(res_strings.text(os.path.join(res, d, f))):
                if e.tag in ("string", "plurals", "string-array") and (all_ or e.get("translatable") != "false"):
                    out.add(e.get("name"))
    return out
want = names("values")
dirs = sorted(d for d in os.listdir(res) if d.startswith("values-") and os.path.isdir(os.path.join(res, d)))
bad = ["%s: %s" % (d, " ".join(sorted(want - names(d, True)))) for d in dirs if want - names(d, True)]
if len(dirs) != 17:
    bad.append("%d locales, want 17" % len(dirs))
for b in bad: print("FAIL menu labels missing in " + b)
sys.exit(1 if bad else 0)
PY
then echo "ok   menu labels: every label in all 17 locales"; else red; fi
# the HDMI colour range: the shown tokens of HdmiRangeRule.autoShown have module labels (Auto (Full), Auto (Limited))
for t in auto_full auto_limited; do
  grep -qF "case \"hdmi.range|$t\": return R.string.lumen_m_hdmi_range_$t;" "$HERE/src/org/lumen/projector/panel/MenuLabels.java" \
    && echo "ok   hdmi range: $t has its label" || { echo "FAIL hdmi range: no label for $t"; red; }
done
grep -qF 'String as = state == null ? null : state.shownAs(f, token);' "$LMC" \
  && echo "ok   hdmi range: option labels follow MenuState.shownAs" || { echo "FAIL option labels ignore MenuState.shownAs"; red; }
# a row that leaves the menu for another app's page waits for the first-run setup and closes the panel first
leave=0
for id in SETTINGS_SYSTEM SETTINGS_UI_RESOLUTION SETTINGS_RECENTS SETTINGS_LAUNCHER VOICE_KEY; do
  for set in SETUP_GATED CLOSE_FIRST; do
    if ! sed -n "/static final Set<FeatureId> $set = set(/,/);/p" "$LMC" | grep -q "FeatureId\.$id[,)]"; then
      echo "FAIL leave the menu: $id not in MenuController.$set"; leave=1; red
    fi
  done
done
# the HDMI page is a page of the menu (HdmiPage): setup-gated, the menu stays
grep -q "if (!setupDone(FeatureId.SETTINGS_HDMI.id)) return;" "$LMC" \
  && echo "ok   HDMI page: setup-gated, shown inside the menu" || { echo "FAIL HDMI page: not setup-gated"; red; }
[ "$leave" = 0 ] && echo "ok   leave the menu: system, projector, recents and launcher pages are setup-gated and close the panel first"
# the Bluetooth and Network tiles: each opens the menu's page (Bluetooth, the Network popup), else its Android page through the shared lumen-system module (SystemPages walks the
# ways of SystemIntent.chain, apps/core/lumen-system/test/run.sh), a note when no way starts
printf '%s\n' '                case BLUETOOTH:                               // the menu'"'"'s Bluetooth page, else Android'"'"'s' \
  '                    if (!setupDone(id)) return;' '                    if (popupPage(id) == null) {' \
  '                        closeThen(() -> openSystemPage(SettingsPage.BLUETOOTH));' '                        return;' \
  '                    }' '                    break;' '                case NETWORK:                                 // the popup with the hotspot where it works, else Wi-Fi' \
  '                    if (!setupDone(id)) return;' '                    if (popupPage(id) == null) {' \
  '                        closeThen(() -> openSystemPage(SettingsPage.NETWORK));' '                        return;' \
  '                    }' '                    watchHotspot();' '                    break;' > "$OUT/tiles.exp"
cat > "$OUT/sys.exp" <<'EOF'
    private void openSystemPage(SettingsPage page) {
        Ui.wakeFromDream(app);
        if (!SystemPages.open(app, page)) host.toast(R.string.lumen_m_toast_failed);
    }
EOF
grep -A14 -F '                case BLUETOOTH:  ' "$LMC" > "$OUT/tiles.got" || true
sed -n '/^    private void openSystemPage(SettingsPage page) {$/,/^    }$/p' "$LMC" > "$OUT/sys.got"
if cmp -s "$OUT/tiles.exp" "$OUT/tiles.got" && cmp -s "$OUT/sys.exp" "$OUT/sys.got" \
  && [ -z "$(grep -nE 'Settings\.ACTION_|"android\.settings\.' "$LMC" || true)" ] && grep -qE '^depends=(.* )?lumen-system( .*)?$' "$HERE/module.conf"; then
  echo "ok   system tiles: bluetooth and network open their page through lumen-system (SystemPages)"
else
  echo "FAIL system tiles: MenuController does not open bluetooth / network through lumen-system"; red
fi
# the Network popup: no popup without a built hotspot row (the tile opens Wi-Fi then), the module's
# own action and its text screens over the menu, the hotspot values only where the profile has them
MSC="$HERE/src/org/lumen/projector/panel/ModuleScreens.java"
for w in '        if (MenuSpec.NETWORK.equals(key) && !rows.containsKey(FeatureId.NETWORK_HOTSPOT)) return null;   // Wi-Fi alone: no popup' \
         '            if (!ModuleScreens.run(app, profile, f)) host.toast(R.string.lumen_m_toast_failed);' \
         '        if (MenuSpec.MODULE_SCREENS.contains(f) && ModuleScreens.overMenu(f)) {   // the menu steps aside (KeyTools)' \
         '        st = ModuleScreens.merge(app, profile, st, rows.containsKey(FeatureId.NETWORK_HOTSPOT));' \
         '        if (MenuSpec.module(f)) return profile.has(f) && ModuleScreens.available(app, profile, f);' \
         '                if (panel != null && panel.isShowing()) { refresh(); return; }'; do
  grep -qxF -- "$w" "$LMC" || { echo "FAIL hotspot: MenuController lost: $w"; red; }
done
# a module's own action (the hotspot restore default) runs in the menu, never through the adapter
grep -qF '        if (MenuSpec.module(f)) {                             // a module' "$LMC" \
  || { echo "FAIL hotspot: MenuController hands a module's own action to the adapter"; red; }
for w in '        if (MenuSpec.HOTSPOT_ROWS.contains(f)) return Hotspot.supported(c, p.text(FeatureId.NETWORK_HOTSPOT, "iface"));' \
         '        if (hotspotRows) hotspot(c, p, b);' \
         '        if (on) return;' \
         '        b.disable(FeatureId.NETWORK_HOTSPOT_NAME).disable(FeatureId.NETWORK_HOTSPOT_PASSWORD);' \
         '        b.hide(FeatureId.NETWORK_HOTSPOT_RESET);' \
         '        Hotspot.first(c, p.text(FeatureId.NETWORK_HOTSPOT, "name"));' \
         '            if (ON.equals(value)) Hotspot.start(c, hotspotNotes(c));' \
         '            else Hotspot.stop(c, hotspotNotes(c));' \
         '        return f == FeatureId.NETWORK_HOTSPOT_NAME || f == FeatureId.NETWORK_HOTSPOT_PASSWORD;' \
         '        if (f == FeatureId.NETWORK_WIFI) return ScreenReturnActivity.open(c, ways(SettingsPage.NETWORK), back);'; do
  grep -qxF -- "$w" "$MSC" || { echo "FAIL hotspot: ModuleScreens lost: $w"; red; }
done
# every device state (a read, a write's read-back Result.after) reaches the rows through apply(), whose first line
# joins the menu's own values (module settings, General's facts, the hotspot): a read-back after a sibling row changed
# left 'Sound at power-on' on the loading dots (Z9X 1.1.0-beta10). Emulator proof: test/ui/run_async_rows.sh
if [ "$(sed -n '/^    private void apply(MenuState st) {$/{n;p;}' "$LMC")" = '        st = ModuleScreens.merge(app, profile, st, rows.containsKey(FeatureId.NETWORK_HOTSPOT));' ] \
  && [ "$(grep -c 'ModuleScreens\.merge(' "$LMC")" = 1 ]; then
  echo "ok   menu values: every device state is shown through apply(), which joins the menu's own values first"
else
  echo "FAIL menu values: a device state can reach the rows without the menu's own values (MenuController.apply)"; red
fi
TE="$HERE/src/org/lumen/projector/panel/TextEditActivity.java"
for w in '        if (problem != 0) {' '            showProblem(problem);' '        if (!field.save(this, t)) {' \
         'public final class TextEditActivity extends ToolActivity {'; do
  grep -qxF -- "$w" "$TE" || { echo "FAIL hotspot: TextEditActivity lost: $w"; red; }
done
# the HB manifest is the core one plus its patch
HBM=$(mktemp -d); sh "$G/tools/apps/app" patch "$G/apps/LumenProjector/core/AndroidManifest.xml" "$(python3 -B "$G/tools/devices/layered.py" --find "$G/devices/g0130/device.conf" app/LumenProjector.manifest.diff)" > "$HBM/AndroidManifest.xml"
P6M=$(mktemp -d); cp "$G/devices/g0058/app/LumenProjector.manifest.xml" "$P6M/AndroidManifest.xml"
for m in "$G"/apps/LumenProjector/core "$HBM" "$P6M" "$G"/apps/LumenProjector/host/activity; do
  for w in TETHER_PRIVILEGED OVERRIDE_WIFI_CONFIG NETWORK_SETTINGS ACCESS_WIFI_STATE; do
    grep -q "<uses-permission android:name=\"android.permission.$w\" />" "$m/AndroidManifest.xml" \
      || { echo "FAIL hotspot: $(basename "$m") lacks $w"; red; }
  done
  grep -q 'android:name="org.lumen.projector.panel.TextEditActivity"' "$m/AndroidManifest.xml" \
    || { echo "FAIL hotspot: $(basename "$m") does not declare TextEditActivity"; red; }
done
[ "$bad" = 0 ] && echo "ok   hotspot: popup, module rows, text screen and manifests wired"
# the module never touches a HAL or a device class: device code lives in the adapters
leak=$(grep -rnE 'import org\.lumen\.projector\.(Hal|HalController|hal\.|game\.|source\.|cec\.|audio\.|fit\.)|[^a-zA-Z]Hal\.(query|run|is)|GmpfClient|Gmpf2Client|PanelRules|KstPoint' "$HERE/src" | grep -vE '^[^:]*:[0-9]+: *(\*|//|/\*)' || true)
[ -z "$leak" ] || { echo "FAIL device code in the module: $leak"; red; }
# windows only through the PanelHost: the overlay host stays the default of the 3-argument
# constructor and of GameMenu.install(c, io) (Z9X, HB unchanged); the activity host never adds a window of its own
code() { grep -nE "$1" "$2" | grep -vE '^[0-9]+: *(\*|//|/\*)' || true; }
MC="$HERE/src/org/lumen/projector/panel/MenuController.java"
AH="$HERE/src/org/lumen/projector/ui/ActivityPanelHost.java"
OH="$HERE/src/org/lumen/projector/ui/OverlayPanelHost.java"
[ -z "$(code 'OverlayHost|Notify\.|Ui\.toast' "$MC")" ] || { echo "FAIL MenuController bypasses its PanelHost: $(code 'OverlayHost|Notify\.|Ui\.toast' "$MC")"; red; }
[ -z "$(code '[a-z]\.dismiss\(\)' "$MC")" ] || { echo "FAIL MenuController closes a panel past its host"; red; }
grep -qF 'this(c, dev, devicePages, null);' "$MC" && grep -qF 'this.host = host != null ? host : OverlayPanelHost.get(app);' "$MC" \
  || { echo "FAIL MenuController: the overlay host is not the default"; red; }
[ -z "$(code 'TYPE_APPLICATION_OVERLAY|OverlayHost\.|getSystemService\(WindowManager|addView\(root, lp\)' "$AH")" ] \
  || { echo "FAIL ActivityPanelHost adds a window of its own"; red; }
# the device's gate before every new panel, fail closed (X50: never over LumenEyeGuard's cover)
grep -qF '        if (!allowed()) {' "$AH" && grep -qF '            return gate.mayShow();' "$AH" \
  && [ "$(grep -A3 '            return gate.mayShow();' "$AH" | grep -c 'return false;')" = 1 ] \
  || { echo "FAIL ActivityPanelHost shows a panel past the device's gate"; red; }
for w in 'public boolean show(Panel p) { return overlay().show(p); }' 'public void dismiss(Panel p) { if (p != null) p.dismiss(); }' \
         'public void dismissAll() { overlay().dismissAll(true); }' 'public Panel current() { return overlay().current(); }' \
         'public void note(CharSequence text) { Notify.show(app, text); }' 'public void toast(int res) { Ui.toast(app, res); }'; do
  grep -qF -- "$w" "$OH" || { echo "FAIL OverlayPanelHost no longer the old overlay call: $w"; red; }
done
# layers over the game in the activity host only through the device's Layers (X50: CoverLayers, off under the eye-guard
# cover); without them the game menu leaves its crosshair and frame counter out
grep -qF '@Override public boolean hasStaticLayers() { return layers != null; }' "$AH" \
  && grep -qF 'if (layers != null) return layers.add(v, lp);' "$AH" \
  && grep -qF 'default boolean hasStaticLayers() { return true; }' "$HERE/src/org/lumen/projector/ui/PanelHost.java" \
  && grep -qF 'registerTaskStackListener(new TaskStackListener() {' "$HERE/src/org/lumen/projector/ui/CoverLayers.java" \
  || { echo "FAIL hosts: the activity host claims layers over the game without the device's Layers, or the overlay host lost them"; red; }
PM="$HERE/src/org/lumen/projector/panel/PowerMenu.java"
# the power menu (PowerMenu): the stock items the profile offers, only through the menu's own host (a device's gate
# holds for it too), Turn off screen the lamp.off row's own action; the round tiles of every power menu
# (2026-11-26: the short press opens the round menu as before, never the side list)
if grep -qF '        panel = new Tiles(PowerItem.offered(menu::offers), false);' "$PM" && grep -qxF '        return menu.host().show(panel);' "$PM" \
  && grep -qF 'private final class Tiles extends RoundTilePanel {' "$PM" && [ -z "$(code 'new PagedPanel\(' "$PM")" ] \
  && [ -z "$(code 'OverlayHost|Notify\.|Ui\.toast|panel\.dismiss\(\)' "$PM")" ] \
  && grep -qxF '                closeThen(() -> menu.act(FeatureId.LAMP_OFF));' "$PM"; then
  echo "ok   power menu: the profile's stock items as round tiles, in the menu's host, Turn off screen = the lamp.off row"
else
  echo "FAIL power menu: items past the profile, not the round tiles, a window past the menu's host, or Turn off screen past the lamp.off row"; red
fi
# colour vision (rs30-parity-system2): every stock filter token shows its own label, off the shared Off
ML="$HERE/src/org/lumen/projector/panel/MenuLabels.java"
cv=0
for t in gray red_green green_red blue_yellow; do
  grep -qxF "            case \"settings.colour_vision|$t\": return R.string.lumen_m_colour_vision_$t;" "$ML" || cv=1
done
grep -qxF '            case "settings.colour_vision|off": return R.string.lumen_m_panel_off;' "$ML" || cv=1
if [ $cv = 0 ]; then
  echo "ok   colour vision: each stock filter its own label, off = Off"
else
  echo "FAIL colour vision: a filter token shows another filter's label or none"; red
fi
# the sound output page (variant C): rows per model, the card, Auto, offline Bluetooth, Speaker keeps ARC, the HB jack
A="$G/apps/core/lumen-audio/src/org/lumen/audio"
mkdir -p "$OUT/outputs"
jc "$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/outputs" "$HERE"/src/org/lumen/menu/*.java \
  "$HERE"/src/org/lumen/menu/utils/*.java "$HERE/src/org/lumen/menu/sound/SoundOutputs.java" "$A/OutputDevice.java" \
  "$A/SoundbarMode.java" "$G/apps/core/lumen-testkit/src/org/lumen/testkit/Check.java" "$HERE/test/outputs/SoundOutputsTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT/outputs" org.lumen.menu.sound.SoundOutputsTest "$G" || red
jc "$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/outputs" -cp "$OUT/outputs" \
  "$HERE/src/org/lumen/menu/sound/OutputRefresh.java" "$HERE/test/outputs/OutputRefreshTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT/outputs" org.lumen.menu.sound.OutputRefreshTest "$G" || red
# Power On Auto Boot (2026-11-19): model data, the stock call per model, no write without the user's flip
python3 -B "$HERE/test/power_on_ac_test.py" "$G" || red
# snapshots without a profile are stale
# the menu's look (MenuLook) as the app stores it: only valid tokens, read through MenuLook, each under its own key,
# and the General row shows what was read back after a write
LP="$HERE/src/org/lumen/projector/panel/MenuLookPrefs.java"
for w in '        if (!MenuLook.valid(f, value)) return false;' \
  '            if (f == FeatureId.SETTINGS_MENU_SIDE) return MenuLook.side(prefs(c).getString(K_SIDE, null), rtl(c));' \
  '            if (f == FeatureId.SETTINGS_MENU_DENSITY) return MenuLook.density(prefs(c).getString(K_DENSITY, null));' \
  '            return prefs(c).edit().putString(f == FeatureId.SETTINGS_MENU_SIDE ? K_SIDE : K_DENSITY, value).commit();'; do
  grep -qxF -- "$w" "$LP" || { echo "FAIL menu look: MenuLookPrefs lost: $w"; red; }
done
grep -qxF '            return MenuLookPrefs.set(c, f, value) && value.equals(MenuLookPrefs.get(c, f));' \
  "$HERE/src/org/lumen/projector/panel/ModuleScreens.java" || { echo "FAIL menu look: the row is not read back after a write"; red; }
# the compact menu's size is the theme's Focus.COMPACT (MenuLook is a pure model class: the menu's and the projector
# app's host tests build it without lumen-ui, so it holds the value and this check holds the two equal)
python3 - "$HERE" <<'PY' || red
import re, sys
h = sys.argv[1]
look = re.search(r"COMPACT_SCALE = ([0-9.]+)f;", open(h + "/src/org/lumen/menu/MenuLook.java").read())
theme = re.search(r"float COMPACT = ([0-9.]+)f;", open(h + "/../lumen-ui/src/org/lumen/ui/theme/Theme.java").read())
if not look or not theme or float(look.group(1)) != float(theme.group(1)):
    sys.exit("FAIL menu look: MenuLook.COMPACT_SCALE %s is not the theme's Focus.COMPACT %s"
             % (look and look.group(1), theme and theme.group(1)))
PY
# the power menu's Power off of every family is Android's shutdown (Halt), never the power key's sleep (a user report)
mkdir -p "$OUT/halt"
jc "$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT/halt" "$HERE/src/org/lumen/projector/panel/Halt.java" \
  "$HERE/test/halt/stubs/android/os/PowerManager.java" "$HERE/test/halt/stubs/android/content/Context.java" \
  "$HERE/test/halt/stubs/android/util/Log.java" "$HERE/test/halt/HaltTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT/halt" org.lumen.projector.panel.HaltTest || red
if [ -d "$G/vendors/xgimi/hal" ]; then python3 "$HERE/test/poweroff_wiring.py" "$G" || red; fi
# BACK on another app's screen (System language, Android settings) comes back to the menu page, every family
if [ -d "$G/vendors/xgimi/hal" ]; then python3 "$HERE/test/screen_return_wiring.py" "$G" || red; fi
python3 "$HERE/test/ui/poweroff_log_test.py" || red
for s in "$HERE"/test/snapshots/*.txt; do
  [ -f "$s" ] || continue
  c=$(basename "$s" .txt)
  [ -f "$G/devices/$c/menu.json" ] || { echo "FAIL stale snapshot $s (no devices/$c/menu.json)"; red; }
done
[ "$bad" = 0 ] && echo "lumen-menu: $n profile(s), all green" || { echo "lumen-menu: RED"; exit 1; }
