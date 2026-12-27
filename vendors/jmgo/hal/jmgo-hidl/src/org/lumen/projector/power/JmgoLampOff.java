// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.Context;

import org.lumen.jmgo.power.DlpLight;
import org.lumen.menu.LampOff;
import org.lumen.projector.Ui;
import org.lumen.projector.panel.LampOffHost;

import java.util.function.Consumer;

/** The light of "Turn off screen" on a JMGO projector, by the calls of the stock's power menu (jmgo-shark DlpPower.dark). */
public final class JmgoLampOff implements LampOff.Light {
    private final DlpLight light;

    private JmgoLampOff(DlpLight light) { this.light = light; }

    /** The one of the app. The first call takes over a light that this boot has off already. */
    public static LampOff get(Context c) { return LampOffHost.get(c, new JmgoLampOff(DlpLight.get(c))); }

    @Override public void off(Consumer<Boolean> done) { light.turnOff(off -> Ui.main().post(() -> done.accept(off))); }

    @Override public void on(Runnable lit) { light.turnOn(lit); }
}
