// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

/**
 * The HAL thread of a projector as {@link GameWrites} uses it. The light, the keystone and the menu wait in the same queue, so
 * a job makes its calls and ends; what has to be waited for is asked again by a later one.
 */
public interface GameLane {
    interface Job {
        void run(GameHal h) throws Exception;
    }

    /** Runs {@code job} on the HAL thread after {@code ms}, or {@code lost} (any thread) when the HAL is away then. */
    void post(String what, long ms, Job job, Runnable lost);

    /** SystemClock.uptimeMillis. */
    long now();

    void log(String line);

    /** Values of the menu have moved without a write of their rows: whoever shows them reads them again. */
    default void moved() {}
}
