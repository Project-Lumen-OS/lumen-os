// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.open;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.content.Intent;
import android.os.Environment;
import android.view.KeyEvent;
import android.widget.VideoView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.files.R;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowVideoView;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.nio.file.Files;

/** A film that is left with HOME or by the sleep of the projector goes on where it was, and nothing plays behind another app. */
@RunWith(RobolectricTestRunner.class)
@Config(shadows = {NamedResources.class, NoVirtualDevices.class})
public final class PlayerTest {
    private ActivityController<PlayerActivity> player;
    private VideoView video;
    private ShadowVideoView screen;

    @Before public void aFilm() throws Exception {
        NamedResources.use(R.class);
        File film = new File(Environment.getExternalStorageDirectory(), "film.mkv");
        film.getParentFile().mkdirs();
        Files.write(film.toPath(), new byte[10]);
        player = Robolectric.buildActivity(PlayerActivity.class, new Intent().putExtra(PlayerActivity.EXTRA_PATH, film.getPath())).setup();
        video = ReflectionHelpers.getField(player.get(), "mVideo");
        screen = shadowOf(video);
        screen.setDuration(100_000);
    }

    private void prepared() { screen.getOnPreparedListener().onPrepared(null); }

    @Test public void itGoesOnWhereItWas() {
        prepared();
        assertThat(video.isPlaying()).isTrue();
        assertThat(video.getCurrentPosition()).isEqualTo(0);
        video.seekTo(42_000);
        player.pause().stop();
        assertThat(video.isPlaying()).isFalse();
        video.seekTo(0);                                         // Android has taken the picture away, the file is opened anew
        player.restart().resume();
        prepared();
        assertThat(video.getCurrentPosition()).isEqualTo(42_000);
        assertThat(video.isPlaying()).isTrue();
    }

    @Test public void behindAnotherAppItDoesNotBegin() {
        player.pause();
        prepared();
        assertThat(video.isPlaying()).isFalse();
        player.resume();
        assertThat(video.isPlaying()).isTrue();
    }

    @Test public void whatTheUserHasPausedStaysPaused() {
        prepared();
        player.get().onKeyDown(KeyEvent.KEYCODE_MEDIA_PAUSE, new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE));
        video.seekTo(5_000);
        player.pause().stop();
        video.seekTo(0);
        player.restart().resume();
        prepared();
        assertThat(video.isPlaying()).isFalse();
        assertThat(video.getCurrentPosition()).isEqualTo(5_000);
    }
}
