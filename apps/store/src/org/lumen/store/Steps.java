// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

/**
 * The steps of an install or update as its page shows them (plain Java, host tested): download, the Lumen signature
 * check, Android's install, the menu row; which one runs, which are done, how far the bar is, and which step a failed
 * operation stopped at (StoreView.Op.Why). The Engine checks the file right after the download, so the check is done
 * once the install runs; the row is there once Android reports the package installed (the card is no longer running).
 */
final class Steps {
    enum Step { DOWNLOAD, CHECK, INSTALL, ROW }

    /** How a step shows: done (check mark), now (turning), waiting (clock), failed. */
    enum Mark { DONE, NOW, WAITING, FAILED }

    static final int COUNT = Step.values().length;

    /** The steps of an entry's install: a module's four, an app's three (it has no menu row: format 4 apps). */
    static java.util.List<Step> of(boolean row) {
        java.util.List<Step> out = new java.util.ArrayList<>(java.util.Arrays.asList(Step.values()));
        if (!row) out.remove(Step.ROW);
        return out;
    }

    /** How many steps {@link #of} gives ("step N of COUNT"). */
    static int count(boolean row) {
        return of(row).size();
    }

    /** Where the bar is at the start of each step (the download takes most of the time). */
    private static final float[] AT = {0f, 0.55f, 0.6f, 0.9f};
    /** Where the bar stands while Android installs (it reports no progress). */
    static final float INSTALLING = 0.7f;

    private Steps() {}

    /** The step that runs (or stopped) for an item; null when it shows no steps (installed, removing, offered). */
    static Step now(StoreView.Item it) {
        switch (it.line) {
            case DOWNLOADING: return Step.DOWNLOAD;
            case INSTALLING: return Step.INSTALL;
            case FAILED: return failedAt(it.why);
            default: return null;
        }
    }

    /** The step a failed operation stopped at; null for a failed removal (no steps). */
    static Step failedAt(StoreView.Op.Why why) {
        switch (why) {
            case DOWNLOAD: return Step.DOWNLOAD;
            case CHECK: return Step.CHECK;
            case INSTALL: return Step.INSTALL;
            default: return null;
        }
    }

    /** How {@code s} shows while {@code now} runs (or stopped, {@code failed}). */
    static Mark mark(Step s, Step now, boolean failed) {
        if (now == null) return Mark.WAITING;
        if (s.ordinal() < now.ordinal()) return Mark.DONE;
        if (s == now) return failed ? Mark.FAILED : Mark.NOW;
        return Mark.WAITING;
    }

    /** "step N of COUNT": N of {@code now} (1 based). */
    static int number(Step now) {
        return now.ordinal() + 1;
    }

    /** The bar 0..1: the download's share by its percent, then the fixed point of each later step. */
    static float progress(StoreView.Item it) {
        Step s = now(it);
        if (s == null) return 0f;
        if (s == Step.DOWNLOAD) return AT[1] * Math.max(0, Math.min(100, it.percent)) / 100f;
        if (s == Step.INSTALL && it.line == StoreView.Line.INSTALLING) return INSTALLING;
        return AT[s.ordinal()];
    }
}
