// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;

import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.panel.GmpfCorners;
import org.lumen.projector.power.MotionHold;

/** The switches that Lumen Setup and the remote have: how each is read and what a press sends. HAL thread. */
enum HalToggle {
    POWER_ON_AF((app, g) -> g.getPowerOnAf(), (app, g, on) -> g.setPowerOnAf(on)),
    POWER_ON_AK((app, g) -> g.getPowerOnAk(), (app, g, on) -> g.setPowerOnAk(on)),
    MOVE_AF((app, g) -> g.getMoveAf(), (app, g, on) -> {
        MotionHold.userSetFocus();
        g.setMoveAf(on);
    }),
    /** On every mount, the ceiling too, as the stock. */
    MOVE_AK((app, g) -> GmpfCorners.pausedForAngles(app) || g.getMoveAk(), (app, g, on) -> {
        MotionHold.userSetKeystone();
        GmpfCorners.resumeAfterAngles(app, g);
        g.setMoveAk(on);
    }),
    CURTAIN_FIT((app, g) -> g.getCurtainFit(), (app, g, on) -> Hal.setCurtainFitCoupled(g, on)),
    OBSTACLE((app, g) -> g.getObstacleAvoid(), (app, g, on) -> Hal.setObstacleAvoidCoupled(g, on)),
    /** The power-on music of the stock. */
    POWER_ON_MUSIC((app, g) -> g.getPowerOnMusic(), (app, g, on) -> g.setPowerOnMusic(on));

    interface Get { boolean of(Context app, GmpfClient g) throws Exception; }

    interface Set { void to(Context app, GmpfClient g, boolean on) throws Exception; }

    final Get get;
    final Set set;

    HalToggle(Get get, Set set) {
        this.get = get;
        this.set = set;
    }
}
