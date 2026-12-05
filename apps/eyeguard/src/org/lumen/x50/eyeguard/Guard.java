// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

/**
 * When to run the fail-safe and what to tell the user (pure, host-tested with a fake clock). Used from the watch
 * thread only: {@link #tick} on every poll of the drawer state, {@link #done} with each result of {@link Enforce#run}
 * (which runs on the HAL thread; at most one at a time). No vendor setting is ever written (gsi-stock analysis
 * the design notes): the only action is this app's own full-screen cover.
 *
 * An episode starts when the drawer state becomes unsafe (NuiState.unsafe: missing, bad, set-up failure, exited, not
 * running after boot, unknown). The check reads the eye-protection mode: the full-screen mode chosen by the user needs
 * no drawer (the episode just rechecks every {@link #RECHECK_MS}); anything else (eye follow, an unknown value, no
 * answer) turns the episode into a blank episode ({@link GuardNotice#BLANKED_MASK}). A check still running after
 * {@link #STUCK_MS} is not repeated (one HAL call in flight at most). When the drawer is back (OK) a drawer-only
 * episode ends.
 *
 * Human detection not armed ({@link Armed#notArmed}, also with a running drawer) starts an episode as well, or turns
 * the running one into a blank episode: every check from then on is {@link Enforce#run} with blank (the cover on), a
 * check started before that does not count, and the user is told once that the picture was turned off
 * ({@link GuardNotice#BLANKED}). A blank check that fails {@link #FAIL_NOTICE_AFTER} times in a row or sticks is
 * told as {@link GuardNotice#FAILED}; it is retried after {@link #RETRY_MS}. Notices wait until {@link #NOTICE_DELAY_MS}
 * after sys.boot_completed was first seen; the blank itself never waits. PENDING does not blank (the picture may stay
 * during the boot, as on stock) and does not end a blank. The first read of the blank
 * ({@link Enforce.Outcome#lightBefore}) is kept.
 *
 * Eye protection switched off by the user ({@link Armed#off}): nothing to guard, as on stock (the vendor detects
 * nobody, the picture stays on, newsettings asked first with its warning). No episode starts, not even for a missing
 * drawer, a running drawer-only episode ends, and a blank ends through the restore below like an armed one. No card
 * asks to switch protection on again: that is the user's choice in the menu.
 *
 * Restore: a blank episode ends only when human detection is ARMED and the drawer OK, or protection is off, on
 * {@link #RESTORE_AFTER} consecutive ticks; then one restore check ({@link Enforce#restore} with the kept value) runs
 * instead of the blank check. When it succeeds and that still holds, the blank is over: a blank notice not shown yet
 * is dropped, a shown one is dismissed ({@link Step#dismiss}), the episode ends, and a later NOT_ARMED blanks again
 * (and tells again). When it fails, or detection was lost while it ran, the blank check runs at once and the next
 * restore waits {@link #RECHECK_MS}.
 *
 * A shown BLANKED card that promised the picture back by itself ({@link BlankCause#DETECTOR_RESTARTED}: one detector
 * restart) is told again when a later NOT_ARMED tick of the same blank names another reason (the detector kept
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

    /** What the watch thread does now: start a check, show a notice (with the state that caused it). */
    static final class Step {
        static final Step NONE = new Step(false, false, false, null, null, null, BlankCause.NONE, false);

        final boolean check;
        /** the check must also turn the light off (Enforce.run with blank) */
        final boolean blank;
        /** the check is the restore (Enforce.restore with {@link #lightBefore}) */
        final boolean restore;
        /** restore: the light value read before the blank (null: never read) */
        final Boolean lightBefore;
        final GuardNotice notice;
        final NuiState reason;
        /** a BLANKED notice: why detection is not armed (the latest reason), NONE with every other step */
        final BlankCause cause;
        /** the blank is over: close a BLANKED notice that is still on screen */
        final boolean dismiss;

        Step(boolean check, boolean blank, boolean restore, Boolean lightBefore, GuardNotice notice, NuiState reason,
             BlankCause cause, boolean dismiss) {
            this.check = check;
            this.blank = blank;
            this.restore = restore;
            this.lightBefore = lightBefore;
            this.notice = notice;
            this.reason = reason;
            this.cause = cause;
            this.dismiss = dismiss;
        }
    }

    private boolean episode;
    private boolean inFlight;
    private long inFlightSince;
    private long nextCheckAt;
    private int failures;
    private boolean confirmedSafe;
    private boolean failedTold;
    private GuardNotice pending;
    private NuiState pendingReason;
    private NuiState current;
    private long bootSeenAt = -1;
    private boolean blank;
    private boolean inFlightBlank;
    private boolean blankTold;
    private Boolean lightBefore;
    private int armedStreak;
    /** the blank notice of this episode (BLANKED or BLANKED_MASK) */
    private GuardNotice blankWhy = GuardNotice.BLANKED;
    private boolean inFlightRestore;
    private long restoreNotBefore;
    /** the reason of the latest NOT_ARMED tick: what a BLANKED notice names */
    private BlankCause cause = BlankCause.NONE;
    /** the reason the shown BLANKED card names (NONE: none shown in this blank) */
    private BlankCause toldCause = BlankCause.NONE;
    /** the latest tick saw eye protection switched off (a drawer check finishing then blanks nothing) */
    private boolean offNow;

    /** Drawer state only (detection taken as armed). */
    Step tick(NuiState s, boolean bootCompleted, long now) {
        return tick(s, null, bootCompleted, now);
    }

    Step tick(NuiState s, Armed d, boolean bootCompleted, long now) {
        current = s;
        if (bootCompleted && bootSeenAt < 0) bootSeenAt = now;
        boolean check = false;
        boolean off = d != null && d.off();
        boolean needBlank = d != null && d.notArmed();
        if (needBlank) cause = d.cause;
        // the card promised the picture back by itself (one detector restart) and the reason changed since: tell again
        if (needBlank && blank && blankTold && pending == null && toldCause == BlankCause.DETECTOR_RESTARTED
                && cause != toldCause) {
            pending = GuardNotice.BLANKED;
            pendingReason = s;
        }
        if (blank) armedStreak = off || d != null && d.armed() && s.kind == NuiKind.OK ? armedStreak + 1 : 0;
        if (!off && (s.unsafe() || needBlank) || blank) {
            if (!episode) {
                episode = true;
                failures = 0;
                confirmedSafe = false;
                failedTold = false;
                nextCheckAt = now;
            }
            if (needBlank && !blank) startBlank(GuardNotice.BLANKED, now);
            if (inFlight) {
                if (now - inFlightSince >= STUCK_MS) failed();
            } else if (blank && armedStreak >= RESTORE_AFTER && now >= restoreNotBefore) {
                inFlight = true;
                inFlightSince = now;
                inFlightBlank = false;
                inFlightRestore = true;
                check = true;
            } else if (now >= nextCheckAt) {
                inFlight = true;
                inFlightSince = now;
                inFlightBlank = blank;
                inFlightRestore = false;
                check = true;
            }
        } else if ((off || s.kind == NuiKind.OK) && episode) {
            episode = false;
            if (pending == GuardNotice.FAILED) pending = null;
        }
        offNow = off;
        return step(check, now, false);
    }

    Step done(Enforce.Outcome o, long now) {
        inFlight = false;
        boolean ok = o.result == EnforceResult.ALREADY_SAFE || o.result == EnforceResult.SWITCHED;
        if (inFlightRestore) {
            inFlightRestore = false;
            if (ok && blank && armedStreak >= RESTORE_AFTER) {
                blank = false;
                blankTold = false;
                lightBefore = null;
                armedStreak = 0;
                episode = false;
                if (pending != null) {
                    pending = null;
                    pendingReason = null;
                }
                return step(false, now, true);
            }
            // failed, or detection lost while it ran: back to the blank at once, the next restore a minute later
            if (!ok) restoreNotBefore = now + RECHECK_MS;
            nextCheckAt = now;
            return step(false, now, false);
        }
        if (inFlightBlank && lightBefore == null && o.lightBefore != null) lightBefore = o.lightBefore;
        if (blank && !inFlightBlank) {
            // a check without the blank finished after the blank became necessary: run the blank one at once
            nextCheckAt = now;
            return step(false, now, false);
        }
        if (ok && blank) {
            failures = 0;
            confirmedSafe = true;
            nextCheckAt = now + RECHECK_MS;
            if (!blankTold) {
                blankTold = true;
                pending = blankWhy;
                pendingReason = current;
            }
            return step(false, now, false);
        }
        if (!inFlightBlank && !blank) {
            if (o.result == EnforceResult.ALREADY_SAFE) {
                // the full-screen mode is the user's choice: no drawer needed
                failures = 0;
                confirmedSafe = true;
                nextCheckAt = now + RECHECK_MS;
            } else if (!offNow) {
                // eye follow (or no answer) while no mask can be drawn: cover the picture, fail closed
                startBlank(GuardNotice.BLANKED_MASK, now);
            }
            return step(false, now, false);
        }
        // a blank check that did not confirm the cover
        if (o.result == EnforceResult.NOT_ACCEPTED) confirmedSafe = false;
        failures++;
        nextCheckAt = now + RETRY_MS[Math.min(failures, RETRY_MS.length) - 1];
        if (failures >= FAIL_NOTICE_AFTER) failed();
        return step(false, now, false);
    }

    private void startBlank(GuardNotice why, long now) {
        blank = true;
        blankWhy = why;
        failures = 0;
        confirmedSafe = false;
        failedTold = false;
        nextCheckAt = now;
        armedStreak = 0;
    }

    /**
     * True while the cover must be kept on screen (the watch puts it back when another window hid it): a blank episode
     * whose cover was confirmed, except while its restore runs.
     */
    boolean coverWanted() {
        return blank && confirmedSafe && !(inFlight && inFlightRestore);
    }

    /** True while a check is running (the watch thread never starts a second one). */
    boolean busy() {
        return inFlight;
    }

    /** True while the picture is to be kept off (a blank episode). */
    boolean blanked() {
        return blank;
    }

    private void failed() {
        if (!episode || confirmedSafe || failedTold) return;
        failedTold = true;
        if (pending == null) {
            pending = GuardNotice.FAILED;
            pendingReason = current;
        }
    }

    private Step step(boolean check, long now, boolean dismiss) {
        GuardNotice n = null;
        NuiState why = null;
        if (pending != null && bootSeenAt >= 0 && now - bootSeenAt >= NOTICE_DELAY_MS) {
            n = pending;
            why = pendingReason;
            pending = null;
            pendingReason = null;
        }
        if (n == GuardNotice.BLANKED) toldCause = cause;
        if (!check && n == null && !dismiss) return Step.NONE;
        boolean r = check && inFlightRestore;
        return new Step(check, check && inFlightBlank, r, r ? lightBefore : null, n, why,
                n == GuardNotice.BLANKED ? cause : BlankCause.NONE, dismiss);
    }
}
