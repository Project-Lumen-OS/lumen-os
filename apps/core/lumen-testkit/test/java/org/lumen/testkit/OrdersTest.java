// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.testkit;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

/** Every order comes once, a lane keeps its own, and the one that breaks a rule is told. */
class OrdersTest {
    /** Two jobs on each of two lanes: 4! / (2! * 2!). */
    @Test void everyOrderComesOnce() {
        Set<String> seen = new HashSet<>();
        int plays = Orders.every(o -> {
            StringBuilder s = new StringBuilder();
            for (String name : new String[] {"a", "b"}) {
                Orders.Lane l = o.lane(name);
                l.execute(() -> s.append(name).append('1'));
                l.execute(() -> s.append(name).append('2'));
            }
            o.end(() -> seen.add(s.toString()));
        });
        assertThat(plays).isEqualTo(6);
        assertThat(seen).containsExactly("a1a2b1b2", "a1b1a2b2", "a1b1b2a2", "b1a1a2b2", "b1a1b2a2", "b1b2a1a2");
    }

    /** What a job gives to a lane waits there like the rest. */
    @Test void aJobMakesNewOnes() {
        Set<String> seen = new HashSet<>();
        Orders.every(o -> {
            StringBuilder s = new StringBuilder();
            Orders.Lane main = o.lane("main"), worker = o.lane("worker"), user = o.lane("user");
            worker.execute(() -> main.execute(() -> s.append("answer ")));
            user.execute(() -> s.append("key "));
            o.end(() -> seen.add(s.toString()));
        });
        assertThat(seen).containsExactly("answer key ", "key answer ");
    }

    @Test void theOrderThatBreaksARuleIsTold() {
        AssertionError e = assertThrows(AssertionError.class, () -> Orders.every(o -> {
            int[] n = {0};
            o.lane("first").execute(() -> n[0] = 1);
            o.lane("second").execute(() -> n[0] = 2);
            o.end(() -> assertThat(n[0]).isEqualTo(2));
        }));
        assertThat(e).hasMessageThat().contains("[second, first]");
        assertThrows(AssertionError.class, () -> Orders.every(o -> {
            int[] n = {0};
            o.lane("one").execute(() -> n[0]++);
            o.always(() -> assertThat(n[0]).isEqualTo(0));
        }));
    }

    @Test void aSceneThatIsTooLargeSaysSo() {
        AssertionError e = assertThrows(AssertionError.class, () -> Orders.every(o -> {
            for (int lane = 0; lane < 10; lane++) o.lane("l" + lane).execute(() -> { });
        }));
        assertThat(e).hasMessageThat().contains("smaller");
    }
}
