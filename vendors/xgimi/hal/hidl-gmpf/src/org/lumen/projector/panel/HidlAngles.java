// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;

import org.lumen.projector.Hal;
import org.lumen.projector.Ui;
import org.lumen.projector.geometry.LevelAngles;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.hal.ReplyException;

/**
 * The calls around the level angles on the RS 20 and the T10, as their stock's AngleMonitorDialog: setMotionACalEnable(true) at the start and
 * with every beat, getMotionAttitude, setMotionACalEnable(false) at the end. On a projector whose auto keystone shows its pattern after every
 * move (the T10, row keystone.on_move) that keystone waits, or it would start under the hands that level the projector; the real-time keystone
 * of the RS 20 has no pattern, and its stock lets it run.
 */
final class HidlAngles implements LevelAngles.Vendor {
    private final Context app;
    private final boolean pauses;
    private final GmpfClient g;
    private final Gmpf2Client g2;

    private HidlAngles(Context app, boolean pauses, GmpfClient g, Gmpf2Client g2) {
        this.app = app;
        this.pauses = pauses;
        this.g = g;
        this.g2 = g2;
    }

    static LevelAngles of(Context app, boolean pauses) {
        return new LevelAngles(job -> Hal.run((g, g2) -> job.run(new HidlAngles(app, pauses, g, g2))), r -> Ui.main().post(r), (r, ms) -> Ui.main().postDelayed(r, ms));
    }

    @Override public void start() throws Exception {
        try {
            if (pauses) GmpfCorners.pauseForAngles(app, g);
        } finally {
            g2.setMotionCalibration(true);
        }
    }

    @Override public void beat() throws Exception { g2.setMotionCalibration(true); }

    @Override public float[] read() throws Exception {
        try {
            return g2.getMotionAttitude();
        } catch (ReplyException e) {
            return null;                                                  // the vendor says that it has no reading
        }
    }

    @Override public void stop() throws Exception {
        try {
            g2.setMotionCalibration(false);
        } finally {
            GmpfCorners.resumeAfterAngles(app, g);
        }
    }
}
