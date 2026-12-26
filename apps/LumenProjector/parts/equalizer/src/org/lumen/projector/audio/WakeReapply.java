// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.audio;

/**
 * When Lumen writes a sound setting of the built-in speaker again after a wake (plain Java).
 *
 * Stock restores the sound settings once per wake. Lumen's settings that this restore can undo are written again ONCE: when
 * a watch of the adapter sees the restore run, or, where nothing reads it, one timer after SCREEN_ON. A second write only
 * when the vendor refused the first.
 */
final class WakeReapply {
    private WakeReapply() {}

    /** The one timer after SCREEN_ON when no watch reports the vendor restore. */
    static final long SCREEN_ON_MS = 3_000;
    /** The one retry after a refused write. */
    static final long RETRY_MS = 3_000;
    /** Outcomes of one write: nothing sent, written, refused by the vendor. */
    static final int NOTHING = 0, WRITTEN = 1, REFUSED = 2;

    /** The delays one SCREEN_ON schedules: none while the vendor watch reports the restore itself, else one. */
    static long[] screenOn(boolean watching) {
        return watching ? new long[0] : new long[] {SCREEN_ON_MS};
    }

    /** A second write only after the vendor refused the first. */
    static boolean retry(int outcome, int attempt) {
        return outcome == REFUSED && attempt == 0;
    }
}
