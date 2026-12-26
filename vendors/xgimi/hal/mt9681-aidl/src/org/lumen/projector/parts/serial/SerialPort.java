// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.serial;

import android.content.Context;
import android.util.Log;

import org.lumen.hdmi.InputWindow;
import org.lumen.menu.FeatureId;
import org.lumen.projector.hal.HalThread;
import org.lumen.projector.hal.VendorEvents;
import org.lumen.projector.model.ModelMenu;
import org.lumen.projector.model.Unit;
import org.lumen.projector.panel.ProjectorMenu;
import org.lumen.projector.panel.QuickPanel;
import org.lumen.xgimi.serial.SerialConsole;

/**
 * The commands that arrive at the serial port ({@link SerialConsole}; X50 Ultra, Ultra Max, TITAN). Listens once the switch is on, as
 * events only come then.
 */
final class SerialPort {
    private static final String TAG = "LumenSerial";
    private static final long START_MAX_MS = 120_000L;
    /** The port's own client, on the thread of the HDMI and sound modules (HalThread). */
    private static final SerialGmpf PORT = new SerialGmpf();
    private static SerialConsole sConsole;

    private SerialPort() {}

    /** Process start, once: only on a model whose stock page has the port. */
    static synchronized void install(Context ctx) {
        ModelMenu model = ModelMenu.of(Unit.model());
        if (sConsole != null || !model.has(FeatureId.SERIAL_SWITCH)) return;
        Context app = ctx.getApplicationContext();
        sConsole = new SerialConsole(app, SerialRows.names(model), () -> ProjectorMenu.store(app), () -> InputWindow.get().port() != InputWindow.NONE,
                QuickPanel::refreshIfShowing);
        SerialRows.onEnabled = () -> HalThread.post("serial listen", g -> listen());
        VendorEvents.whenConnected(loaded -> HalThread.until("serial console events", START_MAX_MS, g -> { if (PORT.serialOn()) listen(); }));
    }

    private static void listen() throws Exception {
        if (PORT.systemCallbackSet(sConsole::onEvent)) Log.i(TAG, "serial console events registered");
    }

    /** SCREEN_ON: once more if the vendor has not got it, while the switch is on. */
    static void onScreenOn() {
        if (sConsole == null) return;
        HalThread.post("serial screen on", g -> { if (PORT.serialOn()) listen(); });
    }
}
