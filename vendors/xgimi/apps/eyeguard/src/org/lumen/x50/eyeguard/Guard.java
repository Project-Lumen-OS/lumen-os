// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

/**
 * When to run the fail-safe and what to tell the user (pure, host-tested with a fake clock). Used from the watch
 * thread only: {@link #tick} on every poll of the drawer state, {@link #done} with each result of {@link Enforce#run}
 * (which runs on the HAL thread; at most one at a time). No vendor setting is ever written: the only action is this app's own full-screen cover.
 *
 * An episode starts when the drawer state becomes unsafe (NuiState.unsafe: missing, bad, set-up failure, exited, not
 * running after boot, unknown). The check reads the eye-protection mode: the full-screen mode chosen by the user needs
 * no drawer (the episode just rechecks every {@link #RECHECK_MS}); anything else (eye follow, an unknown value, no
 * answer) turns the episode into a blank episode ({@link GuardNotice#BLANKED_MASK}). A check still running after
 * {@link #STUCK_MS} is not repeated (one HAL call in flight at most). When the drawer is back (OK) a drawer-only
 * episode ends.
 *
 * Human detection not armed ({@link Armed#notArmed}, also with a running drawer) starts an episode as well, or turns
 * the running one into a blank episode: every check from then on is {@link Action#COVER}, a
 * check started before that does not count, and the user is told once that the picture was turned off
 * ({@link GuardNotice#BLANKED}). A blank check that fails {@link #FAIL_NOTICE_AFTER} times in a row or sticks is
 * told as {@link GuardNotice#FAILED}; it is retried after {@link #RETRY_MS}. Notices wait until {@link #NOTICE_DELAY_MS}
 * after sys.boot_completed was first seen; the blank itself never waits. PENDING does not blank (the picture may stay
 * during the boot, as on stock) and does not end a blank.
 *
 * Eye protection switched off by the user ({@link Armed#off}): nothing to guard, as on stock (the vendor detects
 * nobody, the picture stays on, newsettings asked first with its warning). No episode starts, not even for a missing
 * drawer, a running drawer-only episode ends, and a blank ends through the restore below like an armed one. No card
 * asks to switch protection on again: that is the user's choice in the menu.
 *
 * Restore: a blank episode ends only when human detection is ARMED and the drawer OK, or protection is off, on
 * {@link #RESTORE_AFTER} consecutive ticks; then one restore check ({@link Action#UNCOVER}) runs
 * instead of the blank check. When it succeeds and that still holds, the blank is over: a blank notice not shown yet
 * is dropped, a shown one is dismissed ({@link Step#dismiss}), the episode ends, and a later NOT_ARMED blanks again
 * (and tells again). When it fails, or detection was lost while it ran, the blank check runs at once and the next
 * restore waits {@link #RECHECK_MS}.
 *
 * A shown BLANKED card that promised the picture back by itself ({@link BlankCause#DETECTOR_RESTARTED}: the detector
 * is coming back) is told again when a later NOT_ARMED tick of the same blank names another reason (the detector kept
 * stopping or did not come back), so the card never keeps a promise that no longer holds.
 */
final class Guard {
    static final long RECHECK_MS = 60_000L;
    static final long[] RETRY_MS = {2_000L, 5_000L, 10_000L, 30_000L, 60_000L};
    static final int FAIL_NOTICE_AFTER = 3;
    static final long STUCK_MS = 15_000L;
    static final long NOTICE_DELAY_MS = 10_000L;
    /** consecutive ticks with detection ARMED and the drawer OK (or protection off) before a blank is undone */
    static final int RESTORE_AFTER = 2;

    /**
     * What the watch thread does now: start this action, show a notice (with the state that caused it, and for BLANKED the latest reason why detection
     * is not armed, NONE otherwise). dismiss: the blank is over, close a notice that is still on screen.
     */
    record Step(Action action, GuardNotice notice, NuiState reason, BlankCause cause, boolean dismiss) {
        static final Step NONE = new Step(Action.NONE, null, null, BlankCause.NONE, false);
    }

    /**
     * What is guarded against now. From each state the ways out are:
     * <pre>
     * NONE    -> DRAWER  the drawer is missing                             tick
     * NONE    -> BLANK   nobody looks for people                           tick
     * DRAWER  -> NONE    the drawer is back, or protection switched off    tick
     * DRAWER  -> BLANK   nobody looks for people                           tick
     *                    the mode that the user has chosen needs a drawer  done(MODE)
     * BLANK   -> NONE    all is well again and the cover is gone           done(UNCOVER)
     * </pre>
     */
    private enum Episode { NONE, DRAWER, BLANK }

    private Episode episode = Episode.NONE;
    /** the action that has been started and has not ended yet, and since when */
    private Action running = Action.NONE;
    private long runningSince;
    private long nextCheckAt;
    private int failures;
    /** the last check found the picture safe */
    private boolean confirmedSafe;
    private boolean failedTold;
    private GuardNotice pending;
    private NuiState pendingReason;
    private NuiState current;
    private long bootSeenAt = -1;
    /** the blank notice of this episode (BLANKED or BLANKED_MASK), and whether it was told */
    private GuardNotice blankWhy = GuardNotice.BLANKED;
    private boolean blankTold;
    /** ticks in a row on which the blank could end */
    private int goodTicks;
    private long restoreNotBefore;
    /** the reason of the latest NOT_ARMED tick: what a BLANKED notice names */
    private BlankCause cause = BlankCause.NONE;
    /** the reason the shown BLANKED card names (NONE: none shown in this blank) */
    private BlankCause toldCause = BlankCause.NONE;
    /** the latest tick saw eye protection switched off (a drawer check finishing then blanks nothing) */
    private boolean off;

    Step tick(NuiState s, Armed d, boolean bootCompleted, long now) {
        current = s;
        off = d.off();
        if (bootCompleted && bootSeenAt < 0) bootSeenAt = now;
        if (d.notArmed()) {
            cause = d.cause;
            takeBackPromise();
        }
        if (blanked()) goodTicks = off || d.armed() && s.ready() ? goodTicks + 1 : 0;

        if (d.notArmed() && !blanked()) startBlank(GuardNotice.BLANKED, now);
        else if (episode == Episode.NONE && s.unsafe() && !off) begin(Episode.DRAWER, now);
        else if (episode == Episode.DRAWER && (off || s.ready())) {
            episode = Episode.NONE;
            if (pending == GuardNotice.FAILED) pending = null;
        }
        return step(episode == Episode.NONE || episode == Episode.DRAWER && !s.unsafe() ? Action.NONE : next(now), now, false);
    }

    /** the action that is due now; one that sticks is told, and not started a second time */
    private Action next(long now) {
        if (running != Action.NONE) {
            if (now - runningSince >= STUCK_MS) failed();
            return Action.NONE;
        }
        if (blanked() && goodTicks >= RESTORE_AFTER && now >= restoreNotBefore) running = Action.UNCOVER;
        else if (now >= nextCheckAt) running = blanked() ? Action.COVER : Action.MODE;
        runningSince = now;
        return running;
    }

    Step done(Enforce.Outcome o, long now) {
        Action ended = running;
        running = Action.NONE;
        switch (ended) {
            case UNCOVER -> { if (uncovered(o, now)) return step(Action.NONE, now, true); }
            case COVER -> covered(o, now);
            default -> modeRead(o, now);
        }
        return step(Action.NONE, now, false);
    }

    /** true: the blank is over */
    private boolean uncovered(Enforce.Outcome o, long now) {
        if (o.safe() && goodTicks >= RESTORE_AFTER) {
            episode = Episode.NONE;
            blankTold = false;
            goodTicks = 0;
            pending = null;
            pendingReason = null;
            return true;
        }
        // failed, or detection lost while it ran: back to the blank at once, the next restore a minute later
        if (!o.safe()) restoreNotBefore = now + RECHECK_MS;
        nextCheckAt = now;
        return false;
    }

    private void covered(Enforce.Outcome o, long now) {
        if (o.safe()) {
            confirmed(now);
            if (blankTold) return;
            blankTold = true;
            tell(blankWhy);
            return;
        }
        if (o.result == EnforceResult.NOT_ACCEPTED) confirmedSafe = false;
        failures++;
        nextCheckAt = now + RETRY_MS[Math.min(failures, RETRY_MS.length) - 1];
        if (failures >= FAIL_NOTICE_AFTER) failed();
    }

    private void modeRead(Enforce.Outcome o, long now) {
        if (blanked()) nextCheckAt = now;                              // the blank became necessary meanwhile: cover at once
        else if (o.result == EnforceResult.ALREADY_SAFE) confirmed(now);   // the full-screen mode is the user's choice: no drawer needed
        else if (!off) startBlank(GuardNotice.BLANKED_MASK, now);      // eye follow (or no answer) while no mask can be drawn: fail closed
    }

    private void confirmed(long now) {
        failures = 0;
        confirmedSafe = true;
        nextCheckAt = now + RECHECK_MS;
    }

    private void begin(Episode e, long now) {
        episode = e;
        failures = 0;
        confirmedSafe = false;
        failedTold = false;
        nextCheckAt = now;
    }

    private void startBlank(GuardNotice why, long now) {
        begin(Episode.BLANK, now);
        blankWhy = why;
        goodTicks = 0;
    }

    /**
     * True while the cover must be kept on screen (the watch puts it back when another window hid it): a blank episode
     * whose cover was confirmed, except while its restore runs.
     */
    boolean coverWanted() { return blanked() && confirmedSafe && running != Action.UNCOVER; }

    /** True while the picture is to be kept off (a blank episode). */
    boolean blanked() { return episode == Episode.BLANK; }

    // ---- what the user is told

    private void tell(GuardNotice n) {
        pending = n;
        pendingReason = current;
    }

    /** the card promised the picture back by itself (the detector is coming back) and the reason changed since: tell again */
    private void takeBackPromise() {
        if (blanked() && blankTold && pending == null && toldCause == BlankCause.DETECTOR_RESTARTED && cause != toldCause) tell(GuardNotice.BLANKED);
    }

    private void failed() {
        if (confirmedSafe || failedTold) return;
        failedTold = true;
        if (pending == null) tell(GuardNotice.FAILED);
    }

    private Step step(Action action, long now, boolean dismiss) {
        GuardNotice n = null;
        NuiState why = null;
        if (pending != null && bootSeenAt >= 0 && now - bootSeenAt >= NOTICE_DELAY_MS) {
            n = pending;
            why = pendingReason;
            pending = null;
            pendingReason = null;
        }
        if (n == GuardNotice.BLANKED) toldCause = cause;
        if (action == Action.NONE && n == null && !dismiss) return Step.NONE;
        return new Step(action, n, why, n == GuardNotice.BLANKED ? cause : BlankCause.NONE, dismiss);
    }
}
