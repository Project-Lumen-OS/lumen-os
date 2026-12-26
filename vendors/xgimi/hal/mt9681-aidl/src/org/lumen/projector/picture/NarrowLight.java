// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

/**
 * The light level at the stops of the iris where the stock forces it: what the light and the iris row ask of the part iris-light ({@code IrisLight}).
 * Without that part the stock rule stands and nobody asks.
 */
public interface NarrowLight {
    /** Whether this unit can offer the option; {@code bootModel} null: the model has no row for it. */
    boolean offer(String bootModel);

    /** The user has the option on. */
    boolean on();

    /** The level may be another one than the stock's while the iris stands at {@code iris}. */
    boolean free(PicturePageHal h, int iris) throws Exception;

    /** The level that the light has at {@code iris}, and the highest one that the user may take there. */
    int shown(int iris);
    int top(int iris);

    int lightSend(PicturePageHal h, int level, boolean boost) throws Exception;
    int irisSend(PicturePageHal h, int iris, boolean boost) throws Exception;
    boolean optionSet(PicturePageHal h, boolean want, boolean boost) throws Exception;

    /** It holds a level of the user, and {@code iris} is a stop where the vendor would force its own. */
    boolean holding();
    boolean narrow(int iris);

    /** Puts the level back that the vendor may have forced (org.lumen.aipq.PictureHold: WRITTEN, FAILED or nothing to do). */
    int check(PicturePageHal h, boolean boost) throws Exception;
}
