// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

/**
 * How the projector stands: the three choices of the row Projection and the put modes of the vendor behind them. An adapter
 * whose vendor has other numbers translates them. One rule for every family, as the stock ProjectionRepository: Auto is the auto flip
 * alone and shows no orientation; table and ceiling keep front or rear; the rear switch keeps table or ceiling. Only
 * what the vendor says now goes in: with the auto flip on it changes the put mode by itself.
 */
public enum Placement {
    AUTO("auto"), DESK("table"), CEILING("ceiling");

    public static final int FRONT_DESK = 0, FRONT_CEILING = 1, REAR_DESK = 2, REAR_CEILING = 3;
    /** {@link Move#putMode}: no put mode is sent. */
    public static final int STAYS = -1;

    /** The value of the row in the menu, the network API and Lumen Core. */
    public final String token;

    Placement(String token) { this.token = token; }

    /** The choice of a row value, null for any other word. */
    public static Placement of(String token) {
        for (Placement p : values()) if (p.token.equals(token)) return p;
        return null;
    }

    /** The choice to show, null while one of the two was not read or the put mode is none of the four. */
    public static Placement shown(Integer putMode, Boolean autoFlip) {
        if (putMode == null || autoFlip == null) return null;
        return autoFlip ? AUTO : isCeiling(putMode) ? CEILING : isDesk(putMode) ? DESK : null;
    }

    /** {@link #shown} as the row's value. */
    public static String token(Integer putMode, Boolean autoFlip) {
        Placement p = shown(putMode, autoFlip);
        return p == null ? null : p.token;
    }

    /** The rear switch to show, null while unknown. */
    public static Boolean rearShown(Integer putMode) {
        return putMode == null || !isDesk(putMode) && !isCeiling(putMode) ? null : (Boolean) isRear(putMode);
    }

    public static boolean isDesk(int putMode) { return putMode == FRONT_DESK || putMode == REAR_DESK; }

    public static boolean isCeiling(int putMode) { return putMode == FRONT_CEILING || putMode == REAR_CEILING; }

    public static boolean isRear(int putMode) { return putMode == REAR_DESK || putMode == REAR_CEILING; }

    /** The put mode of table or ceiling from the one now: front stays front, anything else is rear (stock). */
    public int putMode(int now) {
        if (this == AUTO) throw new IllegalStateException("auto is no put mode");
        boolean front = now == FRONT_DESK || now == FRONT_CEILING;
        return this == CEILING ? (front ? FRONT_CEILING : REAR_CEILING) : (front ? FRONT_DESK : REAR_DESK);
    }

    /** The put mode of the rear switch from the one now: table stays table, anything else is ceiling (stock). */
    public static int rearPutMode(int now, boolean rear) {
        return isDesk(now) ? (rear ? REAR_DESK : FRONT_DESK) : (rear ? REAR_CEILING : FRONT_CEILING);
    }

    /** What this choice changes; table and ceiling end the auto flip. */
    public Move from(int putMode, boolean autoFlip) {
        if (this == AUTO) return new Move(putMode, STAYS, autoFlip ? null : Boolean.TRUE);
        int to = putMode(putMode);
        if (to == putMode) return new Move(putMode, STAYS, autoFlip ? Boolean.FALSE : null);
        return new Move(putMode, to, Boolean.FALSE);
    }

    /** What the rear switch changes; {@code endsAuto}: this stock also ends the auto flip. */
    public static Move rear(int putMode, boolean rear, boolean endsAuto) {
        int to = rearPutMode(putMode, rear);
        return to == putMode ? new Move(putMode, STAYS, null) : new Move(putMode, to, endsAuto ? Boolean.FALSE : null);
    }

    /** What one choice sends, the auto flip before the put mode. */
    public static final class Move {
        /** The put mode to send, or {@link #STAYS}. */
        public final int putMode;
        /** The auto flip to send, or null. */
        public final Boolean autoFlip;
        private final int before;

        Move(int before, int putMode, Boolean autoFlip) {
            this.before = before;
            this.putMode = putMode;
            this.autoFlip = autoFlip;
        }

        /** The projector already stands so. */
        public boolean nothing() { return putMode == STAYS && autoFlip == null; }

        /** The picture may turn over: the menu asks first. */
        public boolean flips() { return putMode != STAYS || Boolean.TRUE.equals(autoFlip); }

        /** From the table to the ceiling: the stocks also switch the push-pull screen off. */
        public boolean toCeiling() { return putMode != STAYS && isCeiling(putMode) && !isCeiling(before); }

        @Override public String toString() {
            return "put mode " + before + (putMode == STAYS ? "" : " -> " + putMode)
                    + (autoFlip == null ? "" : ", auto flip " + (autoFlip ? "on" : "off"));
        }
    }
}
