// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.miracast;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.media.AudioTrack;
import android.os.SystemClock;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.AppProcess;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowAudioTrack;

/** The sound of the mirrored screen reaches the speaker on a sound chip with a large buffer (AudioRenderer). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = SoundTest.Speaker.class)
public final class SoundTest {
    private static final int RATE = 48000, PACKET_MS = 10, PACKET = RATE * PACKET_MS / 1000;

    /** A track of Android: silent until its start threshold is there, by default the whole buffer, then in real time. */
    @Implements(AudioTrack.class)
    public static final class Speaker extends ShadowAudioTrack {
        static boolean takesThreshold;
        static long written, startedAt;
        private long threshold = Long.MAX_VALUE;

        private static long head() { return startedAt < 0 ? 0 : Math.min(written, (SystemClock.uptimeMillis() - startedAt) * RATE / 1000); }

        @Implementation protected int native_setStartThresholdInFrames(int frames) {
            // as android_media_AudioTrack.cpp of Android 14: a refusal never comes back as a number
            if (!takesThreshold) throw new IllegalStateException("Internal error detected in setStartThresholdInFrames() = -38");
            threshold = frames;
            return frames;
        }

        @Implementation @Override protected int getPlaybackHeadPosition() { return (int) head(); }

        @Implementation @Override protected int native_write_byte(byte[] d, int off, int size, int format, boolean blocking) {
            int buffer = native_get_buffer_size_frames(), n = (int) Math.min(size / 4, buffer - (written - head()));
            written += n;
            if (startedAt < 0 && written >= Math.min(threshold, buffer)) startedAt = SystemClock.uptimeMillis();
            return n * 4;
        }
    }

    @Before public void theSoundChipOfTheZ9xHb() {
        ShadowAudioTrack.setMinBufferSize(27696);
        Speaker.takesThreshold = true;
        Speaker.written = 0;
        Speaker.startedAt = -1;
    }

    @After public void nothingStays() { ShadowAudioTrack.resetTest(); }

    /** Five seconds of a film, as fast as it plays. @return how much of it was heard */
    private static long play() {
        AudioRenderer sound = new AudioRenderer();
        for (int ms = 0; ms < 5000; ms += PACKET_MS) {
            sound.pcm(new byte[PACKET * 4], PACKET * 4, RATE, 2);
            AppProcess.run(PACKET_MS, PACKET_MS);
        }
        assertWithMessage(sound.stats()).that(sound.stats()).startsWith("audio dropped=0 ");
        sound.release();
        AppProcess.settle();
        return Speaker.head();
    }

    @Test public void theSoundIsHeard() {
        assertThat(play()).isGreaterThan(RATE * 48L / 10);
    }

    @Test public void theSoundIsHeardWhereTheThresholdIsRefused() {
        Speaker.takesThreshold = false;
        assertThat(play()).isGreaterThan(RATE * 45L / 10);
    }
}
