// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.miracast.core;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import com.google.common.collect.Range;

import org.junit.jupiter.api.Test;

/** A speaker that waits for more than the receiver ever gives it stays silent for the whole session. */
class SoundQueueTest {
    /** The rates of the two formats, and the buffers from a small sound chip to a slow one. The Z9X HB has 13848 frames. */
    @Test
    void theSpeakerAlwaysStarts() {
        for (int rate : new int[] {8000, 44100, 48000}) {
            for (int buffer : new int[] {1, 480, 4800, 13848, 48000}) {
                int start = SoundQueue.start(rate, buffer);
                assertWithMessage(rate + " Hz, " + buffer).that(start).isIn(Range.closed(1, buffer));
                assertThat(SoundQueue.most(rate, start)).isGreaterThan(start);
            }
        }
    }

    @Test
    void theSoundStaysCloseToThePicture() {
        assertThat(SoundQueue.start(48000, 13848)).isEqualTo(4800);
        assertThat(SoundQueue.most(48000, 4800)).isEqualTo(12000);
    }

    /** A projector that does not take the threshold waits for its whole buffer, and gets it. */
    @Test
    void aFullBufferIsReachedWhereAndroidWaitsForIt() {
        assertThat(SoundQueue.most(48000, 13848)).isEqualTo(13848 + 2400);
    }
}
