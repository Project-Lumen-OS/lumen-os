// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/**
 * What waits for the end of the autofocus: it runs when the card closes, at the end of an autofocus without a card, or after a while,
 * whichever is first, and never twice.
 */
public final class AfAfterTest {
    private static Runnable named(String n) {
        return new Runnable() {
            @Override public void run() {}
            @Override public String toString() { return n; }
        };
    }

    private static final Runnable BACK = named("back"), RESTORE = named("restore"), OTHER = named("other");

    /** As a Z9X HB reports it: 12, 5 and 18, and no card. */
    @Test void withoutACardItRunsAtTheEndOfTheAutofocus() {
        AfAfter q = new AfAfter();
        assertWithMessage("queue arms the timer").that(q.queue(BACK)).isTrue();
        assertWithMessage("event 330").that(q.focusEvent(330)).isNull();
        assertWithMessage("event 12").that(q.focusEvent(12)).isNull();
        assertWithMessage("event 5").that(q.focusEvent(5)).isEqualTo(BACK);
        assertWithMessage("event 18 after").that(q.focusEvent(18)).isNull();
        assertWithMessage("timer after").that(q.noCardTimeout()).isNull();
        assertWithMessage("nothing pending").that(q.hasPending()).isFalse();
    }

    /** The other events change nothing. */
    @Test void eachEndEventAloneReleasesIt() {
        for (int t : new int[] {5, 7, 2, 18}) {
            AfAfter q = new AfAfter();
            q.queue(BACK);
            assertWithMessage("end event " + t).that(q.focusEvent(t)).isEqualTo(BACK);
        }
        for (int t : new int[] {0, 1, 4, 12, 106, 116, 120, 330}) {
            AfAfter q = new AfAfter();
            q.queue(BACK);
            assertWithMessage("not an end event " + t).that(q.focusEvent(t)).isNull();
            assertWithMessage("still pending after " + t).that(q.hasPending()).isTrue();
        }
    }

    /** The ends that the vendor reports under the card do not count. */
    @Test void withACardItRunsWhenTheCardCloses() {
        AfAfter q = new AfAfter();
        q.queue(BACK);
        q.cardShown(null);
        assertWithMessage("18 while card up").that(q.focusEvent(18)).isNull();
        assertWithMessage("timer while card up").that(q.noCardTimeout()).isNull();
        assertWithMessage("close").that(q.cardClosed(false)).isEqualTo(BACK);
        assertWithMessage("event 5 after close").that(q.focusEvent(5)).isNull();
        assertWithMessage("event 18 after close").that(q.focusEvent(18)).isNull();
        assertWithMessage("timer after close").that(q.noCardTimeout()).isNull();
    }

    /** The user has gone on to the manual focus. */
    @Test void afterLeftOrRightOnTheCardNothingComesBack() {
        AfAfter q = new AfAfter();
        q.queue(BACK);
        q.cardShown(null);
        assertWithMessage("manual close").that(q.cardClosed(true)).isNull();
        assertWithMessage("manual then 5").that(q.focusEvent(5)).isNull();
        assertWithMessage("manual then timer").that(q.noCardTimeout()).isNull();
    }

    @Test void anAutofocusThatNeverStartsIsEndedByTheTimer() {
        AfAfter q = new AfAfter();
        q.queue(BACK);
        assertWithMessage("timer").that(q.noCardTimeout()).isEqualTo(BACK);
        assertWithMessage("timer then 5").that(q.focusEvent(5)).isNull();
    }

    /** The ends alone do nothing. */
    @Test void withoutAnActionTheCardBringsItsOwnPanelBack() {
        AfAfter q = new AfAfter();
        assertWithMessage("idle 5").that(q.focusEvent(5)).isNull();
        q.cardShown(RESTORE);
        assertWithMessage("restore on close").that(q.cardClosed(false)).isEqualTo(RESTORE);
    }

    @Test void aQueuedActionWinsOverTheCard() {
        AfAfter q = new AfAfter();
        q.queue(BACK);
        q.cardShown(RESTORE);
        assertWithMessage("queued wins").that(q.cardClosed(false)).isEqualTo(BACK);
    }

    @Test void queuedUnderTheCardItNeedsNoTimer() {
        AfAfter q = new AfAfter();
        q.cardShown(null);
        assertWithMessage("queue during card: no timer").that(q.queue(BACK)).isFalse();
        assertWithMessage("queue during card: close").that(q.cardClosed(false)).isEqualTo(BACK);
    }

    /** And no action clears it. */
    @Test void aLaterActionReplacesTheEarlierOne() {
        AfAfter q = new AfAfter();
        q.queue(BACK);
        q.queue(OTHER);
        assertWithMessage("replaced").that(q.focusEvent(5)).isEqualTo(OTHER);
        q.queue(BACK);
        assertWithMessage("clear arms no timer").that(q.queue(null)).isFalse();
        assertWithMessage("cleared").that(q.focusEvent(5)).isNull();
    }

    @Test void theKeysOfTheCardAreThoseOfTheStock() {
        assertWithMessage("LR manual on event 8").that(AfAfter.leftRightOpensManual(8)).isTrue();
        assertWithMessage("LR no manual on 335").that(AfAfter.leftRightOpensManual(335)).isFalse();
        assertWithMessage("LR no manual on 4").that(AfAfter.leftRightOpensManual(4)).isFalse();
        assertWithMessage("motor key 2092").that(AfAfter.isFocusMotorKey(2092)).isTrue();
        assertWithMessage("motor key 2096").that(AfAfter.isFocusMotorKey(2096)).isTrue();
        assertWithMessage("not motor key 2091").that(AfAfter.isFocusMotorKey(2091)).isFalse();
        assertWithMessage("not motor key DPAD_LEFT").that(AfAfter.isFocusMotorKey(21)).isFalse();
    }
}
