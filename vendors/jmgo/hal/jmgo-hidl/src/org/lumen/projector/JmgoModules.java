// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;

import org.lumen.jmgo.power.DlpLight;
import org.lumen.projector.host.CommonSteps;
import org.lumen.projector.host.ModuleStep;
import org.lumen.projector.host.ProjectorModules;
import org.lumen.projector.sys.AndroidBoot;
import org.lumen.projector.ui.OverlayHost;

import java.util.Arrays;
import java.util.List;

/**
 * The parts of the projector app on the JMGO HIDL family: the shared ones that this stock has too (the overlay windows, the menu
 * under the remote's keys, Lumen Core, what Android needs after a boot) and JMGO's own, the DLP light of the stock's sleep and
 * wake ({@link DlpLight}). A part that JMGO's stock has and Lumen does not drive yet is not here.
 */
final class JmgoModules implements ProjectorModules {
    /** The vendor's service (jmgo-shark SharkHidl) needs no handshake and no connection: each call finds it by itself. */
    @Override public void processStart(App app) {}

    @Override public List<ModuleStep> steps(App app) {
        return Arrays.asList(
                ModuleStep.of("OverlayHost", () -> OverlayHost.get(app)),
                CommonSteps.menuKeys(app),
                ModuleStep.of("DlpLight", () -> DlpLight.get(app)),
                CommonSteps.lumenCore(app));
    }

    @Override public void bootCompleted(Context c) { AndroidBoot.run(c, "boot completed"); }

    /** The panels close, then the light goes off (stock: before Android sleeps). */
    @Override public void screenOff(Context c) {
        ModuleStep.run("overlays", () -> OverlayHost.get(c).onScreenOff());
        ModuleStep.run("light off", () -> DlpLight.get(c).onScreenOff());
    }

    /** The light comes back after the stock delay. */
    @Override public void screenOn(Context c) { ModuleStep.run("light on", () -> DlpLight.get(c).onScreenOn()); }
}
