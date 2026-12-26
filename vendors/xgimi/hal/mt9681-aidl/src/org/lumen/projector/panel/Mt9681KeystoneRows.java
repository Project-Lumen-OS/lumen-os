// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.geometry.GeometrySequences;
import org.lumen.projector.hal.HalToggle;

import java.util.function.Consumer;

import static org.lumen.menu.utils.MenuValues.copyValues;
import static org.lumen.menu.utils.MenuValues.onOff;
import static org.lumen.menu.utils.MenuValues.read;
import static org.lumen.projector.panel.MenuTokens.*;

/**
 * Keystone and focus switches, Auto keystone now, keystone reset, and the level angles (read only while the keystone
 * page is on screen, inside the stock AngleMonitorDialog calls of {@link GeometrySequences.AngleWatch}).
 */
final class Mt9681KeystoneRows extends Mt9681Rows {
    /** The switch features in the stock read order. */
    private static final FeatureId[] SWITCHES = {FeatureId.KEYSTONE_REALTIME, FeatureId.KEYSTONE_ON_POWER,
            FeatureId.KEYSTONE_CURTAIN, FeatureId.KEYSTONE_OBSTACLE, FeatureId.FOCUS_SMART};

    /** The stock angle dialog's calls (HAL thread only). */
    private final GeometrySequences.AngleWatch angles;
    /** Main thread: the generation of the angle reads (a new onScreen ends the old reads) and where they go. */
    private int angleGen;
    private Consumer<MenuState> angleLive;

    Mt9681KeystoneRows(RowsEnv env) {
        super(env);
        this.angles = new GeometrySequences.AngleWatch(env.geometry);
    }

    void readSwitches(MenuState.Builder b) {
        for (FeatureId f : SWITCHES) {
            read(b, x -> {
                boolean on = env.geometry.get(toggleOf(f));
                x.on(f, on);
                // the same vendor switch, as the stock trees without real-time keystone name it
                if (f == FeatureId.KEYSTONE_REALTIME) x.on(FeatureId.KEYSTONE_ON_MOVE, on);
            });
        }
    }

    /** The level angles only inside the stock dialog's calls, i.e. while the keystone page is on screen. */
    void readAngles(MenuState.Builder b) {
        if (angles.active()) {
            read(b, x -> {
                MenuState a = anglesState(GeometrySequences.levelAngles(env.geometry));
                if (a != null) copyValues(a, x);
            });
        }
    }

    @Override public Result set(FeatureId feature, String value) throws Exception {
        HalToggle t = toggleOf(feature);
        if (t == null) return null;
        boolean want = onOff(value);
        return check(GeometrySequences.toggle(env.geometry, t, want) == want);
    }

    /**
     * Fit to the screen now. With the switch "Fit to the screen" in the stock tree the vendor looks for the screen, as after the OK of the
     * stock offer (CurtainAdaptManager), and asks for the hint window by itself. Without that switch (the MIRA trees,
     * auxiliary_curtain_alignment) the stock resets the keystone and opens the window at once; its OK starts the fit.
     */
    private Result fitNow() throws Exception {
        if (!features.contains(FeatureId.KEYSTONE_CURTAIN)) {
            GeometrySequences.keystoneReset(env.geometry);
            host.fitGuide();
            return Result.done(null);
        }
        if (!env.geometry.get(HalToggle.SCREEN_ALIGN)) return Result.refused(R_FIT_SWITCH, null);
        return GeometrySequences.screenFitIfFree(env.geometry) == GeometrySequences.AK_TAKEN ? Result.refused(R_AK, null) : Result.done(null);
    }

    /** Runs Auto keystone now, the screen fit or the keystone reset (HAL thread), or null when it is not one of them. */
    @Override public Result run(FeatureId action) throws Exception {
        switch (action) {
            case KEYSTONE_AK_NOW: {
                int v = GeometrySequences.autoKeystoneIfFree(env.geometry);
                return v == GeometrySequences.AK_STARTED ? Result.done(null) : Result.refused(R_AK, null);
            }
            case KEYSTONE_FIT_NOW:
                return fitNow();
            case KEYSTONE_RESTORE:
                // the whole stock reset; its return value is only whether the chip half switched the mode back
                GeometrySequences.keystoneReset(env.geometry);
                return check(true);
            default:
                return null;
        }
    }

    /**
     * The keystone page came on screen (stock AngleMonitorDialog show): the watch starts on the HAL thread, the angles
     * are read at once and every GeometrySequences.ANGLE_REFRESH_MS, the heartbeat runs every GeometrySequences.ANGLE_HEARTBEAT_MS. Any
     * other page or none (dismiss): the reads end and the watch stops (move AK resumed if it paused it).
     */
    void onScreen(String section, Consumer<MenuState> live) {
        boolean want = live != null && MenuSpec.KEYSTONE.equals(section)
                && (features.contains(FeatureId.KEYSTONE_ANGLE_H) || features.contains(FeatureId.KEYSTONE_ANGLE_V));
        final int gen = ++angleGen;
        boolean was = angleLive != null;
        angleLive = want ? live : null;
        if (!want) {
            if (was) env.halThread.execute(this::anglesStop);
            return;
        }
        if (!was) env.halThread.execute(this::anglesStart);
        angleRead(gen);
        host.later(() -> angleBeat(gen), GeometrySequences.ANGLE_HEARTBEAT_MS);
    }

    private void anglesStart() {
        try {
            angles.start();
        } catch (Exception e) {
            // the reads below then find no angle; the stop undoes what started
        }
    }

    private void anglesStop() {
        try {
            angles.stop();
        } catch (Exception e) {
            // nothing more to undo
        }
    }

    /** One read of the angles on the HAL thread, then the next one 500 ms later; a failed read ends the reads. */
    private void angleRead(int gen) {
        if (gen != angleGen || angleLive == null) return;           // a read of an older page ends here (main)
        env.halThread.execute(() -> {
            MenuState s;
            try {
                s = angles.active() ? anglesState(GeometrySequences.levelAngles(env.geometry)) : null;
            } catch (Exception e) {
                return;                                      // no more reads after a failure
            }
            final MenuState got = s;
            env.main.execute(() -> {
                if (gen != angleGen || angleLive == null) return;
                if (got != null) angleLive.accept(got);
                host.later(() -> angleRead(gen), GeometrySequences.ANGLE_REFRESH_MS);
            });
        });
    }

    private void angleBeat(int gen) {
        if (gen != angleGen || angleLive == null) return;
        env.halThread.execute(() -> {
            try {
                angles.beat();
            } catch (Exception e) {
                // the next beat tries again
            }
        });
        host.later(() -> angleBeat(gen), GeometrySequences.ANGLE_HEARTBEAT_MS);
    }
}
