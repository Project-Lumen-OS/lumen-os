// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.modules;

import android.content.Context;
import android.os.PowerManager;

import org.lumen.core.GlassesCap;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.rf3d.Glasses;

/** Lumen Core's Bluetooth 3D glasses (Core API 20, lumen-core GlassesCap) on the engine of lumen-rf3d, with the calibration of the model. */
public final class GlassesFamily implements GlassesCap.Unit {
    private final PowerManager power;
    private final Glasses glasses;
    /** Microseconds from a vsync to the first picture of a pair, measured on this model. */
    private final int shiftUs;
    /** The projector goes down. */
    private volatile boolean ends;

    GlassesFamily(Context app, Glasses glasses, int shiftUs) {
        power = app.getSystemService(PowerManager.class);
        this.glasses = glasses;
        this.shiftUs = shiftUs;
    }

    @Override public void want(GlassesCap.Wish w) {
        glasses.want(w.place() ? new Glasses.Wish(true, w.broadcast(), shiftUs + w.trimUs(), w.swap(), w.guardUs()) : Glasses.Wish.NOTHING);
    }

    @Override public GlassesCap.Look look() { return said(glasses.look()); }

    @Override public boolean awake() { return power.isInteractive(); }

    @Override public boolean leaves() { return ends; }

    /** The state of the engine in the words of Core. */
    static GlassesCap.Look said(Glasses.Look l) {
        return new GlassesCap.Look(switch (l.state()) {
            case OFF -> CoreProtocol.GLASSES_OFF;
            case STARTING -> CoreProtocol.GLASSES_STARTING;
            case READY -> CoreProtocol.GLASSES_READY;
            case ON -> CoreProtocol.GLASSES_ON;
            case OTHER_FIRMWARE -> CoreProtocol.GLASSES_OTHER_FIRMWARE;
            case FAILED -> CoreProtocol.GLASSES_FAILED;
        }, l.fault() == null ? null : switch (l.fault()) {
            case NO_CHIP -> CoreProtocol.GLASSES_NO_CHIP;
            case RESTART -> CoreProtocol.GLASSES_RESTART;
            case CHIP -> CoreProtocol.GLASSES_CHIP;
            case SERVICE -> CoreProtocol.GLASSES_SERVICE;
            case BLUETOOTH -> CoreProtocol.GLASSES_BLUETOOTH;
        });
    }
}
