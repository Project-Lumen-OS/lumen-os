// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.dream;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.LampOff;
import org.lumen.projector.power.PowerActions;
import org.lumen.projector.power.SleepPath;
import org.lumen.projector.power.TimerStyle;
import org.lumen.projector.ui.PanelHost;
import org.lumen.testkit.AppProcess;
import org.lumen.testkit.Disk;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** A night with a screensaver on any projector: the light goes down with it and comes back, and the projector sleeps after it by its own way. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, instrumentedPackages = AppProcess.OWN_CLASSES)
public final class ScreensaverTest {
    private static final long HOUR = 3_600_000L;
    private static final String CLOCK = "org.robolectric.default/org.lumen.projector.dream.ClockDream",
            BLACK = "org.robolectric.default/org.lumen.projector.dream.StandbyIdleDream", GALLERY = "org.lumen.home/org.lumen.home.photos.GalleryDreamService";
    private static final AppProcess PROCESS = new AppProcess(Screensaver.class, IdleOwner.class, DreamSettings.class, PowerActions.class);

    private final Disk disk = new Disk(RuntimeEnvironment.getApplication());
    private final Context app = disk;
    /** What the projector did. */
    private final List<String> did = new ArrayList<>();
    /** The vendor that has not answered yet. */
    private Runnable answer;
    private boolean slow;

    private final ScreensaverLight light = new ScreensaverLight() {
        @Override public void lower(int level, Runnable done) {
            did.add("light " + level);
            if (slow) answer = done;
            else done.run();
        }

        @Override public void giveBack() { did.add("light back"); }
    };

    private final SleepPath path = new SleepPath() {
        @Override public void sleep(Context c, String why) { did.add("sleep"); }

        @Override public LampOff lampOff(Context c) { return null; }

        @Override public PanelHost host(Context c) { return null; }

        @Override public TimerStyle timer() { return new TimerStyle(0, null); }
    };

    @Before public void aProjector() {
        choose(GALLERY);
        start();
    }

    @After public void over() { PROCESS.end(); }

    /** The process of the app starts, also again. */
    private void start() {
        PROCESS.end();
        PowerActions.install(app, path);
        Screensaver.install(app, light);
        AppProcess.settle();
        did.clear();
    }

    private void hears(String action) {
        app.sendBroadcast(new Intent(action));
        AppProcess.settle();
    }

    private void screensaver(boolean on) { hears(on ? Intent.ACTION_DREAMING_STARTED : Intent.ACTION_DREAMING_STOPPED); }

    private static void pass(long ms) { AppProcess.run(ms, Math.max(100, ms / 40)); }

    private void choose(String dream) { Settings.Secure.putString(app.getContentResolver(), "screensaver_components", dream); }

    private String chosen() { return Settings.Secure.getString(app.getContentResolver(), "screensaver_components"); }

    private long secure(String key) { return Settings.Secure.getLong(app.getContentResolver(), key, -7); }

    /** The black stand-in takes the place of the user's screensaver, which has to be there when it is switched on again. */
    @Test public void aScreensaverThatIsNotOnTheDiskIsNotReplaced() {
        disk.full(true);
        IdleOwner.setUserOff(true);
        assertThat(chosen()).isEqualTo(GALLERY);
        disk.full(false);
        IdleOwner.setUserOff(true);
        assertThat(chosen()).isEqualTo(BLACK);
        disk.powerCut();
        start();
        IdleOwner.setUserOff(false);
        assertThat(chosen()).isEqualTo(GALLERY);
    }

    // ------------------------------------------------------------------ the light
    @Test public void theLightGoesDownOnceAndComesBackAtOnce() {
        screensaver(true);
        assertThat(did).isEmpty();                                          // its window is not up yet
        pass(1_000);
        screensaver(true);
        pass(1_000);
        assertThat(did).containsExactly("light 2");
        screensaver(false);
        assertThat(did).containsExactly("light 2", "light back").inOrder();
    }

    /** The display goes off before Android says that the screensaver is over. */
    @Test public void theDisplayThatGoesOffGivesTheLightBack() {
        screensaver(true);
        pass(1_000);
        hears(Intent.ACTION_SCREEN_OFF);
        assertThat(did).containsExactly("light 2", "light back").inOrder();
    }

    @Test public void aScreensaverThatIsOverAtOnceLowersNothing() {
        screensaver(true);
        screensaver(false);
        pass(1_000);
        assertThat(did).containsExactly("light back");
    }

    @Test public void unchangedAndAProjectorWithoutLightCalls() {
        DreamSettings.setLampLevel(app, DreamSettings.LAMP_UNCHANGED);
        screensaver(true);
        pass(1_000);
        assertThat(did).isEmpty();
        PROCESS.end();
        Screensaver.install(app, null);
        AppProcess.settle();
        boolean[] on = {false};
        Screensaver.started("clock");
        Screensaver.dim(() -> on[0] = true);
        screensaver(false);
        assertWithMessage("the clock comes on without a light to wait for").that(on[0]).isTrue();
    }

    /** The clock comes out of the black after the light went down, but a vendor that does not answer never keeps the screen black. */
    @Test public void theClockDoesNotWaitForASlowVendor() {
        slow = true;
        List<String> clock = new ArrayList<>();
        Screensaver.started("clock");
        Screensaver.dim(() -> clock.add("on"));
        pass(500);
        assertThat(clock).isEmpty();
        pass(500);
        assertThat(clock).containsExactly("on");
        answer.run();
        assertThat(clock).containsExactly("on");
        Runnable late = answer;
        screensaver(false);
        Screensaver.started("clock");
        Screensaver.dim(() -> clock.add("again"));
        late.run();
        assertWithMessage("the answer of the run before").that(clock).containsExactly("on");
    }

    // ------------------------------------------------------------------ the idle time
    /** What this Android has from the factory never brings a screensaver on a projector, or ends it with a sleep that the vendor does not hear of. */
    @Test public void theIdleTimeOfAndroidBringsAScreensaverAndNoSleep() {
        PROCESS.end();
        Settings.Global.putInt(app.getContentResolver(), "stay_on_while_plugged_in", 1);
        Settings.Secure.putInt(app.getContentResolver(), "screensaver_activate_on_sleep", 0);
        Settings.Secure.putLong(app.getContentResolver(), "sleep_timeout", 24 * HOUR);
        app.createDeviceProtectedStorageContext().getSharedPreferences("lumen_lamp", Context.MODE_PRIVATE).edit().clear().commit();
        start();
        assertThat(Settings.Global.getInt(app.getContentResolver(), "stay_on_while_plugged_in", -7)).isEqualTo(0);
        assertThat(secure("screensaver_activate_on_sleep")).isEqualTo(1);
        assertThat(DreamSettings.isEnabled(app)).isTrue();
        assertThat(secure("sleep_timeout")).isEqualTo(-1);
        assertThat(IdleOwner.turnOffMs()).isEqualTo(4 * HOUR);
        assertThat(chosen()).isEqualTo(GALLERY);
        // a time that the user chose in the TV settings
        Settings.Secure.putLong(app.getContentResolver(), "sleep_timeout", 2 * HOUR);
        IdleOwner.enforce("test", false);
        assertThat(secure("sleep_timeout")).isEqualTo(-1);
        assertThat(IdleOwner.turnOffMs()).isEqualTo(2 * HOUR);
    }

    /** Five minutes from the first start on, and then what the user chose: no later start writes another time (IdleTimeTest has the updates). */
    @Test public void theTimeUntilTheScreensaverIsTheUsers() {
        assertThat(Settings.System.getLong(app.getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, -7)).isEqualTo(5 * 60_000L);
        for (long ms : new long[] {15 * 60_000L, 10 * 60_000L, Integer.MAX_VALUE}) {
            Settings.System.putLong(app.getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, ms);
            start();
            start();
            assertThat(Settings.System.getLong(app.getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, -7)).isEqualTo(ms);
        }
    }

    @Test public void theProjectorSleepsByItsOwnWayAfterItsTime() {
        IdleOwner.setTurnOffMs(HOUR);
        screensaver(true);
        pass(HOUR - 60_000);
        assertThat(did).containsExactly("light 2");
        pass(120_000);
        assertThat(did).containsExactly("light 2", "sleep").inOrder();
    }

    @Test public void aKeyInTimeKeepsItAwake() {
        IdleOwner.setTurnOffMs(HOUR);
        screensaver(true);
        pass(HOUR / 2);
        screensaver(false);
        did.clear();
        pass(2 * HOUR);
        assertThat(did).isEmpty();
    }

    // ------------------------------------------------------------------ switched off
    @Test public void switchedOffTheBlackOneStandsInAndTheChoiceComesBack() {
        IdleOwner.setUserOff(true);
        assertThat(chosen()).isEqualTo(BLACK);
        assertWithMessage("Android's own switch, which would end the idle time").that(secure("screensaver_enabled")).isNotEqualTo(0);
        start();
        assertThat(DreamSettings.isEnabled(app)).isFalse();
        screensaver(true);
        pass(6 * HOUR);
        assertWithMessage("the black one goes to sleep by itself").that(did).isEmpty();
        IdleOwner.setUserOff(false);
        assertThat(chosen()).isEqualTo(GALLERY);
        IdleOwner.setUserOff(true);
        choose(CLOCK);
        IdleOwner.enforce("the TV settings", false);
        assertThat(DreamSettings.isEnabled(app)).isTrue();
        assertThat(chosen()).isEqualTo(CLOCK);
    }

    @Test public void theBlackOneSleepsAtOnceButNotWhileMusicPlays() {
        IdleOwner.setUserOff(true);
        IdleOwner.setTurnOffMs(HOUR);
        StandbyIdleDream black = Robolectric.setupService(StandbyIdleDream.class);
        black.onDreamingStarted();
        pass(1_000);
        assertThat(did).containsExactly("sleep");
        black.onDreamingStopped();
        screensaver(false);
        did.clear();
        pass(10_000);                                                       // the sleep that did not come is over for the power actions

        shadowOf(app.getSystemService(AudioManager.class)).setIsMusicActive(true);
        black.onDreamingStarted();
        pass(HOUR / 2);
        assertThat(did).containsExactly("light 2");
        shadowOf(app.getSystemService(AudioManager.class)).setIsMusicActive(false);
        pass(60_000);
        assertThat(did).containsExactly("light 2", "sleep").inOrder();
        black.onDreamingStopped();
        screensaver(false);
        did.clear();
        pass(10_000);

        shadowOf(app.getSystemService(AudioManager.class)).setIsMusicActive(true);
        black.onDreamingStarted();
        pass(HOUR + 120_000);
        assertWithMessage("no longer than a screensaver").that(did).contains("sleep");
        black.onDreamingStopped();
    }
}
