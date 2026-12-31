// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.modules;

import org.lumen.core.LightGovernor;
import org.lumen.projector.hal.PictureGmpf;

/**
 * The MT9681 family's light under Lumen Core (lumen-core LightGovernor): the stock
 * calls the family already makes, nothing new. Dim: DisplayManager 116 setUserLumensModeAndLevel with bSave 0 (runtime
 * only; RuntimeLight.Light), the user's own level (DM 7) as the ceiling, back with the same
 * call at a hundred for each step of that level. Off and on: picture mute DisplayManager 27 setScreenOnOff (Mt9681LampOff.blackFrameLight), never the
 * eye-protection blank, never while the user's own Turn off screen holds the light. Pause: HDR, 3D, game mode, the light
 * off, the vendor's own dynamic black on (RuntimeLight.Light.paused).
 */
public final class CoreLight implements LightGovernor.Hal {
    /** The light off and on of picture mute, and the user's own Turn off screen. */
    public interface Off {
        void off() throws Exception;

        void on() throws Exception;

        boolean userOff();
    }

    /**
     * Core's limits on every MT9681 model: floor 0 = the unit's calibrated lowest step (the stock
     * dynamic black drives the lasers to 5 % and off, no harm found); one dim per 80 ms (a module's own pace is 100 ms,
     * each write is a DLPC current write over I2C); an off at least 40 ms after the last on (the black frame rule needs
     * 3 frames of 16 ms); a holder silent for 1.5 s gets its light back (the old watchdog); the user's light read every 2 s and after every
     * write of it ({@link #userChanged}).
     */
    static final LightGovernor.Limits LIMITS = new LightGovernor.Limits(0, 1000, 80, 40, 1500, 2000);

    /** Core's governor over this light, null until the app start made it. */
    private static volatile LightGovernor sGovernor;

    private final RuntimeLight.Light dim;
    private final Off off;

    CoreLight(RuntimeLight.Light dim, Off off) {
        this.dim = dim;
        this.off = off;
    }

    static void governedBy(LightGovernor g) { sGovernor = g; }

    /** The user's light level was written (PictureGmpf.lightLevelSet, the one place that does it): Core holds modules to it at once. */
    public static void userChanged() {
        LightGovernor g = sGovernor;
        if (g != null) g.userChanged();
    }

    /** The light calls of the family's one HAL client (the app layer never names it). */
    static DimHal dimHal() { return new PictureGmpf(); }

    @Override public int user() throws Exception { return dim.user(); }

    @Override public void dim(int permille) throws Exception { dim.set(permille); }

    @Override public void back() throws Exception { dim.restore(); }

    @Override public void off() throws Exception { off.off(); }

    @Override public void on() throws Exception { off.on(); }

    @Override public boolean userOff() { return off.userOff(); }

    @Override public boolean paused() { return dim.paused(); }
}
