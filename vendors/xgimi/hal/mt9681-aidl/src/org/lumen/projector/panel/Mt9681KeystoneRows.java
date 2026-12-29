// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.geometry.GeometryOwed;
import org.lumen.projector.geometry.GeometrySequences;
import org.lumen.projector.hal.HalToggle;

import static org.lumen.projector.panel.MenuTokens.*;

/** The switches of the keystone and the focus, Auto keystone now, the fit to the screen and the keystone reset. */
final class Mt9681KeystoneRows extends Mt9681Rows {
    Mt9681KeystoneRows(RowsEnv env, Mt9681AngleRows angles) {
        super(env);
        readsAlways(b -> {
            boolean on = env.geometry.get(HalToggle.MOVE_AK) || GeometryOwed.moveAkPaused();
            b.on(FeatureId.KEYSTONE_REALTIME, on).on(FeatureId.KEYSTONE_ON_MOVE, on);
        });
        // one switch of the vendor: the stock trees without real-time keystone name it otherwise
        for (FeatureId f : new FeatureId[] {FeatureId.KEYSTONE_REALTIME, FeatureId.KEYSTONE_ON_MOVE}) {
            toggle(f).sets(want -> {
                angles.resume();
                return GeometrySequences.toggle(env.geometry, HalToggle.MOVE_AK, want);
            });
        }
        vendorSwitch(FeatureId.KEYSTONE_ON_POWER, HalToggle.POWER_ON_AK);
        vendorSwitch(FeatureId.KEYSTONE_CURTAIN, HalToggle.SCREEN_ALIGN);
        vendorSwitch(FeatureId.KEYSTONE_OBSTACLE, HalToggle.OBSTACLE);
        vendorSwitch(FeatureId.FOCUS_SMART, HalToggle.SMART_AF);
        ownSwitch(FeatureId.FOCUS_ON_POWER, HalToggle.POWER_ON_AF);
        ownSwitch(FeatureId.FOCUS_ON_MOVE, HalToggle.MOVE_AF);
        action(FeatureId.KEYSTONE_AK_NOW, () -> GeometrySequences.autoKeystoneIfFree(env.geometry) == GeometrySequences.AK_STARTED
                ? Result.done(null) : Result.refused(R_AK, null));
        action(FeatureId.KEYSTONE_FIT_NOW, this::fitNow);
        action(FeatureId.KEYSTONE_RESTORE, () -> {
            GeometrySequences.keystoneReset(env.geometry);                   // its answer is only whether the chip half switched the mode back
            return check(true);
        });
    }

    /** One that only some models have, and only they are asked for it. */
    private void ownSwitch(FeatureId f, HalToggle t) {
        toggle(f).reads(() -> env.geometry.get(t)).sets(want -> GeometrySequences.toggle(env.geometry, t, want));
    }

    private void vendorSwitch(FeatureId f, HalToggle t) {
        readsAlways(b -> b.on(f, env.geometry.get(t)));
        toggle(f).sets(want -> GeometrySequences.toggle(env.geometry, t, want));
    }

    /**
     * Fit to the screen now. With the switch "Fit to the screen" in the stock tree the vendor looks for the screen, as after the OK of the
     * stock offer (CurtainAdaptManager), and asks for the hint window by itself. Without that switch (the MIRA trees,
     * auxiliary_curtain_alignment) the stock resets the keystone and opens the window at once; its OK starts the fit.
     */
    private Result fitNow() throws Exception {
        if (!has(FeatureId.KEYSTONE_CURTAIN)) {
            GeometrySequences.keystoneReset(env.geometry);
            host.fitGuide();
            return Result.done(null);
        }
        if (!env.geometry.get(HalToggle.SCREEN_ALIGN)) return Result.refused(R_FIT_SWITCH, null);
        return GeometrySequences.screenFitIfFree(env.geometry) == GeometrySequences.AK_TAKEN ? Result.refused(R_AK, null) : Result.done(null);
    }
}
