// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertWithMessage;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.stream.IntStream;

import org.lumen.projector.hal.Gmpf2Base;
import org.lumen.projector.hal.GmpfBase;
import org.lumen.projector.hal.HsyType;
import org.lumen.projector.hal.PqItem;
import org.lumen.projector.hal.WbItem;

/**
 * What the {@link Vendor} of a gmpf projector gets from a setter that takes a number: the numbers of the stock, each as the stock sends it,
 * and of every other number nothing at all. The calls are named as the stock table of the projector names their codes.
 */
final class SetterGuard {
    interface Setter { void to(int v) throws Exception; }

    static final int[] PERCENT = to(0, 100);
    /** Around every range, at its ends, and what a cast to a byte would let through. */
    private static final int[] PROBE = IntStream.concat(IntStream.rangeClosed(-310, 520),
            IntStream.of(Integer.MIN_VALUE, -65536, 1000, 9999, 10000, 10001, 19999, 20000, 20001, 65536 + 5, 1 << 24, Integer.MAX_VALUE)).toArray();

    private final Map<String, String> names = new HashMap<>();
    /** The vendor takes no call of the main thread, where a test runs. */
    private final ExecutorService hal = Executors.newSingleThreadExecutor();

    static int[] to(int from, int to) { return IntStream.rangeClosed(from, to).toArray(); }

    static int[] of(int... v) { return v; }

    /** The stock table of a HIDL projector (hal-tables/gmpf-hidl): proxy, code, _hidl_method(arguments). */
    static SetterGuard hidl(String table) throws Exception {
        SetterGuard g = new SetterGuard();
        for (String[] w : lines(table)) {
            if (w.length > 2 && w[0].startsWith("BpHwGmpf")) g.names.put((w[0].endsWith("2") ? "g2 " : "") + w[1], w[2].replaceAll("^_hidl_|\\(.*", ""));
        }
        return g;
    }

    /** The stock table of an AIDL projector (aidl_codes.tsv): service, code, method. */
    static SetterGuard aidl(String table) throws Exception {
        SetterGuard g = new SetterGuard();
        for (String[] w : lines(table)) if (w.length > 5 && w[5].equals("method")) g.names.put(w[0].replace("Manager", "") + " " + w[1], w[2]);
        return g;
    }

    private static List<String[]> lines(String table) throws Exception {
        return Files.readAllLines(Path.of(System.getProperty("lumen.gsi"), table)).stream().filter(l -> !l.startsWith("#")).map(l -> l.split("\t")).toList();
    }

    void close() { hal.shutdownNow(); }

    private volatile Exception why;

    /** The calls that a setter leads to, and whether it was refused. */
    private String calls(Setter s, int v) {
        why = null;
        Vendor.calls();
        String[] refused = {""};
        try {
            hal.submit(() -> {
                try {
                    s.to(v);
                } catch (Exception e) {
                    refused[0] = "refused";
                    why = e;
                }
            }).get();
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        StringBuilder out = new StringBuilder();
        for (String c : Vendor.calls()) {
            String call = c.substring(c.indexOf(' ') + 1), code = call.substring(0, call.indexOf('('));
            out.append(out.length() == 0 ? "" : "; ").append(names.getOrDefault(code, "no call " + code)).append(call.substring(call.indexOf('(')));
        }
        return out.length() == 0 ? refused[0] : out.toString();
    }

    /** {@code call}: "setDlpLumensLevel(#)", the number at "#"; the end "*" stands for a structure. */
    void only(String call, int[] stock, Setter s) {
        for (int v : IntStream.concat(Arrays.stream(PROBE), Arrays.stream(stock)).distinct().toArray()) {
            boolean goes = Arrays.stream(stock).anyMatch(x -> x == v);
            String expected = goes ? call.replace("#", String.valueOf(v)) : "refused", got = calls(s, v);
            String what = call + " with " + v + (why == null ? "" : " " + why);
            if (expected.endsWith("*")) assertWithMessage(what).that(got).startsWith(expected.substring(0, expected.length() - 1));
            else assertWithMessage(what).that(got).isEqualTo(expected);
        }
    }

    /** Whatever is asked, the vendor hears nothing. */
    void never(String what, Setter s) {
        for (int v : of(-1, 0, 1, 2, 3, 5, 10, 25, 50, 190)) assertWithMessage(what + " with " + v).that(calls(s, v)).isEqualTo("refused");
    }

    void sends(String call, Setter s) { assertWithMessage(call).that(calls(s, 0)).isEqualTo(call); }

    /** The setters that every gmpf projector has in the shared client. */
    void picture(GmpfBase<?> g, int[] modes, int[] lumensModes, int[] edid) {
        only("setDlpLumensLevel(#)", to(1, 10), g::setLampLevel);
        only("setDlpLumensMode(#)", lumensModes, g::setColorTemp);
        only("setPictureMode(0, #)", modes, g::setPictureMode);
        only("setPictureMode(0, #)", to(10, 17), g::setAiScene);
        String[] items = {"Brightness", "Contrast", "Saturation", "Sharpness"};
        for (String item : items) only("set" + item + "(0, #)", PERCENT, v -> g.setPq(PqItem.valueOf(item.toUpperCase(java.util.Locale.ROOT)), v));
        String[] balance = {"RedGain", "GreenGain", "BlueGain", "RedOffset", "GreenOffset", "BlueOffset"};
        for (String item : balance) {
            WbItem wb = WbItem.valueOf(item.replaceAll("([a-z])([A-Z])", "$1_$2").toUpperCase(java.util.Locale.ROOT));
            only("setColorTemp" + item + "(0, #)", PERCENT, v -> g.setWb(wb, v));
        }
        only("setUcdLevel(0, #)", to(0, 3), g::setLocalContrast);
        only("setEdidVersion(#)", edid, g::setEdidVersion);
    }

    /** The professional pages and the game menu, on a projector whose second client has them. */
    void pages(GmpfBase<?> g, Gmpf2Base<?> g2) {
        only("SetPEQ(#, 0, 1000, 10)", to(1, 13), v -> g.setPeqBand(v, 0, 1000, 10));
        only("SetPEQ(1, #, 1000, 10)", to(-120, 60), v -> g.setPeqBand(1, v, 1000, 10));
        only("SetPEQ(1, 0, #, 10)", to(50, 20_000), v -> g.setPeqBand(1, 0, v, 10));
        only("SetPEQ(1, 0, 1000, #)", to(5, 160), v -> g.setPeqBand(1, 0, 1000, v));
        only("getDispColorSpace(#, 1)", to(0, 3), v -> g.getColorSpaceRaw(v, 1));
        only("getDispColorSpace(1, #)", to(0, 40), v -> g.getColorSpaceRaw(1, v));
        only("setTvGammaLevel(0, #)", IntStream.concat(IntStream.rangeClosed(0, 8), IntStream.rangeClosed(10, 17)).toArray(), g2::setGamma);
        only("setOneOfMultiPointWB(#, *", of(5, 10, 20, 30, 40, 50, 60, 70, 80, 90, 100), v -> g2.setMultiPointWb(v, 50, 50, 50));
        only("setOneOfMultiPointWB(50, *", PERCENT, v -> g2.setMultiPointWb(50, v, 50, 50));
        only("setOneOfMultiPointWB(50, *", PERCENT, v -> g2.setMultiPointWb(50, 50, v, 50));
        only("setOneOfMultiPointWB(50, *", PERCENT, v -> g2.setMultiPointWb(50, 50, 50, v));
        for (int i = 0; i < 7; i++) {
            int color = i;
            only("setHsyColorModel(0, 2, *", PERCENT, v -> {
                int[] seven = {50, 50, 50, 50, 50, 50, 50};
                seven[color] = v;
                g2.setHsyColorModel(HsyType.LIGHTNESS, seven);
            });
        }
        only("setVRRModeEnable(1, #)", of(1, 2), v -> g2.setVrrState(true, v));
        only("setGamePictureMode(#, 1)", to(0, 4), v -> g2.setGamePicture(v, 1));
        only("setGamePictureMode(2, #)", of(1, 2), v -> g2.setGamePicture(2, v));
        only("setDarkBoostOnoff(1, #, 2)", to(0, 4), v -> g2.setDarkScenes(true, v, 2));
        only("setDarkBoostOnoff(0, 1, #)", of(1, 2), v -> g2.setDarkScenes(false, 1, v));
        only("setGamingSoundEffectMode(#)", to(190, 192), g2::setGameSound);
    }

    /** The eye protection of the vendor writes into a pipe of its screen: without a reader it would hang until the restart. */
    void eyeProtectionNeedsItsReader(GmpfBase<?> g) {
        org.robolectric.shadows.ShadowSystemProperties.override("sys.lumen.nui_fifo", "");
        never("the switch of the eye protection", v -> g.setEyeProtection(v > 0));
        never("the light after the eye protection", v -> g.restoreEyeProtectionScreen());
        org.robolectric.shadows.ShadowSystemProperties.override("sys.lumen.nui_fifo", "ready");
        only("setHumanDetectOnOff(1)", PROBE, v -> g.setEyeProtection(true));
        sends("setHumanDetectScreenOnOff(1)", v -> g.restoreEyeProtectionScreen());
        org.robolectric.shadows.ShadowSystemProperties.override("sys.lumen.nui_fifo", "");
    }
}
