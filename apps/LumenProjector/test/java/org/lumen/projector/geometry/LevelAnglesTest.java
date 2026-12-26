// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.Test;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.TreeMap;

/** The level angles over a vendor and a clock that the test plays. */
final class LevelAnglesTest {
    /** The calls of the adapter, as they come. */
    private final List<String> calls = new ArrayList<>();
    private final List<String> shown = new ArrayList<>();
    /** What waits for the vendor's thread. */
    private final Queue<LevelAngles.Job> line = new ArrayDeque<>();
    private final TreeMap<Long, List<Runnable>> timers = new TreeMap<>();
    private long now;
    private float[] leans = {1f, 2f};
    private boolean lost;

    private final LevelAngles.Vendor vendor = new LevelAngles.Vendor() {
        @Override public void start() { calls.add("start"); }

        @Override public void beat() { calls.add("beat"); }

        @Override public float[] read() throws IOException {
            calls.add("read");
            if (lost) throw new IOException("lost");
            return leans;
        }

        @Override public void stop() { calls.add("stop"); }
    };

    private final LevelAngles angles = new LevelAngles(line::add, Runnable::run, (r, ms) -> timers.computeIfAbsent(now + ms, t -> new ArrayList<>()).add(r));

    private void vendorWorks() {
        for (LevelAngles.Job j; (j = line.poll()) != null; ) {
            try {
                j.run(vendor);
            } catch (Exception e) {
                assertThat(e).isInstanceOf(IOException.class);
            }
        }
    }

    private void pass(long ms, boolean works) {
        long end = now + ms;
        while (!timers.isEmpty() && timers.firstKey() <= end) {
            now = timers.firstKey();
            timers.pollFirstEntry().getValue().forEach(Runnable::run);
            if (works) vendorWorks();
        }
        now = end;
    }

    private List<String> calls() {
        List<String> out = new ArrayList<>(calls);
        calls.clear();
        return out;
    }

    private void open() {
        angles.onScreen(s -> shown.add(s.get(FeatureId.KEYSTONE_ANGLE_H) + " " + s.get(FeatureId.KEYSTONE_ANGLE_V)));
        vendorWorks();
    }

    @Test
    void theyAreReadWhileTheirPageIsOpenAndNoLonger() {
        angles.onScreen(null);
        vendorWorks();
        assertThat(calls()).isEmpty();
        open();
        assertThat(calls()).containsExactly("start", "read").inOrder();
        assertThat(shown).containsExactly("1.0° 2.0°");
        pass(999, true);
        assertThat(calls()).containsExactly("read");
        pass(1, true);
        assertThat(calls()).containsExactly("read");
        pass(9_000, true);
        List<String> later = calls();
        assertThat(later.stream().filter("beat"::equals).count()).isEqualTo(2);
        assertThat(later.stream().filter("read"::equals).count()).isEqualTo(18);
        angles.onScreen(null);
        vendorWorks();
        assertThat(calls()).containsExactly("stop");
        int last = shown.size();
        pass(20_000, true);
        assertThat(calls()).isEmpty();
        assertThat(shown).hasSize(last);
        assertThat(timers).isEmpty();
    }

    @Test
    void thePageThatOpensAgainIsOneAndNotTwo() {
        open();
        open();
        assertThat(calls()).containsExactly("start", "read", "read").inOrder();
        pass(5_000, true);
        List<String> later = calls();
        assertThat(later.stream().filter("read"::equals).count()).isEqualTo(10);
        assertThat(later.stream().filter("beat"::equals).count()).isEqualTo(1);
    }

    /** The answer of a page that is closed belongs to nobody. */
    @Test
    void anAnswerThatComesTooLateIsNotShown() {
        angles.onScreen(s -> shown.add("late"));
        angles.onScreen(null);
        vendorWorks();
        assertThat(calls()).containsExactly("start", "read", "stop").inOrder();
        assertThat(shown).isEmpty();
        angles.onScreen(s -> shown.add("first"));
        open();
        assertThat(shown).containsExactly("1.0° 2.0°");
    }

    @Test
    void aLostReadIsMadeUpForByTheNextOne() {
        open();
        lost = true;
        pass(1_000, true);
        assertThat(shown).hasSize(1);
        lost = false;
        leans = new float[] {181f, 180f};
        pass(500, true);
        assertThat(shown.get(1)).isEqualTo("-179.0° 180.0°");
    }

    /** A vendor that is slow or away is asked once and not twice in a second for as long as it lasts, and again with the next beat. */
    @Test
    void aVendorThatIsAwayGetsNoPileOfReads() {
        open();
        calls();
        pass(4_900, false);
        assertThat(line).hasSize(1);
        line.clear();
        pass(4_000, false);
        assertThat(line).hasSize(2);
        vendorWorks();
        assertThat(calls()).containsExactly("beat", "read").inOrder();
        assertThat(shown).hasSize(2);
    }

    @Test
    void withoutAReadingThereIsNoAngle() {
        leans = null;
        open();
        assertThat(shown).isEmpty();
        assertThat(LevelAngles.state(new float[0])).isNull();
        assertThat(LevelAngles.state(new float[] {1f})).isNull();
        MenuState s = LevelAngles.state(new float[] {-0.04f, 270f});
        assertThat(s.get(FeatureId.KEYSTONE_ANGLE_H)).isEqualTo("-0.0°");
        assertThat(s.get(FeatureId.KEYSTONE_ANGLE_V)).isEqualTo("-90.0°");
    }
}
