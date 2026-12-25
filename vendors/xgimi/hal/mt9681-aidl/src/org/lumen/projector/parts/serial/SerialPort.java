// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.serial;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.lumen.hdmi.InputWindow;
import org.lumen.menu.Answer;
import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureStore;
import org.lumen.menu.FeatureStore.Origin;
import org.lumen.projector.hal.HalThread;
import org.lumen.projector.model.ModelMenu;
import org.lumen.projector.model.Unit;
import org.lumen.projector.panel.MenuTokens;
import org.lumen.projector.panel.ProjectorMenu;
import org.lumen.projector.panel.QuickPanel;
import org.lumen.source.SourceKey;

import java.util.function.Consumer;

/**
 * The Android side of the stock serial port control (X50 Ultra, Ultra Max, TITAN). The vendor console owns the USB to
 * RS-232 adapter (115200 8N1, frames 2A 2A LEN CMD DATA SUM), answers the frames and runs the keys, power, screen and
 * light itself, then posts SystemManager event 29 "CC:V" for what the stock settings app does (SerialPortControlFactory):
 * switch to an HDMI input, show the inputs, set the light level, picture mode or sound mode, reset, reset every picture
 * mode, the HDMI game speed. Here those go through the one store of the projector as every other write does, without a
 * question (nobody answers one at the port), and the Source key's input change. Listens once the switch is on, as events
 * only come then.
 */
final class SerialPort {
    private static final String TAG = "LumenSerial";
    private static final long START_MAX_MS = 120_000L, START_POLL_MS = 2_000L;
    /** A command meets the values of now, not those of a menu that was open an hour ago. */
    private static final long FRESH_MS = 2_000L;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** The port's own client, on the thread of the HDMI and sound modules (HalThread). */
    private static final SerialGmpf PORT = new SerialGmpf();
    private static Context sApp;

    private SerialPort() {}

    /** Process start, once: only on a model whose stock page has the port. */
    static synchronized void install(Context ctx) {
        if (sApp != null || !ModelMenu.of(Unit.model()).has(FeatureId.SERIAL_SWITCH)) return;
        sApp = ctx.getApplicationContext();
        SerialRows.onEnabled = () -> HalThread.post("serial listen", g -> listen());
        start(0);
    }

    private static void start(long waited) {
        HalThread.postDelayed("serial start", g -> {
            try {
                if (PORT.serialOn()) listen();
            } catch (Exception e) {
                if (waited < START_MAX_MS) start(waited + START_POLL_MS);
                else Log.w(TAG, "serial port control: no vendor for " + START_MAX_MS / 1000 + " s: " + e);
            }
        }, waited == 0 ? 0 : START_POLL_MS);
    }

    private static void listen() throws Exception {
        if (PORT.systemCallbackSet(SerialPort::onEvent)) Log.i(TAG, "serial console events registered");
    }

    /** SCREEN_ON: again after a vendor restart (a new binder), while the switch is on. */
    static void onScreenOn() {
        if (sApp == null) return;
        HalThread.post("serial screen on", g -> { if (PORT.serialOn()) listen(); });
    }

    private static void onEvent(int type, String msg) {
        if (type != SerialCommand.EVENT_CONSOLE) return;
        SerialCommand c = SerialCommand.parse(msg);
        Log.i(TAG, "console " + msg + " -> " + c);
        if (c != null) MAIN.post(() -> act(c));
    }

    private static void act(SerialCommand c) {
        Context ctx = sApp;
        switch (c.action) {
            case SOURCE:
                if (c.hdmiPort() > 0) SourceKey.openPort(ctx, c.hdmiPort(), "rs232");
                return;
            case INPUT_LIST:
                SourceKey.press(ctx, "rs232");
                return;
            case RESET:
                // stock wipes the projector here (setRestoryFactoryAndClearData). On Lumen a wipe goes through the
                // vendor recovery and its misc partition, which no Lumen app writes: logged, nothing done (owner call)
                Log.w(TAG, "factory reset from the port not done on Lumen: " + c);
                return;
            default: {
                FeatureStore store = ProjectorMenu.store(ctx);
                store.fresh(FRESH_MS, () -> write(store, c, ModelMenu.of(Unit.model()),
                        InputWindow.get().port() != InputWindow.NONE, a -> {
                    Log.i(TAG, String.valueOf(a));
                    QuickPanel.refreshIfShowing();
                }));
            }
        }
    }

    /** The commands that change a value of the menu; {@code onHdmi}: an HDMI input is on screen. Main thread. */
    static void write(FeatureStore store, SerialCommand c, ModelMenu model, boolean onHdmi, Consumer<Answer> cb) {
        switch (c.action) {
            case BRIGHTNESS:
                store.set(FeatureId.LAMP, Integer.toString(c.light()), Origin.SERIAL, cb);
                return;
            case PICTURE_MODE:
                set(store, FeatureId.PICTURE_MODE, model.pictureToken(c.value), cb);
                return;
            case SOUND_MODE:
                set(store, FeatureId.SOUND_MODE, MenuTokens.soundToken(c.value), cb);
                return;
            case RESET_PICTURES:
                store.run(FeatureId.PICTURE_RESET_ALL, Origin.SERIAL, cb);
                return;
            case SUPER_FRAME:
                if (!onHdmi) return;                              // stock: "currentSource is not HDMI, return"
                if (c.value == SerialCommand.FRAME_OFF) store.set(FeatureId.GAME_MODE, "off", Origin.SERIAL, cb);
                else if (c.value == SerialCommand.FRAME_BASIC || c.value == SerialCommand.FRAME_TOP) {
                    String speed = c.value == SerialCommand.FRAME_TOP ? MenuTokens.SPEED_TOP : MenuTokens.SPEED_BASIC;
                    store.set(FeatureId.GAME_MODE, "on", Origin.SERIAL, a -> {
                        cb.accept(a);
                        store.set(FeatureId.GAME_SPEED, speed, Origin.SERIAL, cb);   // the speed belongs to a running game mode
                    });
                }
                return;
            default:
                Log.i(TAG, "not handled on Lumen: " + c);              // settings sync between projectors
        }
    }

    /** {@code value} null: a number of the vendor that this model has no option for. */
    private static void set(FeatureStore store, FeatureId f, String value, Consumer<Answer> cb) {
        if (value != null) store.set(f, value, Origin.SERIAL, cb);
    }
}
