// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import java.util.List;

/**
 * The steps of an install or update as its page shows them (plain Java, host tested): download, the Lumen signature
 * check, Android's install, the menu row; which one runs, which are done, how far the bar is, and which step a failed
 * operation stopped at (Card.Why). The Engine checks the file right after the download, so the check is done
 * once the install runs; the row is there once Android reports the package installed (the card is no longer running).
 */
final class Steps {
    /** Each with the place of the bar at its start: the download takes most of the time. */
    enum Step {
        DOWNLOAD(0f), CHECK(0.55f), INSTALL(0.6f), ROW(0.9f);

        final float at;

        Step(float at) { this.at = at; }
    }

    /** How a step shows: done (check mark), now (turning), waiting (clock), failed. */
    enum Mark { DONE, NOW, WAITING, FAILED }

    /** The steps of an entry's install: a module's four, an app's three (it has no menu row). */
    static List<Step> of(boolean row) {
        List<Step> all = List.of(Step.values());
        return row ? all : all.subList(0, Step.ROW.ordinal());
    }

    /** Where the bar stands while Android installs (it reports no progress). */
    static final float INSTALLING = 0.7f;

    private Steps() {}

    /** The step that runs (or stopped) for an item; null when it shows no steps (installed, removing, offered). */
    static Step now(Card card) {
        return switch (card.state) {
            case DOWNLOADING -> Step.DOWNLOAD;
            case INSTALLING -> Step.INSTALL;
            case FAILED -> failedAt(card.why);
            default -> null;
        };
    }

    /** The step a failed operation stopped at; null for a failed removal or switch (no steps). */
    static Step failedAt(Card.Why why) {
        return switch (why) {
            case DOWNLOAD, STICK, SPACE -> Step.DOWNLOAD;
            case CHECK -> Step.CHECK;
            case INSTALL -> Step.INSTALL;
            case REMOVE, SWITCH, NONE -> null;
        };
    }

    /** How {@code s} shows while {@code now} runs (or stopped, {@code failed}). */
    static Mark mark(Step s, Step now, boolean failed) {
        if (now == null) return Mark.WAITING;
        if (s.ordinal() < now.ordinal()) return Mark.DONE;
        if (s == now) return failed ? Mark.FAILED : Mark.NOW;
        return Mark.WAITING;
    }

    /** "step N of 4": N of {@code now} (1 based). */
    static int number(Step now) {
        return now.ordinal() + 1;
    }

    /** The bar 0..1: the download's share by its percent, then the fixed point of each later step. */
    static float progress(Card card) {
        Step s = now(card);
        if (s == null) return 0f;
        if (s == Step.DOWNLOAD) return Step.CHECK.at * card.percent / 100f;
        if (s == Step.INSTALL && card.state == Card.State.INSTALLING) return INSTALLING;
        return s.at;
    }
}
