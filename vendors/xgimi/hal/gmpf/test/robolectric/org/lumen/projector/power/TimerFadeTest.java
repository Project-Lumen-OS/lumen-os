// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.os.Looper;
import android.view.KeyEvent;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.LampOff;
import org.lumen.projector.R;
import org.lumen.projector.Ui;
import org.lumen.projector.panel.SleepTimerPage;
import org.lumen.projector.ui.Notify;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.projector.ui.OverlayPanelHost;
import org.lumen.testkit.AppProcess;
import org.lumen.testkit.Disk;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowChoreographer;
import org.robolectric.util.ReflectionHelpers;

/** The last 20 seconds of the sleep timer on a projector with a curtain: what fades, what a key gives back, what a restart keeps. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class})
public final class TimerFadeTest {
    private static final int LOUD = 12;
    private static final long FRAME_MS = 16;

    private final List<String> did = new ArrayList<>();
    private Disk disk;
    private Context app;
    private AudioManager audio;
    private SleepTimerPage.Timer timer;

    private final class Family extends CurtainSleep {
        @Override public void sleep(Context app, String why) { did.add("sleep"); }
        @Override public LampOff lampOff(Context app) { return new LampOff(null, null); }
        @Override protected boolean standbyKey(Context c, KeyEvent ev) { return false; }
        @Override protected boolean standbyAtShutdown(Context c) { return false; }
        @Override protected void dim(Context app, int level, long ms) { did.add("lamp down to " + level); }
        @Override protected void undim() { did.add("lamp back"); }
    }

    @Before
    public void projector() {
        NamedResources.use(R.class);
        ShadowChoreographer.setPaused(true);                     // a frame does not push the clock on by itself
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(FRAME_MS));
        disk = new Disk(RuntimeEnvironment.getApplication());
        app = disk;
        ReflectionHelpers.setStaticField(OverlayHost.class, "sInstance", null);
        ReflectionHelpers.setStaticField(OverlayPanelHost.class, "sInstance", null);
        ReflectionHelpers.setStaticField(Notify.class, "sCard", null);
        ReflectionHelpers.setStaticField(Notify.class, "sAdded", false);
        audio = app.getSystemService(AudioManager.class);
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, LOUD, 0);
        startApp();
    }

    /** The app's process starts: nothing of the one before is left but what it stored. */
    private void startApp() {
        Ui.main().removeCallbacksAndMessages(null);
        ReflectionHelpers.setStaticField(TimerFade.class, "sRunning", false);
        ReflectionHelpers.setStaticField(WakeCurtain.class, "sView", null);
        ReflectionHelpers.setStaticField(WakeCurtain.class, "sFadingToBlack", false);
        PowerActions.finished();
        PowerActions.install(app, new Family());
        timer = ReflectionHelpers.getStaticField(SleepTimerPage.class, "sTimer");
    }

    /** Time passes frame by frame: a window that waits for its next frame holds everything else back. */
    private static void seconds(double s) {
        for (long left = (long) (s * 1000); left > 0; left -= FRAME_MS) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(Math.min(FRAME_MS, left)));
        }
    }

    private int volume() { return audio.getStreamVolume(AudioManager.STREAM_MUSIC); }

    /** A timer of five minutes has run out, and the fade is {@code s} seconds old. */
    private void fading(double s) {
        timer.start(5);
        seconds(5 * 60 + 0.1);
        AppProcess.settle();                                     // the volume of the user is on the disk
        seconds(s - 0.1);
        assertThat(SleepTimer.isEnding()).isTrue();
    }

    private void volumeChanged(int from, int to) {
        app.sendBroadcast(new Intent("android.media.VOLUME_CHANGED_ACTION")
                .putExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", AudioManager.STREAM_MUSIC)
                .putExtra("android.media.EXTRA_VOLUME_STREAM_VALUE", to).putExtra("android.media.EXTRA_PREV_VOLUME_STREAM_VALUE", from));
        seconds(0.1);
    }

    @Test
    public void soundAndLightGoDownAndThenTheProjectorSleeps() {
        fading(10);
        assertThat(volume()).isLessThan(LOUD);
        assertThat(did).containsExactly("lamp down to 1");
        seconds(11);
        assertThat(volume()).isEqualTo(1);                       // a volume of 0 would latch a mute
        assertThat(did).containsExactly("lamp down to 1", "sleep").inOrder();
        PowerKey.onScreenOff(app);
        TimerFade.restoreVolume(app);
        assertThat(volume()).isEqualTo(LOUD);
    }

    @Test
    public void somebodyWhoIsThereGetsEverythingBack() {
        fading(10);
        SleepTimer.keepWatching("key 23");
        assertThat(volume()).isEqualTo(LOUD);
        assertThat(did).containsExactly("lamp down to 1", "lamp back").inOrder();
        seconds(60);
        assertThat(did).doesNotContain("sleep");
        assertThat(WakeCurtain.isShowing()).isFalse();
        assertThat(timer.leftMs()).isEqualTo(0);
    }

    /** Volume keys reach no window: only the change tells that somebody is there. The fade's own steps look the same. */
    @Test
    public void aVolumeThatTheFadeDidNotSetEndsIt() {
        fading(10);
        int now = volume();
        volumeChanged(now + 1, now);
        assertThat(SleepTimer.isEnding()).isTrue();
        volumeChanged(now, now + 3);
        assertThat(SleepTimer.isEnding()).isFalse();
        assertThat(volume()).isEqualTo(LOUD);
    }

    @Test
    public void thePowerKeySleepsWithoutTheRestOfTheFade() {
        fading(2);
        assertThat(SleepTimer.finishNow("power key")).isTrue();
        SleepTimer.finishNow("power key");
        seconds(1);
        assertThat(did).containsExactly("lamp down to 1", "sleep").inOrder();
    }

    @Test
    public void aSleepThatDidNotComeGivesEverythingBack() {
        fading(21);
        assertThat(did).contains("sleep");
        seconds(4);
        assertThat(SleepTimer.isEnding()).isFalse();
        assertThat(volume()).isEqualTo(LOUD);
        assertThat(did).contains("lamp back");
    }

    /** The app dies in the middle of the fade: the new one fades again, and the user's volume is not the half faded one. */
    @Test
    public void aRestartInTheFadeKeepsTheUsersVolume() {
        fading(10);
        int half = volume();
        startApp();
        seconds(1);
        assertThat(SleepTimer.isEnding()).isTrue();
        TimerFade.restoreVolume(app);                            // the start gives back what an old fade left, but not into a new one
        assertThat(volume()).isAtMost(half);
        seconds(20);
        assertThat(did).contains("sleep");
        PowerKey.onScreenOff(app);
        TimerFade.restoreVolume(app);
        assertThat(volume()).isEqualTo(LOUD);
    }

    /** After a power cut nobody would know the volume of the user: the music plays on until the player pauses. */
    @Test
    public void withoutItsMarkTheVolumeStaysAsItIs() {
        disk.full(true);
        fading(10);
        assertThat(volume()).isEqualTo(LOUD);
        seconds(11);
        assertThat(volume()).isEqualTo(LOUD);
        assertThat(did).containsExactly("lamp down to 1", "sleep").inOrder();
        PowerKey.onScreenOff(app);
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, 5, 0);
        TimerFade.restoreVolume(app);
        assertWithMessage("nothing is owed").that(volume()).isEqualTo(5);
    }

    @Test
    public void afterAPowerCutTheVolumeComesBack() {
        fading(10);
        assertThat(volume()).isLessThan(LOUD);
        disk.powerCut();
        ReflectionHelpers.setStaticField(TimerFade.class, "sRunning", false);
        TimerFade.restoreVolume(app);
        assertThat(volume()).isEqualTo(LOUD);
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, 5, 0);
        disk.powerCut();
        TimerFade.restoreVolume(app);
        assertWithMessage("once").that(volume()).isEqualTo(5);
    }

    /** Somebody is there before the disk has answered: the volume was never lowered, and what he sets later is his. */
    @Test
    public void aFadeThatIsOverBeforeItsMarkOwesNothing() {
        timer.start(5);
        seconds(5 * 60 + 0.1);
        SleepTimer.keepWatching("key 23");
        AppProcess.settle();
        seconds(0.1);                                            // the answer of the disk waits for the frame of the curtain
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, 5, 0);
        TimerFade.restoreVolume(app);
        assertThat(volume()).isEqualTo(5);
    }

    @Test
    public void aPowerActionThatRunsIsNotDisturbed() {
        timer.start(5);
        seconds(5 * 60 - 1);
        PowerActions.powerOff("power menu");
        assertThat(timer.leftMs()).isEqualTo(0);
        seconds(30);
        assertThat(did).doesNotContain("lamp down to 1");
    }

    /** The menu must not open under the curtain: the first press ends the fade, the next one opens it. */
    @Test
    public void thePowerMenuNeedsAPressOfItsOwnAfterTheFade() {
        fading(10);
        assertThat(PowerActions.path().menuRefused(app)).isNotNull();
        assertThat(SleepTimer.isEnding()).isFalse();
        seconds(1);
        assertThat(PowerActions.path().menuRefused(app)).isNull();
    }
}
