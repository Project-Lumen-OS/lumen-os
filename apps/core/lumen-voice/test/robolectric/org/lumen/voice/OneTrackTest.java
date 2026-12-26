// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.voice;

import static com.google.common.truth.Truth.assertThat;

import android.media.AudioAttributes;
import android.media.AudioTrack;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;

/** A sound of the assistant gives its track back, however it ends. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = OneTrackTest.Track.class)
public final class OneTrackTest {
    @Implements(AudioTrack.class)
    public static class Track {
        static int plays, released;
        static boolean refuses;
        static AudioTrack last;
        static AudioTrack.OnPlaybackPositionUpdateListener end;

        @RealObject private AudioTrack track;

        @Implementation protected void setPlaybackPositionUpdateListener(AudioTrack.OnPlaybackPositionUpdateListener l, android.os.Handler h) { end = l; }

        @Implementation protected void play() {
            if (refuses) throw new IllegalStateException("no output");
            plays++;
            last = track;
        }

        @Implementation protected void release() { released++; }
    }

    private final OneTrack sound = new OneTrack("test", AudioAttributes.USAGE_ASSISTANT, AudioAttributes.CONTENT_TYPE_SPEECH, 24_000);

    @Before public void nothingPlayed() {
        Track.plays = Track.released = 0;
        Track.refuses = false;
    }

    @Test public void theEndOfAPhraseGivesItsTrackBack() {
        sound.play(new byte[4_800]);
        assertThat(Track.released).isEqualTo(0);
        Track.end.onMarkerReached(Track.last);
        assertThat(Track.released).isEqualTo(1);
        sound.drop();
        assertThat(Track.released).isEqualTo(1);
    }

    @Test public void theNextPhraseTakesThePlaceOfTheOneBefore() {
        sound.play(new byte[4_800]);
        AudioTrack first = Track.last;
        sound.play(new byte[4_800]);
        assertThat(Track.plays).isEqualTo(2);
        assertThat(Track.released).isEqualTo(1);
        Track.end.onMarkerReached(first);                                                // late: the new one plays on
        assertThat(Track.released).isEqualTo(1);
        sound.drop();
        assertThat(Track.released).isEqualTo(2);
    }

    @Test public void aTrackThatDoesNotPlayIsGivenBackToo() {
        Track.refuses = true;
        sound.play(new byte[4_800]);
        assertThat(Track.released).isEqualTo(1);
    }
}
