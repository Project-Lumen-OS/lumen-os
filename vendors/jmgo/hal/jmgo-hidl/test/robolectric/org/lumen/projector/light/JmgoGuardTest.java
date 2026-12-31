// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.light;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManagerGlobal;

import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.jmgo.heat.DlpHeat;
import org.lumen.jmgo.heat.DmdHeat;
import org.lumen.jmgo.heat.GuardTable;
import org.lumen.jmgo.heat.HeatGuard;
import org.lumen.jmgo.heat.HeatTable;
import org.lumen.jmgo.light.DlpBrightness;
import org.lumen.jmgo.light.LightTable;
import org.lumen.jmgo.power.FakeShark;
import org.lumen.menu.Model;
import org.lumen.projector.R;
import org.lumen.projector.SafeHandler;
import org.lumen.projector.power.JmgoSleep;
import org.lumen.projector.power.PowerActions;
import org.lumen.projector.ui.NewProcess;
import org.lumen.projector.ui.Notify;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.projector.ui.TextRow;
import org.lumen.testkit.AndroidCalls;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

/** The guard over the heat in the app, with the tables that the finished app of the model has: when it looks, what it says, and what waits for it. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class, AndroidCalls.Power.class})
public final class JmgoGuardTest {
    private static final String START = "R460G450B440C0", EIGHT = "R820G810B780C0";
    /** The fourth laser at 58.5 degrees, at 58.2, and at 28. */
    private static final int HOT = 245, WARM = 247, COOL = 480;

    private final Application app = RuntimeEnvironment.getApplication();
    private final FakeShark hal = new FakeShark();
    private final List<String> dark = new ArrayList<>();
    private DlpBrightness light;

    private static String table(String name) throws Exception { return Files.readString(Model.of("kd21cn").asset("lumen_jmgo/" + name)); }

    private JmgoGuard guard(String boot) throws Exception { return guard(boot, Runnable::run); }

    private JmgoGuard guard(String boot, Executor thread) throws Exception {
        light = new DlpBrightness(hal, LightTable.parse(table("light.tsv")), new FirstLight(app, boot), ms -> { }, hal.log::add);
        DlpHeat heat = new DlpHeat(hal, HeatTable.parse(table("heat.tsv")));
        DmdHeat dmd = new DmdHeat(hal, heat, table("dmd.tsv"));
        GuardTable numbers = GuardTable.parse(table("heat_guard.tsv"));
        return new JmgoGuard(app, light, new LightWish(app, boot), thread, then -> {
            dark.add("dark");
            then.run();
        }, host -> new HeatGuard(hal, heat, dmd, numbers, light, host, hal.log::add));
    }

    @Before public void aCoolProjector() {
        NamedResources.use(R.class);
        NewProcess.start();
        noPowerAction();
        for (int channel : new int[] {0, 2, 3, 4, 5}) hal.volts.put(channel, COOL);
        hal.currents = START;
        after(200_000);                                            // past the first three minutes
    }

    @After public void theNextTestHasNoWindow() {
        OverlayHost.get(app).onScreenOff();
        after(1_000);
        noPowerAction();
    }

    /** One that a test before began never ends, for nothing turns off here. */
    private static void noPowerAction() {
        for (String of : new String[] {"sBusy", "sHaltInFlight"}) ReflectionHelpers.setStaticField(PowerActions.class, of, false);
    }

    /** The test asks for the end and not for Android's part in it: another action is under way. */
    private static void nothingTurnsOff() { ReflectionHelpers.setStaticField(PowerActions.class, "sBusy", true); }

    private static void after(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    /** How often it has looked since the last question. */
    private int looks() {
        int reads = (int) hal.calls.stream().filter(c -> c.endsWith("saradc 5")).count();
        hal.calls.clear();
        return reads / 5;
    }

    /** Every text in a window of the app. */
    private static List<String> onScreen() {
        List<String> out = new ArrayList<>();
        for (View v : WindowManagerGlobal.getInstance().getWindowViews()) texts(v, out);
        return out;
    }

    private static void texts(View v, List<String> out) {
        if (v instanceof TextRow) out.add(String.valueOf(((TextRow) v).getText()));
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) texts(((ViewGroup) v).getChildAt(i), out);
    }

    @Test public void itLooksWhileTheDisplayIsOn() throws Exception {
        JmgoGuard guard = guard("boot 1");
        guard.start();
        assertThat(looks()).isEqualTo(1);
        assertThat(light.read().top).isEqualTo(10);
        guard.start();
        assertThat(looks()).isEqualTo(0);
        after(30_000);
        assertThat(looks()).isEqualTo(3);
        guard.stop();
        assertThat(light.read().top).isEqualTo(3);
        after(60_000);
        assertThat(looks()).isEqualTo(0);
        guard.start();
        after(10_000);
        assertThat(looks()).isEqualTo(2);
    }

    /** A call of Android that does not come back holds the main thread, and Android does not notice it in an app without an activity. */
    @Test public void aMainThreadThatHangsStopsNoLook() throws Exception {
        nothingTurnsOff();
        HandlerThread worker = new HandlerThread("light engine");
        worker.start();
        JmgoGuard guard = guard("boot 1", new Handler(worker.getLooper())::post);
        guard.start();
        shadowOf(worker.getLooper()).idleFor(Duration.ofMillis(20_500));
        assertThat(looks()).isEqualTo(3);
        light.set(10);
        hal.volts.put(5, HOT);
        shadowOf(worker.getLooper()).idleFor(Duration.ofMillis(10_000));
        assertThat(hal.duty).isEqualTo(new int[] {95, 100});
        assertThat(light.level()).isEqualTo(7);
        shadowOf(worker.getLooper()).idleFor(Duration.ofMillis(30_000));
        assertThat(dark).contains("dark");
        guard.stop();
        shadowOf(worker.getLooper()).idle();
        worker.quit();
    }

    @Test public void theLevelOfTheUserComesBackBehindTheFirstGoodLook() throws Exception {
        new LightWish(app, "boot 1").chosen(8);
        hal.volts.remove(5);
        JmgoGuard guard = guard("boot 2");
        guard.start();
        after(20_000);
        assertThat(hal.currents).isEqualTo(START);
        hal.volts.put(5, COOL);
        after(5_000);
        assertThat(hal.currents).isEqualTo(EIGHT);
        // once: what happens to the light later in this boot is no matter of the start
        light.set(2);
        guard.stop();
        guard.start();
        after(20_000);
        assertThat(light.level()).isEqualTo(2);
    }

    /** The pin of the iris is there when the start is complete, some looks after the first one. */
    @Test public void theLevelOfTheUserWaitsForTheIris() throws Exception {
        new LightWish(app, "boot 1").chosen(8);
        hal.pin = "";
        guard("boot 2").start();
        after(20_000);
        assertThat(hal.currents).isEqualTo(START);
        hal.pin = "1";
        after(10_000);
        assertThat(hal.currents).isEqualTo(EIGHT);
    }

    /** Less light needs neither a good look nor the iris. */
    @Test public void aLevelBelowTheStartWaitsForNothing() throws Exception {
        new LightWish(app, "boot 1").chosen(2);
        hal.volts.remove(5);
        hal.pin = "";
        guard("boot 2").start();
        assertThat(light.level()).isEqualTo(2);
        assertThat(new LightWish(app, "boot 2").due()).isEqualTo(0);
    }

    @Test public void aLevelThatTheVendorDidNotTakeIsTriedAgain() throws Exception {
        new LightWish(app, "boot 1").chosen(8);
        hal.textWrites = 0;
        guard("boot 2").start();
        after(10_000);
        assertThat(hal.currents).isEqualTo(START);
        hal.textWrites = Integer.MAX_VALUE;
        after(10_000);
        assertThat(hal.currents).isEqualTo(EIGHT);
        assertThat(new LightWish(app, "boot 2").due()).isEqualTo(0);
    }

    /** What the heat takes at the start is not all that the user gets for the rest of the day. */
    @Test public void aHotStartKeepsTheLevelOfTheUserForLater() throws Exception {
        new LightWish(app, "boot 1").chosen(8);
        hal.volts.put(5, WARM);
        guard("boot 2").start();
        after(10_000);
        assertThat(light.level()).isEqualTo(1);
        hal.volts.put(5, COOL);
        after(10_000);
        assertThat(hal.currents).isEqualTo(EIGHT);
    }

    /** Nothing opens it while Lumen runs, so level 5 is all that will come. */
    @Test public void aClosedIrisLeavesTheUserItsHighestLevel() throws Exception {
        new LightWish(app, "boot 1").chosen(8);
        hal.pin = "0";
        guard("boot 2").start();
        assertThat(light.level()).isEqualTo(5);
        assertThat(new LightWish(app, "boot 2").due()).isEqualTo(0);
        assertThat(new LightWish(app, "boot 3").due()).isEqualTo(8);
    }

    @Test public void whoWaitsIsCalledBehindEachStart() throws Exception {
        JmgoGuard guard = guard("boot 1");
        List<Integer> tops = new ArrayList<>();
        guard.whenOpen(() -> tops.add(light.read().top));
        guard.start();
        after(30_000);
        assertThat(tops).containsExactly(10);
        guard.stop();
        guard.start();
        assertThat(tops).containsExactly(10, 10);
    }

    @Test public void eachLimitHasItsWords() throws Exception {
        JmgoGuard guard = guard("boot 1");
        assertThat(guard.why(3)).isEqualTo("heat_limit_unread");
        hal.pin = "0";
        guard.start();
        assertThat(guard.why(5)).isEqualTo("heat_limit_iris");
        hal.pin = "1";
        after(10_000);
        assertThat(guard.why(10)).isNull();
        hal.refusesArrays = true;
        guard.stop();
        guard.start();
        assertThat(guard.why(3)).isEqualTo("heat_limit_fans");
        hal.refusesArrays = false;
        after(5_000);
        hal.volts.put(5, HOT);
        after(10_000);
        assertThat(guard.why(1)).isEqualTo("heat_limit_hot");
        assertThat(light.level()).isEqualTo(1);
    }

    @Test public void theWarningCountsAndGoesWithTheHeat() throws Exception {
        guard("boot 1").start();
        hal.volts.put(5, HOT);
        after(10_000);
        assertThat(onScreen()).doesNotContain("heat_off");
        after(10_500);
        assertThat(onScreen()).containsAtLeast("heat_off", "heat_off_text").inOrder();
        hal.volts.put(5, COOL);
        after(6_000);
        assertThat(onScreen()).doesNotContain("heat_off");
        after(30_000);
        assertThat(dark).isEmpty();
    }

    /** Each fault by its name, so that nobody looks for the wrong one. */
    @Test public void theWarningNamesItsFault() throws Exception {
        JmgoGuard guard = guard("boot 1");
        String[] titles = {"heat_off", "heat_fan", "heat_unread"};
        HeatGuard.Fault[] faults = {HeatGuard.Fault.HOT, HeatGuard.Fault.FAN, HeatGuard.Fault.UNREAD};
        for (int i = 0; i < faults.length; i++) {
            guard.warn(faults[i], 12);
            after(500);
            assertThat(onScreen()).containsAtLeast(titles[i], i == 0 ? "heat_off_text" : "heat_fan_text").inOrder();
            guard.calm();
            after(1_000);
        }
    }

    @Test public void theNoteNamesItsReason() throws Exception {
        JmgoGuard guard = guard("boot 1");
        String[] texts = {"heat_lowered_hot", "heat_lowered_unread", "heat_lowered_fans"};
        HeatGuard.Limit[] reasons = {HeatGuard.Limit.HOT, HeatGuard.Limit.UNREAD, HeatGuard.Limit.FANS};
        Notify.setHeld(true);                                      // the card draws its words, so no view has them
        for (int i = 0; i < reasons.length; i++) {
            guard.lowered(reasons[i]);
            after(100);
            assertThat(String.valueOf((CharSequence) ReflectionHelpers.getStaticField(Notify.class, "sHeldTitle"))).isEqualTo("heat_lowered");
            assertThat(String.valueOf((CharSequence) ReflectionHelpers.getStaticField(Notify.class, "sHeldDesc"))).isEqualTo(texts[i]);
        }
        ReflectionHelpers.setStaticField(Notify.class, "sHeldTitle", null);
        Notify.setHeld(false);
    }

    @Test public void theLightGoesOffBeforeTheProjector() throws Exception {
        PowerActions.install(app, new JmgoSleep());
        AndroidCalls.reset();
        guard("boot 1").start();
        hal.volts.put(5, HOT);
        after(20_500);
        assertThat(dark).isEmpty();
        after(12_000);
        assertThat(dark).containsExactly("dark");
        SafeHandler halt = ReflectionHelpers.getStaticField(PowerActions.class, "sWorker");
        shadowOf(halt.getLooper()).idle();
        List<String> asked = AndroidCalls.calls();
        assertThat(asked).hasSize(1);
        assertThat(asked.get(0)).endsWith("shutdown userrequested");
    }

    @Test public void theNextStartSaysThatItWasTooHot() throws Exception {
        JmgoGuard guard = guard("boot 1");
        guard.bootCompleted();
        after(500);
        assertThat(onScreen()).doesNotContain("heat_was_off");
        app.createDeviceProtectedStorageContext().getSharedPreferences("jmgo_heat", 0).edit().putString("turned_off", "the boot before").commit();
        guard.bootCompleted();
        after(500);
        assertThat(onScreen()).containsAtLeast("heat_was_off", "heat_was_off_text").inOrder();
        OverlayHost.get(app).dismissAll(false);
        after(1_000);
        guard.bootCompleted();
        after(500);
        assertThat(onScreen()).doesNotContain("heat_was_off");
    }

    /** It was not hot: nobody knew whether it was. A fan has told it before the end, as in the stock. */
    @Test public void theNextStartSaysWhatItWas() throws Exception {
        nothingTurnsOff();
        SharedPreferences prefs = app.createDeviceProtectedStorageContext().getSharedPreferences("jmgo_heat", 0);
        JmgoGuard guard = guard("boot 1");
        for (HeatGuard.Fault why : HeatGuard.Fault.values()) {
            guard.turnOff(why);
            assertThat(prefs.contains("turned_off")).isEqualTo(why != HeatGuard.Fault.FAN);
            if (why == HeatGuard.Fault.FAN) continue;
            prefs.edit().putString("turned_off", "the boot before").commit();
            guard.bootCompleted();
            after(500);
            assertThat(onScreen()).containsAtLeast("heat_was_off", why == HeatGuard.Fault.HOT ? "heat_was_off_text" : "heat_was_off_unread").inOrder();
            OverlayHost.get(app).dismissAll(false);
            after(1_000);
        }
    }
}
