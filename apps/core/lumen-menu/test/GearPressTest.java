// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

/**
 * What the profile of a model and the user say about the settings button (keys.gear_short, keys.eye_gear_short), and that the
 * stock gear reaches the projector app; run by test/run.sh. The press itself: GearHoldTest (./gradlew :lumen-menu:test).
 */
public final class GearPressTest {
    private static int pass, fail;

    private static void check(boolean ok, String what) {
        if (ok) pass++;
        else { fail++; System.out.println("FAIL " + what); }
    }

    private static String read(String root, String rel) {
        try {
            return new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(root, rel)), java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            return "";
        }
    }

    private static String profile(String keys) {
        return "{\"schema\": 1, \"device\": \"x\", \"model\": \"m\", \"features\": {}, \"keys\": " + keys
                + ", \"game_menu\": {\"enabled\": false}}";
    }


    public static void main(String[] a) {
        // keys.eye_gear_short: optional, restore (default) or restore_off, anything else is a problem
        MenuProfile none = MenuProfile.parse(profile("{\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}"));
        check(none.ok() && none.eyeGearShort() == null && !none.eyeGearShortOff(), "no eye_gear_short: restore only");
        MenuProfile restore = MenuProfile.parse(profile(
                "{\"gear_short\": \"quick_menu\", \"gear_long\": \"none\", \"eye_gear_short\": \"restore\"}"));
        check(restore.ok() && "restore".equals(restore.eyeGearShort()) && !restore.eyeGearShortOff(), "restore");
        MenuProfile off = MenuProfile.parse(profile(
                "{\"gear_short\": \"quick_menu\", \"gear_long\": \"none\", \"eye_gear_short\": \"restore_off\"}"));
        check(off.ok() && off.eyeGearShortOff(), "restore_off turns eye protection off");
        MenuProfile bad = MenuProfile.parse(profile(
                "{\"gear_short\": \"quick_menu\", \"gear_long\": \"none\", \"eye_gear_short\": \"off\"}"));
        check(!bad.ok() && !bad.eyeGearShortOff(), "an unknown eye_gear_short is a problem and keeps eye protection on");
        MenuProfile broken = MenuProfile.parse(profile(
                "{\"gear_short\": \"quick_menu\", \"gear_long\": \"nothing\", \"eye_gear_short\": \"restore_off\"}"));
        check(!broken.ok() && !broken.eyeGearShortOff(), "a broken profile keeps eye protection on");

        // keys.gear_short and the user's setting (General, Short press of the settings button, GearKeyPrefs)
        check(GearKeyChoice.of("quick_menu") == GearKeyChoice.QUICK_MENU && GearKeyChoice.of("picture") == GearKeyChoice.PICTURE
                && GearKeyChoice.of("menu") == null && GearKeyChoice.of(null) == null, "the tokens of the gear setting");
        check(MenuProfile.GEAR_SHORT.size() == GearKeyChoice.values().length, "every gear choice is a profile token and back");
        for (GearKeyChoice c : GearKeyChoice.values()) {
            check(MenuProfile.GEAR_SHORT.contains(c.token), "the profile takes " + c.token);
        }
        check(none.gearShortChoice() == GearKeyChoice.QUICK_MENU, "keys.gear_short quick_menu: the quick menu");
        MenuProfile pic = MenuProfile.parse(profile("{\"gear_short\": \"picture\", \"gear_long\": \"none\"}"));
        check(pic.ok() && pic.gearShortChoice() == GearKeyChoice.PICTURE, "keys.gear_short picture: Picture settings");
        MenuProfile odd = MenuProfile.parse(profile("{\"gear_short\": \"settings\", \"gear_long\": \"none\"}"));
        check(!odd.ok() && odd.gearShortChoice() == GearKeyChoice.QUICK_MENU,
                "an unknown keys.gear_short is a problem and the button keeps the quick menu");
        check(broken.gearShortChoice() == GearKeyChoice.QUICK_MENU, "a broken profile keeps the quick menu");
        // every model starts on the quick menu, the same press on every family (2026-12-03, TITAN Noir Max user:
        // "the settings button goes straight into Picture > Brightness"). Stock TITAN differs (vendor/etc/
        // xgimi_action_config.xml keycode 122 by persist.vendor.xgimi.keyaction.version: the TITAN build.prop files
        // xgimimodelname/H0061, H0062, H0063 set 1 = the settings window, every other model 2 = the quick menu, MISCKEY):
        // that look is the row's Picture choice, off until the user picks it; each profile has the row with both choices
        if (a.length > 0) {
            int n = 0;
            for (java.io.File d : new java.io.File(a[0], "devices").listFiles()) {
                java.io.File j = new java.io.File(d, "menu.json");
                if (!j.isFile()) continue;
                String raw;
                try {
                    raw = new String(java.nio.file.Files.readAllBytes(j.toPath()), java.nio.charset.StandardCharsets.UTF_8);
                } catch (java.io.IOException e) {
                    check(false, d.getName() + ": " + e);
                    continue;
                }
                MenuProfile p = MenuProfile.parse(raw);
                if (!p.ok()) continue;                                // MenuSpecTest reports broken profiles
                n++;
                check(p.gearShortChoice() == GearKeyChoice.QUICK_MENU, d.getName() + ": the settings button starts on the quick menu");
                check(p.has(FeatureId.SETTINGS_GEAR_KEY)
                        && java.util.Arrays.asList("quick_menu", "picture").equals(p.options(FeatureId.SETTINGS_GEAR_KEY)),
                        d.getName() + ": General has Short press of the settings button with both choices");
            }
            check(n > 20, "the profiles were read (" + n + ")");
        }

        // the stock gear: KEYCODE_MOVE_HOME of any input device is the gear (stock xgimi_action_config.xml 122 ->
        // the settings menu; AVS 2026-12-07 Sofabaton U3 menu key), every other code stays (MENU stays the apps' key)
        check(GearPress.STOCK_GEAR == 122 && GearPress.SETTINGS == 176, "KEYCODE_MOVE_HOME 122, KEYCODE_SETTINGS 176");
        check(GearPress.code(122) == 176, "the stock gear is the gear");
        for (int c : new int[] {176, 82, 3, 4, 23, 257, 178}) check(GearPress.code(c) == c, c + " stays " + c);
        if (a.length > 0) {
            String[][] routes = {
                    {"apps/overlays/framework/res/xml/global_keys.xml", "org.lumen.projector/.KeyReceiver"},
                    {"vendors/xgimi/platforms/mt9681/overlays/framework/res/xml/global_keys.xml", "org.lumen.x50.projector/.KeyReceiver"}};
            for (String[] r : routes) {
                check(read(a[0], r[0]).contains("<key keyCode=\"KEYCODE_MOVE_HOME\" component=\"" + r[1] + "\" />"),
                        r[0] + " routes MOVE_HOME to " + r[1]);
                check(!read(a[0], r[0]).contains("<key keyCode=\"KEYCODE_MENU\""), r[0] + " leaves MENU to the apps");
            }
        }
        System.out.println("GearPressTest: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
