// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

/** The lock of the install: when other apps have to ignore their keys, and when a root side that died gives them back. The keys of the screens are in InstallKeysTest. */
final class InstallLockTest {
    @Test
    void onlyATrialThatWritesIsWriting() {
        assertThat(InstallLock.writing("1", "installing")).isTrue();
        for (String state : new String[] {"", "checking", "ready", "blocked", "done", "dry_done", "failed", "failed_stock_safe", "Installing", "installing ", null})
            assertWithMessage("state " + state).that(InstallLock.writing("1", state)).isFalse();
        for (String trial : new String[] {"", "0", "true", "11", null})
            assertWithMessage("ro.gsid.image_running=" + trial).that(InstallLock.writing(trial, "installing")).isFalse();
    }

    /** Home and the projector app read the same names */
    @Test
    void theNamesThatOtherAppsRead() {
        assertThat(InstallLock.STATE_PROP + " " + InstallLock.WRITING + " " + InstallLock.DONE + " " + InstallLock.BEAT_PROP)
                .isEqualTo("sys.lumen.dsu.state installing done sys.lumen.dsu.beat");
        assertThat(InstallLock.STALE_MSG.length()).isAtMost(Device.PROP_VALUE_MAX);
    }

    /** a few slow beats are no death, and a dead root side gives the keys back within a minute */
    @Test
    void theLimitOfTheSilence() {
        assertThat(InstallLock.STALE_MS).isAtLeast(10 * InstallLock.BEAT_MS);
        assertThat(InstallLock.STALE_MS).isAtMost(60_000);
    }

    @Test
    void theSilenceCountsFromTheLastBeat() {
        long limit = InstallLock.STALE_MS;
        InstallLock.Watch w = new InstallLock.Watch();
        assertThat(w.stale("old", 0)).isFalse();
        assertThat(w.stale("new", limit - 10)).isFalse();
        assertThat(w.stale("new", 2 * limit - 11)).isFalse();
        assertThat(w.stale("new", 2 * limit - 10)).isTrue();
        assertThat(w.stale("again", 2 * limit)).isFalse();
        InstallLock.Watch zero = new InstallLock.Watch();
        assertThat(zero.stale("old", 0)).isFalse();
        assertThat(zero.stale("old", limit)).isTrue();
    }

    @Test
    void aRootSideThatNeverStarted() {
        for (String none : new String[] {"", null}) {
            InstallLock.Watch w = new InstallLock.Watch();
            assertThat(w.stale(none, 5)).isFalse();
            assertThat(w.stale(none, 5 + InstallLock.STALE_MS - 1)).isFalse();
            assertThat(w.stale("", 5 + InstallLock.STALE_MS)).isTrue();
        }
    }

    /** every beat is new, one that cannot be told does not end them, and they never keep the root side alive */
    @Test
    void theBeats() throws Exception {
        LinkedBlockingQueue<String> got = new LinkedBlockingQueue<>();
        Thread t = InstallLock.beat(v -> {
            got.add(v);
            if (got.size() == 1) throw new IllegalStateException("setprop failed");
        }, 5);
        assertThat(t.isDaemon()).isTrue();
        HashSet<String> seen = new HashSet<>();
        for (int i = 0; i < 4; i++) {
            String beat = got.poll(30, TimeUnit.SECONDS);
            assertThat(beat).isNotNull();
            assertWithMessage("the beat again: " + beat).that(seen.add(beat)).isTrue();
        }
        t.interrupt();
        t.join(30_000);
        assertThat(t.isAlive()).isFalse();
    }

    /** by the numbers of the remote: on the progress screen only the volume passes, on the last one also what is needed to press Restart */
    @Test
    void whichKeysPass() {
        List<Integer> volume = Arrays.asList(24, 25, 164), press = Arrays.asList(19, 20, 21, 22, 23, 66, 160);
        for (int key = 0; key < 400; key++) {
            assertWithMessage("progress, key " + key).that(InstallLock.eats("progress", key)).isEqualTo(!volume.contains(key));
            assertWithMessage("done, key " + key).that(InstallLock.eats("done", key)).isEqualTo(!volume.contains(key) && !press.contains(key));
            for (String other : new String[] {"offer", "failed", "", null}) assertWithMessage(other + ", key " + key).that(InstallLock.eats(other, key)).isFalse();
        }
    }
}
