// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.hal.ArgSpec;
import org.lumen.menu.FeatureId;
import org.lumen.menu.PictureSettingsRule;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.testkit.Check;
import org.lumen.testkit.HalTrace;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Host checks of the X50 family's colour and screen pages and the original frame (rs30-parity-picture2): the parcel
 * words byte for byte against the stock layouts (the working notes, GmpfParcels), every
 * encoder held to its Call's argument range in GmpfCall, the stock sequences over ColorHal with a recording fake held
 * to the same ranges, and the adapter rows on the RS30 and the X50 (Mt9681Features with X50ColorRows).
 *   java org.lumen.x50.projector.ColorTest APP_DIR
 */
public final class ColorTest {
    private static final Check CHECK = new Check("ColorTest");
    private static final Map<String, String> SPECS = new HashMap<>();
    private static String appDir;

    static void ok(String what, boolean v) { CHECK.ok(what, v); }

    /** The little-endian bytes of the words as Parcel lays them down, in hex, a space every four bytes. */
    static String hex(int[] words) {
        ByteBuffer b = ByteBuffer.allocate(words.length * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (int w : words) b.putInt(w);
        StringBuilder s = new StringBuilder();
        byte[] a = b.array();
        for (int i = 0; i < a.length; i++) {
            if (i > 0 && i % 4 == 0) s.append(' ');
            s.append(String.format("%02x", a[i] & 0xff));
        }
        return s.toString();
    }

    static String zeros(int words) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < words; i++) s.append(" 00000000");
        return s.toString();
    }

    static String minus(int words) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < words; i++) s.append(" ffffffff");
        return s.toString();
    }

    /** Does the Call named {@code call} in GmpfCall accept these argument words? */
    static boolean allowed(String call, int[] words) {
        String spec = SPECS.get(call);
        if (spec == null) throw new IllegalStateException("no Call " + call);
        return ArgSpec.matches(spec, words);
    }

    /** A vendor with the colour and screen calls: the stock code of each call in its log line, ranges as the allow list. */
    static final class FakeColor implements ColorHal {
        final List<String> log = HalTrace.list();
        final int[] wb2 = {50, 50, 50, 50, 50, 50};
        final Map<Integer, int[]> points = new HashMap<>();
        final byte[][] hsy = new byte[3][7];
        int hdrType = 0, gain = 10, size = 100, dvGain = 10, dvSize = 100, dvMode = 0, auto = 0, outOfRange;
        boolean dvStuck;
        /** what the vendor's reset of a colour page changes beside that page */
        Runnable onReset;
        String lut = "/mnt/vendor/xgimiconfig/G0155/HDR/3dlut0.cube";
        /** false: the vendor reads nothing back (166, 118, 186 not filled) */
        boolean filled = true;

        FakeColor() {
            for (int l : ColorSequences.WB_LEVELS) points.put(l, new int[] {50, 50, 50});
            for (byte[] a : hsy) Arrays.fill(a, (byte) 50);
        }

        private void range(boolean in, String what) {
            if (!in) { outOfRange++; throw new IllegalArgumentException(what); }
        }

        @Override public int wb2(int item) { log.add((18 + 2 * item) + " get(0)"); return wb2[item]; }
        @Override public boolean wb2Set(int item, int value) {
            range(item >= 0 && item < 6 && allowed("SET_COLOR_TEMP_RED_GAIN", new int[] {0, value}), "wb2 " + item + " " + value);
            log.add((17 + 2 * item) + " set(0," + value + ")");
            wb2[item] = value;
            return true;
        }
        @Override public int[] wbPoint(int level) {
            range(allowed("GET_ONE_OF_MULTI_POINT_WB", new int[] {level}), "166 " + level);
            log.add("166 getOneOfMultiPointWB(" + level + ")");
            return filled ? points.get(level).clone() : null;
        }
        @Override public boolean wbPointSet(int level, int r, int g, int b) {
            range(allowed("SET_ONE_OF_MULTI_POINT_WB", GmpfParcels.wbPoint(level, r, g, b)), "165");
            log.add("165 setOneOfMultiPointWB(" + level + ",{" + level + "," + r + "," + g + "," + b + "})");
            points.put(level, new int[] {r, g, b});
            return true;
        }
        @Override public byte[] hsy(int type) {
            range(allowed("GET_HSY_COLOR_MODEL", GmpfParcels.hsyGet(type)), "118 " + type);
            log.add("118 getHsyColorModel(0," + type + ")");
            return filled ? hsy[type].clone() : null;
        }
        @Override public boolean hsySet(int type, byte[] values) {
            range(allowed("SET_HSY_COLOR_MODEL", GmpfParcels.hsySet(type, values)), "117 " + type);
            log.add("117 setHsyColorModel(0," + type + "," + Arrays.toString(values) + ")");
            hsy[type] = values.clone();
            return true;
        }
        @Override public boolean colorReset(int paramClass) {
            range(allowed("RESET_PICTURE_TO_DEFAULT", new int[] {0, 0, paramClass}), "164 " + paramClass);
            log.add("164 ResetPictureToDefault(0,0," + paramClass + ")");
            if (onReset != null) onReset.run();
            return true;
        }
        @Override public int hdrType() { log.add("78 getHdrType()"); return hdrType; }
        @Override public int[] screen() { log.add("186 GetScreenMetaData()"); return filled ? new int[] {gain, size} : null; }
        @Override public int screenSet(int g, int s) {
            range(allowed("SET_SCREEN_META_DATA", GmpfParcels.screenMeta(g, s)), "185 " + g + " " + s);
            log.add("185 SetScreenMetaData(" + g + "," + s + ")");
            gain = g;
            size = s;
            return 0;
        }
        @Override public int dvSize() { log.add("76 getDolbyVisionTmaxSize()"); return dvSize; }
        @Override public int dvGain() { log.add("77 getDolbyVisionTmaxGain()"); return dvGain; }
        @Override public boolean dvSet(int g, int s) {
            range(allowed("SET_DOLBY_VISION_TMAX", new int[] {g, s}), "73 " + g + " " + s);
            log.add("73 setDolbyVisionTmax(" + g + "," + s + ")");
            dvGain = g;
            dvSize = s;
            return true;
        }
        @Override public int dvMode() { log.add("75 getDolbyVisionPicMode()"); return dvMode; }
        @Override public boolean dvModeSet(int m) {
            range(allowed("SET_DOLBY_VISION_PIC_MODE", new int[] {m}), "74 " + m);
            log.add("74 setDolbyVisionPicMode(" + m + ")");
            if (!dvStuck) dvMode = m;
            return true;
        }
        @Override public int autoSwitch() { log.add("163 getExtDecInfo(function&auto_switcher)"); return auto; }
        @Override public boolean autoSwitchSet(boolean on) {
            log.add("162 toggleAutoMode(0," + on + ")");
            auto = on ? 1 : 0;
            return true;
        }
        @Override public String lut() { log.add("155 getCustomized3DLut()"); return lut; }
        @Override public boolean lutOriginalSet() {
            log.add("154 setCustomized3DLut(original)");
            lut = ColorSequences.lutOriginal("G0155");
            return true;
        }

        /** The writes only, in order. */
        List<String> writes() {
            List<String> w = new ArrayList<>();
            for (String l : log) {
                String code = l.substring(0, l.indexOf(' '));
                if (Arrays.asList("17", "19", "21", "23", "25", "27", "165", "117", "164", "185", "73", "74", "162", "154").contains(code)) w.add(l);
            }
            return w;
        }
    }

    public static void main(String[] a) throws Exception {
        FamilyModels.tables();
        appDir = a[0];
        String src = new String(Files.readAllBytes(Paths.get(a[0], "src/org/lumen/x50/projector/GmpfCall.java")), StandardCharsets.UTF_8);
        Matcher m = Pattern.compile("\\n    ([A-Z0-9_]+)\\(GmpfIface\\.\\w+, HalCodes\\.\\w+, \"\\w+\", \"([^\"]*)\"\\)").matcher(src);
        while (m.find()) SPECS.put(m.group(1), m.group(2));
        boolean all = true;
        for (String c : new String[] {"SET_COLOR_TEMP_RED_GAIN", "GET_COLOR_TEMP_BLUE_OFFSET", "SET_HSY_COLOR_MODEL", "GET_HSY_COLOR_MODEL",
                "SET_ONE_OF_MULTI_POINT_WB", "GET_ONE_OF_MULTI_POINT_WB", "SET_SCREEN_META_DATA", "GET_SCREEN_META_DATA",
                "SET_DOLBY_VISION_TMAX", "GET_DOLBY_VISION_TMAX_SIZE", "GET_DOLBY_VISION_TMAX_GAIN", "TOGGLE_AUTO_MODE", "GET_EXT_DEC_INFO",
                "SET_CUSTOMIZED_3D_LUT", "GET_CUSTOMIZED_3D_LUT", "GET_CURRENT_3D_FORMAT", "GET_OUTPUT_TIMING_INFO", "TOGGLE_FD_BOOST",
                "RESET_PICTURE_TO_DEFAULT"}) all &= SPECS.containsKey(c);
        ok("GmpfCall read: every Call of these pages with its range", all);
        grammar();
        wire();
        ranges();
        sequences();
        adapter();
        resetsBesideTheirPage();
        dolbyPictureModes();
        picturePage();
        originalFrame();
        CHECK.done();
    }

    /** A Hal that is also CustomPictureHal: the user mode calls answer as the vendor does, the rest is {@code h}. */
    static Hal withUserModes(Hal h) {
        return (Hal) java.lang.reflect.Proxy.newProxyInstance(Hal.class.getClassLoader(), new Class<?>[] {Hal.class, CustomPictureHal.class},
                (px, m, args) -> {
                    if (m.getDeclaringClass() == CustomPictureHal.class) return m.getReturnType() == boolean.class ? (Object) true : (Object) 1;
                    try {
                        return m.invoke(h, args);
                    } catch (java.lang.reflect.InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
    }

    /**
     * Dolby Vision content on every family model: the picture mode list is Dolby Vision Bright and Dark (stock
     * image_mode_4_state nodes image_mode_picture_dolby_bright other 0 / _soft other 1, support DOLBY), the value is the
     * 75 read, a choice is 74 and the 75 read back, the normal modes are refused, the menu greys by the 78 kind; on any
     * other content the Dolby Vision modes are refused and the normal ones work.
     */
    static void dolbyPictureModes() throws Exception {
        for (String model : new String[] {"G0111", "G0100", "G0155", "G0170", "H0061", "H0062", "H0063"}) {
            FakeColor c = new FakeColor();
            ProPictureTest.FakePro pro = new ProPictureTest.FakePro();
            Mt9681FeaturesTest.Rig r = new Mt9681FeaturesTest.Rig(model, new Rs30RowsTest.FakePicture(), pro, c, "", ColorTest::withUserModes);
            ModelMenu mm = ModelMenu.of(model);
            String normal = mm.pictureTokens().get(1);
            ok(model + ": the Dolby Vision modes are in this model's picture mode list", mm.dolbyModes);
            c.hdrType = 2;
            pro.hdrType = 2;
            r.hal.picMode = 101;                 // the vendor's own id while Dolby Vision plays: no user mode then
            r.host.users.add(101);               // even if a mode of the user had the same id
            c.dvMode = 0;
            MenuState s = r.read();
            ok(model + ": Dolby Vision reads the picture mode from 75, Bright", "dv_bright".equals(s.get(FeatureId.PICTURE_MODE))
                    && c.log.contains("75 getDolbyVisionPicMode()"));
            ok(model + ": Dolby Vision is the content kind and the format", s.signal() == org.lumen.menu.Signal.DOLBY
                    && s.format() == org.lumen.menu.HdrFormat.DOLBY_VISION);
            c.log.clear();
            r.clear();
            ok(model + ": Dolby Vision Dark = 74 with other 1, the 75 read back", r.set(FeatureId.PICTURE_MODE, "dv_dark").kind == ResultKind.DONE
                    && c.writes().equals(Arrays.asList("74 setDolbyVisionPicMode(1)")) && c.dvMode == 1
                    && c.log.lastIndexOf("75 getDolbyVisionPicMode()") > c.log.indexOf("74 setDolbyVisionPicMode(1)"));
            ok(model + ": the Dark mode now reads back", "dv_dark".equals(r.read().get(FeatureId.PICTURE_MODE)));
            c.log.clear();
            ok(model + ": Dolby Vision Bright = 74 with 0", r.set(FeatureId.PICTURE_MODE, "dv_bright").kind == ResultKind.DONE
                    && c.writes().equals(Arrays.asList("74 setDolbyVisionPicMode(0)")) && c.dvMode == 0);
            c.dvStuck = true;
            ok(model + ": a Dolby Vision mode that did not take is not done", r.set(FeatureId.PICTURE_MODE, "dv_dark").kind != ResultKind.DONE);
            c.dvStuck = false;
            r.clear();
            c.log.clear();
            Result n = r.set(FeatureId.PICTURE_MODE, normal);
            ok(model + ": a normal mode is refused while Dolby Vision plays, nothing sent", n.kind == ResultKind.REFUSED
                    && !Mt9681FeaturesTest.any(r.hal.log, "setPictureMode") && c.writes().isEmpty());
            c.dvMode = 2;
            ok(model + ": a Dolby Vision mode outside the stock list is Other", "other".equals(r.read().get(FeatureId.PICTURE_MODE)));
            c.dvMode = 0;
            ok(model + ": no new user mode while Dolby Vision plays: the entry hidden, the action refused",
                    r.read().hidden(FeatureId.PICTURE_CUSTOM_NEW) && r.run(FeatureId.PICTURE_CUSTOM_NEW).kind == ResultKind.REFUSED);
            c.auto = 1;
            ok(model + ": the auto mode switch is hidden while Dolby Vision plays", r.read().hidden(FeatureId.PICTURE_AUTO_SWITCH));
            c.auto = 0;
            for (int t : new int[] {1, 4, 5, 0}) {          // HDR10, HLG, HDR10+, SDR
                c.hdrType = t;
                pro.hdrType = t;
                r.hal.picMode = mm.pictureModes()[1];
                c.log.clear();
                s = r.read();
                ok(model + " hdr type " + t + ": the normal mode reads, 75 not read", normal.equals(s.get(FeatureId.PICTURE_MODE))
                        && !c.log.contains("75 getDolbyVisionPicMode()") && s.signal() != org.lumen.menu.Signal.DOLBY);
                c.log.clear();
                ok(model + " hdr type " + t + ": a Dolby Vision mode refused, nothing sent",
                        r.set(FeatureId.PICTURE_MODE, "dv_bright").kind == ResultKind.REFUSED && c.writes().isEmpty());
            }
            r.hal.picMode = 101;
            s = r.read();
            ok(model + ": on SDR the id of the stock list is a user mode again, a new one can be made",
                    org.lumen.menu.CustomModes.token(101).equals(s.get(FeatureId.PICTURE_MODE)) && !s.hidden(FeatureId.PICTURE_CUSTOM_NEW));
            r.clear();
            ok(model + ": on SDR a normal mode is sent", r.set(FeatureId.PICTURE_MODE, normal).kind == ResultKind.DONE
                    && Mt9681FeaturesTest.any(r.hal.log, "setPictureMode"));
        }
        ok("the picture.mode tokens of the Dolby Vision modes at their stock other values",
                "dv_bright".equals(ColorSequences.dvPictureToken(0)) && "dv_dark".equals(ColorSequences.dvPictureToken(1))
                        && ColorSequences.dvPictureToken(2) == null && ColorSequences.dvPictureMode("dv_dark") == 1
                        && ColorSequences.dvPictureMode("bright") == -1 && ColorSequences.dvPictureMode("sport") == -1);
    }

    /** lumen-hal: the ArgSpec words for value sets and packed bytes, and ParcelWords' arrays and strings. */
    static void grammar() {
        ok("ArgSpec value set: one of the values, no other", ArgSpec.matches("80|90|300", new int[] {90})
                && ArgSpec.matches("80|90|300", new int[] {300}) && !ArgSpec.matches("80|90|300", new int[] {85}));
        ok("ArgSpec value set malformed: one value, an empty value, a range inside", ArgSpec.error("1|") != null
                && ArgSpec.error("|2") != null && ArgSpec.error("1|2..3") != null && ArgSpec.error("-1|4") == null);
        ok("ArgSpec packed bytes: every low byte in range, the bytes above zero", ArgSpec.matches("b4:0..100", new int[] {0x64003200})
                && !ArgSpec.matches("b4:0..100", new int[] {0x65000000}) && ArgSpec.matches("b3:0..100", new int[] {0x00646464})
                && !ArgSpec.matches("b3:0..100", new int[] {0x01646464}) && ArgSpec.matches("b1:5..6", new int[] {6})
                && !ArgSpec.matches("b1:5..6", new int[] {4}));
        ok("ArgSpec packed bytes malformed: 0 or 5 bytes, a reversed range, over 255", ArgSpec.error("b0:0..1") != null
                && ArgSpec.error("b5:0..1") != null && ArgSpec.error("b4:5..3") != null && ArgSpec.error("b4:0..256") != null
                && ArgSpec.error("b4:0..255") == null);
        ok("ParcelWords: a null array and a null string are -1", Arrays.equals(org.lumen.hal.ParcelWords.byteArray(null), new int[] {-1})
                && Arrays.equals(org.lumen.hal.ParcelWords.string16(null), new int[] {-1}));
        byte[] five = {1, 2, 3, (byte) 200, 5};
        int[] w = org.lumen.hal.ParcelWords.byteArray(five);
        ok("ParcelWords: 5 bytes = length + 2 words, little endian, zero padded, read back", w.length == 3 && w[0] == 5
                && w[1] == 0xc8030201 && w[2] == 5 && Arrays.equals(org.lumen.hal.ParcelWords.bytes(w, 0), five)
                && org.lumen.hal.ParcelWords.byteArrayWords(5) == 3 && org.lumen.hal.ParcelWords.bytes(new int[] {5, 1}, 0) == null
                && org.lumen.hal.ParcelWords.bytes(new int[] {-1}, 0) == null);
        ok("ParcelWords: an empty string is length 0 and the 0 unit", Arrays.equals(org.lumen.hal.ParcelWords.string16(""), new int[] {0, 0})
                && hex(org.lumen.hal.ParcelWords.string16("ab")).equals("02000000 61006200 00000000"));
        ok("ParcelWords.concat keeps the order", Arrays.equals(org.lumen.hal.ParcelWords.concat(new int[] {1}, new int[] {}, new int[] {2, 3}),
                new int[] {1, 2, 3}));
    }

    /** The parcels byte for byte as the stock proxies write them (the design notes wire format and its examples). */
    static void wire() {
        ok("165: 20 % red 47 green 50 blue 53, the SPEC example", hex(GmpfParcels.wbPoint(20, 47, 50, 53))
                .equals("14000000 01000000 14000000 14000000 2f000000 32000000 35000000"));
        byte[] hue = {50, 50, 50, 61, 50, 50, 50};
        ok("117: hue array all 50, cyan 61, the SPEC example", hex(GmpfParcels.hsySet(0, hue))
                .equals("00000000 00000000 07000000 3232323d 32323200"));
        ok("118: (0, type, out byte[7]) goes as the length only", hex(GmpfParcels.hsyGet(2)).equals("00000000 02000000 07000000"));
        int[] meta = GmpfParcels.screenMeta(12, 100);
        ok("185: marker, SIZE 88, version 0, target 0, gain, size, 0, 0, the 54-byte array zero padded",
                meta.length == 23 && hex(meta).equals("01000000 58000000 00000000 00000000 0c000000 64000000 00000000 00000000 36000000"
                        + zeros(14)));
        ok("185: the parcelable is 88 bytes after the marker, SIZE counts itself", (meta.length - 1) * 4 == GmpfParcels.SCREEN_META_SIZE);
        // DisplayManager 116 (Dynamic laser): mode, then UserLumensLvlCfg_st as the stock AIDL
        // proxy writes it: marker, SIZE 80, [marker, SIZE 52, sys, all, [marker, SIZE 36, 8 colour levels]], bIgnoreWB,
        // bIgnoreLowPower, bSave, adjTime, reserved. The 8 colour levels are -1 (unset) as the vendor's own
        // ReCoverLumensMode sends them: 0 is read as explicit levels and pins the light to the level 0 floor.
        int[] dim = GmpfParcels.userLight(16, -1, 250);
        ok("116: 22 words, mode 16, sizes 80 / 52 / 36, sys -1, 250/1000, 8 colour levels -1, every flag 0 (bSave 0)",
                dim.length == 22 && hex(dim).equals("10000000 01000000 50000000 01000000 34000000 ffffffff fa000000 01000000"
                        + " 24000000" + minus(8) + zeros(5)));
        ok("116: back at the user level 7 carries the same -1 colour levels",
                hex(GmpfParcels.userLight(0, 7, 0)).equals("00000000 01000000 50000000 01000000 34000000 07000000"
                        + " 00000000 01000000 24000000" + minus(8) + zeros(5)));
        int[] zeroColour = GmpfParcels.userLight(16, -1, 250);
        for (int i = 9; i < 17; i++) zeroColour[i] = 0;
        ok("116: colour levels 0 (the explicit-level parcel) are not an allowed word",
                !allowed("SET_USER_LUMENS_MODE_AND_LEVEL", zeroColour));
        ok("116: the cfg parcelable is 80 bytes after its marker", (dim.length - 2) * 4 == GmpfParcels.USER_LUMENS_CFG_SIZE);
        ok("116: the user level parcelable is 52 bytes after its marker", (dim.length - 4 - 5) * 4 == GmpfParcels.USER_LEVEL_SIZE);
        ok("116: dimmed and back at level 7 are allowed words", allowed("SET_USER_LUMENS_MODE_AND_LEVEL", dim)
                && allowed("SET_USER_LUMENS_MODE_AND_LEVEL", GmpfParcels.userLight(0, 7, 0))
                && !allowed("SET_USER_LUMENS_MODE_AND_LEVEL", GmpfParcels.userLight(0, -1, 1001)));
        int[] key = GmpfParcels.string(GmpfParcels.AUTO_SWITCH_KEY);
        ok("163: String16 = 22 units, UTF-16LE, a 0 unit, padding (1 + 12 words)", key.length == 13 && key[0] == 22
                && hex(key).startsWith("16000000 66007500 6e006300") && hex(key).endsWith("65007200 00000000"));
        int[] path = GmpfParcels.string("/mnt/vendor/xgimiconfig/G0155/HDR/3dlut0.cube");
        ok("154: the original cube path, 45 units, terminator in the last word", path.length == 24 && path[0] == 45
                && hex(path).endsWith("65000000"));
        // replies
        ok("166 reply: return, marker, SIZE 20, per_gain, the three colours", Arrays.equals(GmpfParcels.wbPointRead(
                new int[] {1, 1, 20, 20, 47, 50, 53}), new int[] {47, 50, 53}));
        ok("166 reply: a failed call, a null parcelable or a wrong SIZE gives nothing (stock would show 0)",
                GmpfParcels.wbPointRead(new int[] {0, 1, 20, 20, 47, 50, 53}) == null
                        && GmpfParcels.wbPointRead(new int[] {1, 0, 20, 20, 47, 50, 53}) == null
                        && GmpfParcels.wbPointRead(new int[] {1, 1, 24, 20, 47, 50, 53}) == null
                        && GmpfParcels.wbPointRead(new int[] {1, 1, 20, 20, 47}) == null);
        ok("118 reply: return, length 7, the bytes", Arrays.equals(GmpfParcels.hsyRead(new int[] {1, 7, 0x3d323232, 0x00323232}), hue)
                && GmpfParcels.hsyRead(new int[] {0, 7, 0x3d323232, 0x00323232}) == null
                && GmpfParcels.hsyRead(new int[] {1, 6, 0x3d323232, 0x00323232}) == null);
        int[] reply = new int[24];
        reply[1] = 1;
        reply[2] = 88;
        reply[5] = 12;
        reply[6] = 120;
        ok("186 reply: gain_value and screen_diag", Arrays.equals(GmpfParcels.screenRead(reply), new int[] {12, 120}));
        reply[1] = 0;
        ok("186 reply: a null parcelable gives nothing", GmpfParcels.screenRead(reply) == null);
    }

    /** Every encoder's words inside its Call's range, and the transport refuses anything else. */
    static void ranges() {
        for (int l : ColorSequences.WB_LEVELS) {
            ok("165 level " + l + " allowed, 166 too", allowed("SET_ONE_OF_MULTI_POINT_WB", GmpfParcels.wbPoint(l, 0, 100, 37))
                    && allowed("GET_ONE_OF_MULTI_POINT_WB", new int[] {l}));
        }
        ok("165 refused: per_gain not the level, a level not in the map, a colour over 100",
                !allowed("SET_ONE_OF_MULTI_POINT_WB", new int[] {20, 1, 20, 30, 1, 1, 1})
                        && !allowed("SET_ONE_OF_MULTI_POINT_WB", GmpfParcels.wbPoint(15, 1, 1, 1))
                        && !allowed("SET_ONE_OF_MULTI_POINT_WB", GmpfParcels.wbPoint(20, 1, 101, 1)));
        byte[] v = {0, 100, 50, 50, 50, 50, 50};
        ok("117 allowed for each type, refused for a byte over 100, a type 3, a 6-byte array",
                allowed("SET_HSY_COLOR_MODEL", GmpfParcels.hsySet(0, v)) && allowed("SET_HSY_COLOR_MODEL", GmpfParcels.hsySet(2, v))
                        && !allowed("SET_HSY_COLOR_MODEL", GmpfParcels.hsySet(1, new byte[] {0, 101, 0, 0, 0, 0, 0}))
                        && !allowed("SET_HSY_COLOR_MODEL", GmpfParcels.hsySet(3, v))
                        && !allowed("SET_HSY_COLOR_MODEL", GmpfParcels.hsySet(0, new byte[6])));
        for (int s : ColorSequences.HDR_SIZES) ok("185 size " + s, allowed("SET_SCREEN_META_DATA", GmpfParcels.screenMeta(5, s)));
        ok("185 refused: a size outside the map, a gain 21, a byte in the reserved array",
                !allowed("SET_SCREEN_META_DATA", GmpfParcels.screenMeta(10, 85))
                        && !allowed("SET_SCREEN_META_DATA", GmpfParcels.screenMeta(21, 100))
                        && !allowed("SET_SCREEN_META_DATA", withWord(GmpfParcels.screenMeta(10, 100), 12, 1)));
        ok("73: every Dolby Vision size with gain 5..20, 88 only here", allowed("SET_DOLBY_VISION_TMAX", new int[] {20, 88})
                && allowed("SET_DOLBY_VISION_TMAX", new int[] {5, 300}) && !allowed("SET_DOLBY_VISION_TMAX", new int[] {12, 85})
                && !allowed("SET_DOLBY_VISION_TMAX", new int[] {4, 100}));
        // every model the app is built for (the registry): stock sends the unit's own folder (ServerDataCase
        // setDefaultFileStyle, ro.xgimi.modelname), and every MT9681 firmware carries <model>/HDR/3dlut0.cube
        for (String model : FamilyModels.MODELS) {
            ok("154: the original cube of " + model, allowed("SET_CUSTOMIZED_3D_LUT", GmpfParcels.string(ColorSequences.lutOriginal(model))));
        }
        ok("154: one path per family model, no other", SPECS.get("SET_CUSTOMIZED_3D_LUT").split(";", -1).length == FamilyModels.MODELS.length);
        // a member the adapter has no model row for yet (FamilyModels.UNREAD): no image, so no cube path
        for (String[] c : FamilyModels.UNREAD) {
            ok("154 refused: the cube of " + c[1] + ", no model row", !allowed("SET_CUSTOMIZED_3D_LUT", GmpfParcels.string(ColorSequences.lutOriginal(c[1]))));
        }
        ok("154 refused: a model outside the family, stock's fallback model, a downloaded filter, another file",
                !allowed("SET_CUSTOMIZED_3D_LUT", GmpfParcels.string(ColorSequences.lutOriginal("G0082")))
                        && !allowed("SET_CUSTOMIZED_3D_LUT", GmpfParcels.string(ColorSequences.lutOriginal("G0078")))
                        && !allowed("SET_CUSTOMIZED_3D_LUT", GmpfParcels.string("/data/user/0/com.xgimi.newsettings/files/a.cube"))
                        && !allowed("SET_CUSTOMIZED_3D_LUT", GmpfParcels.string("/mnt/vendor/xgimiconfig/G0155/HDR/3dlut1.cube")));
        ok("163: that key only", allowed("GET_EXT_DEC_INFO", GmpfParcels.string(GmpfParcels.AUTO_SWITCH_KEY))
                && !allowed("GET_EXT_DEC_INFO", GmpfParcels.string("function&auto_switches")));
        ok("164: the three page resets join the mode resets, nothing else", allowed("RESET_PICTURE_TO_DEFAULT", new int[] {0, 0, 458752})
                && allowed("RESET_PICTURE_TO_DEFAULT", new int[] {0, 0, 393216}) && allowed("RESET_PICTURE_TO_DEFAULT", new int[] {0, 0, 851968})
                && allowed("RESET_PICTURE_TO_DEFAULT", new int[] {0, 0, 1}) && !allowed("RESET_PICTURE_TO_DEFAULT", new int[] {0, 0, 65536})
                && !allowed("RESET_PICTURE_TO_DEFAULT", new int[] {0, 1, 458752}));
        ok("160: (0, 0) and (0, 1) only", allowed("TOGGLE_FD_BOOST", new int[] {0, 1}) && allowed("TOGGLE_FD_BOOST", new int[] {0, 0})
                && !allowed("TOGGLE_FD_BOOST", new int[] {0, 2}));
        ok("2-point setters 0..100 with window 0, getters (0)", allowed("SET_COLOR_TEMP_BLUE_OFFSET", new int[] {0, 100})
                && !allowed("SET_COLOR_TEMP_RED_GAIN", new int[] {0, 101}) && !allowed("SET_COLOR_TEMP_GREEN_GAIN", new int[] {1, 50})
                && allowed("GET_COLOR_TEMP_GREEN_OFFSET", new int[] {0}));
    }

    static int[] withWord(int[] w, int at, int v) {
        int[] c = w.clone();
        c[at] = v;
        return c;
    }

    static void sequences() throws Exception {
        FakeColor c = new FakeColor();
        ok("2-point step: the setter, then its getter", ColorSequences.wb2Set(c, 4, 61) == 61
                && c.log.equals(Arrays.asList("25 set(0,61)", "26 get(0)")));
        c.log.clear();
        c.points.put(30, new int[] {40, 41, 42});
        ok("11-point step: 166 for the level, 165 with per_gain = level and one colour changed, 166 again",
                ColorSequences.wbPointSet(c, 30, 1, 77) == 77 && c.log.equals(Arrays.asList("166 getOneOfMultiPointWB(30)",
                        "165 setOneOfMultiPointWB(30,{30,40,77,42})", "166 getOneOfMultiPointWB(30)")));
        c.log.clear();
        c.filled = false;
        ok("11-point: a level that reads nothing sends nothing", ColorSequences.wbPointSet(c, 30, 1, 70) == -1 && c.writes().isEmpty());
        ok("colour correction: an array that reads nothing sends nothing", ColorSequences.hsySet(c, 0, 3, 61) == -1 && c.writes().isEmpty());
        c.filled = true;
        c.log.clear();
        ok("colour correction step: 118, the whole array with one byte changed (117), 118 again",
                ColorSequences.hsySet(c, 0, 3, 61) == 61 && c.log.equals(Arrays.asList("118 getHsyColorModel(0,0)",
                        "117 setHsyColorModel(0,0,[50, 50, 50, 61, 50, 50, 50])", "118 getHsyColorModel(0,0)")));
        c.hsy[1][2] = (byte) 120;
        c.log.clear();
        ok("colour correction: a byte out of range in the read array, nothing sent", ColorSequences.hsySet(c, 1, 0, 40) == -1
                && c.writes().isEmpty());
        c.log.clear();
        c.gain = 13;
        ok("HDR size step: 186 for the gain, 185 with it and the new size, 186", ColorSequences.screenSizeSet(c, 150) == 150
                && c.log.equals(Arrays.asList("186 GetScreenMetaData()", "185 SetScreenMetaData(13,150)", "186 GetScreenMetaData()")));
        c.log.clear();
        ok("HDR gain step: 186 for the size, 185 with the new gain and it", ColorSequences.screenGainSet(c, 18) == 18
                && c.log.equals(Arrays.asList("186 GetScreenMetaData()", "185 SetScreenMetaData(18,150)", "186 GetScreenMetaData()")));
        c.gain = 0;
        c.log.clear();
        ok("HDR size step: a read gain outside 5..20 sends nothing", ColorSequences.screenSizeSet(c, 100) == -1 && c.writes().isEmpty());
        c.log.clear();
        c.dvGain = 0;
        ok("Dolby size step: the gain shown, or 10 when none (stock), then 76", ColorSequences.dvSizeSet(c, 88) == 88
                && c.log.equals(Arrays.asList("77 getDolbyVisionTmaxGain()", "73 setDolbyVisionTmax(10,88)", "76 getDolbyVisionTmaxSize()")));
        c.log.clear();
        c.dvSize = 0;
        ok("Dolby gain step: the size shown, or 100 when none (stock), then 77", ColorSequences.dvGainSet(c, 7) == 7
                && c.log.equals(Arrays.asList("76 getDolbyVisionTmaxSize()", "73 setDolbyVisionTmax(7,100)", "77 getDolbyVisionTmaxGain()")));
        c.log.clear();
        c.dvSize = 88;
        ok("dv_black rebuild: 73 with the gain and size shown, as the stock DV screen page sends it",
                ColorSequences.dvRebuild(c) && c.log.equals(Arrays.asList("77 getDolbyVisionTmaxGain()",
                        "76 getDolbyVisionTmaxSize()", "73 setDolbyVisionTmax(7,88)")));
        c.log.clear();
        c.dvGain = 0;
        c.dvSize = 0;
        ok("dv_black rebuild: no gain or size shown, the stock 10 and 100",
                ColorSequences.dvRebuild(c) && c.log.contains("73 setDolbyVisionTmax(10,100)"));
        int[] told = {0};
        ColorSequences.afterDvSet = () -> told[0]++;
        ColorSequences.dvSizeSet(c, 88);
        ColorSequences.dvGainSet(c, 7);
        ColorSequences.afterDvSet = null;
        ok("dv_black is told after every DV size and gain step the menu sends", told[0] == 2);
        c.log.clear();
        ok("auto switch: 162 then 163", ColorSequences.autoSwitchSet(c, true) && c.log.equals(Arrays.asList(
                "162 toggleAutoMode(0,true)", "163 getExtDecInfo(function&auto_switcher)")));
        ok("auto switch row: only in IMAX Enhanced, HDR Vivid and Filmmaker as the stock support list, else only while on"
                        + " (4PDA: left on from an older build it moved the next film to another mode)",
                ColorSequences.autoSwitchShown(ProPictureSequences.MODE_IMAX, false, 1) && ColorSequences.autoSwitchShown(26, false, 6)
                        && ColorSequences.autoSwitchShown(27, false, 0) && !ColorSequences.autoSwitchShown(1, false, 0)
                        && !ColorSequences.autoSwitchShown(10, false, 0) && ColorSequences.autoSwitchShown(1, true, 0));
        ok("the auto mode switch never shows while Dolby Vision plays (its support list has no DOLBY), on or not",
                !ColorSequences.autoSwitchShown(27, false, ColorSequences.HDR_DOLBY)
                        && !ColorSequences.autoSwitchShown(1, true, ColorSequences.HDR_DOLBY));
        ok("style filter token: the model's own cube, an empty answer and no answer are the original, anything else a filter",
                "original".equals(ColorSequences.lutToken(ColorSequences.lutOriginal("G0111"), "G0111"))
                        && "original".equals(ColorSequences.lutToken("", "G0111")) && "original".equals(ColorSequences.lutToken(null, "G0111"))
                        && "custom".equals(ColorSequences.lutToken(ColorSequences.lutOriginal("G0155"), "G0111"))
                        && "custom".equals(ColorSequences.lutToken("/data/x.cube", "G0111")));
        ok("HDR page: HDR10, HLG, HDR10+ and Vivid, never SDR, Dolby Vision or nothing read", ColorSequences.hdrPageShown(1)
                && ColorSequences.hdrPageShown(4) && ColorSequences.hdrPageShown(5) && ColorSequences.hdrPageShown(6)
                && !ColorSequences.hdrPageShown(0) && !ColorSequences.hdrPageShown(2) && !ColorSequences.hdrPageShown(-1));
        ok("IMAX Enhanced: three sizes, no gain, no style filter", ColorSequences.hdrSizes(2).length == 3
                && !ColorSequences.hdrGainAllowed(2) && ColorSequences.hdrGainAllowed(10) && !ColorSequences.filterAllowed(2));
        resetFollowUps(c);
        ok("no call outside the allow list ranges", c.outOfRange == 0);
    }

    /**
     * TITAN Noir Max beta25 (vendor 1.3.44): a white balance reset in HDR10 left HDR10 without its screen metadata while
     * 186 still read the user's 80 / 2.0, and in game mode the colour reset stored the defaults but the vendor refused its
     * picture reload. screenAgain: 186 then 185 with what it read; reapply: each value of the page through its setter.
     */
    static void resetFollowUps(FakeColor c) throws Exception {
        c.filled = true;
        c.gain = 20;
        c.size = 80;
        c.log.clear();
        ok("after a reset in HDR: 186, then 185 with the gain and size it read", ColorSequences.screenAgain(c)
                && c.log.equals(Arrays.asList("186 GetScreenMetaData()", "185 SetScreenMetaData(20,80)")));
        c.gain = 0;
        c.log.clear();
        ok("after a reset in HDR: a gain out of range sends nothing", !ColorSequences.screenAgain(c) && c.writes().isEmpty());
        c.gain = 10;
        c.size = 85;
        c.log.clear();
        ok("after a reset in HDR: a size off the list sends nothing", !ColorSequences.screenAgain(c) && c.writes().isEmpty());
        c.filled = false;
        c.log.clear();
        ok("after a reset in HDR: no answer sends nothing", !ColorSequences.screenAgain(c) && c.writes().isEmpty());
        c.filled = true;

        int[] wb = {50, 48, 52, 50, 50, 101};
        System.arraycopy(wb, 0, c.wb2, 0, 6);
        c.log.clear();
        ok("2-point reset in game mode: each in-range gain and offset read, then set again (out of range not sent)",
                ColorSequences.reapply(c, ColorSequences.RESET_WB2) == 5
                        && c.log.contains("17 set(0,50)") && c.log.contains("19 set(0,48)") && c.log.contains("21 set(0,52)")
                        && !c.log.contains("27 set(0,101)") && c.log.indexOf("18 get(0)") < c.log.indexOf("17 set(0,50)"));
        c.wb2[5] = 50;
        c.points.put(30, new int[] {40, 41, 42});
        c.points.put(90, new int[] {40, 141, 42});
        c.log.clear();
        ok("11-point reset in game mode: every grey level read and set again (a level out of range not sent)",
                ColorSequences.reapply(c, ColorSequences.RESET_WB11) == ColorSequences.WB_LEVELS.length - 1
                        && c.log.contains("165 setOneOfMultiPointWB(30,{30,40,41,42})")
                        && c.log.stream().noneMatch(l -> l.startsWith("165 setOneOfMultiPointWB(90,")));
        c.points.put(90, new int[] {50, 50, 50});
        c.hsy[1][2] = (byte) 120;
        c.hsy[2][0] = (byte) 33;
        c.log.clear();
        ok("colour correction reset in game mode: each HSY array read and set again whole (out of range not sent)",
                ColorSequences.reapply(c, ColorSequences.RESET_CC) == 2
                        && c.log.contains("117 setHsyColorModel(0,2,[33, 50, 50, 50, 50, 50, 50])")
                        && c.log.stream().noneMatch(l -> l.startsWith("117 setHsyColorModel(0,1,")));
        c.hsy[1][2] = (byte) 50;
        c.filled = false;
        c.log.clear();
        ok("colour reset in game mode: pages that read nothing send nothing", ColorSequences.reapply(c, ColorSequences.RESET_WB11) == 0
                && ColorSequences.reapply(c, ColorSequences.RESET_CC) == 0 && c.writes().isEmpty());
        c.filled = true;
        boolean thrown = false;
        try {
            ColorSequences.reapply(c, 0x10000);
        } catch (IllegalArgumentException e) {
            thrown = true;
        }
        ok("colour reset in game mode: another class is refused", thrown);
    }

    /**
     * The resets of the white balance, the 11 point white balance and the colour correction, as every row, tile, key and
     * network command runs them, over a vendor that also switches the dynamic black off, puts its level to low and leaves
     * HDR10 without screen metadata. The user's dynamic black and its level are back after each of them, in SDR, in HDR10
     * and in game mode, and the metadata goes out again in HDR. The two resets of the picture mode send it again too, but
     * leave the dynamic black at its default, as stock: it is a value of the picture mode.
     */
    static void resetsBesideTheirPage() throws Exception {
        FeatureId[] pages = {FeatureId.PICTURE_WB2_RESET, FeatureId.PICTURE_WB11_RESET, FeatureId.PICTURE_CC_RESET};
        FeatureId[] modes = {FeatureId.PICTURE_RESET, FeatureId.PICTURE_RESET_ALL};
        for (String[] unit : new String[][] {{"H0063", "v1.3.44"}, {"H0062", "v1.2.99"}, {"G0111", ""}, {"G0155", ""}, {"G0109", ""}}) {
            FakeColor c = new FakeColor();
            ProPictureTest.FakePro pro = new ProPictureTest.FakePro();
            Mt9681FeaturesTest.Rig r = new Mt9681FeaturesTest.Rig(unit[0], new Rs30RowsTest.FakePicture(), pro, c, unit[1]);
            boolean level = r.f.implemented().contains(FeatureId.PICTURE_DB_LEVEL);
            boolean black = level || r.f.implemented().contains(FeatureId.PICTURE_DYNAMIC_BLACK);
            r.hal.picMode = 9;                                           // sport: its picture settings page opens
            c.onReset = () -> {
                r.hal.black = 0;
                r.hal.dbLevel = Hal.DYNAMIC_BLACK_LOW;
            };
            c.gain = 20;
            c.size = 80;
            for (String when : level ? new String[] {"SDR", "HDR10", "HDR10 in game mode"} : new String[] {"HDR10 in game mode"}) {
                c.hdrType = pro.hdrType = when.equals("SDR") ? 0 : 1;
                r.hdmi.prop = new int[] {when.endsWith("game mode") ? 0 : 1, 0, 1};
                String at = unit[0] + " " + unit[1] + " " + when + ": ";
                for (FeatureId f : pages) {
                    r.hal.black = 1;
                    r.hal.dbLevel = Hal.DYNAMIC_BLACK_HIGH;
                    c.log.clear();
                    boolean done = r.run(f).kind == ResultKind.DONE;
                    if (black) ok(at + f.id + ": the dynamic black is on again" + (level ? ", its level high" : ""), done
                            && r.hal.black == 1 && (!level || r.hal.dbLevel == Hal.DYNAMIC_BLACK_HIGH));
                    ok(at + f.id + ": the HDR screen size and gain " + (when.equals("SDR") ? "not sent" : "sent after the reset"), done
                            && c.log.contains("185 SetScreenMetaData(20,80)") != when.equals("SDR"));
                    if (!level) continue;
                    r.hal.black = 0;
                    r.hal.log.clear();
                    r.run(f);
                    ok(at + f.id + ": a dynamic black that was off stays off, nothing sent", r.hal.black == 0
                            && r.hal.log.stream().noneMatch(l -> l.startsWith("setDynamicBlackType")));
                }
                for (FeatureId f : modes) {
                    c.log.clear();
                    ok(at + f.id + ": the HDR screen size and gain " + (when.equals("SDR") ? "not sent" : "sent again"),
                            r.run(f).kind == ResultKind.DONE && c.log.contains("185 SetScreenMetaData(20,80)") != when.equals("SDR"));
                }
            }
        }
    }

    static void adapter() throws Exception {
        FakeColor c = new FakeColor();
        Mt9681FeaturesTest.Rig rs30 = new Mt9681FeaturesTest.Rig("G0155", new Rs30RowsTest.FakePicture(), new ProPictureTest.FakePro(), c);
        rs30.hal.picMode = 9;  // sport: the stock picture settings page opens (PictureSettingsRule), AI refuses its pages
        for (FeatureId f : new FeatureId[] {FeatureId.PICTURE_WB, FeatureId.PICTURE_WB2, FeatureId.PICTURE_WB2_BLUE_OFFSET,
                FeatureId.PICTURE_WB11_LEVEL, FeatureId.PICTURE_CC_LIGHTNESS, FeatureId.PICTURE_CC_RESET, FeatureId.PICTURE_HDR,
                FeatureId.PICTURE_HDR_SCREEN_GAIN, FeatureId.PICTURE_DV_SCREEN_SIZE, FeatureId.PICTURE_AUTO_SWITCH,
                FeatureId.PICTURE_STYLE_FILTER}) {
            ok("RS30 and X50 implement " + f, rs30.f.implemented().contains(f) && Mt9681Features.featuresOf("G0111").contains(f)
                    && Mt9681Features.featuresOf("G0100").contains(f));
        }
        c.wb2[0] = 47;
        c.points.put(5, new int[] {44, 45, 46});
        c.hsy[2][0] = 33;
        MenuState s = rs30.read();
        ok("RS30 read on SDR: 2-point values, 11-point at 5 %, correction at red, HDR page hidden, Dolby page greyed, no filter row",
                "47".equals(s.get(FeatureId.PICTURE_WB2_RED_GAIN)) && "5".equals(s.get(FeatureId.PICTURE_WB11_LEVEL))
                        && "45".equals(s.get(FeatureId.PICTURE_WB11_GREEN)) && "red".equals(s.get(FeatureId.PICTURE_CC_COLOR))
                        && "33".equals(s.get(FeatureId.PICTURE_CC_LIGHTNESS)) && s.hidden(FeatureId.PICTURE_HDR)
                        && s.disabled(FeatureId.PICTURE_DV_SCREEN) && s.hidden(FeatureId.PICTURE_STYLE_FILTER)
                        && Boolean.FALSE.equals(s.on(FeatureId.PICTURE_AUTO_SWITCH)));
        c.log.clear();
        ok("grey level 40: nothing sent, the sliders read that level", rs30.set(FeatureId.PICTURE_WB11_LEVEL, "40").kind == ResultKind.DONE
                && c.writes().isEmpty() && "40".equals(rs30.read().get(FeatureId.PICTURE_WB11_LEVEL)));
        c.log.clear();
        ok("11-point blue at 40 %: 165 for that level", rs30.set(FeatureId.PICTURE_WB11_BLUE, "64").kind == ResultKind.DONE
                && c.writes().equals(Arrays.asList("165 setOneOfMultiPointWB(40,{40,50,50,64})")));
        c.log.clear();
        ok("colour cyan, then saturation 70: 117 type 1 with byte 3", rs30.set(FeatureId.PICTURE_CC_COLOR, "cyan").kind == ResultKind.DONE
                && rs30.set(FeatureId.PICTURE_CC_SATURATION, "70").kind == ResultKind.DONE
                && c.writes().equals(Arrays.asList("117 setHsyColorModel(0,1,[50, 50, 50, 70, 50, 50, 50])")));
        c.log.clear();
        ok("2-point blue offset 12", rs30.set(FeatureId.PICTURE_WB2_BLUE_OFFSET, "12").kind == ResultKind.DONE
                && c.writes().equals(Arrays.asList("27 set(0,12)")));
        c.log.clear();
        ok("the three resets: 164 with their classes, no question", rs30.run(FeatureId.PICTURE_WB2_RESET).kind == ResultKind.DONE
                && rs30.run(FeatureId.PICTURE_WB11_RESET).kind == ResultKind.DONE && rs30.run(FeatureId.PICTURE_CC_RESET).kind == ResultKind.DONE
                && c.writes().equals(Arrays.asList("164 ResetPictureToDefault(0,0,458752)", "164 ResetPictureToDefault(0,0,393216)",
                        "164 ResetPictureToDefault(0,0,851968)")) && rs30.f.confirm(FeatureId.PICTURE_WB2_RESET, null, s) == null);
        s = rs30.read();
        ok("after the resets: back at 5 % and red, as the page opens", "5".equals(s.get(FeatureId.PICTURE_WB11_LEVEL))
                && "red".equals(s.get(FeatureId.PICTURE_CC_COLOR)));
        c.log.clear();
        Result r = rs30.set(FeatureId.PICTURE_HDR_SCREEN_SIZE, "120");
        Result r2 = rs30.set(FeatureId.PICTURE_DV_SCREEN_GAIN, "12");
        Result r3 = rs30.set(FeatureId.PICTURE_DV_SCREEN_SIZE, "88");
        Result r4 = rs30.set(FeatureId.PICTURE_HDR_SCREEN_GAIN, "12");
        ok("SDR: HDR screen and Dolby screen refused, nothing sent", r.kind == ResultKind.REFUSED && r2.kind == ResultKind.REFUSED
                && r3.kind == ResultKind.REFUSED && r4.kind == ResultKind.REFUSED && c.writes().isEmpty());
        c.hdrType = 1;
        s = rs30.read();
        ok("HDR10: the page shows, size and gain read, every size offered", !s.hidden(FeatureId.PICTURE_HDR)
                && "100".equals(s.get(FeatureId.PICTURE_HDR_SCREEN_SIZE)) && "10".equals(s.get(FeatureId.PICTURE_HDR_SCREEN_GAIN))
                && s.options(FeatureId.PICTURE_HDR_SCREEN_SIZE).size() == 15);
        ok("HDR10: size 200 sent with the gain read", rs30.set(FeatureId.PICTURE_HDR_SCREEN_SIZE, "200").kind == ResultKind.DONE
                && c.writes().equals(Arrays.asList("185 SetScreenMetaData(10,200)")));
        rs30.hal.picMode = ProPictureSequences.MODE_IMAX;
        c.log.clear();
        s = rs30.read();
        r = rs30.set(FeatureId.PICTURE_HDR_SCREEN_GAIN, "15");
        r2 = rs30.set(FeatureId.PICTURE_HDR_SCREEN_SIZE, "200");
        ok("IMAX Enhanced: sizes 80 / 120 / 150, the gain shows 1.0 and is refused with the stock note, 200 refused",
                Arrays.asList("80", "120", "150").equals(s.options(FeatureId.PICTURE_HDR_SCREEN_SIZE))
                        && "10".equals(s.get(FeatureId.PICTURE_HDR_SCREEN_GAIN)) && r.kind == ResultKind.REFUSED
                        && "lumen_m_imax_no_gain".equals(r.reason) && r2.kind == ResultKind.REFUSED && c.writes().isEmpty());
        rs30.hal.picMode = 9;
        c.hdrType = 2;
        c.log.clear();
        s = rs30.read();
        ok("Dolby Vision: the HDR page hidden, the Dolby page usable", s.hidden(FeatureId.PICTURE_HDR)
                && !s.disabled(FeatureId.PICTURE_DV_SCREEN) && "100".equals(s.get(FeatureId.PICTURE_DV_SCREEN_SIZE)));
        ok("Dolby Vision size 88: 73 with the gain read", rs30.set(FeatureId.PICTURE_DV_SCREEN_SIZE, "88").kind == ResultKind.DONE
                && c.writes().equals(Arrays.asList("73 setDolbyVisionTmax(10,88)")));
        ok("the stock list only: Bright 0, Dark 1, nothing else", ColorSequences.dvMode(0) && ColorSequences.dvMode(1)
                && !ColorSequences.dvMode(2) && !ColorSequences.dvMode(-1) && ColorSequences.dvPictureToken(2) == null);
        c.log.clear();
        boolean vivid;
        try {
            vivid = rs30.set(FeatureId.PICTURE_MODE, "dv_vivid").kind != ResultKind.DONE;
        } catch (IllegalArgumentException e) {
            vivid = true;
        }
        ok("no Dolby Vivid on this family: not a value, nothing sent", vivid && c.writes().isEmpty());
        c.hdrType = 0;
        c.lut = "/data/user/0/com.xgimi.newsettings/files/lens7.cube";
        c.log.clear();
        s = rs30.read();
        ok("a filter set on stock: the row shows it", !s.hidden(FeatureId.PICTURE_STYLE_FILTER) && "custom".equals(s.get(FeatureId.PICTURE_STYLE_FILTER)));
        r = rs30.set(FeatureId.PICTURE_STYLE_FILTER, "custom");
        ok("no filter can be chosen here: refused, nothing sent", r.kind == ResultKind.REFUSED && c.writes().isEmpty());
        rs30.hal.picMode = ProPictureSequences.MODE_IMAX;
        r = rs30.set(FeatureId.PICTURE_STYLE_FILTER, "original");
        ok("IMAX Enhanced: back to the original refused with the stock note", r.kind == ResultKind.REFUSED
                && "lumen_m_imax_no_filter".equals(r.reason) && c.writes().isEmpty());
        rs30.hal.picMode = 9;
        ok("back to the original cube: 154, the row goes", rs30.set(FeatureId.PICTURE_STYLE_FILTER, "original").kind == ResultKind.DONE
                && c.writes().equals(Arrays.asList("154 setCustomized3DLut(original)")) && rs30.read().hidden(FeatureId.PICTURE_STYLE_FILTER));
        c.log.clear();
        ok("auto mode switch: refused outside IMAX Enhanced, HDR Vivid and Filmmaker (stock support list), nothing sent",
                rs30.set(FeatureId.PICTURE_AUTO_SWITCH, "on").kind == ResultKind.REFUSED && c.writes().isEmpty());
        rs30.hal.picMode = 26;                                            // HDR Vivid
        c.log.clear();
        ok("auto mode switch on in HDR Vivid", rs30.set(FeatureId.PICTURE_AUTO_SWITCH, "on").kind == ResultKind.DONE
                && c.writes().equals(Arrays.asList("162 toggleAutoMode(0,true)")));
        rs30.hal.picMode = 9;
        FakeColor xc = new FakeColor();
        Mt9681FeaturesTest.Rig x50 = new Mt9681FeaturesTest.Rig("G0111", null, new ProPictureTest.FakePro(), xc);
        x50.hal.picMode = 9;
        ok("X50: the same pages", x50.set(FeatureId.PICTURE_WB2_RED_GAIN, "51").kind == ResultKind.DONE
                && xc.writes().equals(Arrays.asList("17 set(0,51)")));
        Mt9681FeaturesTest.Rig none = new Mt9681FeaturesTest.Rig("G0155", new Rs30RowsTest.FakePicture(), new ProPictureTest.FakePro());
        none.hal.picMode = 9;
        ok("no client: the rows read nothing and refuse", none.read().get(FeatureId.PICTURE_WB2_RED_GAIN) == null
                && none.set(FeatureId.PICTURE_WB2_RED_GAIN, "50").kind == ResultKind.REFUSED
                && none.run(FeatureId.PICTURE_CC_RESET).kind == ResultKind.REFUSED);
        java.util.Set<FeatureId> some = java.util.EnumSet.copyOf(Mt9681Features.featuresOf("G0155"));
        some.remove(FeatureId.PICTURE_WB2_GREEN_GAIN);
        FakeColor lone = new FakeColor();
        X50ColorRows rows = new X50ColorRows(new X50RowsEnv(rs30.hal, rs30.hdmi, null, null, null, lone, null, null, (k, v) -> { }, "G0155",
                Mt9681FeaturesTest.DIRECT, Mt9681FeaturesTest.DIRECT, rs30.host, some, () -> MenuState.builder().build()));
        MenuState.Builder b = MenuState.builder();
        rows.readRows(b);
        r = rows.set(FeatureId.PICTURE_WB2_GREEN_GAIN, "50");
        ok("a row outside the profile: not read, refused, nothing sent", b.build().get(FeatureId.PICTURE_WB2_GREEN_GAIN) == null
                && b.build().get(FeatureId.PICTURE_WB2_RED_GAIN) != null && r.kind == ResultKind.REFUSED && lone.writes().isEmpty());
        ok("no call outside the allow list ranges", c.outOfRange == 0 && xc.outOfRange == 0 && lone.outOfRange == 0);
    }

    /**
     * The stock picture settings page rule (PictureSettingsRule) over the pages it opens: every row of the white balance (2 and
     * 11 point), colour correction and HDR enhancement pages and the auto switch refuses in AI, in performance and while
     * the game mode is on, nothing sent, and opens in AI while Dolby Vision plays; the Dolby Vision screen (picture mode
     * list) and the style filter (image page) are off that page and never refused by it.
     */
    static void picturePage() throws Exception {
        FeatureId[] page = {FeatureId.PICTURE_WB, FeatureId.PICTURE_WB2, FeatureId.PICTURE_WB2_RED_GAIN, FeatureId.PICTURE_WB2_GREEN_GAIN,
                FeatureId.PICTURE_WB2_BLUE_GAIN, FeatureId.PICTURE_WB2_RED_OFFSET, FeatureId.PICTURE_WB2_GREEN_OFFSET,
                FeatureId.PICTURE_WB2_BLUE_OFFSET, FeatureId.PICTURE_WB2_RESET, FeatureId.PICTURE_WB11, FeatureId.PICTURE_WB11_LEVEL,
                FeatureId.PICTURE_WB11_RED, FeatureId.PICTURE_WB11_GREEN, FeatureId.PICTURE_WB11_BLUE, FeatureId.PICTURE_WB11_RESET,
                FeatureId.PICTURE_CC, FeatureId.PICTURE_CC_COLOR, FeatureId.PICTURE_CC_HUE, FeatureId.PICTURE_CC_SATURATION,
                FeatureId.PICTURE_CC_LIGHTNESS, FeatureId.PICTURE_CC_RESET, FeatureId.PICTURE_HDR, FeatureId.PICTURE_HDR_SCREEN_SIZE,
                FeatureId.PICTURE_HDR_SCREEN_GAIN, FeatureId.PICTURE_AUTO_SWITCH};
        for (FeatureId f : page) ok(f + " is on the stock picture settings page", PictureSettingsRule.onPage(X50ProPictureRows.PICTURE_PAGES, f));
        FeatureId[] off = {FeatureId.PICTURE_DV_SCREEN, FeatureId.PICTURE_DV_SCREEN_SIZE, FeatureId.PICTURE_DV_SCREEN_GAIN,
                FeatureId.PICTURE_STYLE_FILTER};
        for (FeatureId f : off) ok(f + " is not on the page", !PictureSettingsRule.onPage(X50ProPictureRows.PICTURE_PAGES, f));
        String[][] writes = {{"picture.wb2.red_gain", "41"}, {"picture.wb2.green_gain", "42"}, {"picture.wb2.blue_gain", "43"},
                {"picture.wb2.red_offset", "44"}, {"picture.wb2.green_offset", "45"}, {"picture.wb2.blue_offset", "46"},
                {"picture.wb11.level", "40"}, {"picture.wb11.red", "61"}, {"picture.wb11.green", "62"}, {"picture.wb11.blue", "63"},
                {"picture.cc.color", "cyan"}, {"picture.cc.hue", "71"}, {"picture.cc.saturation", "72"}, {"picture.cc.lightness", "73"},
                {"picture.hdr.screen_size", "120"}, {"picture.hdr.screen_gain", "12"}, {"picture.auto_switch", "on"}};
        FeatureId[] resets = {FeatureId.PICTURE_WB2_RESET, FeatureId.PICTURE_WB11_RESET, FeatureId.PICTURE_CC_RESET};
        FakeColor c = new FakeColor();
        c.hdrType = 1;                                                    // HDR10: the HDR enhancement page shows
        ProPictureTest.FakePro pro = new ProPictureTest.FakePro();
        Mt9681FeaturesTest.Rig r = new Mt9681FeaturesTest.Rig("G0155", new Rs30RowsTest.FakePicture(), pro, c);
        r.hdmi.prop = new int[] {1, 1, 1};
        int[] modes = {10, 5, 9};
        String[] why = {PictureSettingsRule.NOTE_AI, PictureSettingsRule.NOTE_PERFORMANCE, PictureSettingsRule.NOTE_GAME};
        for (int i = 0; i < modes.length; i++) {
            r.hal.picMode = modes[i];
            if (modes[i] == 9) r.hdmi.prop = new int[] {0, 0, 1};       // sport with the game mode on
            for (String[] w : writes) {
                c.log.clear();
                Result x = r.set(FeatureId.of(w[0]), w[1]);
                if (modes[i] == 9) {                                      // TITAN testers 2026-11-19: open in game mode
                    ok(w[0] + " in sport with the game mode on: not refused for the game", !why[i].equals(x.reason));
                    continue;
                }
                ok(w[0] + " in mode " + modes[i] + ": refused " + why[i] + ", nothing sent", x.kind == ResultKind.REFUSED
                        && why[i].equals(x.reason) && c.writes().isEmpty());
            }
            for (FeatureId f : resets) {
                c.log.clear();
                Result x = r.run(f);
                if (modes[i] == 9) {
                    ok(f + " in sport with the game mode on: not refused for the game", !why[i].equals(x.reason));
                    continue;
                }
                ok(f + " in mode " + modes[i] + ": refused " + why[i] + ", no 164", x.kind == ResultKind.REFUSED
                        && why[i].equals(x.reason) && c.writes().isEmpty());
            }
        }
        ok("the refused level and colour stay at 5 % and red", "5".equals(r.read().get(FeatureId.PICTURE_WB11_LEVEL))
                && "red".equals(r.read().get(FeatureId.PICTURE_CC_COLOR)));
        c.dvSize = 100;
        c.hdrType = 2;                                                    // Dolby Vision: the Dolby screen is usable
        c.lut = "/data/user/0/com.xgimi.newsettings/files/lens7.cube";
        c.log.clear();
        ok("game mode on: the Dolby Vision screen (picture mode list) is sent", r.set(FeatureId.PICTURE_DV_SCREEN_SIZE, "88").kind
                == ResultKind.DONE && c.writes().equals(Arrays.asList("73 setDolbyVisionTmax(10,88)")));
        c.log.clear();
        ok("game mode on: the style filter (image page) goes back to the original cube", r.set(FeatureId.PICTURE_STYLE_FILTER,
                "original").kind == ResultKind.DONE && c.writes().equals(Arrays.asList("154 setCustomized3DLut(original)")));
        r.hdmi.prop = new int[] {1, 1, 1};
        r.hal.picMode = 10;
        pro.hdrType = PictureSettingsRule.HDR_DOLBY_VISION;
        c.log.clear();
        ok("AI while Dolby Vision plays: the page opens, 2-point red gain sent, the auto switch refused (not its mode)",
                r.set(FeatureId.PICTURE_WB2_RED_GAIN, "41").kind == ResultKind.DONE
                && r.set(FeatureId.PICTURE_AUTO_SWITCH, "on").kind == ResultKind.REFUSED
                && c.writes().equals(Arrays.asList("17 set(0,41)")));
        c.log.clear();
        ok("the auto switch turned off in any mode (left on by an older build)", r.set(FeatureId.PICTURE_AUTO_SWITCH, "off").kind
                == ResultKind.DONE && c.writes().equals(Arrays.asList("162 toggleAutoMode(0,false)")));
        c.log.clear();
        ok("AI while Dolby Vision plays: the 11-point reset sent", r.run(FeatureId.PICTURE_WB11_RESET).kind == ResultKind.DONE
                && c.writes().equals(Arrays.asList("164 ResetPictureToDefault(0,0,393216)")));
        pro.hdrType = 0;
        r.hal.picMode = 9;
        c.hdrType = 1;
        for (String[] w : writes) {
            boolean auto = FeatureId.PICTURE_AUTO_SWITCH.id.equals(w[0]) && "on".equals(w[1]);   // sport: no mode of the auto switch
            ok(w[0] + " in sport, no game: " + (auto ? "refused" : "done"),
                    r.set(FeatureId.of(w[0]), w[1]).kind == (auto ? ResultKind.REFUSED : ResultKind.DONE));
        }
        ok("no call outside the allow list ranges", c.outOfRange == 0);
    }

    static void originalFrame() throws Exception {
        Rs30RowsTest.FakePicture p = new Rs30RowsTest.FakePicture();
        Mt9681FeaturesTest.Rig rs30 = new Mt9681FeaturesTest.Rig("G0155", p);
        rs30.hal.picMode = 9;  // sport: the stock picture settings page opens (PictureSettingsRule), AI refuses motion compensation
        p.fd = 1;
        ok("FD boost on reads the original frame", "original".equals(rs30.read().get(FeatureId.PICTURE_MEMC)));
        p.fd = 0;
        p.timing = 4;                                                     // user_timing_idx of Ultra 120 Hz (isHighFrameRateOn)
        p.log.clear();
        Result r = rs30.set(FeatureId.PICTURE_MEMC, "original");
        ok("Ultra 120 Hz on: refused with the stock note, nothing sent", r.kind == ResultKind.REFUSED
                && "lumen_m_original_120".equals(r.reason) && !p.log.contains("toggleFDBoost(0,1)"));
        p.timing = 0;
        p.format = 3;
        r = rs30.set(FeatureId.PICTURE_MEMC, "original");
        ok("3D on: refused with the stock note, nothing sent", r.kind == ResultKind.REFUSED && "lumen_m_original_3d".equals(r.reason)
                && !p.log.contains("toggleFDBoost(0,1)"));
        p.format = 1;                                                     // getCurrent3DFormat outside 3D
        p.log.clear();
        r = rs30.set(FeatureId.PICTURE_MEMC, "original");
        ok("2D, no 120 Hz: toggleFDBoost(0, 1) and no setMemcLevel, no setOutputTiming", r.kind == ResultKind.DONE
                && p.log.contains("toggleFDBoost(0,1)") && !p.log.toString().contains("setMemcLevel")
                && !p.log.toString().contains("setOutputTiming") && !p.originalTimingStep());
        p.log.clear();
        ok("from the original frame back to weak: (0, 0) first, then the level", rs30.set(FeatureId.PICTURE_MEMC, "low").kind == ResultKind.DONE
                && p.log.indexOf("toggleFDBoost(0,0)") >= 0 && p.log.indexOf("toggleFDBoost(0,0)") < p.log.indexOf("setMemcLevel(0,1)"));
        p.failReads = true;
        p.log.clear();
        ok("failed mutex reads count as off, as stock's simpleCatch", rs30.set(FeatureId.PICTURE_MEMC, "original").kind == ResultKind.DONE
                && p.log.contains("toggleFDBoost(0,1)"));
        // the X50 Ultra and Ultra Max: the same row, the same mutex (feature real_cinema_mode 1, no setOutputTiming)
        for (String model : new String[] {"G0111", "G0100"}) {
            Rs30RowsTest.FakePicture xp = new Rs30RowsTest.FakePicture();
            Mt9681FeaturesTest.Rig x50 = new Mt9681FeaturesTest.Rig(model, xp);
            x50.hal.picMode = 9;
            xp.fd = 1;
            ok(model + ": FD boost on reads the original frame", "original".equals(x50.read().get(FeatureId.PICTURE_MEMC)));
            xp.fd = 0;
            xp.timing = 4;
            xp.log.clear();
            Result x = x50.set(FeatureId.PICTURE_MEMC, "original");
            ok(model + ": Ultra 120 Hz on refuses the original frame, nothing sent", x.kind == ResultKind.REFUSED
                    && "lumen_m_original_120".equals(x.reason) && !xp.log.contains("toggleFDBoost(0,1)"));
            xp.timing = 0;
            xp.format = 1;
            xp.log.clear();
            ok(model + ": 2D, no 120 Hz: toggleFDBoost(0, 1), no setMemcLevel, no setOutputTiming", x50.set(FeatureId.PICTURE_MEMC,
                    "original").kind == ResultKind.DONE && xp.log.contains("toggleFDBoost(0,1)")
                    && !xp.log.toString().contains("setMemcLevel") && !xp.log.toString().contains("setOutputTiming")
                    && !xp.originalTimingStep());
        }
        for (String dev : new String[] {"g0111", "g0100", "g0155"}) {
            ok(dev + " offers the original frame in its motion compensation list", read(Paths.get(System.getProperty("lumen.gsi", appDir + "/../.."), "devices", dev, "menu.json"))
                    .contains("\"picture.memc\": {\"options\": [\"off\", \"low\", \"medium\", \"high\", \"original\"]"));
        }
    }

    static String read(java.nio.file.Path f) throws Exception {
        return new String(Files.readAllBytes(f), StandardCharsets.UTF_8);
    }
}
