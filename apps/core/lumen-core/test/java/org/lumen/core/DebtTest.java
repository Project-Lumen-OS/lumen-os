// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import static com.google.common.truth.Truth.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/** What Core has lent and not got back is tried again until it is back, less and less often, and never beside a try that took its place. */
final class DebtTest {
    private final DvBlackCapTest.Later later = new DvBlackCapTest.Later();
    private final List<Long> pauses = new ArrayList<>();
    private boolean fails = true;
    private final Debt debt = new Debt(later, this::way);

    private void way(long next) {
        pauses.add(next / 1000);
        if (fails) debt.owe(next);
        else debt.paid();
    }

    @Test void thePausesGrowUpToTheLongest() {
        debt.owe(Debt.FIRST_MS);
        assertThat(debt.open()).isTrue();
        assertThat(later.pass(950_000)).containsExactly(5L, 15L, 35L, 75L, 155L, 315L, 615L, 915L).inOrder();
        assertThat(pauses).containsExactly(10L, 20L, 40L, 80L, 160L, 300L, 300L, 300L).inOrder();
        fails = false;
        later.pass(300_000);
        assertThat(debt.open()).isFalse();
        assertThat(later.jobs).isEmpty();
    }

    @Test void whatIsPaidIsNotTriedAgain() {
        debt.owe(1_000);
        debt.paid();
        later.pass(10_000);
        assertThat(pauses).isEmpty();
    }

    /** The first one is due later than the second: only the second runs, once. */
    @Test void aNewTryTakesThePlaceOfTheOneBefore() {
        fails = false;
        debt.owe(8_000);
        debt.owe(3_000);
        later.pass(100_000);
        assertThat(pauses).containsExactly(6L);
    }

    @Test void onceIsOnce() {
        List<String> ran = new ArrayList<>();
        Debt.ONCE.post(() -> ran.add("now"), 0);
        Debt.ONCE.post(() -> ran.add("later"), 1);
        assertThat(ran).containsExactly("now");
    }
}
