// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.hdmi.InputWindow;
import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Confirm;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.Hal;
import org.lumen.projector.game.GameHal;
import org.lumen.projector.game.GameState;
import org.lumen.projector.game.GameWrites;
import org.lumen.projector.game.GmpfGame;
import org.lumen.projector.game.GmpfGameHal;
import org.lumen.projector.game.GmpfGameType;
import org.lumen.projector.ui.Notify;
import org.lumen.projector.utils.KstFrames;

import java.util.function.Consumer;

/** Game mode, game speed and when to switch on: {@link GameRows} in the menu of a gmpf projector. */
final class GmpfGameRows extends GmpfRows {
    private final GmpfOwnRows own;
    private final GameRows rows = new GameRows() {
        @Override protected GameWrites writes() { return GmpfGame.writes(app); }

        @Override protected void run(FeatureId f, String v, Job job, Consumer<Result> cb) {
            menu.write(f, f + " " + v, (g, g2) -> {
                Result no = f == FeatureId.GAME_MODE && !"off".equals(v) ? own.beforeGame(g) : null;
                return no != null ? no : job.run(new GmpfGameHal(app, g, g2));
            }, cb);
        }

        @Override protected Result refusal(FeatureId f, int level, GameHal h) {
            return f == FeatureId.GAME_SPEED || InputWindow.get().onHdmi(h::currentInputSource, f.id) ? null : HDMI_ONLY;
        }

        @Override protected Result noHdmi() { return HDMI_ONLY; }

        @Override protected Integer speed(String v, int now) { return stock.speeds().wire(v); }

        /** The user's choice is final: no move to Auto on this input any more ({@link GmpfGameType}). */
        @Override protected void chosen(int level, GameHal h) {
            GmpfGameType.userChose(h);
            prefs.edit().putInt(QuickPanel.KEY_GAME_MODE, level).apply();
            menu.pending.mode(level);
        }

        @Override protected void atTopSpeed() { Notify.show(app, text("panel_speed_top_note")); }
    };

    GmpfGameRows(GmpfFeatures menu, GmpfOwnRows own) {
        super(menu);
        this.own = own;
    }

    @Override boolean set(FeatureId f, String v, boolean confirmed, Consumer<Result> cb) {
        Integer speed = f == FeatureId.GAME_SPEED ? stock.speeds().wire(v) : null;
        if (speed == null || confirmed || !stock.asksTopSpeed() || !GameState.topSpeed(speed)) return rows.set(f, v, cb);
        Snapshot in = menu.last();
        if (in == null) { cb.accept(Result.notReady()); return true; }
        if (in.topSpeedRuns()) return rows.set(f, v, cb);
        Hal.query((g, g2) -> KstFrames.isFullFrame(g.getKeystonePoints()), full -> {
            if (Boolean.TRUE.equals(full)) rows.set(f, v, cb);
            else cb.accept(Result.ask(new Confirm("panel_speed_top", "game_top_speed_confirm", "panel_switch"), null));
        });
        return true;
    }
}
