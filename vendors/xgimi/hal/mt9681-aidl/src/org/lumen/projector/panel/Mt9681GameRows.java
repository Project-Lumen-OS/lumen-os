// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.R;
import org.lumen.projector.game.GameFrameRate;
import org.lumen.projector.game.GameHal;
import org.lumen.projector.game.GameState;
import org.lumen.projector.game.GameSwitch;
import org.lumen.projector.game.GameWrites;
import org.lumen.projector.picture.PictureHolds;
import org.lumen.projector.source.HdmiRules;

import java.util.function.Consumer;

import static org.lumen.menu.utils.MenuValues.onOff;
import static org.lumen.menu.utils.MenuValues.read;
import static org.lumen.projector.panel.MenuTokens.*;

/**
 * The page Game of the MT9681 projectors: {@link GameRows} on an HDMI input, and the Lumen option Allow original frame rate in game
 * mode ({@link GameFrameRate}) on any. Stock PictureFactory: the ALLM choice only with the game mode on Auto, the speed only with On.
 */
final class Mt9681GameRows extends Mt9681Rows {
    /** A write on the menu's HAL thread with its answer on the main thread (Mt9681Features). */
    interface Calls {
        void run(FeatureId f, String v, Mt9681Features.Job j, Consumer<Result> cb);
    }

    private final Mt9681ProRows pro;
    private final Calls calls;
    /** The last {@link #readRows} pass read a running game mode (148) on an HDMI input. */
    private boolean running;

    private final GameRows rows = new GameRows() {
        @Override protected GameWrites writes() { return host.game(); }

        @Override protected void run(FeatureId f, String v, Job job, Consumer<Result> cb) {
            calls.run(f, v, () -> {
                Result r = job.run(env.game);
                return r == null ? Result.done(readNow()) : r.with(readNow());
            }, cb);
        }

        @Override protected Result refusal(FeatureId f, int level, GameHal h) throws Exception {
            if (!HdmiRules.isHdmi(h.currentInputSource())) return noHdmi();
            if (f == FeatureId.GAME_MODE) return null;
            int now = level(h);
            return (f == FeatureId.GAME_ALLM ? HdmiRules.allmShown(now) : HdmiRules.speedShown(now)) ? null : Result.refused(R_UNAVAILABLE, null);
        }

        @Override protected Result noHdmi() { return Result.refused(R_HDMI_ONLY, null); }

        /** Stock PictureViewModel: the high frame rate half of the option stays (support_hfr, display_gamemode_version 3). */
        @Override protected Integer speed(String v, int now) {
            return SPEED_TOP.equals(v) ? (Integer) GameState.withTopSpeed(now, true) : SPEED_BASIC.equals(v) ? (Integer) GameState.withTopSpeed(now, false) : null;
        }

        /** The user's own original frame first, then the switch, which would drop the tone mapping of HDR10. */
        @Override protected boolean mode(int level, GameHal h) throws Exception {
            final boolean[] ok = {false};
            if (frameRow()) GameFrameRate.look(hdmi, env.pro, env.picture, features);
            pro.keepHdrMapping(() -> ok[0] = GameSwitch.set(h, level) && level(h) == level);
            if (ok[0]) host.gameChosen(level);
            return ok[0];
        }

        @Override protected boolean switched(boolean signal, GameHal h) throws Exception { return h.allm() == signal; }
    };

    Mt9681GameRows(RowsEnv env, Mt9681ProRows pro, Calls calls) {
        super(env);
        this.pro = pro;
        this.calls = calls;
    }

    /** The game mode, GameState.UNKNOWN when the vendor's answers do not fit. */
    private static int level(GameHal h) throws Exception { return GameState.mode(h.gameNow()); }

    /** {@code onHdmi}: an HDMI input was on the window in this pass. */
    public void readRows(MenuState.Builder b, boolean onHdmi) {
        running = false;                                                 // of an earlier read: the input may be gone since then
        if (frameRow()) b.on(FeatureId.GAME_NATIVE_FPS, PictureHolds.frameGame().on());
        if (!onHdmi) {                                                  // the vendor keeps them for the input on the window
            b.hide(FeatureId.GAME_MODE).hide(FeatureId.GAME_SPEED).hide(FeatureId.GAME_ALLM);
            if (host != null && features.contains(FeatureId.GAME_MODE)) b.note(MenuSpec.GAME, host.text(R.string.hdmi_only));
            return;
        }
        read(b, x -> {
            GameState now = env.game.gameNow();
            if (now == null) return;
            running = now.running;
            x.put(FeatureId.GAME_MODE, GAME_TOKENS[now.mode()]);
            boolean allm = HdmiRules.allmShown(now.mode()), speed = HdmiRules.speedShown(now.mode());
            x.hideIf(FeatureId.GAME_ALLM, !allm).hideIf(FeatureId.GAME_SPEED, !speed);
            if (speed) x.put(FeatureId.GAME_SPEED, !GameState.isSpeed(now.option) ? "" : GameState.topSpeed(now.option) ? SPEED_TOP : SPEED_BASIC);
            if (allm) x.put(FeatureId.GAME_ALLM, env.game.allm() ? ALLM_SIGNAL : ALLM_DEVICE);
        });
    }

    /** HAL thread, after {@link #readRows}: the vendor runs its own game picture, whatever the picture getter answers. */
    boolean gameRuns() { return running; }

    /** Any thread: the three rows of the game mode; false when {@code value} is none of theirs. */
    boolean write(FeatureId feature, String value, Consumer<Result> cb) { return rows.set(feature, value, cb); }

    @Override public Result set(FeatureId feature, String value) {
        if (feature != FeatureId.GAME_NATIVE_FPS) return null;
        if (!frameRow()) return Result.refused(R_UNAVAILABLE, readNow());   // Lumen option, off = stock (GameOriginalFrame)
        boolean done = PictureHolds.frameGame().option(onOff(value));
        if (done) GameFrameRate.look(hdmi, env.pro, env.picture, features);   // game mode on now: kept or given back
        return check(done);
    }

    /** The option Allow original frame rate in game mode: this unit's row (Mt9681Features), the motion row's calls. */
    private boolean frameRow() { return features.contains(FeatureId.GAME_NATIVE_FPS); }
}
