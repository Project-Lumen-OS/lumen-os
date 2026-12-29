// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.open;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.content.Intent;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.SurfaceHolder;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.files.R;
import org.lumen.testkit.AppProcess;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowMediaPlayer;
import org.robolectric.shadows.util.DataSource;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * A film that is left with HOME or by the sleep of the projector goes on where it was, and nothing plays behind another app. A sound service of the
 * projector that hangs takes neither the screen nor BACK with it.
 */
@RunWith(RobolectricTestRunner.class)
@Config(shadows = {NamedResources.class, NoVirtualDevices.class, PlayerTest.Sound.class})
public final class PlayerTest {
    private static final int LENGTH = 100_000;

    /** Android's player over the sound service of the projector. No call of it may come from the main thread, and one can hang. */
    @Implements(MediaPlayer.class)
    public static class Sound extends ShadowMediaPlayer {
        /** The call that does not come back until {@link #answer}. */
        static volatile String hangs;
        static CountDownLatch hung, answer;

        private static void call(String name) {
            if (Looper.myLooper() == Looper.getMainLooper()) throw new AssertionError(name + " of the player on the main thread");
            if (!name.equals(hangs)) return;
            hung.countDown();
            await(answer);
        }

        @Implementation @Override protected void setDataSource(Context c, Uri u) throws IOException {
            call("open");
            super.setDataSource(c, u);
        }

        @Implementation @Override protected void prepareAsync() {
            call("prepare");
            super.prepareAsync();
        }

        @Implementation @Override protected void start() {
            call("start");
            super.start();
        }

        @Implementation @Override protected void _pause() {
            call("pause");
            super._pause();
        }

        @Implementation @Override protected void seekTo(int ms) {
            call("seek");
            super.seekTo(ms);
        }

        @Implementation @Override protected boolean isPlaying() {
            call("playing");
            return super.isPlaying();
        }

        /** On the way to a place Android already says that place. */
        @Implementation @Override protected int getCurrentPosition() {
            call("position");
            return getPendingSeek() >= 0 ? getPendingSeek() : super.getCurrentPosition();
        }

        @Implementation @Override protected int getDuration() {
            call("duration");
            return super.getDuration();
        }

        @Implementation @Override protected void _reset() {
            call("reset");
            super._reset();
        }

        @Implementation @Override protected void _release() {
            call("release");
            super._release();
        }
    }

    private File file;
    private ActivityController<PlayerActivity> player;
    private FilmView film;

    @Before public void aFilm() throws Exception {
        NamedResources.use(R.class);
        Sound.hangs = null;
        Sound.hung = new CountDownLatch(1);
        Sound.answer = new CountDownLatch(1);
        ShadowMediaPlayer.setMediaInfoProvider(d -> new ShadowMediaPlayer.MediaInfo(LENGTH, 0));
        file = new File(Environment.getExternalStorageDirectory(), "film.mkv");
        file.getParentFile().mkdirs();
        Files.write(file.toPath(), new byte[10]);
        player = Robolectric.buildActivity(PlayerActivity.class, new Intent().putExtra(PlayerActivity.EXTRA_PATH, file.getPath())).setup();
        film = ReflectionHelpers.getField(player.get(), "mVideo");
    }

    @After public void theSoundIsBack() { Sound.answer.countDown(); }

    private static void await(CountDownLatch l) {
        try {
            if (!l.await(1, TimeUnit.MINUTES)) throw new AssertionError("nobody came");
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    /** Android gives the picture, and the film is opened. */
    private void picture() {
        for (SurfaceHolder.Callback c : callbacks()) c.surfaceCreated(film.getHolder());
        AppProcess.settle();
    }

    /** Another app is in front, and Android takes the picture away. The answer: where the film was. */
    private int hidden() {
        player.pause();
        AppProcess.settle();
        assertThat(film.isPlaying()).isFalse();                  // by the pause: without a picture there is no film to ask
        int at = film.getCurrentPosition();
        player.stop();
        noPicture();
        AppProcess.settle();
        return at;
    }

    private void noPicture() {
        for (SurfaceHolder.Callback c : callbacks()) c.surfaceDestroyed(film.getHolder());
    }

    private List<SurfaceHolder.Callback> callbacks() { return new ArrayList<>(shadowOf(film).getFakeSurfaceHolder().getCallbacks()); }

    private void key(int code) { player.get().onKeyDown(code, new KeyEvent(KeyEvent.ACTION_DOWN, code)); }

    private String time() { return ReflectionHelpers.<TextView>getField(player.get(), "mTime").getText().toString(); }

    @Test public void itGoesOnWhereItWas() {
        picture();
        assertThat(film.isPlaying()).isTrue();
        assertThat(film.getCurrentPosition()).isEqualTo(0);
        AppProcess.run(42_300, 500);
        assertThat(time()).matches("0:4\\d / 1:40");
        int at = hidden();
        assertThat(at).isAtLeast(42_300);
        player.restart().resume();
        picture();
        assertThat(film.getCurrentPosition()).isAtLeast(at);
        assertThat(film.getCurrentPosition()).isLessThan(at + 1_000);
        assertThat(film.isPlaying()).isTrue();
    }

    @Test public void behindAnotherAppItDoesNotBegin() {
        player.pause();
        picture();
        assertThat(film.isPlaying()).isFalse();
        player.resume();
        AppProcess.settle();
        assertThat(film.isPlaying()).isTrue();
    }

    @Test public void whatTheUserHasPausedStaysPaused() {
        picture();
        AppProcess.run(5_000, 500);
        key(KeyEvent.KEYCODE_MEDIA_PAUSE);
        int at = hidden();
        assertThat(at).isAtLeast(5_000);
        player.restart().resume();
        picture();
        assertThat(film.isPlaying()).isFalse();
        assertThat(film.getCurrentPosition()).isEqualTo(at);
    }

    /** Faster than the player answers: each press counts from where the one before goes. */
    @Test public void theArrowsAddUp() {
        picture();
        key(KeyEvent.KEYCODE_DPAD_RIGHT);
        key(KeyEvent.KEYCODE_DPAD_RIGHT);
        key(KeyEvent.KEYCODE_DPAD_RIGHT);
        key(KeyEvent.KEYCODE_DPAD_LEFT);
        assertThat(time()).isEqualTo("0:20 / 1:40");
        AppProcess.settle();
        assertThat(film.getCurrentPosition()).isEqualTo(20_000);
        assertThat(film.isPlaying()).isTrue();
    }

    @Test public void itClosesAtTheEnd() {
        picture();
        AppProcess.run(LENGTH - 10_000, 500);
        assertThat(player.get().isFinishing()).isFalse();
        AppProcess.run(10_500, 500);
        assertThat(player.get().isFinishing()).isTrue();
    }

    @Test public void aFileThatCannotBePlayedSaysSo() {
        ShadowMediaPlayer.addException(DataSource.toDataSource(RuntimeEnvironment.getApplication(), Uri.fromFile(file)), new IOException("broken"));
        picture();
        assertThat(time()).isEqualTo("files_play_failed");
        AppProcess.run(20_000, 500);
        assertThat(time()).isEqualTo("files_play_failed");
    }

    /** The service of the player was started anew: the film has failed, and with the picture it is opened once more. */
    @Test public void afterAFailureItPlaysWhenThePictureComesBack() {
        picture();
        ReflectionHelpers.<Handler>getField(film, "mWork").post(() ->
                shadowOf(ReflectionHelpers.<MediaPlayer>getField(film, "mPlayer")).invokeErrorListener(MediaPlayer.MEDIA_ERROR_SERVER_DIED, 0));
        AppProcess.settle();
        assertThat(time()).isEqualTo("files_play_failed");
        hidden();
        player.restart().resume();
        picture();
        assertThat(film.isPlaying()).isTrue();
        assertThat(time()).isEqualTo("0:00 / 1:40");
        key(KeyEvent.KEYCODE_DPAD_CENTER);
        AppProcess.settle();
        assertThat(film.isPlaying()).isFalse();
    }

    // ------------------------------------------------------------------ the sound service hangs

    /** From now on this call hangs, and the thread of the player with it. */
    private void hangsIn(String call) {
        AppProcess.threadsRun();
        Sound.hangs = call;
    }

    private static void later(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    /** The report of a G0118: OK after a pause, and the start never came back. */
    @Test public void aStartThatNeverAnswers() {
        picture();
        key(KeyEvent.KEYCODE_DPAD_CENTER);
        AppProcess.settle();
        assertThat(film.isPlaying()).isFalse();
        hangsIn("start");
        key(KeyEvent.KEYCODE_DPAD_CENTER);
        await(Sound.hung);
        later(FilmView.ANSWER_MS - 1_000);
        assertThat(time()).isEqualTo("0:00 / 1:40");
        later(1_000);
        assertThat(time()).isEqualTo("files_play_silent");
        key(KeyEvent.KEYCODE_DPAD_CENTER);
        key(KeyEvent.KEYCODE_DPAD_RIGHT);
        key(KeyEvent.KEYCODE_DPAD_UP);
        later(20_000);
        assertThat(time()).isEqualTo("files_play_silent");
        leave();
    }

    /** Before anything is said too, and while the film is not open yet. */
    @Test public void backAtOnce() {
        hangsIn("open");
        for (SurfaceHolder.Callback c : callbacks()) c.surfaceCreated(film.getHolder());
        await(Sound.hung);
        leave();
    }

    /** The file is open, and the first question to the film never comes back. Nobody has touched the remote. */
    @Test public void aFilmThatHangsBeforeItIsReady() {
        hangsIn("playing");
        for (SurfaceHolder.Callback c : callbacks()) c.surfaceCreated(film.getHolder());
        await(Sound.hung);
        later(500);
        assertThat(time()).isEmpty();
        later(FilmView.ANSWER_MS);
        assertThat(time()).isEqualTo("files_play_silent");
        leave();
    }

    /** BACK, and everything that Android does with the screen after it. */
    private void leave() {
        player.get().onBackPressed();
        assertThat(player.get().isFinishing()).isTrue();
        player.pause().stop();
        noPicture();
        player.destroy();
        assertThat(Sound.answer.getCount()).isEqualTo(1);        // nobody has waited for it
        Thread thread = ReflectionHelpers.<Handler>getField(film, "mWork").getLooper().getThread();
        assertThat(thread.isAlive()).isTrue();
        Sound.answer.countDown();
        try {
            thread.join(TimeUnit.MINUTES.toMillis(1));
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
        assertThat(thread.isAlive()).isFalse();                  // the player is let go of as soon as it can be
        assertThat(ReflectionHelpers.<Object>getField(film, "mPlayer")).isNull();
    }

    /** It hangs in the middle of the film while nobody touches the remote, and comes back by itself. */
    @Test public void aPlayerThatAnswersAgain() {
        picture();
        AppProcess.run(10_000, 500);
        hangsIn("position");
        later(500);
        await(Sound.hung);
        later(FilmView.ANSWER_MS);
        assertThat(time()).isEqualTo("files_play_silent");
        Sound.hangs = null;
        Sound.answer.countDown();
        CountDownLatch behind = new CountDownLatch(1);
        ReflectionHelpers.<Handler>getField(film, "mWork").post(behind::countDown);
        await(behind);
        later(0);
        assertThat(time()).startsWith("0:1");
        assertThat(film.isPlaying()).isTrue();
    }
}
