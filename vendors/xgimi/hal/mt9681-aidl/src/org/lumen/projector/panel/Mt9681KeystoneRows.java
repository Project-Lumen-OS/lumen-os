// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.util.Log;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.geometry.GeometryOwed;
import org.lumen.projector.geometry.GeometrySequences;
import org.lumen.projector.geometry.LevelAngles;
import org.lumen.projector.hal.HalToggle;
import org.lumen.projector.model.Unit;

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
    private final GeometrySequences.AngleWatch watch;
    private final LevelAngles angles;

    Mt9681KeystoneRows(RowsEnv env) {
        super(env);
        this.watch = new GeometrySequences.AngleWatch(env.geometry);
        this.angles = new LevelAngles(job -> env.halThread.execute(() -> {
            try {
                job.run(watch);
            } catch (Exception e) {
                Log.d(Unit.TAG, "level angles: " + e);          // the next read or the next beat makes up for it
            }
        }), env.main, (r, ms) -> host.later(r, ms));
    }

    void readSwitches(MenuState.Builder b) {
        for (FeatureId f : SWITCHES) {
            read(b, x -> {
                boolean on = env.geometry.get(toggleOf(f)) || f == FeatureId.KEYSTONE_REALTIME && GeometryOwed.moveAkPaused();
                x.on(f, on);
                // the same vendor switch, as the stock trees without real-time keystone name it
                if (f == FeatureId.KEYSTONE_REALTIME) x.on(FeatureId.KEYSTONE_ON_MOVE, on);
            });
        }
    }

    /** The level angles only inside the stock dialog's calls, i.e. while the keystone page is on screen. */
    void readAngles(MenuState.Builder b) {
        read(b, x -> {
            MenuState a = LevelAngles.state(watch.read());
            if (a != null) copyValues(a, x);
        });
    }

    @Override public Result set(FeatureId feature, String value) throws Exception {
        HalToggle t = toggleOf(feature);
        if (t == null) return null;
        boolean want = onOff(value);
        if (t == HalToggle.MOVE_AK) watch.resume();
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

    /** Another page is on screen, or none: the angles are read while it is the one of the keystone. */
    void onScreen(String section, Consumer<MenuState> live) {
        boolean here = MenuSpec.KEYSTONE.equals(section) && (features.contains(FeatureId.KEYSTONE_ANGLE_H) || features.contains(FeatureId.KEYSTONE_ANGLE_V));
        angles.onScreen(here ? live : null);
    }
}
