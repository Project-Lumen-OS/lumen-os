// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.util.Log;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.MenuState;
import org.lumen.projector.geometry.GeometrySequences;
import org.lumen.projector.geometry.LevelAngles;
import org.lumen.projector.model.Unit;

import java.util.function.Consumer;

import static org.lumen.menu.utils.MenuValues.copyValues;

/** The level angles, read only while the keystone page is on screen, inside the stock AngleMonitorDialog calls of {@link GeometrySequences.AngleWatch}. */
final class Mt9681AngleRows extends Mt9681Rows {
    /** HAL thread only. */
    private final GeometrySequences.AngleWatch watch;
    private final LevelAngles angles;

    Mt9681AngleRows(RowsEnv env) {
        super(env);
        this.watch = new GeometrySequences.AngleWatch(env.geometry);
        this.angles = new LevelAngles(job -> env.halThread.execute(() -> {
            try {
                job.run(watch);
            } catch (Exception e) {
                Log.d(Unit.TAG, "level angles: " + e);          // the next read or the next beat makes up for it
            }
        }), env.main, (r, ms) -> host.later(r, ms));
        readsAlways(b -> {
            MenuState now = LevelAngles.state(watch.read());
            if (now != null) copyValues(now, b);
        });
    }

    /** The user changes the switch of the move-triggered auto keystone, which the watch may hold paused. */
    void resume() throws Exception { watch.resume(); }

    /** Another page is on screen, or none: the angles are read while it is the one of the keystone. */
    void onScreen(String section, Consumer<MenuState> live) {
        boolean here = MenuSpec.KEYSTONE.equals(section) && (has(FeatureId.KEYSTONE_ANGLE_H) || has(FeatureId.KEYSTONE_ANGLE_V));
        angles.onScreen(here ? live : null);
    }
}
