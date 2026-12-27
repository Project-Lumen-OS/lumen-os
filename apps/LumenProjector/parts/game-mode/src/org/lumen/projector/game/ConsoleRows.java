// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import org.lumen.hdmi.InputWindow;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ValueSource;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The rows about consoles on the page Game mode: what {@link GameHold} does by itself, and the mark for a console on the
 * input on screen that nothing else tells. The menu of a model has those that its projector follows. Only preferences are
 * written here.
 */
final class ConsoleRows implements ValueSource {
    private static final Set<FeatureId> ROWS = Collections.unmodifiableSet(EnumSet.of(FeatureId.GAME_AUTO_CONSOLE,
            FeatureId.GAME_HFR_CONSOLES, FeatureId.GAME_INPUT_CONSOLE));

    private final GamePrefs prefs;
    private final Runnable changed;

    /** {@code changed} runs when the switch for consoles or a mark has another value; "120 Hz for consoles" waits for the next input. */
    ConsoleRows(GamePrefs prefs, Runnable changed) {
        this.prefs = prefs;
        this.changed = changed;
    }

    @Override public Set<FeatureId> features() { return ROWS; }

    /** Without an HDMI input on screen there is none to mark, and no row for it, as every row of an input. */
    @Override public void read(MenuState now, MenuState.Builder b) {
        b.on(FeatureId.GAME_AUTO_CONSOLE, prefs.consoles());
        b.on(FeatureId.GAME_HFR_CONSOLES, prefs.fastConsoles());
        int port = InputWindow.get().session();
        if (port == InputWindow.NONE) b.hide(FeatureId.GAME_INPUT_CONSOLE);
        else b.on(FeatureId.GAME_INPUT_CONSOLE, prefs.marked(port));
    }

    @Override public void set(FeatureId f, String value, Consumer<Result> cb) {
        boolean on = "on".equals(value);
        int port = InputWindow.get().session();
        switch (f) {
            case GAME_AUTO_CONSOLE: prefs.consoles(on); break;
            case GAME_HFR_CONSOLES: prefs.fastConsoles(on); break;
            default:
                if (port == InputWindow.NONE) { cb.accept(Result.failed(null)); return; }
                prefs.mark(port, on);
                break;
        }
        if (f != FeatureId.GAME_HFR_CONSOLES) changed.run();
        cb.accept(Result.reads(value));
    }
}
