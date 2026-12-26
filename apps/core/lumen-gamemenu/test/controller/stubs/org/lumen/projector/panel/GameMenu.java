// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import java.util.function.Consumer;

/** Host stub: the GameMenu members GmController uses, same shapes as the real class. */
final class GameMenu {
    static final String TAG = "LumenGameMenu";
    static GmModel.Caps CAPS = new GmModel.Caps();

    private GameMenu() {}

    static final class Snap {
        int opt = GmModel.BAD;
        boolean running;
        int width, height, frameCenti;
        int hdr = -1;
        Boolean allm;
        int sr = GmModel.BAD;
        int ar = GmModel.BAD;
        Integer vrr, pic, dark, snd;
        Integer cs, hdrMode;
        Integer fs;
        java.util.Set<String> closed;
    }

    /** Same shape as the real store; tests replace it (an in-memory map per port). */
    interface Themes {
        String get(int port);

        void put(int port, String token);
    }

    static Themes sThemes = mem();

    static Themes mem() {
        return new Themes() {
            private final java.util.Map<Integer, String> t = new java.util.HashMap<>();

            @Override public String get(int port) { return t.get(port); }

            @Override public void put(int port, String token) { t.put(port, token); }
        };
    }

    interface Io {
        void read(int port, Consumer<Snap> cb);
        void apply(String key, int value, int port, ApplyResult cb);
        void fullFrame(Consumer<Boolean> cb);
        default void shift(int op, int port, int top, Consumer<int[]> cb) { cb.accept(null); }
    }

    interface ApplyResult {
        void done(int rawBack, Snap after);
    }
}
