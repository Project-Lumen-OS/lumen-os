// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.dream;

/**
 * The light of a family while a screensaver runs. It only goes down, the level of the user is never replaced, and it comes back
 * also after the process of the app died meanwhile. Whether the light may go down now (a Boost, a dynamic black of the vendor, a
 * lamp that is off) is the family's to say: then it leaves the light alone.
 */
public interface ScreensaverLight {
    /** The levels are those of the stock's light row, 1 to 10. */
    int LEVELS = 10;

    /**
     * Main thread: down to {@code level}, once a run. {@code done} runs on the main thread when the light is down or was left as it is.
     * Nobody waits long for a slow vendor.
     */
    void lower(int level, Runnable done);

    /** Main thread: the light of the user back. Asked at the end of every run, also of one that lowered nothing. */
    void giveBack();
}
