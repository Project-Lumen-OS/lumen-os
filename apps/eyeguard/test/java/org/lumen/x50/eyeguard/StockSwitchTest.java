// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

import static com.google.common.truth.Truth.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/** The user's switch for eye protection, which only the vendor keeps: how it is read, and when it was turned on. */
final class StockSwitchTest {
    private final StockSwitch.Status sw = new StockSwitch.Status();
    private final List<String> done = new ArrayList<>();
    private int asked;

    private final StockSwitch.Env env = new StockSwitch.Env() {
        @Override public void sleep(long ms) { done.add("wait " + ms); }

        @Override public void log(String msg) { done.add(msg); }
    };

    /** Reads it from a vendor that loses the first questions. */
    private void read(int lost, boolean on) {
        asked = 0;
        StockSwitch.read(() -> {
            if (++asked <= lost) throw new IllegalStateException("lost");
            return on;
        }, sw, env);
    }

    private static String failed(int n) { return "62 getHumanDetectOnOff failed (" + n + "/5): java.lang.IllegalStateException: lost"; }

    @Test
    void aLostAnswerIsAskedForAgain() {
        assertThat(sw.value).isEqualTo(-1);
        read(2, true);
        assertThat(sw.value).isEqualTo(1);
        assertThat(sw.unreadable).isEqualTo(0);
        assertThat(done).containsExactly(failed(1), "wait 3000", failed(2), "wait 3000").inOrder();
        read(0, false);
        assertThat(sw.value).isEqualTo(0);
        assertThat(done).hasSize(4);
    }

    /** After five lost answers the rules take it for unknown, and each later look asks once. */
    @Test
    void aVendorThatDoesNotAnswerIsAskedFiveTimes() {
        read(0, true);
        read(99, true);
        assertThat(asked).isEqualTo(5);
        assertThat(sw.value).isEqualTo(-1);
        assertThat(sw.unreadable).isEqualTo(5);
        assertThat(done).containsExactly(failed(1), "wait 3000", failed(2), "wait 3000", failed(3), "wait 3000", failed(4), "wait 3000", failed(5)).inOrder();
        read(99, true);
        assertThat(asked).isEqualTo(1);
        assertThat(sw.unreadable).isEqualTo(6);
        read(0, false);
        assertThat(sw.value).isEqualTo(0);
        assertThat(sw.unreadable).isEqualTo(0);
    }

    @Test
    void onlyAChangeFromOffToOnStartsTheDetector() {
        StockSwitch.Edge e = new StockSwitch.Edge();
        e.observe(-1, 1_000);
        e.observe(1, 2_000);                                                       // on since the boot
        assertThat(e.onAt).isEqualTo(-1);
        e.observe(0, 20_000);
        assertThat(e.onAt).isEqualTo(-1);
        e.observe(-1, 21_000);
        e.observe(1, 22_000);
        assertThat(e.onAt).isEqualTo(22_000);
        e.observe(1, 23_000);
        e.observe(-1, 24_000);
        e.observe(1, 25_000);
        e.observe(0, 30_000);
        assertThat(e.onAt).isEqualTo(22_000);
        e.observe(1, 40_000);
        assertThat(e.onAt).isEqualTo(40_000);
    }

    /** The menu writes the property after the vendor's switch, so its change says that there is something to read. */
    @Test
    void aSwitchMovedInTheMenuIsSeenWithinSeconds() {
        assertThat(StockSwitch.propChanged("true", "false")).isTrue();
        assertThat(StockSwitch.propChanged("", "false")).isTrue();
        assertThat(StockSwitch.propChanged("true", null)).isTrue();
        assertThat(StockSwitch.propChanged("true", "true")).isFalse();
        assertThat(StockSwitch.propChanged("", null)).isFalse();
        assertThat(StockSwitch.propChanged(null, "false")).isFalse();              // the first look
        assertThat(StockSwitch.nextDelay(100_000, 130_000)).isEqualTo(2_000);
        assertThat(StockSwitch.nextDelay(129_999, 130_000)).isEqualTo(2_000);
        assertThat(StockSwitch.nextDelay(130_000, 130_000)).isEqualTo(60_000);
        assertThat(StockSwitch.nextDelay(100_000, -1)).isEqualTo(60_000);
    }
}
