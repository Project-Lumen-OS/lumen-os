// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.app.Application;
import android.view.View;
import android.view.ViewGroup;

import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.hal.FakeVendor;
import org.lumen.projector.hal.FakeVendor.Stock;
import org.lumen.projector.power.HeatEvents;
import org.lumen.projector.ui.ActivityPanelHost;
import org.lumen.projector.ui.PanelActivity;
import org.lumen.projector.ui.TextRow;
import org.lumen.testkit.AndroidCalls;
import org.lumen.testkit.AppProcess;
import org.lumen.testkit.FakeAudio;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.lumen.testkit.WordParcel;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

/**
 * The end of a projector that is too hot, over the whole app of the MT9681 family: from its start and the callback that its vendor got to the window, which is an activity here, and the power
 * off. The word at the next start too: Android opens an activity later than it is asked, or never, and any app may come in front of it.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {FakeVendor.class, WordParcel.class, NamedResources.class, NoVirtualDevices.class, FakeAudio.class, AndroidCalls.Power.class},
        instrumentedPackages = HeatQuestions.OWN_CLASSES)
public final class HeatOnScreenTest {
    private static final String MODEL = "g0111";

    private final Application system = RuntimeEnvironment.getApplication();
    private ActivityController<PanelActivity> window;

    @Before public void aProjector() {
        ReflectionHelpers.setStaticField(ActivityPanelHost.class, "sInstance", null);
        HeatQuestions.newProcess(system);
    }

    @After public void nothingLeft() {
        closed();
        WholeApp.ends();
        HeatQuestions.newProcess(system);
    }

    private void appStarts() throws Exception {
        WholeApp.start(system, MODEL, Stock.X50_V1254, () -> { });
        HeatQuestions.wordsOf(MODEL);
    }

    private static void go(long ms) { AppProcess.run(ms, 100); }

    private static void says(int type, String text) { FakeServices.heatEvent(FakeVendor.heatCallback(), type, text); }

    /** Since the last look the app has asked Android for its window. */
    private boolean asked() { return Screen.started(system).contains("PanelActivity"); }

    /** Android opens it. */
    private List<String> opened() {
        window = Robolectric.buildActivity(PanelActivity.class).setup().windowFocusChanged(true);
        go(500);
        return onScreen();
    }

    private void closed() {
        if (window != null) window.pause().stop().destroy();
        window = null;
    }

    private List<String> onScreen() {
        List<String> out = new ArrayList<>();
        texts(window.get().getWindow().getDecorView(), out);
        return out;
    }

    private static void texts(View v, List<String> out) {
        if (v instanceof TextRow) out.add(String.valueOf(((TextRow) v).getText()));
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) texts(((ViewGroup) v).getChildAt(i), out);
    }

    private static boolean off() { return AndroidCalls.calls().stream().anyMatch(c -> c.contains("shutdown userrequested")); }

    @Test public void theWarningAndTheEnd() throws Exception {
        appStarts();
        go(20_000);
        assertThat(HeatEvents.describe()).startsWith("registered. No event yet");
        asked();
        says(4, "HightPowernDown");
        go(200);
        assertThat(asked()).isTrue();
        assertThat(opened()).containsAtLeast("heat_off", "heat_off_text").inOrder();
        go(13_000);
        assertThat(off()).isFalse();
        go(2_000);
        assertThat(off()).isTrue();
    }

    /** The cover is an app of its own here, and it stays the window on top. */
    @Test public void nothingOpensOverTheCoverForTheEyes() throws Exception {
        appStarts();
        go(20_000);
        Screen.show(system, Screen.GUARD, Screen.HOME);
        asked();
        says(0, "1");
        go(5_000);
        assertThat(asked()).isFalse();
        Screen.show(system, Screen.HOME);
        go(1_100);
        assertThat(asked()).isTrue();
        Screen.show(system, Screen.GUARD, Screen.HOME);
        go(10_000);
        assertThat(off()).isTrue();
    }

    @Test public void theWordOfTheNextStartIsToldUntilSomebodyCouldReadIt() throws Exception {
        HeatQuestions.lastBoot(system, "HOT", true);
        appStarts();
        go(2_000);
        assertThat(asked()).isTrue();
        go(7_000);                                                 // Android has not opened it
        assertWithMessage("asked again").that(asked()).isTrue();
        assertThat(opened()).containsAtLeast("heat_was_off", "heat_was_off_text").inOrder();
        Screen.show(system, "org.lumen.tvinput", Screen.HOME);
        window.windowFocusChanged(false);
        go(1_000);
        assertThat(onScreen()).isEmpty();
        assertThat(HeatQuestions.untold(system)).isTrue();
        closed();
        go(5_000);
        assertThat(asked()).isTrue();
        assertThat(opened()).contains("heat_was_off_text");
        go(5_500);
        assertThat(HeatQuestions.untold(system)).isFalse();
    }
}
