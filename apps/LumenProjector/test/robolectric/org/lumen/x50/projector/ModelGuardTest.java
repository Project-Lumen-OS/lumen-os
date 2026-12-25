// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.Assert.assertThrows;

import android.os.RemoteException;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.hal.AidlTransport;
import org.lumen.menu.FeatureId;
import org.lumen.projector.picture.PictureModes;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemProperties;

/**
 * What the vendor client of the MT9681 projectors refuses on a model whose stock does not have it, whoever asks. The transport
 * takes no call on the main thread, so a call that its guard lets through ends there, and no vendor is needed.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class ModelGuardTest {
    private static final String BOTH = "G0001", LAMP_ONLY = "G0002", UNKNOWN = "G0009";

    private interface Call { Object on(Gmpf g) throws Exception; }

    private static final Map<FeatureId, Map<String, Call>> LIGHT = new LinkedHashMap<>();
    static {
        LIGHT.put(FeatureId.LAMP, Map.of("read", Gmpf::lightLevel, "set", g -> { g.lightLevelSet(5); return 0; }));
        LIGHT.put(FeatureId.BOOST, Map.of("read", Gmpf::lensDispMode, "set", g -> new BoostGmpf().lensDispModeSet(Hal.LENS_DISP_BOOST),
                "level", g -> { g.lightLevelSet(Hal.LIGHT_BOOST); return 0; }, "imax", g -> new BoostGmpf().imaxVideoPlaying()));
        LIGHT.put(FeatureId.PICTURE_IRIS, Map.of("read", Gmpf::irisLevel, "set", g -> { g.irisLevelSet(20); return 0; }));
        LIGHT.put(FeatureId.PICTURE_DYNAMIC_BLACK, Map.of("read", Gmpf::dynamicBlack, "set", g -> g.dynamicBlackSet(true)));
        LIGHT.put(FeatureId.PICTURE_BLACK_TUNING, Map.of("read", Gmpf::blackTuning, "set", g -> g.blackTuningSet(0)));
    }

    @Before public void tables() {
        ModelMenu.use(ModelMenu.parse(BOTH + "\trows\tzoom.move\n" + BOTH + "\ttraits\tdolby_modes\n"
                + BOTH + "\tlight\tlamp boost picture.iris picture.dynamic_black picture.black_tuning\n" + BOTH + "\tpicture.iris\tf2 dynamic\n"
                + LAMP_ONLY + "\tlight\tlamp\n", PictureModes.parse("picture.mode\tai\t10\npicture.mode\tsport\t9\n")));
    }

    @After public void nothingLoaded() { ModelMenu.use(Map.of()); }

    /** Whether the guard of the model stops the call. */
    private static boolean refused(String model, Call c) {
        ShadowSystemProperties.override("ro.boot.xgimi.modelname", model);
        RuntimeException no = null;
        try {
            c.on(new Gmpf());
            throw new AssertionError("the call went out");
        } catch (RemoteException e) {
            assertThat(e).hasMessageThat().contains("main thread");
        } catch (IllegalStateException e) {
            assertThat(e).hasMessageThat().contains("refused on model " + model);
            no = e;
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        return no != null;
    }

    @Test public void theLightCallsGoOnlyToAModelWithTheRow() {
        LIGHT.forEach((row, calls) -> calls.forEach((name, call) -> {
            assertWithMessage(row + " " + name).that(refused(BOTH, call)).isFalse();
            assertWithMessage(row + " " + name).that(refused(LAMP_ONLY, call)).isEqualTo(row != FeatureId.LAMP);
            assertWithMessage(row + " " + name).that(refused(UNKNOWN, call)).isTrue();
        }));
    }

    @Test public void theRowsOfOneModelAreClosedOnAnother() {
        assertThat(refused(BOTH, g -> g.dvModeSet(1))).isFalse();
        assertThat(refused(LAMP_ONLY, g -> g.dvModeSet(1))).isTrue();
        assertThat(refused(BOTH, g -> new AltitudeGmpf().highAltitude())).isTrue();
        ModelMenu.use(Map.of());
        assertThat(refused(BOTH, Gmpf::lightMode)).isTrue();
        assertThat(refused(BOTH, Gmpf::memcLevel)).isTrue();
    }

    @Test public void aValueThatNoStockSendsIsRefusedBeforeTheCall() {
        ShadowSystemProperties.override("ro.boot.xgimi.modelname", BOTH);
        Gmpf g = new Gmpf();
        for (int notStock : new int[] {-1, 1, 12, 15, 21}) assertThrows(IllegalArgumentException.class, () -> g.lightModeSet(notStock));
        assertThat(refused(BOTH, c -> { c.lightModeSet(16); return 0; })).isFalse();
        for (int otherTree : new int[] {5, 24, 26, -1}) assertThrows(IllegalArgumentException.class, () -> g.pictureModeSet(otherTree));
        assertThat(refused(BOTH, c -> c.pictureModeSet(9))).isFalse();
        assertThrows(IllegalArgumentException.class, () -> g.irisLevelSet(25));
        assertThrows(IllegalArgumentException.class, () -> g.lightLevelSet(0));
        assertThrows(IllegalArgumentException.class, () -> g.lightLevelSet(12));
    }

    /** The motors of the Dangbei S9 Ultra Max: refused before the service is even looked up. */
    @Test public void aModelWhoseFilesNobodyHasReadKeepsItsLensStill() throws Exception {
        ShadowSystemProperties.override("ro.boot.xgimi.modelname", "G0153");
        Gmpf g = new Gmpf();
        ExecutorService hal = Executors.newSingleThreadExecutor();
        try {
            Exception lens = hal.submit(() -> assertThrows(Exception.class, new ZoomGmpf()::zoomRange)).get(20, TimeUnit.SECONDS);
            assertThat(lens).isInstanceOf(AidlTransport.NotOffered.class);
            Exception picture = hal.submit(() -> assertThrows(Exception.class, g::pictureMode)).get(20, TimeUnit.SECONDS);
            assertThat(picture).isInstanceOf(RemoteException.class);
        } finally {
            hal.shutdownNow();
        }
    }
}
