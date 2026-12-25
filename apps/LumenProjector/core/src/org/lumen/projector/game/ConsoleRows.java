// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import android.content.Context;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ValueSource;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The rows about consoles on the page Game mode: what {@link GameProfile} does by itself, and the mark for a console on the
 * input on screen that it cannot find. Only preferences are written here; GameProfile applies them on its own threads.
 */
final class ConsoleRows implements ValueSource {
    private static final Set<FeatureId> ROWS = Collections.unmodifiableSet(EnumSet.of(FeatureId.GAME_AUTO_CONSOLE,
            FeatureId.GAME_HFR_CONSOLES, FeatureId.GAME_INPUT_CONSOLE));

    private final Context app;

    ConsoleRows(Context app) { this.app = app; }

    @Override public Set<FeatureId> features() { return ROWS; }

    /** Without an HDMI input on screen there is none to mark: no value, the row is closed. */
    @Override public void read(MenuState now, MenuState.Builder b) {
        b.on(FeatureId.GAME_AUTO_CONSOLE, GameProfile.isAutoEnabled(app));
        b.on(FeatureId.GAME_HFR_CONSOLES, GameProfile.isHfrEnabled(app));
        int port = GameProfile.activePort();
        if (port > 0) b.on(FeatureId.GAME_INPUT_CONSOLE, GameProfile.isConsolePort(app, port));
    }

    @Override public void set(FeatureId f, String value, Consumer<Result> cb) {
        boolean on = "on".equals(value);
        int port = GameProfile.activePort();
        switch (f) {
            case GAME_AUTO_CONSOLE: GameProfile.setAutoEnabled(app, on); break;
            case GAME_HFR_CONSOLES: GameProfile.setHfrEnabled(app, on); break;
            default:
                if (port <= 0) { cb.accept(Result.failed(null)); return; }
                GameProfile.setConsolePort(app, port, on);
                break;
        }
        cb.accept(Result.done(null));
    }
}
