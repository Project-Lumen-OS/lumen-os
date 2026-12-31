// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;

import android.content.Context;
import android.content.Intent;
import android.view.KeyEvent;

import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.lumen.hdmi.InputWindow;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.power.HeatEvents;
import org.lumen.projector.source.GmpfTvEvents;
import org.lumen.projector.ui.DialogPanel;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.testkit.AppProcess;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowProcess;
import org.robolectric.util.ReflectionHelpers;

/**
 * The HAL session of the Z9X and the RS 20 line, recorded: what IGmpf is asked, in which order and when, from the start of
 * the process to a vendor that died. The order is proven on the firmware of these projectors. A line that changes here
 * changes what a projector does at power-on.
 */
@Config(shadows = {FakeHwBinder.class, FakeHwParcel.class})
public final class HidlSessionTest extends GmpfSession {
    private static final int PID = 4321;
    /** What the numbers of the calls are compared with before the first one. */
    private static final Object LIBRARY = ReflectionHelpers.getStaticField(GmpfClient.class, "LIBRARY");
    private static final Class<?> FOUND = LIBRARY.getClass().getDeclaredClasses()[0];

    @Before public void process() { ShadowProcess.setPid(PID); }

    @Override protected void boot() {
        prop("sys.boot_completed", "1");
        prop("vendor.xgimi.ledOn", "true");
        prop("init.svc.bootanim", "stopped");
        startProcess();
        assertThat(hal.isHandshakeDone()).isTrue();
        Vendor.calls();
    }

    @Override protected void report(int type, String value) { FakeHwBinder.event(type, value); }

    @Test public void aColdBootWaitsForTheLampAndForTheAnimation() {
        startProcess();
        run(1_900);
        prop("sys.boot_completed", "1");
        run(2_000);
        assertThat(Vendor.CALLS).isEmpty();
        prop("vendor.xgimi.ledOn", "true");
        run(3_100);
        assertThat(hal.isHandshakeDone()).isFalse();
        prop("init.svc.bootanim", "stopped");
        run(1_000);
        assertThat(Vendor.calls()).containsExactly("4000 298(pid, callback)", "4000 306(pid, callback)", "4000 391(1)", "4000 237(0)",
                "7100 395(2)", "7100 237(1)", "7100 307(17)").inOrder();
        assertThat(hal.isHandshakeDone()).isTrue();
        run(60_000);
        assertThat(Vendor.CALLS).isEmpty();
    }

    @Test public void aLampThatNeverReportsHoldsTheBootForHalfAMinute() {
        prop("sys.boot_completed", "1");
        prop("init.svc.bootanim", "stopped");
        startProcess();
        run(31_000);
        assertThat(Vendor.calls()).containsExactly("30000 298(pid, callback)", "30000 306(pid, callback)", "30000 391(1)", "30000 237(0)",
                "30000 395(2)", "30000 237(1)", "30000 307(17)").inOrder();
    }

    @Test public void aProcessThatStartsAgainWithinTheBootConnectsAtOnceAndRepeatsNoOneShotCall() {
        boot();
        prop("vendor.xgimi.ledOn", "");
        startProcess();
        assertThat(Vendor.calls()).containsExactly("0 298(pid, callback)", "0 306(pid, callback)", "0 391(1)", "0 395(2)").inOrder();
        assertThat(hal.isHandshakeDone()).isTrue();
    }

    @Test public void aLateVendorIsAskedForLessAndLessOften() {
        prop("sys.boot_completed", "1");
        prop("vendor.xgimi.ledOn", "true");
        prop("init.svc.bootanim", "stopped");
        Vendor.up = false;
        startProcess();
        run(4_000);
        Vendor.up = true;
        run(3_400);
        assertThat(Vendor.CALLS).isEmpty();
        run(100);
        assertThat(Vendor.calls().get(0)).isEqualTo("7500 298(pid, callback)");
    }

    /** Two of the three firmwares of the Z9X have a library that nobody has read, and they are supported. */
    @Test public void aVendorWhoseLibraryNobodyHasReadIsServed() {
        ReflectionHelpers.setField(LIBRARY, "found", ReflectionHelpers.getStaticField(FOUND, "UNKNOWN"));
        try {
            boot();
            assertThat(hal.client().refused()).isFalse();
            assertThat(diagnostics()).contains("UNKNOWN");
        } finally {
            ReflectionHelpers.setField(LIBRARY, "found", null);
        }
    }

    /** Its library has another method behind a number: the same call would move something else there. The user reads why, once in a boot and again at a press. */
    @Test public void aVendorWithAnotherTableOfCallsHearsNothing() {
        ReflectionHelpers.setField(LIBRARY, "found", ReflectionHelpers.getStaticField(FOUND, "OTHER"));
        try {
            prop("sys.boot_completed", "1");
            prop("vendor.xgimi.ledOn", "true");
            prop("init.svc.bootanim", "stopped");
            Vendor.second = true;
            startProcess();
            run(60_000);
            assertThat(hal.client().refused()).isTrue();
            assertThat(diagnostics()).contains("refused");
            assertThat(hal.client2().isConnected()).isFalse();
            hal.onBootCompleted();
            settle();
            assertThat(OverlayHost.get(app).current()).isInstanceOf(DialogPanel.class);
            OverlayHost.get(app).dismissAll(false);
            assertThat(hal.focus().requestAutofocus()).isEqualTo(HalController.REQ_NOT_READY);
            settle();
            assertThat(Vendor.CALLS).isEmpty();
        } finally {
            ReflectionHelpers.setField(LIBRARY, "found", null);
            OverlayHost.get(app).dismissAll(false);
        }
    }

    @Test public void aMoveThatADeadProcessLeftRunningIsStoppedFirst() {
        app.getSharedPreferences("hal_state", Context.MODE_PRIVATE).edit().putBoolean("manual_moving", true).commit();
        prop("sys.boot_completed", "1");
        prop("vendor.xgimi.ledOn", "true");
        startProcess();
        assertThat(order()).containsExactly("300(2)", "298(pid, callback)", "306(pid, callback)", "391(1)", "237(0)").inOrder();
    }

    @Test public void aCallThatGotLostIsSentAgainAfterASecond() {
        prop("sys.boot_completed", "1");
        prop("vendor.xgimi.ledOn", "true");
        prop("init.svc.bootanim", "stopped");
        Vendor.lose("391(1)", 1);
        Vendor.lose("237(0)", 2);
        startProcess();
        run(5_000);
        assertThat(Vendor.calls()).containsExactly("0 298(pid, callback)", "0 306(pid, callback)", "0 391(1) lost", "1000 391(1)",
                "1000 237(0) lost", "2000 237(0) lost", "2000 395(2)", "2000 237(1)", "2000 307(17)").inOrder();
    }

    /** Without them no part of the app would hear of a signal, a picture mode or the sound until the next connection. */
    @Test public void theEventsOfTheVendorAreAskedForUntilItTakesTheCallback() {
        GmpfTvEvents.install();
        Vendor.lose("702(pid, callback)", 2);
        boot();
        run(10_000);
        assertThat(order().stream().filter(c -> c.startsWith("702")).toList()).containsExactly("702(pid, callback) lost", "702(pid, callback)");
        run(60_000);
        assertThat(order()).isEmpty();
    }

    @Test public void aOneShotCallWithABadAnswerIsNotSentAgain() {
        prop("sys.boot_completed", "1");
        prop("vendor.xgimi.ledOn", "true");
        prop("init.svc.bootanim", "stopped");
        Vendor.refuse("298(pid, callback)");
        Vendor.refuse("391(1)");
        Vendor.refuse("237(0)");
        Vendor.refuse("307(17)");
        startProcess();
        run(5_000);
        assertThat(Vendor.calls()).containsExactly("0 298(pid, callback) refused", "0 391(1) refused", "1000 306(pid, callback)", "1000 391(1)",
                "1000 237(0) refused", "1000 395(2)", "1000 237(1)", "1000 307(17) refused").inOrder();
    }

    @Test public void aVendorThatLostItsStateGetsItAgainButNotTheLastCall() {
        boot();
        Vendor.began();
        Vendor.die(true);
        settle();
        assertThat(hal.isConnected()).isFalse();
        run(1_000);
        assertThat(Vendor.calls()).containsExactly("500 298(pid, callback)", "500 306(pid, callback)", "500 394()", "500 390()", "500 391(1)",
                "500 395(2)", "500 237(0)", "500 237(1)").inOrder();
        assertThat(hal.isConnected()).isTrue();
        assertThat(hal.isHandshakeDone()).isTrue();
    }

    @Test public void aVendorThatKeptItsStateGetsNothingAgain() {
        boot();
        Vendor.die(false);
        settle();
        run(1_000);
        assertThat(order()).containsExactly("298(pid, callback)", "306(pid, callback)", "394()", "390()").inOrder();
    }

    @Test public void aVendorThatKeepsLosingItsStateGetsItThreeTimes() {
        boot();
        for (int i = 0; i < 4; i++) {
            Vendor.calls();
            Vendor.die(true);
            settle();
            run(1_000);
        }
        assertThat(order()).containsExactly("298(pid, callback)", "306(pid, callback)", "394()", "390()").inOrder();
    }

    @Test public void aVendorThatDiesDuringTheAnimationGetsTheRestAfterwards() {
        prop("sys.boot_completed", "1");
        prop("vendor.xgimi.ledOn", "true");
        startProcess();
        run(1_000);
        Vendor.calls();
        Vendor.die(true);
        settle();
        run(1_000);
        prop("init.svc.bootanim", "stopped");
        run(1_000);
        assertThat(Vendor.calls()).containsExactly("1500 298(pid, callback)", "1500 306(pid, callback)", "1500 394()", "1500 390()", "1500 391(1)",
                "2100 395(2)", "2100 237(1)", "2100 307(17)").inOrder();
    }

    /** The input window of the app, which the stock rules ask whether HDMI is on it. It never switches here. */
    private static final InputWindow.Host WINDOW = new InputWindow.Host() {
        @Override public int sourceOf(int port) { return port; }

        @Override public void run(InputWindow.Job job, long ms) { }

        @Override public void onConnect(Runnable r) { }

        @Override public int[] shown() { return null; }

        @Override public boolean standby() { return false; }

        @Override public void log(String line, boolean problem) { }
    };

    @After public void noWindow() { ReflectionHelpers.setField(InputWindow.get(), "host", null); }

    @Test public void theKeystoneOfTheUserAsksTheStatesAndTheStockRulesFirst() {
        InputWindow.get().install(WINDOW);
        boot();
        TestWindow.open();
        assertThat(hal.focus().requestKeystone(false)).isEqualTo(HalController.REQ_OK);
        settle();
        List<String> asked = order();
        assertThat(asked).containsExactly("390()", "394()", "647()", "192()", "193()").inOrder();   // 192 = 0: a 3D picture
        Vendor.ANSWERS.put("192", 1);
        hal.focus().requestKeystone(false);
        settle();
        asked.add("326()");
        assertThat(order()).isEqualTo(asked);
    }

    @Test public void fitToTheScreenNeedsItsSwitch() {
        boot();
        hal.focus().requestKeystone(true);
        settle();
        assertThat(order()).containsExactly("390()", "394()", "289()").inOrder();
        Vendor.ANSWERS.put("289", 1);
        hal.focus().requestKeystone(true);
        settle();
        assertThat(order()).containsExactly("390()", "394()", "289()", "272(11)").inOrder();
        hal.focus().requestCurtainAlign();
        settle();
        assertThat(order()).containsExactly("272(12)");
    }

    @Test public void aSwitchIsSetAndThenAllAreRead() {
        boot();
        Vendor.ANSWERS.put("586", 1);
        assertThat(toggles()).isEqualTo("{POWER_ON_AF=false, POWER_ON_AK=false, MOVE_AF=false, MOVE_AK=true, CURTAIN_FIT=false, OBSTACLE=false,"
                + " POWER_ON_MUSIC=false}");
        assertThat(order()).containsExactly("303()", "553()", "588()", "586()", "289()", "291()", "420()").inOrder();
        hal.setToggle(HalToggle.CURTAIN_FIT, true, m -> { });
        hal.setToggle(HalToggle.MOVE_AK, false, m -> { });
        settle();
        assertThat(order()).containsExactly("290(1)", "292(1)", "303()", "553()", "588()", "586()", "289()", "291()", "420()",
                "585(0)", "303()", "553()", "588()", "586()", "289()", "291()", "420()").inOrder();
    }

    @Test public void theDiagnosticsNameTheVendorsServices() {
        boot();
        prop("ro.lumen.version", "1.0");
        prop("init.svc.gmpf_main", "running");
        prop("init.svc.gmpfHw", "running");
        assertThat(diagnostics()).isEqualTo("ro.lumen.version: 1.0\nvendor.xgimi.ledOn: true\ngmpf_main: running\ngmpfHw: running\n"
                + "HAL: connected\nTable of calls: /vendor/lib64/xgimi.hardware.gmpf@1.0.so: UNREAD\nIGmpf2: not connected (lazy)\nHandshake: done\nsystemUIState / bootAnimState: 1 / 2\n"
                + "Heat callback: " + HeatEvents.describe() + "\nFocus motor: idle\nRecent focus events: none");
    }

    /** The report comes about a millisecond after nearly every key of a remote with weak batteries, and moves nothing. */
    @Test public void theBatteryReportOfARemoteStopsNoLens() {
        boot();
        hal.motor().start(1);
        AppProcess.settle();
        assertThat(Vendor.calls()).isNotEmpty();
        key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TV_DATA_SERVICE);
        key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_TV_DATA_SERVICE);
        assertThat(Vendor.CALLS).isEmpty();
        assertThat(hal.motor().isMoving()).isTrue();
        key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_1);                  // any real key does
        assertThat(hal.motor().isMoving()).isFalse();
    }

    private void key(int action, int code) {
        new KeyReceiver().onReceive(app, new Intent(Intent.ACTION_GLOBAL_BUTTON).putExtra(Intent.EXTRA_KEY_EVENT, new KeyEvent(action, code)));
        AppProcess.settle();
    }
}
