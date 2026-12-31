// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.irislight;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.lumen.hdmi.TvEvents;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.projector.Mt9681Evening;
import org.lumen.projector.hal.FakeVendor;
import org.lumen.projector.hal.HalThread;
import org.lumen.projector.model.ModelRows;
import org.lumen.projector.model.StockLight;
import org.lumen.projector.model.Unit;
import org.lumen.projector.picture.AiScenes;
import org.lumen.projector.picture.IrisLooks;
import org.lumen.projector.picture.PictureChecks;
import org.lumen.projector.picture.PictureHolds;
import org.robolectric.util.ReflectionHelpers;

/**
 * The option Allow lowering brightness at F5.5 and F7. The vendor forces its full light at these stops of the iris and at the dynamic one, and
 * does so again after each of its own reloads, while its getter goes on telling the level that was stored. This vendor does the same, and
 * the test looks at what the lasers do.
 */
public final class NarrowLightTest extends Mt9681Evening {
    private static final FeatureId OPTION = FeatureId.PICTURE_IRIS_LIGHT, IRIS = FeatureId.PICTURE_IRIS, LAMP = FeatureId.LAMP;
    private static final String HELD = CoreProtocol.LIGHT_IRIS;
    private static final int TOP_55 = 8, TOP_70 = 7, FORCED = 10, F4 = 40, PC = 6, OWN = 100, ISF_DAY = 38;

    @Rule public final TemporaryFolder disk = new TemporaryFolder();
    /** The level that the lasers run at, and each one since the last look with the stop of the iris that it ran at. */
    private int runs;
    private final List<int[]> trace = new ArrayList<>();

    @After public void theStockAgain() {
        IrisLight.use(null);
        IrisLight.unitDir(new File(UnitLaserTables.DIR));
        PictureChecks.checks(null);
        PictureChecks.use(null);
        ReflectionHelpers.setStaticField(IrisLooks.class, "sApp", null);
    }

    private static int iris() { return FakeVendor.answer("GetIrisLevel"); }

    private static int stored() { return FakeVendor.answer("getDlpLumensLevel"); }

    private void light(int level) {
        runs = level;
        trace.add(new int[] {iris(), level});
    }

    private void aperture() { light(iris() == IrisLight.F5_5 || iris() == IrisLight.F7 || iris() == 0 ? FORCED : stored()); }

    /** The vendor loads a picture: the stored level, then its aperture. */
    private void reloads() {
        light(stored());
        aperture();
    }

    /** A unit with its tables at f/4.0 and level 4. */
    private void unit(String model) throws IOException {
        on(model);
        IrisLight.unitDir(LaserTables.unit(disk.newFolder().toPath(), TOP_55, TOP_70));
        new IrisLightPart().start(app);
        IrisLight.use(store);
        PictureChecks.checks(ms -> HalThread.postDelayed("narrow", g -> PictureChecks.narrow(g.picture, StockLight.boost(Unit.model())), ms));
        FakeVendor.answers("GetIrisLevel", F4);
        FakeVendor.answers("getDlpLumensLevel", 4);
        runs = 4;
        also("SetIrisLevel", this::aperture);
        also("setDlpLumensLevel", () -> light(stored()));
        opens();
        assertThat(menu.implemented()).contains(OPTION);
    }

    private void goes(FeatureId row, String value) {
        Result r = choose(row, value);
        assertWithMessage(row + " " + value + " " + r.reason).that(r.kind).isEqualTo(ResultKind.DONE);
    }

    /** The option is on and the light at {@code stop} lowered to {@code level}. */
    private void lowered(String stop, int level) {
        goes(OPTION, "on");
        goes(IRIS, stop);
        goes(LAMP, "" + level);
        assertThat(runs).isEqualTo(level);
        sent();
    }

    // ------------------------------------------------------------------ who has it
    @Test public void onlyAUnitWhoseTablesWereReadHasTheOption() throws IOException {
        for (String m : MODELS) {
            on(m);
            assertWithMessage(m + " without tables").that(menu.implemented()).doesNotContain(OPTION);
            refused(m, choose(OPTION, "on"), "unavailable");
            IrisLight.unitDir(LaserTables.unit(disk.newFolder().toPath(), TOP_55, TOP_70));
            opens();
            StockLight l = StockLight.of(code(m));
            assertWithMessage(m).that(menu.implemented().contains(OPTION)).isEqualTo(l != null && l.narrowLight());
            IrisLight.unitDir(LaserTables.unit(disk.newFolder().toPath(), TOP_55, 0));
            opens();
            assertWithMessage(m + ", nothing to lower at f/7").that(menu.implemented()).doesNotContain(OPTION);
        }
    }

    @Test public void withoutTheOptionTheStockHoldsTheLight() throws IOException {
        unit("g0111");
        assertThat(shows(OPTION)).isEqualTo("off");
        done("", choose(IRIS, "f5_5"), "SetIrisLevel 55");
        assertThat(runs).isEqualTo(FORCED);
        refused("", choose(LAMP, "6"), "lumen_m_iris_lamp_held");
        assertThat(read().top(LAMP)).isNull();
        done("", choose(IRIS, "f4"), "SetIrisLevel 40");
        assertThat(runs).isEqualTo(4);
    }

    // ------------------------------------------------------------------ two levels
    /** One level for the open iris and one for the narrow stops, and each comes back with its iris. */
    @Test public void theNarrowIrisHasALevelOfItsOwn() throws IOException {
        for (String m : new String[] {"g0111", "h0063"}) {
            unit(m);
            done(m + ", nothing to send", choose(OPTION, "on"));
            goes(IRIS, "f5_5");
            assertWithMessage(m + ": no level yet, so the light of the stock").that(runs).isEqualTo(FORCED);
            MenuState now = read();
            assertThat(now.get(LAMP)).isEqualTo("" + TOP_55);
            assertThat(now.top(LAMP)).isEqualTo(TOP_55);
            sent();
            done(m, choose(LAMP, "6"), "setDlpLumensLevel 6");
            assertThat(runs).isEqualTo(6);
            assertThat(shows(LAMP)).isEqualTo("6");
            done(m, choose(IRIS, "f7"), "SetIrisLevel 70", "setDlpLumensLevel 6");
            assertThat(runs).isEqualTo(6);
            goes(IRIS, "f4");
            assertThat(runs).isEqualTo(4);
            assertThat(stored()).isEqualTo(4);
            assertThat(read().top(LAMP)).isNull();
            goes(LAMP, "5");
            goes(IRIS, "f5_5");
            assertThat(runs).isEqualTo(6);
            goes(IRIS, "f3");
            assertThat(runs).isEqualTo(5);
            sent();
            done(m + ", from open to open", choose(IRIS, "f2"), "SetIrisLevel 20");
        }
    }

    @Test public void theLightNeverGoesAboveThatOfTheStock() throws IOException {
        unit("g0111");
        goes(OPTION, "on");
        goes(IRIS, "f7");
        assertThat(read().top(LAMP)).isEqualTo(TOP_70);
        sent();
        for (String more : new String[] {"9", "10"}) {
            done(more, choose(LAMP, more), "setDlpLumensLevel " + TOP_70);
            assertThat(runs).isEqualTo(TOP_70);
        }
        goes(IRIS, "f5_5");
        goes(LAMP, "8");
        goes(IRIS, "f7");
        assertWithMessage("8 is right at f/5.5 and too much at f/7").that(runs).isEqualTo(TOP_70);
        assertThat(shows(LAMP)).isEqualTo("" + TOP_70);
        kept.put(IrisLight.NARROW, 10);                                              // as an old version kept it
        goes(IRIS, "f5_5");
        assertThat(runs).isEqualTo(TOP_55);
    }

    /** The vendor opens the iris with the level that is stored. If the narrow one is higher, the open one goes there first, or the wall flashes. */
    @Test public void openingTheIrisNeverFlashes() throws IOException {
        unit("g0111");
        goes(LAMP, "3");
        lowered("f5_5", 5);
        trace.clear();
        done("", choose(IRIS, "f4"), "setDlpLumensLevel 3", "SetIrisLevel 40");
        for (int[] t : trace) if (t[0] == F4) assertThat(t[1]).isAtMost(3);
        assertThat(runs).isEqualTo(3);
        goes(IRIS, "f5_5");
        assertThat(runs).isEqualTo(5);
        goes(IRIS, "f4");
        goes(LAMP, "7");
        goes(IRIS, "f5_5");
        sent();
        done("upwards nothing can flash", choose(IRIS, "f4"), "SetIrisLevel 40", "setDlpLumensLevel 7");
    }

    @Test public void aLevelThatTheVendorDidNotTakeIsNotKept() throws IOException {
        unit("g0111");
        lowered("f5_5", 6);
        FakeVendor.stubborn("setDlpLumensLevel", true);
        failed("", choose(LAMP, "5"), "setDlpLumensLevel 5");
        choose(IRIS, "f4");
        assertWithMessage("the open level did not come back").that(runs).isEqualTo(6);
        FakeVendor.stubborn("setDlpLumensLevel", false);
        goes(LAMP, "7");
        goes(IRIS, "f5_5");
        assertThat(runs).isEqualTo(6);
        goes(IRIS, "f4");
        assertWithMessage("the last one of the user").that(runs).isEqualTo(7);
    }

    // ------------------------------------------------------------------ the vendor's reloads
    private static void told(int type, String msg) {
        AiScenes.checkHolds(type, msg);
        pass(2_000);
    }

    @Test public void afterEveryReloadTheLevelGoesOutAgainWhateverTheGetterSays() throws IOException {
        unit("g0111");
        lowered("f5_5", 6);
        for (Object[] event : new Object[][] {{5, "picturemode:39"}, {0, "status:3"}}) {
            reloads();
            assertThat(runs).isEqualTo(FORCED);
            assertWithMessage("the getter does not know").that(stored()).isEqualTo(6);
            told((int) event[0], (String) event[1]);
            assertThat(runs).isEqualTo(6);
            assertThat(sent()).containsExactly("setDlpLumensLevel 6", "setDlpLumensLevel 6");
        }
        reloads();
        told(0, "status:1");
        assertWithMessage("a signal that is on its way").that(sent()).isEmpty();
        told(5, "picturemode:39");
        choose(IRIS, "f7");
        light(FORCED);                                                              // a late thread of the vendor after the iris
        pass(2_000);
        assertThat(runs).isEqualTo(6);
    }

    @Test public void theDynamicIrisAndTheBoostAreTheVendors() throws IOException {
        unit("g0111");
        lowered("f5_5", 6);
        goes(IRIS, "dynamic");
        sent();
        told(5, "picturemode:39");
        assertThat(sent()).isEmpty();
        assertThat(runs).isEqualTo(FORCED);
        refused("", choose(LAMP, "6"), "lumen_m_iris_lamp_dynamic");
        assertThat(read().top(LAMP)).isNull();
        goes(IRIS, "f4");
        assertThat(runs).isEqualTo(4);
        goes(IRIS, "f7");
        assertThat(runs).isEqualTo(6);
        FakeVendor.answers("getLensDispMode", 1);
        sent();
        told(5, "picturemode:39");
        assertThat(sent()).isEmpty();
    }

    /** Why the light is the vendor's own, as the thread of the vendor's calls hears it. */
    private static String own() {
        String[] out = {"nobody answered"};
        HalThread.post("own", g -> out[0] = g.picture.ownLight());
        settle();
        return out[0];
    }

    /** Beside the light row the add-ons and the screensaver lower the light, and they may do it only from a level of the user. */
    @Test public void whoseLightItIsAtANarrowStop() throws IOException {
        unit("g0111");
        assertThat(own()).isNull();
        for (int level : new int[] {4, 10}) {
            FakeVendor.answers("getDlpLumensLevel", level);
            for (String stop : new String[] {"dynamic", "f5_5", "f7"}) {
                goes(IRIS, stop);
                assertWithMessage(stop + " " + level).that(own()).isEqualTo(HELD);
            }
        }
        goes(OPTION, "on");
        assertWithMessage("no level of the user yet").that(own()).isEqualTo(HELD);
        goes(LAMP, "6");
        assertThat(own()).isNull();
        pictureMode(PC);
        assertWithMessage("no table for this one").that(own()).isEqualTo(HELD);
        pictureMode(ISF_DAY);
        assertThat(own()).isNull();
        FakeVendor.answers("getDlpLumensLevel", 10);
        assertWithMessage("another level is stored than the option holds").that(own()).isEqualTo(HELD);
        FakeVendor.answers("getDlpLumensLevel", 6);
        goes(IRIS, "dynamic");
        assertThat(own()).isEqualTo(HELD);
        goes(IRIS, "f4");
        assertThat(own()).isNull();
        FakeVendor.answers("getLensDispMode", 1);
        assertThat(own()).isEqualTo(CoreProtocol.LIGHT_BOOST);
    }

    /** The light of some picture modes has no table on the unit: there nobody knows what a level would do. */
    @Test public void aPictureModeWithoutATableKeepsTheStockLight() throws IOException {
        unit("g0111");
        lowered("f7", 5);
        for (int mode : new int[] {PC, OWN}) {
            pictureMode(mode);
            reloads();
            told(5, "picturemode:" + mode);
            assertWithMessage("" + mode).that(sent()).isEmpty();
            assertThat(runs).isEqualTo(FORCED);
            assertThat(read().top(LAMP)).isNull();
            assertThat(choose(LAMP, "3").kind).isEqualTo(ResultKind.REFUSED);
        }
        pictureMode(ISF_DAY);
        reloads();
        told(5, "picturemode:38");
        assertThat(runs).isEqualTo(5);
        assertThat(read().top(LAMP)).isEqualTo(TOP_70);
    }

    // ------------------------------------------------------------------ the iris that comes with the format
    /** The iris also moves without its row, when a film in HDR has a stop of its own. Each stop has its level then too, without a flash. */
    @Test public void theIrisOfAnotherFormatBringsItsLevel() throws IOException {
        unit("g0111");
        IrisLooks.install(app);
        goes(OPTION, "on");
        goes(FeatureId.PICTURE_IRIS_FORMAT, "on");
        format(HDR10);
        goes(IRIS, "f7");
        goes(LAMP, "5");
        format(SDR);
        assertThat(iris()).isEqualTo(F4);
        assertThat(runs).isEqualTo(4);
        trace.clear();
        format(HDR10);
        assertThat(iris()).isEqualTo(IrisLight.F7);
        assertThat(runs).isEqualTo(5);
        format(SDR);
        assertThat(runs).isEqualTo(4);
        for (int[] t : trace) if (t[0] == F4) assertThat(t[1]).isAtMost(4);
        IrisLight.offer(null);                                                      // the app has started again, and nobody has opened the menu yet
        PictureHolds.offer(ModelRows.of(code("g0111")), true);
        format(HDR10);
        assertThat(iris()).isEqualTo(IrisLight.F7);
        assertThat(runs).isEqualTo(5);
    }

    private static void format(int type) {
        content(type);
        IrisLooks.onTvEvent(TvEvents.HDR, "Hdrtype:" + type);
        pass(35_000);                                                               // no preview
    }

    // ------------------------------------------------------------------ off again
    @Test public void offIsTheStockLightAtOnce() throws IOException {
        unit("g0111");
        lowered("f5_5", 6);
        done("", choose(OPTION, "off"), "setDlpLumensLevel 4", "SetIrisLevel 55");
        assertThat(runs).isEqualTo(FORCED);
        refused("", choose(LAMP, "6"), "lumen_m_iris_lamp_held");
        reloads();
        told(5, "picturemode:39");
        assertThat(sent()).isEmpty();
        goes(OPTION, "on");
        assertWithMessage("the level of the user is remembered").that(runs).isEqualTo(6);
        goes(LAMP, "4");
        sent();
        done("the same as the open one", choose(OPTION, "off"), "SetIrisLevel 55");
        assertThat(runs).isEqualTo(FORCED);
        goes(IRIS, "f4");
        goes(OPTION, "on");
        sent();
        done("at an open iris", choose(OPTION, "off"));
    }

    @Test public void withoutAPlaceToKeepItNothingIsHeld() throws IOException {
        unit("g0111");
        IrisLight.use(null);
        failed("", choose(OPTION, "on"));
        assertThat(shows(OPTION)).isEqualTo("off");
    }
}
