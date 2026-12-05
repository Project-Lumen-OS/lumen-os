// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.source.SourceKey;

/**
 * The Android side of the stock serial port control (X50 Ultra, Ultra Max, TITAN). The vendor console owns the USB to
 * RS-232 adapter (115200 8N1, frames 2A 2A LEN CMD DATA SUM), answers the frames and runs the keys, power, screen and
 * light itself, then posts SystemManager event 29 "CC:V" for what the stock settings app does (SerialPortControlFactory):
 * switch to an HDMI input, show the inputs, set the light level, picture mode or sound mode, reset, reset every picture
 * mode, the HDMI game speed. Here those go through the menu's own writes (setConfirmed, the stock sequences, no
 * question) and the Source key's input change. Listens once the switch is on, as events only come then.
 */
final class X50Serial {
    private static final String TAG = "LumenSerial";
    private static final long START_MAX_MS = 120_000L, START_POLL_MS = 2_000L;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static Context sApp;

    private X50Serial() {}

    /** App.onCreate, once: only on a model whose stock page has the port. */
    static synchronized void install(Context ctx) {
        if (sApp != null || !ModelMenu.of(App.bootModel()).has(FeatureId.SERIAL_SWITCH)) return;
        sApp = ctx.getApplicationContext();
        X50SerialRows.onEnabled = () -> HalThread.post("serial listen", X50Serial::listen);
        start(0);
    }

    private static void start(long waited) {
        HalThread.postDelayed("serial start", g -> {
            try {
                if (g.serialOn()) listen(g);
            } catch (Exception e) {
                if (waited < START_MAX_MS) start(waited + START_POLL_MS);
                else Log.w(TAG, "serial port control: no vendor for " + START_MAX_MS / 1000 + " s: " + e);
            }
        }, waited == 0 ? 0 : START_POLL_MS);
    }

    private static void listen(Gmpf g) throws Exception {
        if (g.systemCallbackSet(X50Serial::onEvent)) Log.i(TAG, "serial console events registered");
    }

    /** SCREEN_ON: again after a vendor restart (a new binder), while the switch is on. */
    static void onScreenOn() {
        if (sApp == null) return;
        HalThread.post("serial screen on", g -> { if (g.serialOn()) listen(g); });
    }

    private static void onEvent(int type, String msg) {
        if (type != SerialCommand.EVENT_CONSOLE) return;
        SerialCommand c = SerialCommand.parse(msg);
        Log.i(TAG, "console " + msg + " -> " + c);
        if (c != null) MAIN.post(() -> act(c));
    }

    private static void act(SerialCommand c) {
        Context ctx = sApp;
        ProjectorFeatures f = X50Menu.features(ctx);
        switch (c.action) {
            case SOURCE:
                if (c.hdmiPort() > 0) SourceKey.openPort(ctx, c.hdmiPort(), "rs232");
                return;
            case INPUT_LIST:
                SourceKey.press(ctx, "rs232");
                return;
            case BRIGHTNESS:
                write(f, FeatureId.LAMP, Integer.toString(c.light()));
                return;
            case PICTURE_MODE: {
                String token = ModelMenu.of(App.bootModel()).pictureToken(c.value);
                if (token != null) write(f, FeatureId.PICTURE_MODE, token);
                return;
            }
            case SOUND_MODE: {
                String token = X50MenuTokens.soundToken(c.value);
                if (token != null) write(f, FeatureId.SOUND_MODE, token);
                return;
            }
            case RESET_PICTURES:
                f.runConfirmed(FeatureId.PICTURE_RESET_ALL, r -> X50Menu.refreshIfShowing());
                return;
            case SUPER_FRAME:
                if (!HdmiSource.onHdmi()) return;                 // stock: "currentSource is not HDMI, return"
                if (c.value == SerialCommand.FRAME_OFF) write(f, FeatureId.GAME_MODE, "off");
                else if (c.value == SerialCommand.FRAME_BASIC || c.value == SerialCommand.FRAME_TOP) {
                    write(f, FeatureId.GAME_MODE, "on");
                    write(f, FeatureId.GAME_SPEED, c.value == SerialCommand.FRAME_TOP ? "top_speed" : "basic");
                }
                return;
            case RESET:
                // stock wipes the projector here (setRestoryFactoryAndClearData). On Lumen a wipe goes through the
                // vendor recovery and its misc partition, which no Lumen app writes: logged, nothing done (owner call)
                Log.w(TAG, "factory reset from the port not done on Lumen: " + c);
                return;
            default:
                Log.i(TAG, "not handled on Lumen: " + c);              // settings sync between projectors
        }
    }

    private static void write(ProjectorFeatures f, FeatureId id, String value) {
        f.setConfirmed(id, value, r -> X50Menu.refreshIfShowing());
    }
}
