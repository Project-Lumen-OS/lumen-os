// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.util.Log;

import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.Hal;
import org.lumen.projector.Ui;
import org.lumen.projector.game.GameState;
import org.lumen.projector.hal.GameModeOption;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.power.MotionHold;

import java.util.function.Consumer;

/** Where the picture stands: keystone, autofocus, projection. */
final class GmpfGeometryRows extends GmpfRows {
    private static final Result TOP_SPEED = Result.refused("panel_kst_game_mode", null);

    private final GmpfOwnRows own;
    private final PlacementRows placement;

    GmpfGeometryRows(GmpfFeatures menu, GmpfOwnRows own) {
        super(menu);
        this.own = own;
        placement = own.placement();
    }

    @Override boolean set(FeatureId f, String v, boolean confirmed, Consumer<Result> cb) {
        if (PlacementRows.has(f)) {
            menu.write(f, f.id + " " + v, (g, g2) -> placement.write(f, v, confirmed, g, g2), cb);
            return true;
        }
        final boolean on = "on".equals(v);
        if (!on && !"off".equals(v)) return false;
        switch (f) {
            case KEYSTONE_REALTIME:
            case KEYSTONE_ON_MOVE:                                        // two names of one switch in the stock trees
                menu.write(f, "keystone after a move " + v, (g, g2) -> {
                    GmpfCorners.resumeAfterAngles(app, g);
                    g.setMoveAk(on);
                    return GmpfFeatures.SEE;
                }, in -> in.keystoneOnMove != null && in.keystoneOnMove == on, cb);
                return true;
            case KEYSTONE_ON_POWER:
                menu.write(f, "keystone at power on " + v, (g, g2) -> { g.setPowerOnAk(on); return null; }, cb);
                return true;
            case KEYSTONE_CURTAIN:                                        // on turns the obstacle avoidance on too
                menu.write(f, "fit to screen " + v, (g, g2) -> { Hal.setCurtainFitCoupled(g, on); return null; }, cb);
                return true;
            case KEYSTONE_OBSTACLE:                                       // off turns the fit to screen off too
                menu.write(f, "obstacle avoidance " + v, (g, g2) -> { Hal.setObstacleAvoidCoupled(g, on); return null; }, cb);
                return true;
            case FOCUS_SMART:                                             // one switch of the stock for both
                MotionHold.userSetFocus();
                menu.write(f, "smart autofocus " + v, (g, g2) -> { g2.setSmartAutofocus(on); g.setMoveAf(on); return null; }, cb);
                return true;
            default:
                return false;
        }
    }

    @Override boolean run(FeatureId a, Consumer<Result> cb) {
        switch (a) {
            case KEYSTONE_AK_NOW:
                keystoneNow(cb);
                return true;
            case KEYSTONE_FIT_NOW:
                Hal.requestKeystone(app, true);
                cb.accept(Result.done(null));
                return true;
            case FOCUS_AF_NOW:
                Hal.requestAutofocus(app);
                cb.accept(Result.done(null));
                return true;
            case KEYSTONE_RESTORE:
                menu.write(null, "restore of the picture", this::restore, cb);
                return true;
            default:
                return false;
        }
    }

    private void keystoneNow(Consumer<Result> cb) {
        if (!stock.topSpeedHoldsKeystone()) {                             // the start of the keystone itself refuses
            Hal.requestKeystone(app, false);
            cb.accept(Result.done(null));
            return;
        }
        menu.write(null, "auto keystone", (g, g2) -> {
            if (topSpeedRuns(g, g2)) return TOP_SPEED;
            Ui.main().post(() -> Hal.requestKeystone(app, false));
            return null;
        }, cb);
    }

    /** Top speed is chosen and no answer says that no game runs. */
    private static boolean topSpeedRuns(GmpfClient g, Gmpf2Client g2) {
        try {
            GameModeOption o = g.getGameModeOption();
            if (o == null || !o.isTopSpeed()) return false;
            GameState now = GameState.of(g2.getGameModeProp(), o.wire);
            return now == null || now.running;
        } catch (Exception e) {
            Log.d(TAG, "top speed not read: " + e);
            return false;
        }
    }

    /** HAL thread. */
    private Result restore(GmpfClient g, Gmpf2Client g2) throws Exception {
        if (stock.topSpeedHoldsKeystone()) {
            GameModeOption o = g.getGameModeOption();
            if (o != null && o.isTopSpeed()) return TOP_SPEED;
        }
        if (GmpfFeatures.keystoneRuns()) return Result.refusedWith(Note.of("toast_kst_busy"), null);
        boolean paused = GmpfCorners.pauseRealtime(app, g, "menu restore");
        try {
            return own.restoreKeystone(g, g2);
        } finally {
            if (paused) GmpfCorners.resumeRealtime(app, g, "menu restore");
        }
    }
}
