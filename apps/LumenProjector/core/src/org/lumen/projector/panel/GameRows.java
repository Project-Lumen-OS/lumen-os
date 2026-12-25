// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.game.GameHal;
import org.lumen.projector.game.GameState;
import org.lumen.projector.game.GameSwitch;
import org.lumen.projector.game.GameWrites;

import java.util.function.Consumer;

/**
 * The rows Game mode, Game speed and When to switch on of the projectors with a game menu: what the user chose becomes a write of
 * {@link GameSwitch} or {@link GameWrites}. A family makes one inside its menu adapter and tells what its stock refuses, which speeds its row has and how
 * its menu reads everything again. The question before top speed is the adapter's too, it has been answered here.
 */
public abstract class GameRows {
    /** Calls on the HAL thread: null when done, else a refusal or a failure. */
    public interface Job {
        Result run(GameHal h) throws Exception;
    }

    private static final String OFF = "off", ON = "on", AUTO = "auto", SIGNAL = "signal", DEVICE = "device";
    private static final Result FAILED = Result.failed(null);

    /** The one speed writer of the process; asked for when a speed is written. */
    protected abstract GameWrites writes();

    /** Runs {@code job} on the HAL thread, reads everything again and answers on the main thread. One that throws has failed. */
    protected abstract void run(FeatureId f, String value, Job job, Consumer<Result> cb);

    /**
     * HAL thread, right before the calls of {@code f}: why it is not written now, or null. {@code level}: for the game mode,
     * GameState.OFF .. AUTO. The window is checked here too, but for the speed, whose writer does it.
     */
    protected abstract Result refusal(FeatureId f, int level, GameHal h) throws Exception;

    /** The answer where no HDMI input is on the window. */
    protected abstract Result noHdmi();

    /** The option of the speed {@code v} for a projector that has {@code now}; null: the row has no such speed. */
    protected abstract Integer speed(String v, int now);

    /** HAL thread: the calls of the game mode; a family may put its own around them. False: the vendor has not taken it. */
    protected boolean mode(int level, GameHal h) throws Exception { return GameSwitch.set(h, level); }

    /** HAL thread: the vendor has taken the user's game mode. */
    protected void chosen(int level, GameHal h) throws Exception {}

    /** HAL thread: the vendor has taken the automatic switch. Not every one answers it while the type is not Auto. */
    protected boolean switched(boolean signal, GameHal h) throws Exception { return true; }

    /** Main thread: the projector runs at top speed now and has put the picture back to its full frame. */
    protected void atTopSpeed() {}

    /** True for the rows that are written here. */
    public static boolean has(FeatureId f) { return f == FeatureId.GAME_MODE || f == FeatureId.GAME_SPEED || f == FeatureId.GAME_ALLM; }

    /** Writes {@code f}; false when {@code v} is no value of it: nothing is sent then. */
    public final boolean set(FeatureId f, String v, Consumer<Result> cb) {
        switch (f) {
            case GAME_MODE: {
                final int level = OFF.equals(v) ? GameState.OFF : ON.equals(v) ? GameState.ON : AUTO.equals(v) ? GameState.AUTO : GameState.UNKNOWN;
                if (level == GameState.UNKNOWN) return false;
                run(f, v, h -> {
                    Result no = refusal(f, level, h);
                    if (no != null) return no;
                    if (!mode(level, h)) return FAILED;
                    chosen(level, h);
                    return null;
                }, cb);
                return true;
            }
            case GAME_ALLM: {
                final boolean signal = SIGNAL.equals(v);
                if (!signal && !DEVICE.equals(v)) return false;
                run(f, v, h -> {
                    Result no = refusal(f, GameState.UNKNOWN, h);
                    if (no != null) return no;
                    h.allmSet(signal);
                    return switched(signal, h) ? null : FAILED;
                }, cb);
                return true;
            }
            case GAME_SPEED:
                if (speed(v, GameState.BASIC) == null) return false;
                writeSpeed(f, v, cb);
                return true;
            default:
                return false;
        }
    }

    /** The refusal in a job of its own, then the write with its wait, then everything is read again. */
    private void writeSpeed(FeatureId f, String v, Consumer<Result> cb) {
        writes().lane().post("game speed " + v, 0, h -> {
            Result no;
            try {
                no = refusal(f, GameState.UNKNOWN, h);
            } catch (Exception e) {
                writes().lane().log("game speed " + v + ": " + e);
                no = FAILED;
            }
            if (no != null) {
                final Result refused = no;
                run(f, v, x -> refused, cb);
                return;
            }
            final int[] want = {GameWrites.NONE};
            writes().speed(now -> want[0] = speed(v, now), GameWrites.WINDOW, (h2, back) -> {
                boolean took = back != GameWrites.NONE && back == want[0];
                Result end = took ? null : back == GameWrites.NO_HDMI ? noHdmi() : FAILED;
                run(f, v, x -> end, r -> {
                    if (took && GameState.topSpeed(back)) atTopSpeed();
                    cb.accept(r);
                });
            });
        }, () -> run(f, v, x -> FAILED, cb));
    }
}
