// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.modules;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.DreamManager;
import android.content.Context;
import android.content.ContextWrapper;
import android.os.PowerManager;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;

import org.junit.After;
import org.junit.Test;
import org.lumen.core.LightGovernor;
import org.lumen.menu.FeatureId;
import org.lumen.projector.AfTips;
import org.lumen.projector.Mt9681Evening;
import org.lumen.projector.dream.GovernedLight;
import org.lumen.projector.dream.Screensaver;
import org.lumen.projector.dream.ScreensaverLight;
import org.lumen.projector.hal.FakeVendor;
import org.lumen.projector.hal.FocusEvents;
import org.lumen.projector.hal.PictureGmpf;
import org.lumen.projector.model.StockLight;
import org.lumen.projector.panel.MenuHost;
import org.lumen.projector.panel.MenuTokens;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/** What the vendor of an MT9681 projector gets when a screensaver lowers the light, and when it leaves the light alone. */
public final class Mt9681ScreensaverTest extends Mt9681Evening {
    private static final int LEVEL = 7, MODE = 3;

    /** Lumen Core's hand on the light, which the last {@link #light} works with. */
    private LightGovernor core;

    private ScreensaverLight light() { return light(MenuHost.halThread()); }

    private ScreensaverLight light(Executor vendorThread) {
        Map<String, Boolean> marks = new HashMap<>();
        core = new LightGovernor(new CoreLight(new RuntimeLight.Light(CoreLight.dimHal(), () -> false, SystemClock::uptimeMillis, new StateLog(SystemClock::uptimeMillis, line -> { })), null), CoreLight.LIMITS,
                new LightGovernor.Journal() {
                    @Override public boolean owed(String kind) { return marks.getOrDefault(kind, false); }

                    @Override public void owe(String kind, boolean held) { marks.put(kind, held); }
                }, SystemClock::uptimeMillis, null);
        PictureGmpf vendor = new PictureGmpf();
        return new GovernedLight(app, core, vendorThread, () -> Mt9681Core.screensaverStays(vendor));
    }

    private static void running(boolean on) { ReflectionHelpers.setStaticField(Screensaver.class, "sRunning", on); }

    @After public void over() { running(false); }

    /** Lit, no Boost, no dynamic black, the iris open. */
    private static void lit() {
        FakeVendor.answers("getScreenOnOff", 1);
        FakeVendor.answers("getDlpLumensMode", MODE);
        FakeVendor.answers("getDlpLumensLevel", LEVEL);
        FakeVendor.answers("getLensDispMode", 0);
        FakeVendor.answers("getDynamicBlackType", 0);
        FakeVendor.answers("GetIrisLevel", 20);
    }

    /**
     * The runtime call that the vendor does not store (the last words): a share of the full light, which the level of the user is too. The step of the light row stays
     * unset beside it, for the vendor does not look at one there, and no colour has a level.
     */
    private static String call(int thousandth) {
        return "setUserLumensModeAndLevel " + MODE + ",1,80,1,52,-1," + thousandth + ",1,36,-1,-1,-1,-1,-1,-1,-1,-1,0,0,0,0,0";
    }

    private List<String> screensaver(ScreensaverLight light) {
        int[] done = {0};
        running(true);
        light.lower(2, () -> done[0]++);
        settle();
        assertThat(done[0]).isEqualTo(1);
        running(false);
        light.giveBack();
        settle();
        return sent();
    }

    @Test public void downToAFifthAndBackToTheLevelOfTheUser() {
        everyModelWith(FeatureId.LAMP, m -> {
            lit();
            assertWithMessage(m).that(screensaver(light())).containsExactly(call(200), call(100 * LEVEL)).inOrder();
        });
    }

    /** The vendor sleeps already when the display goes off: it is sent nothing, and the wake brings the light of the user, not the lowered one. */
    @Test public void aSleepOutOfAScreensaverGivesTheLightBackAtTheWake() {
        on("g0171");
        lit();
        ScreensaverLight light = light();
        running(true);
        light.lower(2, () -> { });
        settle();
        assertThat(sent()).containsExactly(call(200));
        shadowOf(app.getSystemService(PowerManager.class)).turnScreenOn(false);
        running(false);
        light.giveBack();
        core.sleep();
        settle();
        assertThat(sent()).isEmpty();
        shadowOf(app.getSystemService(PowerManager.class)).turnScreenOn(true);
        MenuHost.halThread().execute(core.waking());
        settle();
        assertThat(sent()).containsExactly(call(100 * LEVEL));
        light.giveBack();
        settle();
        assertThat(sent()).isEmpty();
    }

    /** What drives the lasers by itself, or holds a level that the way back would not bring. */
    @Test public void whereTheVendorHoldsTheLightNothingIsSent() {
        everyModelWith(FeatureId.LAMP, m -> {
            StockLight stock = StockLight.of(code(m));
            Map<String, int[]> holds = new HashMap<>(Map.of("getScreenOnOff", new int[] {0}));
            if (stock.has(FeatureId.BOOST)) holds.put("getLensDispMode", new int[] {1});
            if (stock.has(FeatureId.PICTURE_DYNAMIC_BLACK)) holds.put("getDynamicBlackType", new int[] {1});
            if (stock.has(FeatureId.PICTURE_IRIS)) holds.put("GetIrisLevel", stock.irisTokens().stream().mapToInt(MenuTokens.IRIS::number).filter(v -> v == 0 || v >= 50).toArray());
            for (Map.Entry<String, int[]> h : holds.entrySet()) {
                for (int value : h.getValue()) {
                    lit();
                    FakeVendor.answers(h.getKey(), value);
                    assertWithMessage(m + " " + h.getKey() + " " + value).that(screensaver(light())).isEmpty();
                }
            }
            lit();
            FakeVendor.answers("getDlpLumensLevel", 2);
            assertWithMessage(m + ": dark already").that(screensaver(light())).isEmpty();
        });
    }

    /** Android's screensaver, as far as the app asks it. */
    @Implements(DreamManager.class)
    public static final class Dreams {
        static boolean runs;

        @Implementation protected void __constructor__(Context c) { }

        @Implementation protected boolean isDreaming() { return runs; }

        @Implementation protected void stopDream() { runs = false; }
    }

    /** The projector was moved. An X50 focuses without a test picture and says so with an event of its own, and it cannot measure a lowered light. */
    @Config(shadows = Dreams.class)
    @Test public void whatMeasuresThePictureEndsIt() {
        ReflectionHelpers.setStaticField(Screensaver.class, "sApp", new ContextWrapper(app) {
            @Override public Object getSystemService(String name) {
                return name.equals("dream") ? ReflectionHelpers.callConstructor(DreamManager.class, ClassParameter.from(Context.class, app)) : super.getSystemService(name);
            }
        });
        running(true);
        String[][] events = {{"106", ""}, {"333", ""}, {String.valueOf(AfTips.EVENT), "{\"imgID\":1,\"cmd\":1,\"dust_percent\":0}"}};
        for (String[] e : events) {
            Dreams.runs = true;
            FocusEvents.onEvent(Integer.parseInt(e[0]), e[1]);
            settle();
            assertWithMessage("event " + e[0]).that(Dreams.runs).isFalse();
        }
        Dreams.runs = true;
        FocusEvents.onEvent(601, "");
        settle();
        assertThat(Dreams.runs).isTrue();
        ReflectionHelpers.setStaticField(Screensaver.class, "sApp", null);
    }

    @Test public void aScreensaverThatEndsBeforeTheVendorAnsweredLeavesNothing() {
        on("g0111");
        lit();
        List<Runnable> waiting = new ArrayList<>();
        ScreensaverLight light = light(waiting::add);
        running(true);
        light.lower(2, () -> { });
        running(false);
        light.giveBack();
        waiting.forEach(MenuHost.halThread()::execute);
        settle();
        assertThat(waiting).hasSize(2);
        assertThat(sent()).isEmpty();
    }
}
