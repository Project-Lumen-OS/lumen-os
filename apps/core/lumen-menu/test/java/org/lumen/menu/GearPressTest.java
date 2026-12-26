// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/**
 * What the profile of a model and the user say about the gear of the remote: what its short press opens and what it does while the eye
 * protection is up, and the key of the stock that is the gear too. The press itself: GearHoldTest.
 */
final class GearPressTest {
    private static final MenuProfile none = profile("{\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}"),
            broken = profile("{\"gear_short\": \"quick_menu\", \"gear_long\": \"nothing\", \"eye_gear_short\": \"restore_off\"}");

    private static MenuProfile profile(String keys) {
        return MenuProfile.parse("{\"schema\": 1, \"device\": \"x\", \"model\": \"m\", \"features\": {}, \"keys\": " + keys
                + ", \"game_menu\": {\"enabled\": false}}");
    }

    /** The keys that Android hands to a receiver before any app, by the overlay of its framework. */
    private static Map<String, String> globalKeys(String overlay) {
        Map<String, String> out = new HashMap<>();
        Matcher key = Pattern.compile("<key\\s+keyCode=\"([^\"]+)\"\\s+component=\"([^\"]+)\"").matcher(Model.file(overlay));
        while (key.find()) out.put(key.group(1), key.group(2));
        return out;
    }

    @Test void whatTheShortPressDoesWithTheEyeProtection() {
        // keys.eye_gear_short: optional, restore (default) or restore_off, anything else is a problem
        assertWithMessage("no eye_gear_short: restore only").that(none.ok() && none.eyeGearShort() == null && !none.eyeGearShortOff()).isTrue();
        MenuProfile restore = profile("{\"gear_short\": \"quick_menu\", \"gear_long\": \"none\", \"eye_gear_short\": \"restore\"}");
        assertWithMessage("restore").that(restore.ok() && "restore".equals(restore.eyeGearShort()) && !restore.eyeGearShortOff()).isTrue();
        MenuProfile off = profile("{\"gear_short\": \"quick_menu\", \"gear_long\": \"none\", \"eye_gear_short\": \"restore_off\"}");
        assertWithMessage("restore_off turns eye protection off").that(off.ok() && off.eyeGearShortOff()).isTrue();
        MenuProfile bad = profile("{\"gear_short\": \"quick_menu\", \"gear_long\": \"none\", \"eye_gear_short\": \"off\"}");
        assertWithMessage("an unknown eye_gear_short is a problem and keeps eye protection on").that(!bad.ok() && !bad.eyeGearShortOff()).isTrue();
        assertWithMessage("a broken profile keeps eye protection on").that(!broken.ok() && !broken.eyeGearShortOff()).isTrue();
    }

    @Test void whatTheShortPressOpens() {
        // keys.gear_short and the user's setting (General, Short press of the settings button, GearKeyPrefs)
        assertWithMessage("the tokens of the gear setting")
                .that(GearKeyChoice.of("quick_menu") == GearKeyChoice.QUICK_MENU && GearKeyChoice.of("picture") == GearKeyChoice.PICTURE
                        && GearKeyChoice.of("menu") == null && GearKeyChoice.of(null) == null).isTrue();
        assertWithMessage("every gear choice is a profile token and back").that(MenuProfile.GEAR_SHORT.size()).isEqualTo(GearKeyChoice.values().length);
        for (GearKeyChoice c : GearKeyChoice.values()) {
            assertWithMessage("the profile takes " + c.token).that(MenuProfile.GEAR_SHORT.contains(c.token)).isTrue();
        }
        assertWithMessage("keys.gear_short quick_menu: the quick menu").that(none.gearShortChoice()).isEqualTo(GearKeyChoice.QUICK_MENU);
        MenuProfile pic = profile("{\"gear_short\": \"picture\", \"gear_long\": \"none\"}");
        assertWithMessage("keys.gear_short picture: Picture settings").that(pic.ok() && pic.gearShortChoice() == GearKeyChoice.PICTURE).isTrue();
        MenuProfile odd = profile("{\"gear_short\": \"settings\", \"gear_long\": \"none\"}");
        assertWithMessage("an unknown keys.gear_short is a problem and the button keeps the quick menu")
                .that(!odd.ok() && odd.gearShortChoice() == GearKeyChoice.QUICK_MENU).isTrue();
        assertWithMessage("a broken profile keeps the quick menu").that(broken.gearShortChoice()).isEqualTo(GearKeyChoice.QUICK_MENU);
    }

    @Test void everyModelStartsOnTheQuickMenu() {
        // every model starts on the quick menu, the same press on every family (2026-12-03, TITAN Noir Max user:
        // "the settings button goes straight into Picture > Brightness"). Stock TITAN differs (vendor/etc/
        // xgimi_action_config.xml keycode 122 by persist.vendor.xgimi.keyaction.version: the TITAN build.prop files
        // xgimimodelname/H0061, H0062, H0063 set 1 = the settings window, every other model 2 = the quick menu, MISCKEY):
        // that look is the row's Picture choice, off until the user picks it; each profile has the row with both choices
        for (Model x : Model.all()) {
            assertWithMessage(x + ": the settings button starts on the quick menu").that(x.menu.gearShortChoice()).isEqualTo(GearKeyChoice.QUICK_MENU);
            assertWithMessage(x + ": General has Short press of the settings button where there is a page Picture to choose")
                    .that(x.menu.has(FeatureId.SETTINGS_GEAR_KEY)).isEqualTo(x.spec.hasSection(MenuSpec.PICTURE));
        }
        for (Model x : Model.withPicture()) {
            assertWithMessage(x + ": both choices").that(x.menu.options(FeatureId.SETTINGS_GEAR_KEY)).isEqualTo(Arrays.asList("quick_menu", "picture"));
        }
    }

    @Test void theKeyOfTheStockGearIsTheGear() {
        // the stock gear: KEYCODE_MOVE_HOME of any input device is the gear (stock xgimi_action_config.xml 122 ->
        // the settings menu; AVS 2026-12-07 Sofabaton U3 menu key), every other code stays (MENU stays the apps' key)
        assertWithMessage("KEYCODE_MOVE_HOME 122, KEYCODE_SETTINGS 176").that(GearPress.STOCK_GEAR == 122 && GearPress.SETTINGS == 176).isTrue();
        assertWithMessage("the stock gear is the gear").that(GearPress.code(122) == 176).isTrue();
        for (int c : new int[] {176, 82, 3, 4, 23, 257, 178}) assertWithMessage(c + " stays " + c).that(GearPress.code(c) == c).isTrue();
        String[][] routes = {{"apps/overlays/framework", "org.lumen.projector/.KeyReceiver"},
                {"vendors/xgimi/platforms/mt9681/overlays/framework", "org.lumen.x50.projector/.KeyReceiver"}};
        for (String[] r : routes) {
            Map<String, String> keys = globalKeys(r[0] + "/res/xml/global_keys.xml");
            assertWithMessage(r[0] + ": the stock gear goes to the projector app").that(keys.get("KEYCODE_MOVE_HOME")).isEqualTo(r[1]);
            assertWithMessage(r[0] + " leaves MENU to the apps").that(keys.containsKey("KEYCODE_MENU")).isFalse();
        }
    }
}
