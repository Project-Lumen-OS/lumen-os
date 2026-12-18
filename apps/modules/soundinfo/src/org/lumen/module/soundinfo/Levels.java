// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.soundinfo;

/**
 * Level arithmetic of the meters: RMS in dB below full scale, the meter's fall, and a level as a bar of the card. The
 * meters show {@link #RANGE_DB} dB: quieter is an empty bar.
 */
final class Levels {
    /** The meter's range: 0 dBFS at the top, -60 dBFS and below empty. */
    static final int RANGE_DB = 60;
    /** How fast a meter falls back when the sound drops (dB a second); it rises at once. */
    static final float FALL_DB_PER_S = 24f;
    /** Silence, as a level. */
    static final float SILENT = Float.NEGATIVE_INFINITY;

    private Levels() {}

    /** RMS level in dBFS of {@code count} samples whose squares (full scale = 1) add up to {@code sumSquares}. */
    static float rmsDb(double sumSquares, long count) {
        if (count <= 0 || !(sumSquares > 0)) return SILENT;
        return (float) (10.0 * Math.log10(sumSquares / count));
    }

    /** A level in dBFS as a bar of the card: 0 (at or below -RANGE_DB, silent) .. RANGE_DB (0 dBFS and above). */
    static int bar(float db) {
        if (!(db > -RANGE_DB)) return 0;
        if (db >= 0) return RANGE_DB;
        return Math.round(db + RANGE_DB);
    }

    /** The meter after {@code ms} milliseconds: up to {@code db} at once, down no faster than FALL_DB_PER_S. */
    static float fall(float shown, float db, long ms) {
        if (!(db < shown)) return db;
        if (ms <= 0) return shown;
        float floor = shown - FALL_DB_PER_S * ms / 1000f;
        if (floor <= -RANGE_DB) return db > -RANGE_DB ? db : SILENT;
        return Math.max(db, floor);
    }
}
