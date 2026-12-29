// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.miracast.core;

/**
 * How much sound may wait in front of the speaker, in frames. Android does not play a track before a part of its buffer is
 * filled, and unless told otherwise that part is all of it. The buffer has the size that the sound chip asks for, 288 ms on
 * the Z9X HB, so a receiver that waits for the speaker at 250 ms never hears it start and drops everything after that.
 */
public final class SoundQueue {
    /** Sound that is there before the first of it is heard. */
    static final int START_MS = 100;
    /** More than this is too far behind the picture. */
    static final int MOST_MS = 250;
    /** The room above the start, for the packets that come while the speaker starts. */
    static final int ROOM_MS = 50;

    private SoundQueue() {}

    /** The frames after which the speaker starts, never more than the buffer holds. */
    public static int start(int rate, int buffer) {
        return Math.max(1, Math.min(buffer, rate * START_MS / 1000));
    }

    /** The most frames that may wait when the speaker starts after {@code start}: always enough for that start. */
    public static long most(int rate, int start) {
        return Math.max((long) rate * MOST_MS / 1000, start + (long) rate * ROOM_MS / 1000);
    }
}
