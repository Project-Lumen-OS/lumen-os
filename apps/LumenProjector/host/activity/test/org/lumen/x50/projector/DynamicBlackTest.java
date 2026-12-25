// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.hal.GmpfFirmware;
import org.lumen.hal.GmpfHash;
import org.lumen.hal.GmpfModel;
import org.lumen.hal.HashRule;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ResultKind;
import org.lumen.testkit.Check;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Set;

/**
 * x50-1338-menu: the rows of the XGIMI v1.3.38 X50 settings tree (stock analysis): the dynamic black
 * page (switch, level low / high, subtitle masks, reset) only where the running firmware's gmpf hash has the calls
 * (org.lumen.hal.GmpfFirmware), the stock mask editor arithmetic (SubtitleMask) and the guards of every new call.
 */
public final class DynamicBlackTest {
    private static final Check CHECK = new Check("DynamicBlackTest");
    static final FeatureId[] ROWS = {FeatureId.PICTURE_DB_PAGE, FeatureId.PICTURE_DB_SWITCH, FeatureId.PICTURE_DB_LEVEL,
            FeatureId.PICTURE_DB_SUBTITLE_TOP, FeatureId.PICTURE_DB_SUBTITLE_BOTTOM, FeatureId.PICTURE_DB_RESET};
    static final String V1338 = "v1.3.38", V1264 = "v1.2.64", V1344 = "v1.3.44";

    static void ok(String what, boolean v) { CHECK.ok(what, v); }

    /** How many distinct hash strings declared in GmpfHash does the row offer (a hash declared twice counts once per name). */
    static int declaredHashesOn(GmpfFirmware f) {
        int n = 0;
        for (java.lang.reflect.Field d : GmpfHash.class.getFields()) {
            try {
                if (d.getType() == String.class && java.lang.reflect.Modifier.isStatic(d.getModifiers())
                        && f.on((String) d.get(null))) n++;
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        }
        return n;
    }

    public static void main(String[] a) throws Exception {
        File gsi = new File(a[0]);
        firmware();
        features();
        rows("G0111");
        rows("G0100");
        mask();
        keys();
        statics(gsi);
        CHECK.done();
    }

    static void firmware() {
        HashRule x50 = GmpfModel.ruleOf("G0111");
        ok("the X50 rule takes the v1.3.38 hash on v1.3.38", GmpfHash.X50_V1338.equals(x50.hashOn(V1338)));
        ok("the X50 rule takes the base hash on v1.2.64 and on an unknown firmware",
                GmpfHash.X50.equals(x50.hashOn(V1264)) && GmpfHash.X50.equals(x50.hashOn("")) && GmpfHash.X50.equals(x50.hashOn(null)));
        ok("the v1.2.54 pair stays its own", GmpfHash.X50_V1254.equals(x50.hashOn(GmpfHash.X50_V1254_FIRMWARE)));
        for (GmpfFirmware f : new GmpfFirmware[]{GmpfFirmware.DYNAMIC_BLACK_LEVEL, GmpfFirmware.SUBTITLE_MASK,
                GmpfFirmware.HDMI_COLOR_SPACE, GmpfFirmware.AI_CONTRAST_IN_HDR}) {
            ok(f + ": offered on X50 v1.3.38 only", f.offered(x50, V1338) && f.offered(x50, " v1.3.38 ") && !f.offered(x50, V1264)
                    && !f.offered(x50, "") && !f.offered(x50, "v1.2.54") && !f.offered(x50, "v1.3.39"));
            ok(f + ": never on the TITAN v1.2.99 or an unknown model",
                    !f.offered(GmpfModel.ruleOf("H0062"), GmpfHash.TITAN_V1299_FIRMWARE)
                            && !f.offered(GmpfModel.ruleOf("G0082"), V1338) && !f.offered(null, V1338));
            // the RS30 Flagship hash only for the colour space line: the stock HDMI input activity reads it there
            // (xhplayer InputActivity, every 4 s while the signal information dialog shows), no stock reads the others
            ok(f + ": on the RS30 Flagship line only when stock reads it",
                    f.offered(GmpfModel.ruleOf("G0155"), "v1.1.42") == (f == GmpfFirmware.HDMI_COLOR_SPACE));
            ok(f + ": on the TITAN overseas v1.3.38 (the X50 v1.3.38 gmpf), only there",
                    f.offered(GmpfModel.ruleOf("H0061"), V1338) && f.offered(GmpfModel.ruleOf("H0062"), V1338)
                            && f.offered(GmpfModel.ruleOf("H0063"), V1338) && !f.offered(GmpfModel.ruleOf("H0063"), V1264)
                            && !f.offered(GmpfModel.ruleOf("H0063"), ""));
            ok(f + ": the guard's hash check", f.on(GmpfHash.X50_V1338) && !f.on(GmpfHash.X50) && !f.on(GmpfHash.TITAN_V1299)
                    && f.on(GmpfHash.RS30) == (f == GmpfFirmware.HDMI_COLOR_SPACE)
                    && f.on(GmpfHash.V1_3A8AA5E6) == (f == GmpfFirmware.HDMI_COLOR_SPACE) && !f.on(null) && f.on(GmpfHash.TITAN_V1344));
            // no other hash of the table is on any of these rows: the v1.3.38 pair (the X50, the TITAN v1.3.44), and for the
            // colour space line the one more hash too (counted over every hash GmpfHash declares, none named here)
            ok(f + ": exactly its hashes, no other one of GmpfHash", declaredHashesOn(f) == (f == GmpfFirmware.HDMI_COLOR_SPACE ? 4 : 2));
            // the TITAN overseas v1.3.44 (stock analysis): its own hash, the v1.3.38 table plus appended
            // methods and the v1.3.38 settings trees, so the same rows; never on the X50 (no X50 v1.3.44 read)
            ok(f + ": on the TITAN overseas v1.3.44 (its own hash), not on the X50 or the TITAN v1.3.38 with that hash",
                    f.offered(GmpfModel.ruleOf("H0061"), V1344) && f.offered(GmpfModel.ruleOf("H0062"), V1344)
                            && f.offered(GmpfModel.ruleOf("H0063"), V1344) && !f.offered(x50, V1344)
                            && !f.offered(GmpfModel.ruleOf("G0100"), V1344)
                            && f.offered(GmpfModel.ruleOf("G0155"), V1344) == (f == GmpfFirmware.HDMI_COLOR_SPACE));
        }
        // the colour space line on the RS30 Flagship line: one hash for G0155, G0169 and G0171 on every firmware read
        // (v1.1.42, v1.1.66, v1.1.78, v1.2.11, v1.2.28); not on any RS30 line or model with another table (no 204 or no stock reader)
        for (String m : new String[]{"G0155", "G0169", "G0171"}) {
            for (String fw : new String[]{"v1.1.42", "v1.1.66", "v1.1.78", "v1.2.11", "v1.2.28"}) {
                ok(m + " " + fw + ": the colour space line is offered", GmpfFirmware.HDMI_COLOR_SPACE.offered(GmpfModel.ruleOf(m), fw));
            }
        }
        for (String m : new String[]{"G0170", "G0114", "G0115", "G0124", "G0125", "G0109", "G0110", "G0104", "G0058", "G0082", "G0130",
                "G0118", "G0148"}) {
            ok(m + ": no colour space line (its table has no 204, or no stock reader was read)",
                    !GmpfFirmware.HDMI_COLOR_SPACE.offered(GmpfModel.ruleOf(m), "v1.1.78")
                            && !GmpfFirmware.HDMI_COLOR_SPACE.offered(GmpfModel.ruleOf(m), "v1.2.5"));
        }
        for (String m : new String[]{"H0061", "H0062", "H0063"}) {
            HashRule t = GmpfModel.ruleOf(m);
            ok(m + ": the TITAN rule takes the v1.3.44 hash on v1.3.44 only", GmpfHash.TITAN_V1344.equals(t.hashOn(V1344))
                    && t.accepted(GmpfHash.TITAN_V1344, V1344) && !t.accepted(GmpfHash.TITAN_V1344, V1338)
                    && !t.accepted(GmpfHash.TITAN_V1344, "") && !t.accepted(GmpfHash.X50_V1338, V1344)
                    && GmpfHash.X50_V1338.equals(t.hashOn(V1338)));
        }
        ok("the X50 rule does not take the TITAN v1.3.44 hash", !x50.accepted(GmpfHash.TITAN_V1344, V1344)
                && GmpfHash.X50.equals(x50.hashOn(V1344)) && !GmpfModel.ruleOf("G0100").accepted(GmpfHash.TITAN_V1344, V1344));
    }

    static void features() {
        for (String m : new String[]{"G0111", "G0100"}) {
            Set<FeatureId> on = Mt9681Features.featuresOf(m, V1338), old = Mt9681Features.featuresOf(m, V1264), none = Mt9681Features.featuresOf(m);
            for (FeatureId f : ROWS) {
                ok(m + " v1.3.38 has " + f.id, on.contains(f));
                ok(m + " v1.2.64 and an unknown firmware have no " + f.id, !old.contains(f) && !none.contains(f));
            }
            ok(m + " v1.3.38: the page's switch is the only dynamic black switch (stock bindPicture hides"
                    + " image_dynamic_black_bit_enhancement where the page shows)", !on.contains(FeatureId.PICTURE_DYNAMIC_BLACK)
                    && old.contains(FeatureId.PICTURE_DYNAMIC_BLACK) && none.contains(FeatureId.PICTURE_DYNAMIC_BLACK));
            Set<FeatureId> rest = sub(on);
            rest.add(FeatureId.PICTURE_DYNAMIC_BLACK);
            ok(m + ": the other rows do not change with the firmware, the tuning stays on the picture settings page",
                    rest.equals(old) && on.contains(FeatureId.PICTURE_BLACK_TUNING));
        }
        for (String m : new String[]{"G0155", "H0061", "H0062", "H0063", "G0082"}) {
            for (String fw : new String[]{m.startsWith("H") ? V1264 : V1338, GmpfHash.TITAN_V1299_FIRMWARE, ""}) {
                Set<FeatureId> s = Mt9681Features.featuresOf(m, fw);
                ok(m + " " + fw + ": no v1.3.38 rows", Arrays.stream(ROWS).noneMatch(s::contains));
            }
        }
        // the TITAN overseas v1.3.38: the X50 v1.3.38 gmpf, its stock trees (dianahy, dianahypro, dianahymax) have the
        // dynamic black setting page, so a TITAN with the stock dynamic black gets the page as the X50 does; v1.3.44 has
        // the same trees and a gmpf table that keeps every v1.3.38 call: the same rows
        for (String m : new String[]{"H0061", "H0062", "H0063"}) {
            ok(m + " v1.3.44: the rows of v1.3.38", Mt9681Features.featuresOf(m, V1344).equals(Mt9681Features.featuresOf(m, V1338)));
        }
        for (String m : new String[]{"H0061", "H0062", "H0063"}) {
            Set<FeatureId> on = Mt9681Features.featuresOf(m, V1338), old = Mt9681Features.featuresOf(m, GmpfHash.TITAN_V1299_FIRMWARE);
            boolean black = old.contains(FeatureId.PICTURE_DYNAMIC_BLACK);
            ok(m + " v1.3.38: the page exactly where its stock has the dynamic black",
                    black ? Arrays.stream(ROWS).allMatch(on::contains) && !on.contains(FeatureId.PICTURE_DYNAMIC_BLACK)
                            : Arrays.stream(ROWS).noneMatch(on::contains));
        }
        java.util.Set<FeatureId> all = new java.util.LinkedHashSet<>(Mt9681Features.featuresOf("G0111", V1264));
        all.addAll(Arrays.asList(ROWS));
        java.util.Set<FeatureId> noBlack = new java.util.LinkedHashSet<>(all);
        noBlack.remove(FeatureId.PICTURE_DYNAMIC_BLACK);
        Set<FeatureId> with = X50FirmwareRows.offered(all, "G0111", V1338), without = X50FirmwareRows.offered(all, "G0111", V1264);
        ok("no page without the stock dynamic black row", Arrays.stream(ROWS).noneMatch(
                X50FirmwareRows.offered(noBlack, "G0111", V1338)::contains)
                && with.contains(FeatureId.PICTURE_DB_PAGE) && !with.contains(FeatureId.PICTURE_DYNAMIC_BLACK));
        ok("a firmware without the page keeps the picture settings' own switch", without.contains(FeatureId.PICTURE_DYNAMIC_BLACK)
                && !without.contains(FeatureId.PICTURE_DB_PAGE));
        ok("the TITAN trees name the page (offered once a TITAN firmware hash has the calls)",
                ModelMenu.of("H0062").has(FeatureId.PICTURE_DB_PAGE) && !ModelMenu.of("G0155").has(FeatureId.PICTURE_DB_PAGE));
        ok("the page's rows are firmware rows", Arrays.stream(ROWS).allMatch(f -> X50FirmwareRows.firmwareOf(f) != null)
                && X50FirmwareRows.firmwareOf(FeatureId.PICTURE_DYNAMIC_BLACK) == null);
        ok("the editor rows are opened screens", Arrays.asList(Mt9681Features.OPENED).contains(FeatureId.PICTURE_DB_SUBTITLE_TOP)
                && Arrays.asList(Mt9681Features.OPENED).contains(FeatureId.PICTURE_DB_SUBTITLE_BOTTOM));
    }

    private static Set<FeatureId> sub(Set<FeatureId> s) {
        Set<FeatureId> c = new java.util.LinkedHashSet<>(s);
        c.removeAll(Arrays.asList(ROWS));
        return c;
    }

    static void rows(String m) {
        Mt9681FeaturesTest.Rig r = new Mt9681FeaturesTest.Rig(m, null, null, null, V1338);
        r.hal.picMode = 10;
        ok(m + ": AI refuses the page like the whole picture settings page (stock image_mode_setting)",
                r.set(FeatureId.PICTURE_DB_LEVEL, "high").kind != ResultKind.DONE
                        && r.hal.log.stream().noneMatch(l -> l.startsWith("setDynamicBlackLevel")));
        r.hal.picMode = 9;     // sport: the stock picture settings page opens (PictureSettingsRule)
        r.hal.black = 1;
        r.hal.dbLevel = Hal.DYNAMIC_BLACK_HIGH;
        MenuState s = r.read();
        ok(m + ": switch on from 174, level high from 175 (3)", "on".equals(s.get(FeatureId.PICTURE_DB_SWITCH))
                && "high".equals(s.get(FeatureId.PICTURE_DB_LEVEL)) && r.hal.log.contains("getDynamicBlackLevel()"));
        ok(m + ": nothing greyed while on", !s.disabled(FeatureId.PICTURE_DB_RESET) && !s.disabled(FeatureId.PICTURE_DB_SUBTITLE_TOP));
        r.hal.dbLevel = 2;
        ok(m + ": any other level reads as low (stock)", "low".equals(r.read().get(FeatureId.PICTURE_DB_LEVEL)));
        r.clear();
        ok(m + ": level high = 173(3), read back", r.set(FeatureId.PICTURE_DB_LEVEL, "high").kind == ResultKind.DONE
                && r.hal.log.contains("setDynamicBlackLevel(3)") && r.hal.dbLevel == 3);
        r.clear();
        ok(m + ": level low = 173(1)", r.set(FeatureId.PICTURE_DB_LEVEL, "low").kind == ResultKind.DONE
                && r.hal.log.contains("setDynamicBlackLevel(1)"));
        r.hal.dbLevelTakes = false;
        r.clear();
        ok(m + ": a level the vendor does not take is not done (read back)", r.set(FeatureId.PICTURE_DB_LEVEL, "high").kind != ResultKind.DONE
                && r.hal.log.contains("setDynamicBlackLevel(3)"));
        r.hal.dbLevelTakes = true;
        r.clear();
        ok(m + ": an unknown level sends nothing", r.set(FeatureId.PICTURE_DB_LEVEL, "medium").kind != ResultKind.DONE
                && r.hal.log.stream().noneMatch(l -> l.startsWith("setDynamicBlackLevel")));
        r.clear();
        ok(m + ": reset while on = 235 and the page read again", r.set(FeatureId.PICTURE_DB_RESET, "").kind == ResultKind.DONE
                && r.hal.maskResets == 1 && r.hal.log.lastIndexOf("getDynamicBlackType()") > r.hal.log.indexOf("resetDynamicBlackSubtitleRegion()"));
        r.hal.maskResetAnswer = -1;
        ok(m + ": a failed reset is not done", r.set(FeatureId.PICTURE_DB_RESET, "").kind != ResultKind.DONE);
        r.hal.maskResetAnswer = 0;
        r.hal.black = 0;
        s = r.read();
        ok(m + ": switch off greys the masks and the reset (stock setEnabled)", "off".equals(s.get(FeatureId.PICTURE_DB_SWITCH))
                && s.disabled(FeatureId.PICTURE_DB_RESET) && s.disabled(FeatureId.PICTURE_DB_SUBTITLE_TOP)
                && s.disabled(FeatureId.PICTURE_DB_SUBTITLE_BOTTOM) && !s.disabled(FeatureId.PICTURE_DB_LEVEL));
        r.clear();
        int before = r.hal.maskResets;
        ok(m + ": reset while off is refused, nothing sent", r.set(FeatureId.PICTURE_DB_RESET, "").kind != ResultKind.DONE
                && r.hal.maskResets == before);
        r.clear();
        ok(m + ": the page switch on = 172(1)", r.set(FeatureId.PICTURE_DB_SWITCH, "on").kind == ResultKind.DONE && r.hal.black == 1);
        oneState(m, r);

        for (FeatureId f : new FeatureId[]{FeatureId.PICTURE_DB_SUBTITLE_TOP, FeatureId.PICTURE_DB_SUBTITLE_BOTTOM}) {
            r.clear();
            ok(m + ": open " + f.id + " on v1.3.38 = the host's mask editor", r.f.open(f, () -> { }) && r.host.log.contains("open " + f));
        }

        Mt9681FeaturesTest.Rig old = new Mt9681FeaturesTest.Rig(m, null, null, null, V1264);
        old.hal.black = 1;
        MenuState o = old.read();
        ok(m + " v1.2.64: no page rows read, no 175", o.get(FeatureId.PICTURE_DB_LEVEL) == null && o.get(FeatureId.PICTURE_DB_SWITCH) == null
                && !old.hal.log.contains("getDynamicBlackLevel()"));
        old.clear();
        old.set(FeatureId.PICTURE_DB_LEVEL, "high");
        old.set(FeatureId.PICTURE_DB_RESET, "");
        ok(m + " v1.2.64: no level or reset call whoever asks", old.hal.log.stream().noneMatch(l -> l.startsWith("setDynamicBlackLevel"))
                && old.hal.maskResets == 0);
    }

    /** One dynamic black state on v1.3.38: the page's switch, 174 read live, the tuning row following the same read. */
    static void oneState(String m, Mt9681FeaturesTest.Rig r) {
        r.hal.black = 1;
        r.hal.tuning = 0.005;
        r.clear();
        MenuState s = r.read();
        ok(m + " v1.3.38: no picture settings switch read or shown, the page's switch reads 174",
                s.get(FeatureId.PICTURE_DYNAMIC_BLACK) == null && "on".equals(s.get(FeatureId.PICTURE_DB_SWITCH))
                        && r.hal.log.contains("getDynamicBlackType()"));
        ok(m + " v1.3.38: the tuning under it is read while on", Integer.valueOf(10).equals(s.number(FeatureId.PICTURE_BLACK_TUNING))
                && !s.hidden(FeatureId.PICTURE_BLACK_TUNING));
        r.clear();
        ok(m + " v1.3.38: a set on the gone switch row sends nothing", r.set(FeatureId.PICTURE_DYNAMIC_BLACK, "off").kind != ResultKind.DONE
                && r.hal.black == 1 && r.hal.log.stream().noneMatch(l -> l.startsWith("setDynamicBlackType")));
        r.clear();
        ok(m + ": the page switch off = 172(0)", r.set(FeatureId.PICTURE_DB_SWITCH, "off").kind == ResultKind.DONE && r.hal.black == 0);
        r.clear();
        s = r.read();
        ok(m + " v1.3.38: switched off on the page, the tuning hides from the same 174 (one state)",
                "off".equals(s.get(FeatureId.PICTURE_DB_SWITCH)) && s.hidden(FeatureId.PICTURE_BLACK_TUNING)
                        && r.hal.log.stream().noneMatch(l -> l.startsWith("getVibrantHDRXCoeff")));
        ok(m + " v1.3.38: a tuning step while off is refused", r.set(FeatureId.PICTURE_BLACK_TUNING, "3").kind != ResultKind.DONE);
        r.hal.black = 1;
        ok(m + " v1.3.38: a tuning step while on = 193", r.set(FeatureId.PICTURE_BLACK_TUNING, "4").kind == ResultKind.DONE
                && r.hal.log.contains("setVibrantHDRXCoeff(0.002)"));
    }

    /**
     * The editor's keys (SubtitleMask.route): BACK leaves from every state (the card, the mask before and after its read,
     * resize or move is no input of the rule, so both alike), OK and the arrows only where stock takes them.
     */
    static void keys() {
        SubtitleMaskKey EXIT = SubtitleMaskKey.EXIT, NONE = SubtitleMaskKey.NONE, PASS = SubtitleMaskKey.PASS;
        int[] arrows = {SubtitleMask.UP, SubtitleMask.DOWN, SubtitleMask.LEFT, SubtitleMask.RIGHT};
        for (boolean intro : new boolean[]{true, false}) {
            for (boolean ready : new boolean[]{true, false}) {
                String st = (intro ? "card" : "mask") + (ready ? "" : ", not read yet");
                ok("BACK closes at its UP (" + st + "), also with no DOWN seen", SubtitleMask.route(SubtitleMask.BACK, false, 0, intro, ready) == EXIT);
                ok("BACK's DOWN and its repeats are only taken (" + st + ")", SubtitleMask.route(SubtitleMask.BACK, true, 0, intro, ready) == NONE
                        && SubtitleMask.route(SubtitleMask.BACK, true, 3, intro, ready) == NONE);
                for (int k : new int[]{24, 25, 164, 85, 82}) {
                    ok("key " + k + " goes on to the window (" + st + ")", SubtitleMask.route(k, true, 0, intro, ready) == PASS
                            && SubtitleMask.route(k, false, 0, intro, ready) == PASS);
                }
            }
        }
        for (int ok : new int[]{SubtitleMask.CENTER, SubtitleMask.ENTER}) {
            ok("OK " + ok + " on the card = Start", SubtitleMask.route(ok, true, 0, true, true) == SubtitleMaskKey.START);
            ok("OK " + ok + " on the mask swaps resize and move", SubtitleMask.route(ok, true, 0, false, true) == SubtitleMaskKey.TOGGLE);
            ok("OK " + ok + " held, released or before the read does nothing more", SubtitleMask.route(ok, true, 1, false, true) == NONE
                    && SubtitleMask.route(ok, false, 0, false, true) == NONE && SubtitleMask.route(ok, true, 0, true, false) == NONE
                    && SubtitleMask.route(ok, true, 0, false, false) == NONE);
        }
        for (int a : arrows) {
            ok("arrow " + a + " steps the read mask, held too", SubtitleMask.route(a, true, 0, false, true) == SubtitleMaskKey.STEP
                    && SubtitleMask.route(a, true, 5, false, true) == SubtitleMaskKey.STEP);
            ok("arrow " + a + " on the card, before the read or released: nothing", SubtitleMask.route(a, true, 0, true, true) == NONE
                    && SubtitleMask.route(a, true, 0, false, false) == NONE && SubtitleMask.route(a, false, 0, false, true) == NONE);
        }
    }

    static void mask() {
        int T = SubtitleMask.TOP, B = SubtitleMask.BOTTOM;
        ok("stock defaults", Arrays.equals(SubtitleMask.defaults(T), new int[]{230, 86, 1690, 389})
                && Arrays.equals(SubtitleMask.defaults(B), new int[]{230, 691, 1690, 994}));
        int[] t = SubtitleMask.defaults(T);
        ok("top resize: LEFT widens the left edge by 10", Arrays.equals(SubtitleMask.scale(T, t, SubtitleMask.LEFT), new int[]{220, 86, 1690, 389}));
        ok("top resize: DOWN moves the bottom edge", Arrays.equals(SubtitleMask.scale(T, t, SubtitleMask.DOWN), new int[]{230, 86, 1690, 399}));
        ok("top resize: the bottom edge stops at the middle", SubtitleMask.scale(T, new int[]{230, 86, 1690, 535}, SubtitleMask.DOWN)[3] == 540);
        ok("top resize: the left edge stops 40 from the screen edge", SubtitleMask.scale(T, new int[]{45, 86, 1690, 389}, SubtitleMask.LEFT)[0] == 40);
        ok("top resize: at least 80 wide and high", SubtitleMask.scale(T, new int[]{1605, 86, 1690, 389}, SubtitleMask.RIGHT)[0] == 1610
                && SubtitleMask.scale(T, new int[]{230, 86, 1690, 170}, SubtitleMask.UP)[3] == 166);
        int[] b = SubtitleMask.defaults(B);
        ok("bottom resize: UP moves the top edge, RIGHT the right edge", Arrays.equals(SubtitleMask.scale(B, b, SubtitleMask.UP), new int[]{230, 681, 1690, 994})
                && Arrays.equals(SubtitleMask.scale(B, b, SubtitleMask.RIGHT), new int[]{230, 691, 1700, 994}));
        ok("bottom resize: the top edge stops at the middle, the right edge 40 from the edge",
                SubtitleMask.scale(B, new int[]{230, 545, 1690, 994}, SubtitleMask.UP)[1] == 540
                        && SubtitleMask.scale(B, new int[]{230, 691, 1875, 994}, SubtitleMask.RIGHT)[2] == 1880);
        ok("move: the whole mask by 10", Arrays.equals(SubtitleMask.move(T, t, SubtitleMask.RIGHT), new int[]{240, 86, 1700, 389}));
        ok("move: the top mask stays in the upper half and 40 from the top", SubtitleMask.move(T, new int[]{230, 45, 1690, 389}, SubtitleMask.UP)[1] == 40
                && SubtitleMask.move(T, new int[]{230, 86, 1690, 535}, SubtitleMask.DOWN)[3] == 540);
        ok("move: the bottom mask stays in the lower half", SubtitleMask.move(B, new int[]{230, 545, 1690, 994}, SubtitleMask.UP)[1] == 540
                && SubtitleMask.move(B, new int[]{230, 691, 1690, 1035}, SubtitleMask.DOWN)[3] == 1040);
        ok("constrained keeps the size", Arrays.equals(SubtitleMask.constrained(T, new int[]{0, 0, 100, 100}), new int[]{40, 40, 140, 140}));
        ok("233 words: region, 2 points of size 12, normalized and on screen", Arrays.equals(SubtitleMask.setWords(B, new int[]{1690, 994, 230, 691}),
                new int[]{1, 2, 1, 12, 230, 691, 1, 12, 1690, 994}) && SubtitleMask.setWords(T, new int[]{-5, 0, 2000, 300})[4] == 0
                && SubtitleMask.setWords(T, new int[]{-5, 0, 2000, 300})[8] == 1920);
        boolean threw = false;
        try {
            SubtitleMask.setWords(2, t);
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        ok("no third region", threw);
        ok("the editor rows guard the calls", SubtitleMask.row(T) == FeatureId.PICTURE_DB_SUBTITLE_TOP && SubtitleMask.row(B) == FeatureId.PICTURE_DB_SUBTITLE_BOTTOM);
    }

    static String read(File gsi, String rel) throws Exception {
        return new String(Files.readAllBytes(new File(gsi, rel).toPath()), StandardCharsets.UTF_8);
    }

    static void statics(File gsi) throws Exception {
        String gmpf = read(gsi, "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/Gmpf.java");
        String[] calls = {"SET_DYNAMIC_BLACK_LEVEL", "GET_DYNAMIC_BLACK_LEVEL", "SET_DYNAMIC_BLACK_SUBTITLE_REGION",
                "GET_DYNAMIC_BLACK_SUBTITLE_REGION", "RESET_DYNAMIC_BLACK_SUBTITLE_REGION", "GET_HDMI_COLOR_SPACE_INFO"};
        for (String c : calls) {
            String use = "GmpfCall." + c + ",";
            int i = gmpf.indexOf(use);
            int head = gmpf.lastIndexOf("throws RemoteException {", i);
            ok(c + ": sent once, in a method that starts with the firmware guard", i > 0 && gmpf.indexOf(use, i + 1) < 0
                    && head > 0 && gmpf.indexOf("firmwareGuard(", head) > head && gmpf.indexOf("firmwareGuard(", head) < i);
        }
        ok("the firmware guard checks the guarded hash", gmpf.contains("String h = guardedHash(i);")
                && gmpf.contains("if (!f.on(h)) throw new IllegalStateException("));
        String allowed = read(gsi, "devices/g0111/research/allowed_lumenprojector.tsv");
        for (String row : new String[]{"DisplayManager\t173\t", "DisplayManager\t175\t", "DisplayManager\t233\t",
                "DisplayManager\t234\t", "DisplayManager\t235\t", "GmTvManager\t204\t"}) {
            String line = Arrays.stream(allowed.split("\n")).filter(l -> l.startsWith(row)).findFirst().orElse("");
            ok(row.trim() + ": a v1.3.38 only row of the allow list", line.contains("\tfw:aidl_codes_v1338.tsv\t")
                    || row.startsWith("GmTvManager\t204") && line.contains("\tfw:aidl_codes_v1338.tsv,g0155/aidl_codes.tsv\t"));
        }
        // 204 is also on the RS30 Flagship line (G0155, G0169, G0171: one hash): its row names that table as well, and only
        // that one besides the v1.3.38 table (no other RS30 table, no older X50 one)
        ok("GmTvManager 204: the allow row names the v1.3.38 table and the RS30 Flagship's, nothing else",
                Arrays.stream(allowed.split("\n")).anyMatch(l -> l.startsWith("GmTvManager\t204\t")
                        && l.contains("\tfw:aidl_codes_v1338.tsv,g0155/aidl_codes.tsv\t")));
        String reader = read(gsi, "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/X50SignalReader.java");
        ok("the signal reader offers the colour space only on its firmware", reader.contains("GmpfFirmware.HDMI_COLOR_SPACE.offered(")
                && reader.contains("case COLOR_SPACE:"));
        ok("the menu passes the running firmware", read(gsi, "apps/LumenProjector/host/activity/src/org/lumen/x50/projector/X50Menu.java")
                .contains("SystemProperties.get(HashRule.FIRMWARE_PROP, \"\")"));
        String ed = read(gsi, "apps/LumenProjector/host/activity/src/org/lumen/x50/projector/SubtitleMaskActivity.java");
        int exit = ed.indexOf("            case EXIT:\n"), back = ed.indexOf("    private void back() {");
        ok("the editor runs the key rule and closes on EXIT", ed.contains("switch (SubtitleMask.route(code, e.getAction() == KeyEvent.ACTION_DOWN,")
                && exit > 0 && ed.indexOf("                back();\n                return true;", exit) == exit + "            case EXIT:\n".length());
        ok("the editor passes the keys it does not take", ed.contains("            default:\n                return super.dispatchKeyEvent(e);"));
        ok("closing saves the last change, finishes and gives the menu back", back > 0
                && ed.indexOf("if (ready && !intro) H.post(() -> send(last));", back) > back && ed.indexOf("        finish();", back) > back
                && ed.indexOf("if (r != null) MAIN.post(r);", back) > back);
        ok("the editor hides the menu as stock and its gear closes it", ed.contains("@Override public boolean hidesMenu() { return true; }")
                && ed.contains("@Override public void onMenuKey(boolean held) { back(); }")
                && ed.contains("public final class SubtitleMaskActivity extends ToolActivity {"));
    }
}
