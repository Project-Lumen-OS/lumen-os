// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.util.Log;

import org.lumen.hdmi.InputWindow;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.projector.Hal;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.picture.PictureModes;
import org.lumen.xgimi.serial.SerialConsole;
import org.lumen.xgimi.serial.SerialNames;
import org.lumen.xgimi.serial.SerialPage;

import java.util.function.Consumer;

/**
 * The serial port of the T10 (serial_port_control_state): its page, and the commands that the vendor hands on ({@link SerialConsole}). The
 * vendor hears a listener only while the switch is on, so none is registered before.
 */
public final class HidlSerial {
    private static final String TAG = "LumenSerial";

    private static final SerialNames NAMES = new SerialNames() {
        @Override public String picture(int number) { return PictureModes.model().mode(number); }

        @Override public int pictureNumber(String token) { return number(PictureModes.model().wire(FeatureId.PICTURE_MODE, token)); }

        @Override public String sound(int number) { return GmpfTables.SOUND_MODE.token(number); }

        @Override public int soundNumber(String token) { return number(GmpfTables.SOUND_MODE.wire(token)); }

        private int number(Integer wire) { return wire == null ? -1 : wire; }
    };

    private static SerialConsole sConsole;

    private HidlSerial() {}

    /** The start of the app: on a model with the page, and again after every connection with the vendor. */
    public static synchronized void install(Context app) {
        if (!MenuController.profile(app).has(FeatureId.SERIAL_SWITCH)) return;
        sConsole = new SerialConsole(app, NAMES, () -> ProjectorMenu.store(app), () -> InputWindow.get().port() != InputWindow.NONE, QuickPanel::refreshIfShowing);
        Hal.addConnectedListener(HidlSerial::connected);
        connected();
    }

    private static void connected() {
        Hal.run((g, g2) -> { if (g2.serialOn()) listen(g); });
    }

    /** HAL thread. */
    private static void listen(GmpfClient g) throws Exception {
        SerialConsole c = sConsole;
        if (c == null) return;
        g.setSystemListener(c::onEvent);
        Log.i(TAG, "serial console events registered");
    }

    /** HAL thread. */
    static MenuState read(Gmpf2Client g2) {
        MenuState.Builder b = MenuState.builder();
        new SerialPage(g2, NAMES).show(b);
        return b.build();
    }

    /** HAL thread: null when the vendor has the value. */
    static Result set(FeatureId f, String v, GmpfClient g, Gmpf2Client g2) throws Exception {
        if (!Boolean.TRUE.equals(new SerialPage(g2, NAMES).set(f, v))) return Result.failed(null);
        if (f == FeatureId.SERIAL_SWITCH && "on".equals(v)) listen(g);
        return null;
    }

    /** {@code cb}, and after a change that took the port hears of it, as in the stock menu. */
    static Consumer<Result> told(FeatureId f, String v, Consumer<Result> cb) {
        return r -> {
            cb.accept(r);
            if (r != null && r.kind == ResultKind.DONE) Hal.run((g, g2) -> new SerialPage(g2, NAMES).report(f, v));
        };
    }
}
