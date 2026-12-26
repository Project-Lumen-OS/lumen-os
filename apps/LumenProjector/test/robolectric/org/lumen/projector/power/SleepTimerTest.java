// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;

import org.junit.Before;
import org.junit.Test;
import org.lumen.projector.panel.SleepTimerPage;
import org.lumen.projector.panel.BootMark;
import org.robolectric.shadows.ShadowSystemProperties;
import org.robolectric.util.ReflectionHelpers;

/** The sleep timer over its whole time, over a restart of the app and over a restart of the projector. */
public final class SleepTimerTest extends Projector {
    private SleepTimerPage.Timer timer;

    @Before
    public void timer() {
        store().edit().clear().commit();
        startApp();
        timer = ReflectionHelpers.getStaticField(SleepTimerPage.class, "sTimer");
    }

    private SharedPreferences store() {
        return app.createDeviceProtectedStorageContext().getSharedPreferences("sleep_timer", Context.MODE_PRIVATE);
    }

    /** An end that the test lets begin, wait and stop. */
    private final class Fade implements TimerStyle.End {
        long wait;
        boolean running;
        @Override public long begin(Context app) {
            did.add(wait > 0 ? "later" : "fade");
            running = wait == 0;
            return wait;
        }
        @Override public boolean running() { return running; }
        @Override public void finish(String why) { did.add("finish: " + why); }
        @Override public boolean stop(String why) {
            running = false;
            did.add("fade stopped: " + why);
            return true;
        }
        @Override public void asleep() { running = false; }
    }

    private Fade fade() {
        Fade f = new Fade();
        path.timer = new TimerStyle(0, f, TimerStyle.Notice.ONE_MINUTE);
        startApp();
        return f;
    }

    // ------------------------------------------------------------------ the end
    @Test
    public void theStockEndIsTwoNoticesAndThePowerKeysSleep() {
        timer.start(15);
        minutes(9);
        assertThat(did).isEmpty();
        minutes(1);
        assertThat(did).containsExactly("window SleepTimerNotice");
        pass(4 * 60_000 + 50_000);
        assertThat(did).hasSize(2);
        pass(10_000);
        assertThat(did).containsExactly("window SleepTimerNotice", "window SleepTimerNotice", "sleep: sleep timer").inOrder();
        assertThat(timer.leftMs()).isEqualTo(0);
        minutes(300);
        assertWithMessage("it ends once").that(did.stream().filter("sleep: sleep timer"::equals).count()).isEqualTo(1);
    }

    @Test
    public void aShortTimerHasOnlyTheNoticesThatFitIn() {
        timer.start(5);
        minutes(5);
        assertThat(did).containsExactly("window SleepTimerNotice", "sleep: sleep timer").inOrder();
    }

    @Test
    public void theFadeOfAFamilyThatFades() {
        fade();
        timer.start(30);
        minutes(29);
        assertThat(did).containsExactly("note lumen_m_timer_warn");
        minutes(1);
        assertThat(did).containsExactly("note lumen_m_timer_warn", "fade").inOrder();
        assertThat(SleepTimer.isEnding()).isTrue();
        assertThat(timer.chosen()).isEqualTo(0);
    }

    @Test
    public void anEndThatMayNotBeginNowIsTriedAgain() {
        Fade f = fade();
        f.wait = 30_000;
        timer.start(5);
        minutes(5);
        pass(30_000);
        f.wait = 0;
        pass(30_000);
        assertThat(did).containsExactly("note lumen_m_timer_warn", "later", "later", "fade").inOrder();
    }

    // ------------------------------------------------------------------ what stops it
    @Test
    public void offANewTimeAndASleepEndTheRunningTimer() {
        timer.start(15);
        timer.stop();
        minutes(20);
        timer.start(15);
        timer.start(120);
        minutes(20);
        screenOff();
        screenOn();
        minutes(200);
        assertThat(did).doesNotContain("sleep: sleep timer");
        assertThat(store().getLong("at", 0)).isEqualTo(0);
    }

    @Test
    public void aKeyDuringTheFadeKeepsWatching() {
        fade();
        timer.start(5);
        minutes(5);
        SleepTimer.keepWatching("key 23");
        assertThat(did).contains("fade stopped: key 23");
        assertThat(store().getLong("at", 0)).isEqualTo(0);
        startApp();
        minutes(1);
        assertWithMessage("stopped for good").that(did).containsNoneOf("sleep: sleep timer", "finish: x");
        assertThat(did.stream().filter("fade"::equals).count()).isEqualTo(1);
    }

    @Test
    public void thePowerKeyDuringTheFadeSleepsNow() {
        assertThat(SleepTimer.finishNow("power key")).isFalse();
        fade();
        timer.start(5);
        minutes(5);
        assertThat(SleepTimer.finishNow("power key")).isTrue();
        assertThat(did).contains("finish: power key");
    }

    // ------------------------------------------------------------------ a restart of the app (a crash, an update of Lumen Core)
    @Test
    public void theTimerSurvivesARestartOfTheApp() {
        timer.start(60);
        minutes(20);
        startApp();
        assertThat(timer.chosen()).isEqualTo(60);
        assertThat(timer.leftMs()).isEqualTo(40 * 60_000);
        minutes(40);
        assertThat(did).containsExactly("window SleepTimerNotice", "window SleepTimerNotice", "sleep: sleep timer").inOrder();
    }

    /** The app is down while the time runs out: the projector must not stay on all night. */
    @Test
    public void anEndThatPassedMeanwhileComesAtTheStart() {
        timer.start(15);
        org.lumen.projector.Ui.main().removeCallbacksAndMessages(null);
        minutes(16);
        startApp();
        pass(0);
        assertThat(did).containsExactly("sleep: sleep timer");
    }

    @Test
    public void aRestartInTheFadeBeginsItAgain() {
        fade();
        timer.start(5);
        minutes(5);
        fade();
        pass(0);
        assertThat(did).containsExactly("note lumen_m_timer_warn", "fade", "fade").inOrder();
    }

    @Test
    public void aRestartWhileTheProjectorSleepsDropsTheTimer() {
        timer.start(15);
        display(false);
        startApp();
        display(true);
        minutes(20);
        assertThat(did).isEmpty();
    }

    // ------------------------------------------------------------------ what an older app or an earlier boot left
    @Test
    public void aTimerOfAnEarlierBootIsDropped() {
        store().edit().putLong("at", SystemClock.elapsedRealtime() + 60_000).putInt("min", 15).putString("boot", "another boot").commit();
        startApp();
        minutes(20);
        assertThat(did).isEmpty();
        assertThat(store().getLong("at", 0)).isEqualTo(0);
    }

    /** The app before this one stored the same end without its boot: an update of Lumen Core in the running system. */
    @Test
    public void theTimerOfTheAppBeforeGoesOnAfterAnUpdate() {
        store().edit().putLong("at", SystemClock.elapsedRealtime() + 600_000).putInt("min", 30).commit();
        startApp();
        assertThat(timer.chosen()).isEqualTo(30);
        minutes(10);
        assertThat(did).contains("sleep: sleep timer");
    }

    @Test
    public void theTimerOfTheAppBeforeIsNoTimerOfANewBoot() {
        ShadowSystemProperties.override("sys.boot_completed", "");
        store().edit().putLong("at", SystemClock.elapsedRealtime() + 600_000).putInt("min", 30).commit();
        startApp();
        minutes(20);
        assertThat(did).isEmpty();
    }

    @Test
    public void aStoredEndThatNoTimerCanHaveIsDropped() {
        store().edit().putLong("at", SystemClock.elapsedRealtime() + 3_600_000).putInt("min", 15).putString("boot", BootMark.bootId()).commit();
        startApp();
        minutes(120);
        assertThat(did).isEmpty();
    }

    // ------------------------------------------------------------------ a time of one's own
    @Test
    public void theTimeOfOnesOwnStaysWhereItAlwaysWas() {
        assertThat(timer.custom()).isEqualTo(45);
        timer.saveCustom(75);
        assertThat(app.getSharedPreferences("lumen_power", Context.MODE_PRIVATE).getInt("timer_custom_min", 0)).isEqualTo(75);
        assertThat(timer.custom()).isEqualTo(75);
    }
}
