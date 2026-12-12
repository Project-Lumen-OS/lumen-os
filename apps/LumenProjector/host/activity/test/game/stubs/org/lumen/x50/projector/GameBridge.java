// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import java.util.function.Consumer;

/** Host stub (apps/LumenProjector/host/activity/test/game): the device bridge is never used on the host (X50GameTest gives a Runner). */
public final class GameBridge {
    private GameBridge() {}

    public interface Job<T> {
        T run(GameHal h, GameSequences.CornerReset reset) throws Exception;
    }

    public static <T> void query(String what, Job<T> j, Consumer<T> cb) { throw new IllegalStateException("host"); }

    public static void later(String what, Job<?> j, long ms) { throw new IllegalStateException("host"); }

    public static int activePort() { throw new IllegalStateException("host"); }

    public static Boolean vrrTopSpeed() { throw new IllegalStateException("host"); }
}
