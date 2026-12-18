// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.ActivityManager;
import android.app.Application;
import android.content.ComponentName;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.media.AudioAttributes;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;

import java.util.Collections;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowMediaController;

/**
 * The production evidence path of the apps card's "Video" line (PlaybackEvidence on Android 14, Robolectric): what the
 * panel asks every tick before it may show the vendor's frame rate. Measured on the maintainer's Flagship: the vendor's
 * GmTvManager 122 keeps answering a valid 24000 after the film was paused or left, so ONLY playback of the video app
 * in front may switch the rate on. Background music (another app's session, a started media player) must never hold
 * the rate of a film that is paused or gone; a music app in front is no video; audio players with no session are no
 * evidence at all.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class PlaybackEvidenceTest {
    private static final String PLAY = "org.example.film";
    private static final String MUSIC = "org.example.music";
    private static final String HOME = "org.lumen.home";
    private static final long FILM_ACTIONS = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
            | PlaybackState.ACTION_SEEK_TO | PlaybackState.ACTION_FAST_FORWARD | PlaybackState.ACTION_REWIND;
    private static final long MUSIC_ACTIONS = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
            | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS;

    private Application app;
    private int n;

    @Before
    public void setUp() {
        app = RuntimeEnvironment.getApplication();
    }

    @SuppressWarnings("deprecation")
    private void front(String pkg) {
        ActivityManager.RunningTaskInfo t = new ActivityManager.RunningTaskInfo();
        t.topActivity = new ComponentName(pkg, pkg + ".MainActivity");
        shadowOf(app.getSystemService(ActivityManager.class)).setTasks(Collections.singletonList(t));
    }

    /** A media session of {@code pkg} in {@code state} with {@code actions}, as the session manager lists it. */
    private void session(String pkg, int state, long actions) {
        session(pkg, state, actions, AudioAttributes.CONTENT_TYPE_UNKNOWN);
    }

    /** The same, its audio attributes saying {@code contentType} (a session that never said: UNKNOWN). */
    private void session(String pkg, int state, long actions, int contentType) {
        MediaController mc = new MediaController(app, new MediaSession(app, "s" + n++).getSessionToken());
        ShadowMediaController sh = shadowOf(mc);
        sh.setPackageName(pkg);
        sh.setPlaybackInfo(new MediaController.PlaybackInfo(MediaController.PlaybackInfo.PLAYBACK_TYPE_LOCAL, 0, 0, 0,
                new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(contentType).build(), null));
        sh.setPlaybackState(new PlaybackState.Builder().setState(state, 0L, state == PlaybackState.STATE_PLAYING ? 1f : 0f)
                .setActions(actions).build());
        shadowOf(app.getSystemService(android.media.session.MediaSessionManager.class)).addController(mc);
    }

    /** Media players of any app that are started right now (the audio manager's list has no package). */
    private void startedPlayers(int contentType) {
        shadowOf(app.getSystemService(android.media.AudioManager.class)).setActivePlaybackConfigurationsFor(
                List.of(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(contentType).build()),
                true);
    }

    @Test
    public void aFilmInFrontThatPlaysIsTheEvidence() {
        front(PLAY);
        session(PLAY, PlaybackState.STATE_PLAYING, FILM_ACTIONS);
        assertWithMessage("the film app in front, its own session playing").that(PlaybackEvidence.playing(app)).isTrue();
    }

    @Test
    public void anyPackageNameInFrontThatPlaysIsTheEvidence() {
        // the evidence knows no app by name: a film app is whatever package is in front with its own session playing
        for (String film : new String[] {"org.example.film", "net.sample.clips", "io.test.cinema.tv"}) {
            shadowOf(app.getSystemService(android.media.session.MediaSessionManager.class)).clearControllers();
            front(film);
            session(film, PlaybackState.STATE_PLAYING, FILM_ACTIONS);
            assertWithMessage(film + " in front, its own session playing").that(PlaybackEvidence.playing(app)).isTrue();
            assertThat(PlaybackEvidence.current(app)).startsWith(film + "/");
        }
    }

    @Test
    public void aFilmInFrontThatPlaysStaysTheEvidenceWithMusicInTheBackground() {
        front(PLAY);
        session(MUSIC, PlaybackState.STATE_PLAYING, MUSIC_ACTIONS);
        session(PLAY, PlaybackState.STATE_PLAYING, FILM_ACTIONS);
        startedPlayers(AudioAttributes.CONTENT_TYPE_MUSIC);
        assertThat(PlaybackEvidence.playing(app)).isTrue();
    }

    @Test
    public void aPausedFilmIsNoEvidenceWhileMusicPlaysInTheBackground() {
        front(PLAY);
        session(PLAY, PlaybackState.STATE_PAUSED, FILM_ACTIONS);
        session(MUSIC, PlaybackState.STATE_PLAYING, MUSIC_ACTIONS);
        startedPlayers(AudioAttributes.CONTENT_TYPE_MUSIC);
        assertWithMessage("the film is paused: the music of another app is not its playback")
                .that(PlaybackEvidence.playing(app)).isFalse();
    }

    @Test
    public void aFilmThatWasLeftIsNoEvidenceWhileMusicPlaysInTheBackground() {
        front(HOME);
        session(PLAY, PlaybackState.STATE_STOPPED, FILM_ACTIONS);
        session(MUSIC, PlaybackState.STATE_PLAYING, MUSIC_ACTIONS);
        startedPlayers(AudioAttributes.CONTENT_TYPE_MUSIC);
        assertWithMessage("Home in front, only music plays").that(PlaybackEvidence.playing(app)).isFalse();
    }

    @Test
    public void aFilmThatKeepsPlayingBehindAnotherAppIsNoEvidenceForIt() {
        front(HOME);
        session(PLAY, PlaybackState.STATE_PLAYING, FILM_ACTIONS);
        assertWithMessage("not the app in front: the rate on screen is not this playback's")
                .that(PlaybackEvidence.playing(app)).isFalse();
    }

    @Test
    public void aMusicAppInFrontIsNoVideo() {
        front(MUSIC);
        session(MUSIC, PlaybackState.STATE_PLAYING, MUSIC_ACTIONS);
        startedPlayers(AudioAttributes.CONTENT_TYPE_MUSIC);
        assertWithMessage("audio plays, no video evidence: unknown").that(PlaybackEvidence.playing(app)).isFalse();
    }

    @Test
    public void startedAudioPlayersWithoutASessionAreNoEvidence() {
        front(PLAY);
        startedPlayers(AudioAttributes.CONTENT_TYPE_MOVIE);
        assertWithMessage("no arbitrary audio fallback").that(PlaybackEvidence.playing(app)).isFalse();
    }

    @Test
    public void nothingReadableIsNoEvidence() {
        assertWithMessage("no task, no session").that(PlaybackEvidence.playing(app)).isFalse();
        session(PLAY, PlaybackState.STATE_PLAYING, FILM_ACTIONS);
        assertWithMessage("a playing session, the app in front unknown").that(PlaybackEvidence.playing(app)).isFalse();
    }

    @Test
    public void aStaleValidAnswerNeverSurvivesAPauseOrLeavingTheFilmWithMusicInTheBackground() {
        // the panel's tick, 500 ms: evidence in, the vendor's answer (valid 24000 even when paused) every 2 s
        front(PLAY);
        session(MUSIC, PlaybackState.STATE_PLAYING, MUSIC_ACTIONS);
        startedPlayers(AudioAttributes.CONTENT_TYPE_MUSIC);
        session(PLAY, PlaybackState.STATE_PLAYING, FILM_ACTIONS);
        LocalVideo v = new LocalVideo();
        long t = 1000;
        v.playback(PlaybackEvidence.playing(app), t);
        v.read(24000, t, t + 10);
        t = 3000;
        v.playback(PlaybackEvidence.playing(app), t);
        v.read(24000, t, t + 10);
        assertThat(v.value(t + 100)).isEqualTo(24000);
        // paused, the music goes on, the vendor still says 24000
        shadowOf(app.getSystemService(android.media.session.MediaSessionManager.class)).clearControllers();
        session(MUSIC, PlaybackState.STATE_PLAYING, MUSIC_ACTIONS);
        session(PLAY, PlaybackState.STATE_PAUSED, FILM_ACTIONS);
        t = 3500;
        v.playback(PlaybackEvidence.playing(app), t);
        assertWithMessage("paused: the old rate is gone at the very next tick").that(v.value(t)).isEqualTo(0);
        t = 5000;
        v.playback(PlaybackEvidence.playing(app), t);
        v.read(24000, t, t + 10);
        v.read(24000, t + 2000, t + 2010);
        assertWithMessage("the stale valid answers of the paused film count for nothing")
                .that(v.value(t + 2100)).isEqualTo(0);
    }

    /** The app is installed with the store category the manifest gave it. */
    private void install(String pkg, int category) {
        PackageInfo pi = new PackageInfo();
        pi.packageName = pkg;
        pi.applicationInfo = new ApplicationInfo();
        pi.applicationInfo.packageName = pkg;
        pi.applicationInfo.category = category;
        shadowOf(app.getPackageManager()).installPackage(pi);
    }

    @Test
    public void whatMakesTheSessionInFrontAVideo() {
        front(MUSIC);
        session(MUSIC, PlaybackState.STATE_PLAYING, MUSIC_ACTIONS, AudioAttributes.CONTENT_TYPE_MOVIE);
        assertWithMessage("content type MOVIE").that(PlaybackEvidence.playing(app)).isTrue();
    }

    @Test
    public void aVideoCategoryAppIsAVideoWithoutSeekActions() {
        install(MUSIC, ApplicationInfo.CATEGORY_VIDEO);
        front(MUSIC);
        session(MUSIC, PlaybackState.STATE_PLAYING, MUSIC_ACTIONS);
        assertThat(PlaybackEvidence.playing(app)).isTrue();
    }

    @Test
    public void fastForwardAloneNeverMakesMusicAVideo() {
        front(MUSIC);
        session(MUSIC, PlaybackState.STATE_PLAYING, FILM_ACTIONS, AudioAttributes.CONTENT_TYPE_MUSIC);
        assertWithMessage("content type MUSIC beats the actions").that(PlaybackEvidence.playing(app)).isFalse();
    }

    @Test
    public void anAudioCategoryAppIsNeverAVideo() {
        install(MUSIC, ApplicationInfo.CATEGORY_AUDIO);
        front(MUSIC);
        session(MUSIC, PlaybackState.STATE_PLAYING, FILM_ACTIONS);
        assertWithMessage("category AUDIO beats the actions").that(PlaybackEvidence.playing(app)).isFalse();
    }

    @Test
    public void aSessionThatSaysNothingOfVideoIsUnknown() {
        front(PLAY);
        session(PLAY, PlaybackState.STATE_PLAYING, MUSIC_ACTIONS);
        assertWithMessage("no movie type, no category, no seeking: not shown").that(PlaybackEvidence.playing(app)).isFalse();
    }

    @Test
    public void bufferingAndStoppedAreNoEvidence() {
        front(PLAY);
        session(PLAY, PlaybackState.STATE_BUFFERING, FILM_ACTIONS);
        assertThat(PlaybackEvidence.playing(app)).isFalse();
        shadowOf(app.getSystemService(android.media.session.MediaSessionManager.class)).clearControllers();
        session(PLAY, PlaybackState.STATE_STOPPED, FILM_ACTIONS);
        assertThat(PlaybackEvidence.playing(app)).isFalse();
    }

    @Test
    public void eachPlaybackHasItsOwnName() {
        front(PLAY);
        session(PLAY, PlaybackState.STATE_PLAYING, FILM_ACTIONS);
        String first = PlaybackEvidence.current(app);
        assertThat(first).startsWith(PLAY + "/");
        // (Robolectric's session tokens carry no binder, so two of its sessions cannot differ here; a real token's
        // identity is the binder's)
        assertWithMessage("the same session names the same playback").that(PlaybackEvidence.current(app)).isEqualTo(first);
        front(MUSIC);
        session(MUSIC, PlaybackState.STATE_PLAYING, FILM_ACTIONS);
        assertWithMessage("another app in front is another playback").that(PlaybackEvidence.current(app)).startsWith(MUSIC + "/");
    }
}
