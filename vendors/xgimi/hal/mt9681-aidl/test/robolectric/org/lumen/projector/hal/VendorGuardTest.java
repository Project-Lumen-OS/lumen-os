// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.Assert.assertThrows;

import android.os.ParcelFileDescriptor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.hal.AidlTransport;
import org.lumen.hal.GmpfModel;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuProfile;
import org.lumen.projector.geometry.Keystone;
import org.lumen.projector.hal.FakeVendor.Stock;
import org.lumen.projector.hal.VendorDoors.App;
import org.lumen.projector.hal.VendorDoors.Door;
import org.lumen.projector.model.ModelMenu;
import org.lumen.projector.model.FeatureFile;
import org.lumen.projector.model.RealCinema;
import org.lumen.projector.picture.ModelTables;
import org.lumen.projector.picture.PictureModes;
import org.lumen.testkit.WordParcel;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * What the vendor of an MT9681 projector can get from the app, over a vendor process that understands each number as the code table of its
 * own firmware does: only what the stock sends, only on a model whose stock has the row, and only what the firmware has under this number.
 * Everything else is refused before the vendor hears of it, whoever asks.
 */
@RunWith(RobolectricTestRunner.class)
@Config(shadows = {FakeVendor.class, WordParcel.class})
public final class VendorGuardTest {
    /** A model with every row of the family. Its firmware has every call but the flag of the shift page at its old number. */
    private static final String MODEL = "H0062";
    private static final String MODES = "picture.mode\tai\t10\npicture.mode\tmovie\t1\npicture.mode\tsport\t9\npicture.mode\tgame\t4\n";
    private static final List<String> ROWS = List.of("zoom.move", "focus.on_power", "settings.high_altitude", "settings.quiet", "serial.switch", "picture.db_page.level", "picture.db_page.subtitle_top",
            "picture.db_page.subtitle_bottom", "picture.db_page.reset", "keystone.color_uniformity", "picture.anti_rbe_mode");
    private static final List<String> PROVEN = List.of("zoom", "projection.mode", "projection.rear", "keystone.manual", "keystone.restore", "keystone.fit_now");
    private static final List<String> TRAITS = List.of("dolby_modes", "pan_tilt", "halt_stop");
    private static final List<String> LIGHT = List.of("lamp", "boost", "picture.iris", "picture.dynamic_black", "picture.black_tuning");
    /** Around every range of the stock, and what a careless cast to a byte would let through. */
    private static final int[] PROBE = concat(VendorDoors.to(-300, 1100), VendorDoors.or(Integer.MIN_VALUE, -5001, -5000, -1000, 2160, 2161, 3840, 3841, 5000, 5001, 65536, 65537,
            0x60000, 0x70000, 0xD0000, 1 << 24, Integer.MAX_VALUE));

    /** The frame capture of MediaTek, a service with a guard of its own. */
    private static final Set<String> CAPTURE = Set.of("vssInit", "prepare", "clear");

    private final ExecutorService hal = Executors.newSingleThreadExecutor();

    @Before public void nothingYet() { RealCinema.reader(m -> null); }

    @After public void nothingLeft() {
        hal.shutdownNow();
        FakeVendor.gone();
        ModelMenu.use(Map.of());
        RealCinema.reader(FeatureFile::of);
    }

    private static int[] concat(int[] a, int... b) {
        int[] c = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, c, a.length, b.length);
        return c;
    }

    /** The vendor takes no call of the main thread, where a test runs. */
    private <T> T onHal(Callable<T> work) {
        try {
            return hal.submit(work).get();
        } catch (ExecutionException e) {
            if (e.getCause() instanceof AssertionError) throw (AssertionError) e.getCause();
            throw new AssertionError(e.getCause());
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    /** The tables of {@link #MODEL} with every row but this one. */
    private static void tablesWithout(String missing) {
        List<String> rows = new ArrayList<>(ROWS), light = new ArrayList<>(LIGHT), proven = new ArrayList<>(PROVEN);
        rows.remove(missing);
        light.remove(missing);
        proven.remove(missing);
        if ("lamp".equals(missing)) light.remove("boost");                         // a Boost without a light level is no table
        if ("picture.dynamic_black".equals(missing)) light.remove("picture.black_tuning");
        String t = MODEL + "\trows\t" + String.join(" ", rows) + "\n" + MODEL + "\tlight\t" + String.join(" ", light) + "\n"
                + MODEL + "\ttraits\toriginal_frame" + TRAITS.stream().filter(trait -> !trait.equals(missing)).map(trait -> " " + trait).collect(Collectors.joining()) + "\n"
                + MODEL + "\tproven\t" + String.join(" ", proven) + "\n";
        if (!"fan_steps".equals(missing)) t += MODEL + "\tfan_steps\t" + Stock.TITAN_V1344.version + "\n";
        if (light.contains("picture.iris")) t += MODEL + "\tpicture.iris\tf2 dynamic\n";
        ModelMenu.use(ModelMenu.parse(t, PictureModes.parse(MODES)));
    }

    /** What happened to one call: what the vendor wrote down, and how it was refused. */
    private static final class Outcome {
        final List<String> asked;
        final Exception refused;

        Outcome(List<String> asked, Exception refused) {
            this.asked = asked;
            this.refused = refused;
        }

        @Override public String toString() { return asked + (refused == null ? "" : " " + refused); }
    }

    private static Outcome go(App app, Door d, int[] v) {
        FakeVendor.asked();
        Exception e = null;
        try {
            d.call.on(app, v);
        } catch (Exception x) {
            e = x;                                                                 // also after a call that went out: this vendor answers with zeros
        }
        return new Outcome(FakeVendor.asked(), e);
    }

    /** Refused by the app itself: nothing went out, and the reason is no vendor that does not answer. */
    private static void refused(String what, Outcome o) {
        assertWithMessage(what + " reached the vendor").that(o.asked).isEmpty();
        assertWithMessage(what + " was not refused").that(o.refused).isNotNull();
        assertWithMessage(what + " ended otherwise: " + o.refused).that(o.refused instanceof IllegalArgumentException || o.refused instanceof IllegalStateException
                || o.refused instanceof AidlTransport.NotOffered).isTrue();
    }

    private static void sent(String what, Door d, int[] v, Outcome o) {
        String expected = d.expected(v);
        assertWithMessage(what + " " + Arrays.toString(v) + ": " + o).that(o.asked).hasSize(1);
        String got = o.asked.get(0);
        if (expected.endsWith("*")) assertWithMessage(what).that(got).startsWith(expected.substring(0, expected.length() - 1));
        else assertWithMessage(what).that(got).isEqualTo(expected);
    }

    // ------------------------------------------------------------------ values
    @Test public void theVendorGetsOnlyWhatTheStockSends() {
        tablesWithout("");
        FakeVendor.start(Stock.TITAN_V1344);
        onHal(() -> {
            App app = App.on(MODEL);
            for (Door d : VendorDoors.all()) {
                VendorDoors.Values values = d.values();
                for (int[] stock : values.some()) {
                    if (d.words().contains("(object)")) FakeVendor.start(Stock.TITAN_V1344);      // a callback goes out once for each vendor
                    sent(d.toString(), d, stock, go(app, d, stock));
                    for (int i = 0; values.open() && i < stock.length; i++) {
                        for (int x : PROBE) {
                            int[] v = stock.clone();
                            v[i] = x;
                            if (values.has(v)) sent(d.toString(), d, v, go(app, d, v));
                            else refused(d + " with " + Arrays.toString(v), go(app, d, v));
                        }
                    }
                }
            }
            return null;
        });
    }

    /** A new call without its door here is a call whose values nobody has written down. */
    @Test public void everyCallOfTheAppIsADoorOfThisTest() {
        Set<String> doors = new TreeSet<>(Set.of("getInterfaceVersion", "getInterfaceHash", "captureOneSync")), calls = new TreeSet<>();
        for (Door d : VendorDoors.all()) doors.add(d.method);
        for (GmpfCall c : GmpfCall.values()) calls.add(c.method());
        assertThat(doors).containsExactlyElementsIn(calls);
    }

    @Test public void aFrameIsCapturedOnlyIntoABufferThatHoldsIt() {
        FakeVendor.start(Stock.TITAN_V1344);
        ParcelFileDescriptor buffer = new ParcelFileDescriptor((ParcelFileDescriptor) null);
        onHal(() -> {
            CaptureGmpf g = App.on(MODEL).capture;
            for (int[] bad : new int[][] {{0, 10, 4000}, {10, 0, 4000}, {-10, -10, 4000}, {10, 10, 399}, {10, 10, 0}}) {
                assertThrows(Arrays.toString(bad), IllegalArgumentException.class, () -> g.vssCapture(1, 0, bad[0], bad[1], buffer, bad[2]));
            }
            assertThrows(IllegalArgumentException.class, () -> g.vssCapture(1, 0, 10, 10, null, 400));
            assertThat(FakeVendor.asked()).isEmpty();
            return null;
        });
    }

    @Test public void theCornersAndTheOriginalCubeGoOutAsTheStockWritesThem() {
        tablesWithout("");
        FakeVendor.start(Stock.TITAN_V1344);
        String asked = onHal(() -> {
            Keystone.Grid grid = new Keystone.Grid(Keystone.MODE_FOUR_POINT);
            grid.x[10] = 3839;
            grid.y[10] = 2159;
            App.on(MODEL).vendor.geometry.keystoneApply(grid);
            return FakeVendor.asked().get(0);
        });
        String[] w = asked.split("[ ,]");
        assertThat(w).hasLength(1 + 1 + 1 + 1 + 1 + 1 + 81 * 4);                    // the name, the mode, not null, the size, the mode, the points
        assertThat(w[3]).isEqualTo(String.valueOf(4 * (3 + 81 * 4)));
        assertThat(w[5]).isEqualTo("81");
        assertThat(List.of(w).subList(6 + 10 * 4, 6 + 11 * 4)).containsExactly("1", "12", "3839", "2159").inOrder();
    }

    // ------------------------------------------------------------------ models
    /** The rows that every tree of the family has are gone only when the tables of the app are. */
    @Test public void aModelWithoutTheRowSendsNothingOfIt() {
        FakeVendor.start(Stock.TITAN_V1344);
        onHal(() -> {
            App app = App.on(MODEL);
            Set<String> asked = new LinkedHashSet<>();
            for (Door d : VendorDoors.all()) {
                if (d.needs == null || d.needs.equals("timing step")) continue;
                List<int[]> stock = stockOf(d);
                if (ROWS.contains(d.needs) || LIGHT.contains(d.needs) || PROVEN.contains(d.needs) || TRAITS.contains(d.needs) || d.needs.equals("fan_steps")) tablesWithout(d.needs);
                else ModelMenu.use(Map.of());
                for (int[] v : stock) refused(d.toString(), go(app, d, v));
                asked.add(d.needs);
            }
            assertThat(asked).containsAtLeastElementsIn(ROWS);
            assertThat(asked).containsAtLeastElementsIn(LIGHT);
            assertThat(asked).containsAtLeastElementsIn(PROVEN);
            assertThat(asked).containsAtLeastElementsIn(TRAITS);
            assertThat(asked).contains("fan_steps");
            assertThat(asked.size()).isGreaterThan(40);
            return null;
        });
    }

    private static List<int[]> stockOf(Door d) {
        tablesWithout("");
        return d.values().some();
    }

    /** The original frame needs a new timing on a unit whose own feature file does not name it, and nowhere else. */
    @Test public void theTimingStepGoesOnlyToAUnitThatNeedsIt() {
        tablesWithout("");
        FakeVendor.start(Stock.TITAN_V1344);
        RealCinema.reader(m -> "<item key=\"real_cinema_mode\" value=\"1\"/>");
        onHal(() -> {
            App app = App.on(MODEL);
            int seen = 0;
            for (Door d : VendorDoors.all()) {
                if (!"timing step".equals(d.needs)) continue;
                refused(d.toString(), go(app, d, new int[0]));
                seen++;
            }
            assertThat(seen).isEqualTo(2);
            return null;
        });
    }

    /** Another projector that got this app, whatever its vendor answers: the two questions of the guard are all that it hears. */
    @Test public void aProjectorOfNoneOfTheTablesHearsNothing() {
        for (String model : new String[] {"", "G0130", "G0082", "G0058", "G0112", "h0062", "H00620"}) {
            tablesWithout("");
            for (Stock s : Stock.values()) {
                FakeVendor.start(s);
                onHal(() -> {
                    App app = App.on(model);
                    for (Door d : VendorDoors.all()) {
                        for (int[] v : d.values().some()) if (!CAPTURE.contains(d.method)) assertWithMessage(d + " on " + model).that(go(app, d, v).asked).isEmpty();
                    }
                    return null;
                });
            }
        }
    }

    /** A gmpf interface whose hash the rule of the model does not name may have other calls at the same numbers. */
    @Test public void aFirmwareThatNobodyHasReadHearsNothing() {
        tablesWithout("");
        for (Stock s : new Stock[] {Stock.RS30_FLAGSHIP, Stock.DANGBEI, Stock.RS30_ULTRA, Stock.RS30_OLD_V1227, Stock.MIRA}) {
            FakeVendor.start(s);
            onHal(() -> {
                App app = App.on(MODEL);
                for (Door d : VendorDoors.all()) {
                    if (CAPTURE.contains(d.method)) continue;
                    Outcome o = go(app, d, d.values().some().get(0));
                    assertWithMessage(d + " on " + s).that(o.asked).isEmpty();
                }
                return null;
            });
            assertThat(FakeVendor.guardQuestions()).isAtLeast(1);
        }
    }

    // ------------------------------------------------------------------ the shipped tables on every firmware
    /** Calls that a firmware has and that Lumen does not send there, each with its reason in {@link org.lumen.hal.GmpfFirmware}. */
    private static final Map<Stock, Set<String>> NOT_USED = Map.of(
            Stock.X50_V1254, Set.of("setDynamicBlackLevel", "getDynamicBlackLevel"),
            Stock.X50_V1264, Set.of("setDynamicBlackLevel", "getDynamicBlackLevel"),
            Stock.TITAN_V1299, Set.of("setDynamicBlackLevel", "getDynamicBlackLevel"),
            // the stock there has no lens memory and no flag for the page of the lens shift, and its HDMI window does not ask for the colour space
            Stock.DANGBEI, Set.of("getNimbleOpticalPosList", "createNimbleOpticalPos", "updateNimbleOpticalPos", "deleteNimbleOpticalPos", "executeNimbleOpticalPos",
                    "getCurNimbleOpticalStatus", "getUitiltShiftSwithStatus", "getHdmiColorSpaceInfo"),
            // the menu of the stock there has neither a lens memory nor a rainbow reduction, and the lens of these models has no motor
            Stock.MIRA, Set.of("getNimbleOpticalPosList", "createNimbleOpticalPos", "updateNimbleOpticalPos", "deleteNimbleOpticalPos", "executeNimbleOpticalPos",
                    "getUitiltShiftSwithStatus", "isKeystoneAdjusted", "getRainbowReductionStatus", "setRainbowReductionStatus"));

    @Test public void onEveryModelAndFirmwareTheNumberIsTheCallThatIsMeant() {
        Map<String, String> rows = ModelTables.shipped(ModelMenu.ROWS), modes = ModelTables.shipped(PictureModes.ASSET);
        Set<Stock> firmwares = new TreeSet<>();
        List<String> wrong = new ArrayList<>();
        rows.forEach((model, file) -> {
            MenuProfile menu = ModelTables.menu(model);
            String code = menu.model();
            Map<String, ModelMenu> tables = ModelMenu.parse(ModelTables.text(file), ModelTables.modes(modes.get(model)));
            for (Stock s : Stock.values()) {
                if (!GmpfModel.ruleOf(code).accepted(s.hash(), s.version)) continue;
                firmwares.add(s);
                ModelMenu.use(tables);
                FakeVendor.start(s);
                onHal(() -> {
                    App app = App.on(code);
                    for (Door d : VendorDoors.all()) {
                        for (int[] v : d.values().some()) {
                            if (d.words().contains("(object)")) FakeVendor.start(s);
                            Outcome o = go(app, d, v);
                            boolean allowed = has(menu, tables.get(code), code, s, d) && (s.has(d.method) || CAPTURE.contains(d.method)) && !NOT_USED.getOrDefault(s, Set.of()).contains(d.method);
                            String what = model + " on " + s + ": " + d + " " + Arrays.toString(v);
                            if (!allowed && !o.asked.isEmpty()) wrong.add(what + " went out: " + o.asked);
                            else if (allowed && o.asked.isEmpty()) wrong.add(what + " was refused: " + o.refused);
                            else if (allowed && !o.asked.get(0).startsWith(d.method)) wrong.add(what + " is another call there: " + o.asked);
                        }
                    }
                    return null;
                });
            }
        });
        assertWithMessage("calls behind a row of the menu that GmpfCall or the stock of the model does not let out").that(new TreeSet<>(wrong)).isEmpty();
        assertThat(firmwares).containsExactlyElementsIn(Stock.values());
        assertThat(rows.size()).isAtLeast(18);
    }

    /** Whether the stock of this model has the row, as its finished menu says for every row that the tables can take away. */
    private static boolean has(MenuProfile menu, ModelMenu table, String code, Stock s, Door d) {
        if (d.needs == null) return true;
        switch (d.needs) {
            case "dolby_modes": return menu.options(FeatureId.PICTURE_MODE).contains("dv_bright");
            case "timing step": return menu.options(FeatureId.PICTURE_MEMC).contains("original");
            // the stands of all these models are moved by hand
            case "pan_tilt": return false;
            // the stocks whose shutdown somebody has read
            case "halt_stop": return Set.of("G0111", "G0100", "G0153").contains(code);
            // and those where somebody has read the row for the fans and the protection against heat behind it
            case "fan_steps": return Set.of("G0111", "G0100").contains(code) || Set.of("H0061", "H0062", "H0063").contains(code) && s == Stock.X50_V1338;
            case "zoom": case "projection.mode": case "projection.rear": case "keystone.manual": case "keystone.restore": case "keystone.fit_now": return true;
            default: break;
        }
        if (d.needs.equals("picture.db_page.level") && menu.has(FeatureId.PICTURE_DYNAMIC_BLACK_LEVEL)) return true;
        if (ROWS.contains(d.needs) || LIGHT.contains(d.needs)) return menu.has(FeatureId.known(d.needs));
        return table.has(FeatureId.known(d.needs));
    }

    /** The guard is asked once for each interface, also by a client that is made anew. */
    @Test public void aVendorThatPassedIsNotAskedAgain() {
        tablesWithout("");
        FakeVendor.start(Stock.TITAN_V1344);
        onHal(() -> {
            App.on(MODEL).vendor.picture.pictureMode();
            App.on(MODEL).vendor.picture.pictureMode();
            assertThat(FakeVendor.guardQuestions()).isEqualTo(2);
            App.on(MODEL).vendor.picture.lightLevel();
            assertThat(FakeVendor.guardQuestions()).isEqualTo(4);
            return null;
        });
    }
}
