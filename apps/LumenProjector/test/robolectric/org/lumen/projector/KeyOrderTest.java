// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;
import android.view.KeyEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.GearPress;
import org.lumen.menu.LampOff;
import org.lumen.projector.ak.AkScreen;
import org.lumen.projector.host.KeyActions;
import org.lumen.projector.host.PartsStart;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemProperties;
import org.robolectric.util.ReflectionHelpers;

/** What a key of the remote does on a projector whose family the test plays, and what may stop it first, in this order. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class})
public final class KeyOrderTest {
    private static final int POWER = KeyEvent.KEYCODE_STB_POWER, NOT_XGIMI = 7;
    /** Every key of the table but the gear, the source and the menu's pages, which leave this class. */
    private static final int[] TABLE = {Keys.VOICE, Keys.AUTOFOCUS, Keys.MANUAL_FOCUS, Keys.FOCUS_STEP_LEFT, Keys.FOCUS_STEP_RIGHT, Keys.SPEAKER,
            KeyEvent.KEYCODE_TV_TERRESTRIAL_ANALOG, KeyEvent.KEYCODE_TV_SATELLITE_CS};

    private static long sNow = 1_000_000;

    private final Application app = RuntimeEnvironment.getApplication();
    private final List<String> did = new ArrayList<>();
    private final GearPress gear = new GearPress();
    private boolean eyeCovers, standby, motorRefused, shortcut;
    private long down;
    private int device = 1;
    private boolean asleep;

    private final LampOff light = new LampOff(new LampOff.Light() {
        @Override public void off(Consumer<Boolean> done) { done.accept(true); }

        @Override public void on() { did.add("light"); }
    }, new LampOff.Marker() {
        @Override public boolean thisBoot() { return false; }

        @Override public boolean earlierBoot() { return false; }

        @Override public void mark(boolean off) {}
    });

    private final KeyActions family = new KeyActions() {
        @Override public void motorStop(Context c) { did.add("stop"); }

        @Override public LampOff lampOff(Context c) { return light; }

        @Override public boolean power(Context c, KeyEvent ev, boolean beganAsleep) {
            boolean power = ev.getKeyCode() == POWER;
            if (power && ev.getAction() == KeyEvent.ACTION_UP) did.add(beganAsleep ? "wake" : "power");
            return power || standby;
        }

        @Override public boolean eyeKey(Context c, KeyEvent ev) {
            if (eyeCovers && ev.getKeyCode() == Keys.GEAR && ev.getAction() == KeyEvent.ACTION_UP) did.add("picture back");
            return eyeCovers;
        }

        @Override public void mic(Context c, KeyEvent ev, boolean beganAsleep, boolean setupDone) {
            did.add("mic " + (ev.getAction() == KeyEvent.ACTION_DOWN ? "down" : "up") + (beganAsleep ? " asleep" : "") + (setupDone ? "" : " in the setup"));
        }

        @Override public void autofocus(Context c) { did.add("autofocus"); }

        @Override public void manualFocus(Context c) { did.add("manual focus"); }

        @Override public boolean motorKey(KeyEvent ev) { return ev.getDeviceId() != NOT_XGIMI; }

        @Override public boolean focusStepRefused(Context c, boolean say) { return motorRefused; }

        @Override public void focusStep(Context c, int way, boolean first) { did.add((way == 1 ? "nearer" : "farther") + (first ? "" : " on")); }

        @Override public boolean isShortcut(KeyEvent ev) { return shortcut; }

        @Override public void shortcut(Context c) { did.add("shortcut"); }

        @Override public void appSlot(Context c, int slot) { did.add("app " + slot); }

        @Override public void speaker(Context c) { did.add("speaker"); }
    };

    @Before public void aProjector() {
        NamedResources.use(R.class);
        setup(1);
    }

    @After public void nothingRuns() {
        keystone(false);
        installing("");
    }

    private void setup(int done) {
        for (String flag : new String[] {"user_setup_complete", "tv_user_setup_complete"}) Settings.Secure.putInt(app.getContentResolver(), flag, done);
    }

    private static void keystone(boolean runs) { ReflectionHelpers.setStaticField(AkScreen.class, "sShown", runs); }

    private static void installing(String state) {
        ShadowSystemProperties.override("ro.gsid.image_running", state.isEmpty() ? "" : "1");
        ShadowSystemProperties.override("sys.lumen.dsu.state", state);
    }

    private void event(int action, int code, int repeat, int flags) {
        if (action == KeyEvent.ACTION_DOWN && repeat == 0) down = sNow += 10_000;
        KeyReceiver.heard(app, family, gear, new KeyEvent(down, down + repeat * 50L, action, code, repeat, 0, device, 0, flags), asleep);
    }

    /** What a short press did; the stop of a motor at every DOWN is left out, but for a step key. */
    private List<String> press(int code) {
        did.clear();
        event(KeyEvent.ACTION_DOWN, code, 0, 0);
        if (!Keys.focusStep(code)) did.remove("stop");
        event(KeyEvent.ACTION_UP, code, 0, 0);
        return new ArrayList<>(did);
    }

    private List<String> started() {
        List<String> out = new ArrayList<>();
        for (Intent i; (i = shadowOf(app).getNextStartedActivity()) != null; ) out.add(i.getAction());
        return out;
    }

    // ------------------------------------------------------------------ the keys
    @Test public void everyKeyDoesItsOwnThing() {
        assertThat(press(Keys.VOICE)).containsExactly("mic down", "mic up").inOrder();
        assertThat(press(Keys.AUTOFOCUS)).containsExactly("autofocus");
        assertThat(press(Keys.MANUAL_FOCUS)).containsExactly("manual focus");
        assertThat(press(Keys.FOCUS_STEP_LEFT)).containsExactly("nearer", "stop").inOrder();
        assertThat(press(Keys.FOCUS_STEP_RIGHT)).containsExactly("farther", "stop").inOrder();
        assertThat(press(KeyEvent.KEYCODE_TV_TERRESTRIAL_ANALOG)).containsExactly("app 1");
        assertThat(press(KeyEvent.KEYCODE_TV_SATELLITE_CS)).containsExactly("app 5");
        assertThat(press(Keys.SPEAKER)).containsExactly("speaker");
        assertThat(press(KeyEvent.KEYCODE_A)).isEmpty();
        shortcut = true;
        assertThat(press(Keys.AMBIENT)).containsExactly("shortcut");
    }

    @Test public void aHeldStepKeyKeepsTheLensMovingAndEveryOtherKeyStopsIt() {
        event(KeyEvent.ACTION_DOWN, Keys.FOCUS_STEP_LEFT, 0, 0);
        event(KeyEvent.ACTION_DOWN, Keys.FOCUS_STEP_LEFT, 1, 0);
        event(KeyEvent.ACTION_DOWN, Keys.SOURCE, 0, 0);
        assertThat(did).containsExactly("nearer", "nearer on", "stop").inOrder();
        did.clear();
        event(KeyEvent.ACTION_UP, Keys.FOCUS_STEP_LEFT, 0, KeyEvent.FLAG_CANCELED);        // the remote went away
        assertThat(did).containsExactly("stop");
    }

    @Test public void theLensMovesOnlyForADeviceThatMayAndWhenItCan() {
        device = NOT_XGIMI;
        assertThat(press(Keys.FOCUS_STEP_LEFT)).containsExactly("stop");
        device = 1;
        motorRefused = true;
        assertThat(press(Keys.FOCUS_STEP_LEFT)).containsExactly("stop");
    }

    @Test public void aCanceledPressIsNone() {
        for (int code : new int[] {Keys.AUTOFOCUS, Keys.SPEAKER, KeyEvent.KEYCODE_TV_SATELLITE, Keys.GEAR, KeyEvent.KEYCODE_TV_NETWORK}) {
            event(KeyEvent.ACTION_DOWN, code, 0, 0);
            did.clear();
            event(KeyEvent.ACTION_UP, code, 0, KeyEvent.FLAG_CANCELED);
            assertWithMessage(KeyEvent.keyCodeToString(code)).that(did).isEmpty();
        }
        assertThat(started()).isEmpty();
    }

    // ------------------------------------------------------------------ the start of the app
    /** Whoever cannot wait presses again and again: one press is left of that, the last one, with all its events. */
    @Test public void theLastKeyWaitsForThePartsOfTheApp() {
        PartsStart.expected();
        assertThat(press(Keys.AUTOFOCUS)).isEmpty();
        event(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TV_SATELLITE_CS, 0, 0);
        event(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_TV_SATELLITE_CS, 0, 0);
        event(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TV_DATA_SERVICE, 0, 0);     // a weak remote reports itself after each key
        event(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_TV_DATA_SERVICE, 0, 0);
        assertThat(did).isEmpty();
        PartsStart.over();
        assertThat(did).containsExactly("stop", "app 5").inOrder();
        assertThat(press(Keys.AUTOFOCUS)).containsExactly("autofocus");
    }

    /** The parts come up while the key is still down. */
    @Test public void aKeyHeldOverTheStartEndsAsUsual() {
        PartsStart.expected();
        event(KeyEvent.ACTION_DOWN, Keys.FOCUS_STEP_LEFT, 0, 0);
        event(KeyEvent.ACTION_DOWN, Keys.FOCUS_STEP_LEFT, 1, 0);
        PartsStart.over();
        event(KeyEvent.ACTION_UP, Keys.FOCUS_STEP_LEFT, 0, 0);
        assertThat(did).containsExactly("nearer", "nearer on", "stop").inOrder();
    }

    // ------------------------------------------------------------------ what stops them
    private void nothingOf(String why, int... codes) {
        for (int code : codes) {
            List<String> done = press(code);
            done.remove("stop");
            done.remove("light");
            done.remove("mic up");                                       // somebody may be listening since before: the release always ends it
            assertWithMessage(KeyEvent.keyCodeToString(code) + ": " + why).that(done).isEmpty();
        }
        assertWithMessage(why).that(started()).isEmpty();
    }

    /** It comes after nearly every key of a weak remote, so it must not even stop a motor. */
    @Test public void theReportOfWeakBatteriesIsNoKey() {
        event(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TV_DATA_SERVICE, 0, 0);
        event(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_TV_DATA_SERVICE, 0, 0);
        assertThat(did).isEmpty();
    }

    @Test public void theInstallComesBeforeThePowerKeyAndLeavesOnlyTheEyeProtection() {
        installing("installing");
        event(KeyEvent.ACTION_DOWN, POWER, 0, 0);
        assertThat(did).containsExactly("stop");                         // a motor that still turns has its stop first
        nothingOf("the install writes", TABLE);
        nothingOf("the install writes", POWER, Keys.GEAR, Keys.GEAR_HOLD, Keys.SOURCE, KeyEvent.KEYCODE_TV_NETWORK);
        eyeCovers = true;
        assertThat(press(Keys.GEAR)).containsExactly("picture back");
        installing("done");
        eyeCovers = false;
        assertThat(press(POWER)).containsExactly("power");
    }

    @Test public void thePowerKeyGivesTheLightBackAndTheFocusKeysDoNothingInTheDark() {
        light.turnOff(ok -> {});
        nothingOf("the light is off", Keys.AUTOFOCUS, Keys.MANUAL_FOCUS, Keys.FOCUS_STEP_LEFT, Keys.FOCUS_STEP_RIGHT);
        assertThat(press(Keys.VOICE)).containsExactly("mic down", "mic up").inOrder();
        assertThat(press(POWER)).containsExactly("light");
        assertThat(press(POWER)).containsExactly("power");
    }

    @Test public void theStandbyComesBeforeTheEyeProtection() {
        standby = eyeCovers = true;
        nothingOf("standby", TABLE);
        nothingOf("standby", Keys.GEAR);
        assertThat(press(POWER)).containsExactly("power");
    }

    @Test public void overTheEyeProtectionEveryKeyIsItsOwn() {
        eyeCovers = true;
        nothingOf("the eye protection", TABLE);
        assertThat(press(Keys.GEAR)).containsExactly("picture back");
        assertThat(press(POWER)).containsExactly("power");
    }

    @Test public void overThePatternOfAnAutoKeystoneOnlyThePowerKeyWorks() {
        keystone(true);
        nothingOf("the pattern", TABLE);
        nothingOf("the pattern", Keys.GEAR, Keys.GEAR_HOLD, Keys.SOURCE, KeyEvent.KEYCODE_TV_NETWORK);
        assertThat(press(POWER)).containsExactly("power");
        did.clear();
        event(KeyEvent.ACTION_UP, Keys.FOCUS_STEP_LEFT, 0, 0);
        assertThat(did).containsExactly("stop");
    }

    @Test public void whoeverListensHearsTheReleaseWhateverCameMeanwhile() {
        for (Runnable came : new Runnable[] {() -> keystone(true), () -> eyeCovers = true}) {
            event(KeyEvent.ACTION_DOWN, Keys.VOICE, 0, 0);
            came.run();
            did.clear();
            event(KeyEvent.ACTION_UP, Keys.VOICE, 0, 0);
            assertThat(did).containsExactly("mic up");
            keystone(false);
        }
    }

    @Test public void theFirstSetupKeepsAppsAwayAndLeavesThePicture() {
        setup(0);
        nothingOf("the first setup", KeyEvent.KEYCODE_TV_TERRESTRIAL_ANALOG, Keys.SOURCE, Keys.AMBIENT, Keys.GEAR_HOLD);
        assertThat(press(Keys.AUTOFOCUS)).containsExactly("autofocus");
        assertThat(press(Keys.MANUAL_FOCUS)).containsExactly("manual focus");
        assertThat(press(Keys.VOICE)).containsExactly("mic down in the setup", "mic up in the setup").inOrder();
    }

    @Test public void aPressThatBeganAsleepIsNoGear() {
        asleep = true;
        nothingOf("asleep", Keys.GEAR, Keys.GEAR_HOLD);
        assertThat(press(POWER)).containsExactly("wake");
        assertThat(press(Keys.VOICE)).containsExactly("mic down asleep", "mic up asleep").inOrder();
    }
}
