// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

/**
 * An option of the user under which Lumen changes a value of the vendor for a while and owes it back: what it keeps in the family's store,
 * written and read back, so that a debt outlives the app. When the value is lent and when it goes back is the rule of each option
 * ({@link GameOriginalFrame}, {@link ThreeDOriginalFrame}, {@link ThreeDBlack}). No vendor call here.
 */
abstract class LentValue {
    static final int ON = 1, NONE = PictureHold.NONE;

    private final PictureHold.Store store;
    private final String option;

    /** {@code store} null: the option reads off and takes nothing. */
    LentValue(PictureHold.Store store, String option) {
        this.store = store;
        this.option = option;
    }

    final int get(String key) { return PictureHold.get(store, key); }

    final boolean put(String key, int v) { return PictureHold.put(store, key, v); }

    /** Whether the option is on (off when nothing is stored). */
    public final boolean on() { return get(option) == ON; }

    /** The option's row: stored and read back (false when the store did not take it). Off keeps what is owed. */
    public boolean option(boolean on) { return put(option, on ? ON : 0); }

    interface Step { int run() throws Exception; }

    /** {@code s}, or {@link PictureHold#FAILED} when the vendor does not answer. */
    static int safely(Step s) {
        try {
            return s.run();
        } catch (Exception e) {
            return PictureHold.FAILED;
        }
    }
}
