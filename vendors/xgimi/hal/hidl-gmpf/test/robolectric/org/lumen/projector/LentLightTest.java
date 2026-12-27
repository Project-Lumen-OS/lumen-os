// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.content.Context;
import android.content.Intent;

import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.dream.DreamLamp;
import org.lumen.projector.dream.DreamSettings;
import org.lumen.projector.dream.IdleOwner;
import org.lumen.projector.dream.Screensaver;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.power.TimerLamp;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.testkit.AppProcess;
import org.lumen.testkit.Disk;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemProperties;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/**
 * The two times that Lumen lowers the light by itself, for a screensaver and before the end of the sleep timer: the user gets the own
 * level back, whatever the vendor, the lamp or the process of the app does meanwhile, and a level that the user has set since stays.
 */
@RunWith(RobolectricTestRunner.class)
@Config(shadows = {NamedResources.class, NoVirtualDevices.class, FakeHwBinder.class, FakeHwParcel.class}, instrumentedPackages = AppProcess.OWN_CLASSES)
public final class LentLightTest {
    /** The level of the user, of the screensaver, and the last one of the timer. */
    private static final int USER = 8, SCREENSAVER = 2, LAST = 1;
    private static final int FADE_MS = 18_000;
    private static final String SET = "176", LEVEL = "177", LAMP_ON = "196", BOOST = "g2 51", DYNAMIC_BLACK = "g2 29";
    private static final AppProcess PROCESS = new AppProcess(HalController.class, Hal.class, Ui.class, DreamLamp.class, Screensaver.class, IdleOwner.class, DreamSettings.class, TimerLamp.class);

    private final Disk disk = new Disk(RuntimeEnvironment.getApplication());
    private final Context app = disk;

    @Before public void aProjector() {
        NamedResources.use(R.class);
        Vendor.reset();
        Vendor.second = true;
        Vendor.keeps(SET, LEVEL);
        Vendor.ANSWERS.put(LEVEL, USER);
        Vendor.ANSWERS.put(LAMP_ON, 1);
        for (String[] p : new String[][] {{"sys.boot_completed", "1"}, {"vendor.xgimi.ledOn", "true"}, {"init.svc.bootanim", "stopped"}}) ShadowSystemProperties.override(p[0], p[1]);
        start();
    }

    @After public void over() { PROCESS.end(); }

    /** The app's process starts, also after it died: what it stored is all that is left. */
    private void start() {
        PROCESS.end();
        Hal.CONNECT_LISTENERS.clear();
        Hal.LISTENERS.clear();
        ReflectionHelpers.setStaticField(OverlayHost.class, "sInstance", null);
        Vendor.DEATHS.clear();
        DreamLamp.install(app);
        Screensaver.install(app, DreamLamp.LIGHT);
        ReflectionHelpers.callStaticMethod(TimerLamp.class, "install", ClassParameter.from(Context.class, app), ClassParameter.from(SafeHandler.class, SafeHandler.newThread("test-power")));
        AppProcess.settle();
        DreamSettings.setLampLevel(app, SCREENSAVER);
        HalController.get(app).start();
        run(1_000);
        Vendor.calls();
    }

    private static void run(long ms) { AppProcess.run(ms, 100); }

    private static int level() { return Vendor.answer(LEVEL); }

    /** The levels that went out since the last look. */
    private static List<String> sent() {
        List<String> out = new ArrayList<>();
        for (String c : Vendor.calls()) if (c.contains(" " + SET + "(")) out.add(c.replaceAll(".*\\((\\d+)\\).*", "$1"));
        return out;
    }

    private void hears(String action) {
        app.sendBroadcast(new Intent(action));
        AppProcess.settle();
    }

    private void screensaver(boolean on) { hears(on ? Intent.ACTION_DREAMING_STARTED : Intent.ACTION_DREAMING_STOPPED); }

    private void dimmed() {
        screensaver(true);
        run(1_000);
        assertThat(level()).isEqualTo(SCREENSAVER);
    }

    private void fade() { TimerLamp.fadeDown(app, LAST, FADE_MS); }

    private void faded() {
        fade();
        run(FADE_MS + 2_000);
        assertThat(level()).isEqualTo(LAST);
    }

    private void halfFaded() {
        fade();
        run(FADE_MS / 2);
        assertThat(level()).isLessThan(USER);
        assertThat(level()).isGreaterThan(LAST);
    }

    /** What stands at the beginning of the task that switches the lamp off. */
    private static void beforeTheLampGoesOff(boolean timerFirst) {
        Hal.run((g, g2) -> {
            if (!timerFirst) DreamLamp.restoreOnHalThread(g);
            ReflectionHelpers.callStaticMethod(TimerLamp.class, "restoreOnHalThread", ClassParameter.from(GmpfClient.class, g));
            if (timerFirst) DreamLamp.restoreOnHalThread(g);
        });
        run(100);
    }

    private static void lampIsOnAgain() {
        Vendor.ANSWERS.put(LAMP_ON, 1);
        DreamLamp.onLampOn();
        ReflectionHelpers.callStaticMethod(TimerLamp.class, "onLampOn");
        run(2_000);
    }

    private static void vendorGone() {
        Vendor.up = false;
        Vendor.die(false);
        AppProcess.settle();
    }

    private static void vendorBack() {
        Vendor.up = true;
        run(30_000);
    }

    /** The level of the user is back, and nothing that is stored could change it later. */
    private void isBack(String what) {
        assertWithMessage(what).that(level()).isEqualTo(USER);
        staysAfterAStart(what, 3);
    }

    /** The user lowers the light, and the process of the app starts again. */
    private void staysAfterAStart(String what, int chosen) {
        Vendor.ANSWERS.put(LEVEL, chosen);
        start();
        run(2_000);
        assertWithMessage("%s, then %s chosen", what, chosen).that(level()).isEqualTo(chosen);
    }

    // ------------------------------------------------------------------ the screensaver
    @Test public void theEndOfTheScreensaverGivesTheLevelBack() {
        dimmed();
        assertThat(sent()).containsExactly("2");
        screensaver(false);
        run(1_000);
        assertThat(sent()).containsExactly("8");
        isBack("the end");
        dimmedAgainAfter(() -> hears(Intent.ACTION_SCREEN_OFF), "the end of the screen");
        dimmedAgainAfter(() -> beforeTheLampGoesOff(true), "the lamp off");
    }

    private void dimmedAgainAfter(Runnable end, String what) {
        Vendor.ANSWERS.put(LEVEL, USER);
        dimmed();
        end.run();
        run(1_000);
        isBack(what);
    }

    /** Only a higher level is the user's own: whoever wants it darker than the screensaver wakes that first. */
    @Test public void aLevelThatWasRaisedMeanwhileStays() {
        dimmed();
        Vendor.ANSWERS.put(LEVEL, 5);
        screensaver(false);
        run(1_000);
        assertThat(level()).isEqualTo(5);
        staysAfterAStart("raised", 1);
        Vendor.ANSWERS.put(LEVEL, USER);
        dimmed();
        Vendor.ANSWERS.put(LEVEL, 1);
        screensaver(false);
        run(1_000);
        isBack("lowered further");
    }

    /** Any level would switch the Boost or the dynamic black off for good. */
    @Test public void nextToTheBoostAndTheDynamicBlackTheLightIsLeftAlone() {
        for (String on : new String[] {BOOST, DYNAMIC_BLACK}) {
            Vendor.ANSWERS.put(on, 1);
            screensaver(true);
            run(1_000);
            screensaver(false);
            fade();
            run(FADE_MS + 2_000);
            assertWithMessage(on).that(sent()).isEmpty();
            Vendor.ANSWERS.put(on, 0);
        }
    }

    @Test public void nothingIsSentWhileTheLampIsOff() {
        dimmed();
        Vendor.ANSWERS.put(LAMP_ON, 0);
        screensaver(false);
        run(1_000);
        assertThat(level()).isEqualTo(SCREENSAVER);
        lampIsOnAgain();
        isBack("the lamp on");
        Vendor.ANSWERS.put(LEVEL, USER);
        dimmed();
        Vendor.ANSWERS.put(LAMP_ON, 0);
        hears(Intent.ACTION_SCREEN_OFF);
        run(1_000);
        assertThat(level()).isEqualTo(SCREENSAVER);
        hears(Intent.ACTION_SCREEN_ON);
        run(3_000);
        Vendor.ANSWERS.put(LAMP_ON, 1);
        run(3_000);
        isBack("the screen on");
    }

    // ------------------------------------------------------------------ the sleep timer
    /** Slowly, in a few steps, and never without any light. */
    @Test public void theTimerGoesDownInFiveSteps() {
        faded();
        List<String> steps = sent();
        assertThat(steps).hasSize(5);
        assertThat(steps).isInOrder(java.util.Comparator.reverseOrder());
        assertThat(steps.get(4)).isEqualTo("1");
        beforeTheLampGoesOff(true);
        isBack("the lamp off");
    }

    @Test public void aKeyEndsTheFade() {
        halfFaded();
        TimerLamp.restore();
        run(1_000);
        assertThat(level()).isEqualTo(USER);
        run(FADE_MS);
        isBack("a key");
    }

    @Test public void aLevelSetFromOutsideEndsTheFade() {
        halfFaded();
        Vendor.ANSWERS.put(LEVEL, 9);
        run(FADE_MS);
        TimerLamp.restore();
        run(1_000);
        assertThat(level()).isEqualTo(9);
    }

    @Test public void aKeyWithTheLampOffWaitsForTheLamp() {
        halfFaded();
        int now = level();
        Vendor.ANSWERS.put(LAMP_ON, 0);
        TimerLamp.restore();
        run(1_000);
        assertThat(level()).isEqualTo(now);
        Vendor.lose("176(8)", 1);
        lampIsOnAgain();
        isBack("the lamp on, with a call that got lost");
    }

    // ------------------------------------------------------------------ a vendor that is away, calls that get lost, a process that dies
    @Test public void aCallThatGetsLostIsMadeAgain() {
        for (String call : new String[] {"176(8)", "177()"}) {
            dimmed();
            Vendor.lose(call, 1);
            screensaver(false);
            run(2_000);
            isBack("the screensaver, " + call);
            Vendor.ANSWERS.put(LEVEL, USER);
        }
        for (String call : new String[] {"176(8)", "177()", "196()"}) {
            halfFaded();
            Vendor.lose(call, 1);
            TimerLamp.restore();
            run(2_000);
            isBack("the timer, " + call);
            Vendor.ANSWERS.put(LEVEL, USER);
        }
    }

    /** A vendor that fails for a while and does not die: nobody sits in the dark until the next screensaver. */
    @Test public void aLevelThatDoesNotArriveIsSentUntilItDoes() {
        dimmed();
        Vendor.lose("176(8)", 3);
        screensaver(false);
        run(2_000);
        assertThat(level()).isEqualTo(SCREENSAVER);
        run(15_000);
        isBack("the fourth call");
    }

    @Test public void aStepWhoseAnswerGetsLostIsGivenBack() {
        Vendor.during("176(2)", () -> Vendor.ANSWERS.put(LEVEL, SCREENSAVER));
        Vendor.lose("176(2)", 1);
        dimmed();
        screensaver(false);
        run(1_000);
        isBack("the answer lost");
    }

    @Test public void aStepThatNeverArrivedChangesNothing() {
        Vendor.lose("176(2)", 1);
        screensaver(true);
        run(1_000);
        assertThat(level()).isEqualTo(USER);
        Vendor.calls();
        screensaver(false);
        run(1_000);
        assertThat(sent()).isEmpty();
        isBack("the step lost");
    }

    @Test public void aVendorThatIsAwayGetsTheLevelWhenItIsBack() {
        dimmed();
        vendorGone();
        screensaver(false);
        run(1_000);
        assertThat(level()).isEqualTo(SCREENSAVER);
        vendorBack();
        isBack("the screensaver");
        Vendor.ANSWERS.put(LEVEL, USER);
        halfFaded();
        vendorGone();
        TimerLamp.restore();
        run(1_000);
        vendorBack();
        isBack("the timer");
    }

    @Test public void theProcessThatStartsAgainGivesBackWhatTheLastOneTook() {
        dimmed();
        start();
        run(1_000);
        isBack("the screensaver");
        Vendor.ANSWERS.put(LEVEL, USER);
        faded();
        start();
        run(1_000);
        isBack("the timer");
    }

    @Test public void aLostStepBeforeTheLampGoesOffIsMadeUpForLater() {
        faded();
        Vendor.lose("176(8)", 1);
        beforeTheLampGoesOff(true);
        assertThat(level()).isEqualTo(LAST);
        vendorGone();
        vendorBack();
        isBack("the next connection");
    }

    @Test public void aVendorThatStartsAgainDoesNotEndTheFade() {
        halfFaded();
        int now = level();
        vendorGone();
        Vendor.up = true;
        run(100);
        assertThat(level()).isAtMost(now);
        run(FADE_MS);
        assertThat(level()).isLessThan(USER);
        beforeTheLampGoesOff(true);
        isBack("the lamp off");
    }

    // ------------------------------------------------------------------ the disk
    /** Nobody would give it back after a crash, so nobody takes it: the picture alone fades. */
    @Test public void withoutItsMarkTheLightStaysAsItIs() {
        disk.full(true);
        screensaver(true);
        run(1_000);
        assertThat(sent()).isEmpty();
        screensaver(false);
        fade();
        run(FADE_MS + 2_000);
        TimerLamp.restore();
        run(1_000);
        assertThat(sent()).isEmpty();
        assertThat(level()).isEqualTo(USER);
        disk.full(false);
        dimmed();
        screensaver(false);
        run(1_000);
        isBack("the disk has room again");
    }

    @Test public void afterAPowerCutTheLightComesBack() {
        dimmed();
        disk.powerCut();
        start();
        assertThat(level()).isEqualTo(USER);
        faded();
        disk.powerCut();
        start();
        assertThat(level()).isEqualTo(USER);
    }

    // ------------------------------------------------------------------ both at once
    @Test public void theTimerEndsUnderAScreensaver() {
        for (boolean timerFirst : new boolean[] {true, false}) {
            Vendor.ANSWERS.put(LEVEL, USER);
            dimmed();
            faded();
            beforeTheLampGoesOff(timerFirst);
            isBack("the lamp off, the timer first: " + timerFirst);
        }
    }

    @Test public void aKeyEndsBothInEitherOrder() {
        for (boolean timerFirst : new boolean[] {true, false}) {
            Vendor.ANSWERS.put(LEVEL, USER);
            dimmed();
            faded();
            if (timerFirst) TimerLamp.restore();
            screensaver(false);
            if (!timerFirst) TimerLamp.restore();
            run(1_000);
            isBack("a key, the timer first: " + timerFirst);
        }
    }

    @Test public void aScreensaverStartsDuringTheFade() {
        halfFaded();
        screensaver(true);
        run(3_000);
        screensaver(false);
        TimerLamp.restore();
        run(1_000);
        isBack("a key");
        Vendor.ANSWERS.put(LEVEL, USER);
        halfFaded();
        screensaver(true);
        run(3_000);
        screensaver(false);
        run(FADE_MS + 2_000);
        beforeTheLampGoesOff(true);
        isBack("the lamp off");
    }
}
