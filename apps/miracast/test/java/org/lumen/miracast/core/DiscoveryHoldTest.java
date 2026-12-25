// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.miracast.core;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.function.LongPredicate;

import org.junit.jupiter.api.Test;

/** AirPlay plays and the screen mirroring receiver searches for phones: both sides of the lease against one clock, second by second. */
class DiscoveryHoldTest {
    private static final long SECOND = 1000;

    private long now;
    /** Whether a call at this time reaches the receiver. */
    private LongPredicate arrives = t -> true;
    private int calls;
    private Runnable due;
    private long dueAt;

    private final DiscoveryHold receiver = new DiscoveryHold();
    private final DiscoveryHold.Holder airPlay = new DiscoveryHold.Holder(arg -> {
        calls++;
        Long lease = DiscoveryHold.parse(arg);
        assertWithMessage("the receiver understands " + arg).that(lease).isNotNull();
        if (arrives.test(now)) receiver.set(now, lease);
    }, new DiscoveryHold.Holder.Timer() {
        @Override
        public void start(Runnable r, long ms) {
            due = r;
            dueAt = now + ms;
        }

        @Override
        public void stop(Runnable r) {
            if (due == r) due = null;
        }
    });

    /** {@code seconds} go by. @return for how many of them the receiver was free to search */
    private int pass(int seconds) {
        int free = 0;
        for (int i = 0; i < seconds; i++) {
            now += SECOND;
            if (!receiver.held(now)) free++;
            if (due != null && now >= dueAt) {
                Runnable r = due;
                due = null;
                r.run();
            }
        }
        return free;
    }

    @Test
    void noSearchDuringALongFilm() {
        airPlay.hold(true);
        assertThat(receiver.held(now)).isTrue();
        assertThat(pass(3 * 3600)).isEqualTo(0);
    }

    /** The receiver is busy for a moment: every second call gets lost. */
    @Test
    void aLostCallChangesNothing() {
        arrives = t -> calls % 2 == 1;
        airPlay.hold(true);
        assertThat(pass(600)).isEqualTo(0);
    }

    @Test
    void theSearchGoesOnWithTheEndOfTheSession() {
        airPlay.hold(true);
        pass(45);
        airPlay.hold(false);
        assertThat(receiver.held(now)).isFalse();
        int asked = calls;
        assertThat(pass(600)).isEqualTo(600);
        assertWithMessage("calls after the end").that(calls).isEqualTo(asked);
    }

    /** The app is gone without a word: the projector can be found again within a minute and a half. */
    @Test
    void aCrashOfAirPlayFreesTheSearch() {
        airPlay.hold(true);
        pass(300);
        due = null;
        pass(90);
        assertThat(receiver.held(now)).isFalse();
    }

    @Test
    void theSameWordTwiceAsksOnce() {
        airPlay.hold(false);
        assertWithMessage("nothing was held").that(calls).isEqualTo(0);
        airPlay.hold(true);
        airPlay.hold(true);
        assertThat(calls).isEqualTo(1);
        assertThat(pass(29)).isEqualTo(0);
        assertThat(calls).isEqualTo(1);
        airPlay.hold(false);
        airPlay.hold(true);
        assertWithMessage("a new session holds again").that(receiver.held(now)).isTrue();
    }

    /** A receiver of an older image takes no longer lease than this. */
    @Test
    void theReceiverGivesTheWholeLease() {
        assertThat(DiscoveryHold.parse(Long.toString(DiscoveryHold.LEASE_MS))).isEqualTo(DiscoveryHold.LEASE_MS);
    }
}
