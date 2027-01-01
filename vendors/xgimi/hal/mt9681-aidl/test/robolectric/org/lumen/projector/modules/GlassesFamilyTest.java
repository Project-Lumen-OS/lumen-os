// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.modules;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.content.Intent;
import android.os.PowerManager;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import org.junit.Before;
import org.junit.Test;
import org.lumen.core.CoreCalls;
import org.lumen.core.CoreEvents;
import org.lumen.core.GlassesCap;
import org.lumen.moduleapi.CorePort;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.projector.Mt9681Evening;
import org.lumen.projector.model.ModelMenu;
import org.lumen.rf3d.Glasses;
import org.lumen.testkit.AppProcess;
import org.robolectric.util.ReflectionHelpers;

/**
 * What the engine of the Bluetooth 3D glasses hears when a module of the Store asks Lumen Core, when the picture goes, and on which projectors there is an engine at all. The faults: a program in the
 * chip of a model that nobody has looked at, a broadcast that goes on without a picture, and a Core that starts without a look at what the one before it has left.
 */
public final class GlassesFamilyTest extends Mt9681Evening {
    private static final CoreCalls.Caller MODULE = new CoreCalls.Caller(true, false, "glasses", 10060, "org.lumen.module.rfglasses");
    private static final int SHIFT = -5500;

    /** It does at once what is wanted. */
    private static final class Engine implements Glasses {
        final List<Object> heard = new ArrayList<>();
        final Consumer<Look> core;
        Look look = Look.OFF;

        Engine(Consumer<Look> core) {
            this.core = core;
            core.accept(new Look(State.STARTING, null));                              // before Core has anybody who listens
        }

        @Override public void want(Wish wish) {
            heard.add(wish);
            says(new Look(!wish.place() ? State.OFF : wish.broadcast() ? State.ON : State.READY, null));
        }

        void says(Look now) {
            look = now;
            core.accept(now);
        }

        @Override public Look look() { return look; }

        @Override public void repair() { heard.add("repair"); }

        @Override public void quiet(long ms) { heard.add("quiet " + ms); }

        List<Object> news() {
            List<Object> out = List.copyOf(heard);
            heard.clear();
            return out;
        }
    }

    private Engine engine;

    @Before public void aProjectorWithoutThem() { caps().remove(CoreProtocol.CAP_GLASSES); }

    private static Class<?> core() {
        try {
            return Class.forName("org.lumen.core.android.CoreHolder");
        } catch (ClassNotFoundException e) {
            throw new AssertionError(e);
        }
    }

    private static Map<String, CoreCalls.Capability> caps() { return ReflectionHelpers.getStaticField(core(), "CAPABILITIES"); }

    private static CoreEvents events() { return ReflectionHelpers.getStaticField(core(), "EVENTS"); }

    private void appStarts() {
        GlassesFamily.install(app, SHIFT, heard -> engine = new Engine(heard));
        AppProcess.settle();
    }

    private static Map<String, Object> ask(String verb, Map<String, Object> args) {
        try {
            return caps().get(CoreProtocol.CAP_GLASSES).call(verb, args, MODULE);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static Map<String, Object> set(String value, Object... more) { return ask("set", CorePort.args(CoreProtocol.KEY_VALUE, value, more)); }

    private static Glasses.Wish wish(boolean broadcast) { return new Glasses.Wish(true, broadcast, SHIFT, false, 1200); }

    private void android(String action) {
        app.sendBroadcast(new Intent(action));
        AppProcess.settle();
    }

    private void screen(boolean on) { shadowOf(app.getSystemService(PowerManager.class)).turnScreenOn(on); }

    /** The whole way, with the engine of the app: a model without a calibration has no glasses in its Core, and nothing looks at its chip. */
    @Test public void onlyOnTheModelThatWasCalibrated() {
        for (String model : MODELS) {
            on(model);
            caps().remove(CoreProtocol.CAP_GLASSES);
            GlassesFamily.install(app);
            AppProcess.settle();
            boolean has = model.equals("g0171");
            assertWithMessage(model).that(ModelMenu.glassesShift(code(model))).isEqualTo(has ? SHIFT : null);
            assertWithMessage(model).that(caps().containsKey(CoreProtocol.CAP_GLASSES)).isEqualTo(has);
            if (has) assertWithMessage("nobody has asked yet").that(ask("info", Map.of())).containsEntry(CoreProtocol.KEY_STATE, "off");
        }
        assertThat(MODELS).containsAtLeast("g0171", "g0155", "g0169", "g0111");
    }

    /** The module moves the calibration of the model, and never names a shift itself. */
    @Test public void theFineTimingCountsFromTheCalibration() {
        appStarts();
        assertWithMessage("first of all what an earlier Core has left").that(engine.news()).containsExactly("repair");
        set("ready");
        set("on", CoreProtocol.KEY_TRIM_US, 500, CoreProtocol.KEY_SWAP_EYES, true, CoreProtocol.KEY_GUARD_US, 2000);
        set("on", CoreProtocol.KEY_TRIM_US, -2000);
        ask("back", Map.of());
        assertThat(engine.news()).containsExactly(wish(false), new Glasses.Wish(true, true, -5000, true, 2000), new Glasses.Wish(true, true, -7500, true, 2000), Glasses.Wish.NOTHING).inOrder();
    }

    @Test public void everyStateAndEveryFaultHasItsWord() {
        Map<Glasses.State, String> states = new EnumMap<>(Map.of(Glasses.State.OFF, "off", Glasses.State.STARTING, "starting", Glasses.State.READY, "ready", Glasses.State.ON, "on",
                Glasses.State.OTHER_FIRMWARE, "other_firmware"));
        for (Glasses.State s : Glasses.State.values()) {
            if (s != Glasses.State.FAILED) assertThat(GlassesFamily.said(new Glasses.Look(s, null))).isEqualTo(new GlassesCap.Look(states.get(s), null));
        }
        Map<Glasses.Fault, String> faults = new EnumMap<>(Map.of(Glasses.Fault.NO_CHIP, "no_chip", Glasses.Fault.RESTART, "restart", Glasses.Fault.CHIP, "chip", Glasses.Fault.SERVICE, "service",
                Glasses.Fault.BLUETOOTH, "bluetooth"));
        for (Glasses.Fault f : Glasses.Fault.values()) {
            assertThat(GlassesFamily.said(new Glasses.Look(Glasses.State.FAILED, f))).isEqualTo(new GlassesCap.Look("failed", faults.get(f)));
        }
    }

    @Test public void eachStateOfTheEngineIsAnEventForModules() {
        appStarts();
        long before = events().seq();
        engine.says(new Glasses.Look(Glasses.State.STARTING, null));
        engine.says(new Glasses.Look(Glasses.State.FAILED, Glasses.Fault.NO_CHIP));
        Map<String, Object> news = events().call("poll", Map.of(CoreProtocol.KEY_SINCE, before), MODULE);
        assertThat((String[]) news.get(CoreProtocol.KEY_NAMES)).asList().containsExactly("glasses", "glasses");
        assertThat((String[]) news.get(CoreProtocol.KEY_VALUES)).asList().containsExactly("starting", "failed").inOrder();
        assertThat(ask("info", Map.of())).containsAtLeast(CoreProtocol.KEY_STATE, "failed", CoreProtocol.KEY_REASON, "no_chip");
    }

    @Test public void inTheDarkNothingIsSentAndThePlaceStays() {
        appStarts();
        set("on");
        engine.news();
        screen(false);
        android(Intent.ACTION_SCREEN_OFF);
        assertThat(engine.news()).containsExactly(wish(false));
        assertThat(set("on")).containsEntry(CoreProtocol.KEY_REASON, "not_now");
        caps().get(CoreProtocol.CAP_GLASSES).clientGone(MODULE);
        AppProcess.run(600_000, 20_000);
        assertThat(engine.news()).isEmpty();
        screen(true);
        set("on");
        AppProcess.run(600_000, 20_000);
        assertThat(engine.news()).containsExactly(wish(true));
    }

    /** ... and a module that is gone while the projector is awake gives it back on the thread of the glasses, five seconds later. */
    @Test public void thePlaceGoesBackBehindTheModule() {
        appStarts();
        set("on");
        engine.news();
        caps().get(CoreProtocol.CAP_GLASSES).clientGone(MODULE);
        AppProcess.run(4_500, 500);
        assertThat(engine.news()).containsExactly(wish(false));
        AppProcess.run(1_000, 500);
        assertThat(engine.news()).containsExactly(Glasses.Wish.NOTHING);
    }

    /** The chip is silent before the vendor switches the USB hub off. The restart gives the place back. */
    @Test public void onTheWayDownTheChipFallsSilent() {
        appStarts();
        set("on");
        engine.news();
        android(Intent.ACTION_SHUTDOWN);
        assertThat(engine.news()).containsExactly(wish(false), "quiet 1500").inOrder();
        assertThat(set("on")).containsEntry(CoreProtocol.KEY_REASON, "not_now");
        caps().get(CoreProtocol.CAP_GLASSES).clientGone(MODULE);
        AppProcess.run(600_000, 20_000);
        assertThat(engine.news()).isEmpty();
    }
}
