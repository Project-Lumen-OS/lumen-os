// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

/** The one thread of {@link GameSession} and {@link GameHold}, never the HAL's ({@link GameLane}): {@link GameThread}, a test's own. */
public interface GameTimer {
    /** Runs {@code r} on the thread after {@code ms}; the same {@code r} that still waits is dropped. Any thread. */
    void later(Runnable r, long ms);

    void drop(Runnable r);
}
