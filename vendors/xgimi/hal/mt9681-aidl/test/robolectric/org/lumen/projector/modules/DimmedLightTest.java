// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.modules;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.os.SystemClock;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.After;
import org.junit.Test;
import org.lumen.core.LightGovernor;
import org.lumen.menu.FeatureId;
import org.lumen.menu.ResultKind;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.projector.Mt9681Evening;
import org.lumen.projector.hal.FakeVendor;
import org.lumen.projector.model.StockLight;
import org.lumen.projector.panel.MenuHost;
import org.lumen.projector.panel.MenuTokens;

/**
 * A dark scene that an add-on has dimmed, and somebody at the remote control who turns on the Boost or closes the iris in the middle of it. The vendor puts a light of
 * its own on for that, and it has to be the last word: the call of the add-ons cannot bring the light of the Boost back, and the stored level is not what the stock has at a
 * narrow stop.
 */
public final class DimmedLightTest extends Mt9681Evening {
    private static final String DIM = "setUserLumensModeAndLevel", LEVEL = "setDlpLumensLevel", STOP = "SetIrisLevel", ADD_ON = "laser";
    /** The level of the user, and how low the add-on wants it. */
    private static final int STORED = 6, DARK = 200;

    private LightGovernor core;

    private void evening(String model) {
        on(model);
        FakeVendor.answers("getScreenOnOff", 1);
        FakeVendor.answers("getDynamicBlackType", 0);
        FakeVendor.answers("getDlpLumensLevel", STORED);
        Map<String, Boolean> marks = new HashMap<>();
        RuntimeLight.Light light = new RuntimeLight.Light(CoreLight.dimHal(), () -> false, SystemClock::uptimeMillis, new StateLog(SystemClock::uptimeMillis, line -> { }));
        core = new LightGovernor(new CoreLight(light, new CoreLight.Off() {
            @Override public void off() { }

            @Override public void on() { }

            @Override public boolean userOff() { return false; }
        }), CoreLight.LIMITS, new LightGovernor.Journal() {
            @Override public boolean owed(String kind) { return marks.getOrDefault(kind, false); }

            @Override public void owe(String kind, boolean held) { marks.put(kind, held); }
        }, SystemClock::uptimeMillis, null);
        CoreLight.governedBy(core, light);
        for (String setter : new String[] {"setLensDispMode", LEVEL, STOP}) also(setter, this::dims);
    }

    @After public void nobodyDims() { CoreLight.governedBy(null, null); }

    /** One step of the add-on, as it does ten in a second: it asks, and lets go or dims. */
    private void frame() {
        try {
            if ((boolean) core.call("state", null, ADD_ON).get(CoreProtocol.KEY_PAUSED)) core.call("back", null, ADD_ON);
            else dims();
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        core.tick();
    }

    /** Core may say no, and then the add-on asks again with its next step. */
    private void dims() {
        try {
            core.call("dim", Map.of(CoreProtocol.KEY_PERMILLE, DARK), ADD_ON);
        } catch (Exception refused) {
            assertThat(refused).hasMessageThat().startsWith("no dim: ");
        }
    }

    private void frames(int n) {
        for (int i = 0; i < n; i++) {
            MenuHost.halThread().execute(this::frame);
            pass(100);
        }
    }

    private void ends() {
        MenuHost.halThread().execute(() -> core.clientGone(ADD_ON));
        settle();
    }

    private void goes(String model, FeatureId row, String value) { assertWithMessage(model + " " + row + " " + value).that(yes(row, value).kind).isEqualTo(ResultKind.DONE); }

    private static String dimTo(int permille) { return DIM + " 0,1,80,1,52,-1," + permille + ",1,36,-1,-1,-1,-1,-1,-1,-1,-1,0,0,0,0,0"; }

    @Test public void theBoostStaysOn() {
        everyModelWith(FeatureId.BOOST, m -> {
            evening(m);
            frames(5);
            assertWithMessage(m).that(sentOf(DIM)).contains(dimTo(DARK));
            goes(m, FeatureId.BOOST, "on");
            frames(50);
            List<String> lights = sentOf(DIM, LEVEL);
            assertWithMessage(m).that(lights.get(lights.size() - 1)).isEqualTo(LEVEL + " 11");
            goes(m, FeatureId.BOOST, "off");
            frames(5);
            lights = sentOf(DIM, LEVEL);
            assertWithMessage(m + ", and without it the add-on goes on").that(lights.get(lights.size() - 1)).isEqualTo(dimTo(DARK));
        });
    }

    /** Where the stop of the iris holds the light the stock has its level 10 on it, and the user's own one is back with the open iris. */
    @Test public void aStopThatHoldsTheLightHasTheLightOfTheStock() {
        everyModelWith(FeatureId.PICTURE_IRIS, m -> {
            for (String stop : StockLight.of(code(m)).irisTokens()) {
                boolean held = List.of("dynamic", "f5", "f5_5", "f7").contains(stop);
                evening(m);
                frames(5);
                goes(m, FeatureId.PICTURE_IRIS, stop);
                frames(50);
                List<String> lights = sentOf(DIM, STOP);
                String last = lights.get(lights.size() - 1);
                if (!held) assertWithMessage(m + " " + stop).that(last).isEqualTo(dimTo(DARK));
                else assertWithMessage(m + " " + stop).that(last).isAnyOf(STOP + " " + MenuTokens.IRIS.number(stop), dimTo(1000));  // after a dim that came with the call of the iris
                ends();
                if (!held) assertWithMessage(m + " " + stop).that(sentOf(DIM)).containsExactly(dimTo(100 * STORED));
                else assertWithMessage(m + " " + stop).that(sentOf(DIM)).isEmpty();
            }
        });
    }
}
