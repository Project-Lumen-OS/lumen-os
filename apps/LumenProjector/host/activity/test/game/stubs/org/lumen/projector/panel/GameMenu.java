// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import java.util.function.Consumer;

/**
 * Host stub (apps/LumenProjector/host/activity/test/game): the GameMenu members X50GameIo uses, the same shapes as the module's real
 * class (X50GameTest compares the Snap fields and the Io methods with apps/core/lumen-gamemenu GameMenu.java).
 */
final class GameMenu {
    private GameMenu() {}

    static final class Snap {
        int opt = GmModel.BAD;               // 647
        boolean running;                     // 55 state 0
        int width, height, frameCenti;       // 662 when plausible
        int hdr = -1;                        // 620
        Boolean allm;                        // 310
        int sr = GmModel.BAD;                // 321
        int ar = GmModel.BAD;                // 664 raw
        Integer vrr, pic, dark, snd;         // raw replies of the gated getters, null = no answer
        Integer cs, hdrMode;                 // menu values (GmModel.CS / HDR), null = no answer or not offered now
        Integer fs;                          // FreeSync 0 / 1, null = no answer
    }

    interface Io {
        void read(int port, Consumer<Snap> cb);

        void apply(String key, int value, int port, Snap now, ApplyResult cb);

        void fullFrame(Consumer<Boolean> cb);

        int activePort();

        boolean isConsolePort(int port);

        void gameRunning(Consumer<Boolean> cb);

        void fps(Consumer<Integer> cb);

        default int hdmiPorts() { return 2; }
        default void shift(int op, int port, int top, Consumer<int[]> cb) { cb.accept(null); }
        default Boolean vrrTopSpeed() { return null; }
    }

    interface ApplyResult {
        void done(int rawBack, Snap after);
    }
}
