// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.Context;

/** How a family's sleep timer ends, given by its {@link SleepPath}: the notices before the end and the way down. */
public final class TimerStyle {
    /** A notice before the end (lumen-menu SleepTimerNotice). */
    public enum Notice {
        /** A note a minute before the end. */
        ONE_MINUTE(60_000),
        /** Stock PowerDialog.onTick at 300 s left (msg 103): the notice with the button that stops the timer. */
        FIVE_MINUTES(300_000),
        /** Stock PowerDialog.onTick from 10 s left (msg 104): the seconds, with the same button. */
        COUNTDOWN(10_000);

        final long beforeMs;

        Notice(long beforeMs) { this.beforeMs = beforeMs; }
    }

    /** An end that takes a while and that a key may still stop ({@link TimerFade}). Main thread. */
    public interface End {
        /** Begins the way down: 0, or the ms after which to try again when it may not begin now. */
        long begin(Context app);

        boolean running();

        /** The power key: the sleep now. */
        void finish(String why);

        /** Somebody is watching: everything back ({@code why} null: silent). False when the sleep is on its way already. */
        boolean stop(String why);

        /** The projector is asleep: nothing is left to do. */
        void asleep();
    }

    /** What the timer's page says about the end (string resource), 0 for nothing. */
    final int hint;
    /** Null: the sleep at once, as a press of the power key. */
    final End end;
    final Notice[] notices;

    public TimerStyle(int hint, End end, Notice... notices) {
        this.hint = hint;
        this.end = end;
        this.notices = notices;
    }
}
