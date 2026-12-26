// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.xgimi.serial;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.lumen.menu.Answer;
import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureStore;
import org.lumen.menu.FeatureStore.Origin;
import org.lumen.source.SourceKey;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The Android side of the stock serial port control. The vendor console owns the USB to RS-232 adapter (115200 8N1, frames 2A 2A LEN
 * CMD DATA SUM), answers the frames and runs the keys, power, screen and light itself, then posts the system event 29 "CC:V" for what
 * the stock settings app does (SerialPortControlFactory): switch to an HDMI input, show the inputs, set the light level, picture mode
 * or sound mode, reset, reset every picture mode, the HDMI game speed. Here those go through the one store of the projector as every
 * other write does, without a question (nobody answers one at the port), and the Source key's input change.
 */
public final class SerialConsole {
    private static final String TAG = "LumenSerial";
    /** A command meets the values of now, not those of a menu that was open an hour ago. */
    private static final long FRESH_MS = 2_000L;
    static final String SPEED_BASIC = "basic", SPEED_TOP = "top_speed";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private final Context app;
    private final SerialNames names;
    private final Supplier<FeatureStore> store;
    private final BooleanSupplier onHdmi;
    private final Runnable changed;

    /** {@code onHdmi}: an HDMI input is on screen. {@code changed}: after a value of the menu, for a menu that is open. Both on the main thread. */
    public SerialConsole(Context app, SerialNames names, Supplier<FeatureStore> store, BooleanSupplier onHdmi, Runnable changed) {
        this.app = app;
        this.names = names;
        this.store = store;
        this.onHdmi = onHdmi;
        this.changed = changed;
    }

    /** A system event of the vendor, any thread: it only posts. */
    public void onEvent(int type, String msg) {
        if (type != SerialCommand.EVENT_CONSOLE) return;
        SerialCommand c = SerialCommand.parse(msg);
        Log.i(TAG, "console " + msg + " -> " + c);
        if (c != null) MAIN.post(() -> act(c));
    }

    private void act(SerialCommand c) {
        switch (c.action) {
            case SOURCE:
                if (c.hdmiPort() > 0) SourceKey.openPort(app, c.hdmiPort(), "rs232");
                return;
            case INPUT_LIST:
                SourceKey.press(app, "rs232");
                return;
            case RESET:
                // stock wipes the projector here (setRestoryFactoryAndClearData). On Lumen a wipe goes through the
                // vendor recovery and its misc partition, which no Lumen app writes: logged, nothing done (owner call)
                Log.w(TAG, "factory reset from the port not done on Lumen: " + c);
                return;
            default: {
                FeatureStore s = store.get();
                s.fresh(FRESH_MS, () -> write(s, c, names, onHdmi.getAsBoolean(), a -> {
                    Log.i(TAG, String.valueOf(a));
                    changed.run();
                }));
            }
        }
    }

    /** The commands that change a value of the menu. Main thread. */
    static void write(FeatureStore store, SerialCommand c, SerialNames names, boolean onHdmi, Consumer<Answer> cb) {
        switch (c.action) {
            case BRIGHTNESS:
                store.set(FeatureId.LAMP, Integer.toString(c.light()), Origin.SERIAL, cb);
                return;
            case PICTURE_MODE:
                set(store, FeatureId.PICTURE_MODE, names.picture(c.value), cb);
                return;
            case SOUND_MODE:
                set(store, FeatureId.SOUND_MODE, names.sound(c.value), cb);
                return;
            case RESET_PICTURES:
                store.run(FeatureId.PICTURE_RESET_ALL, Origin.SERIAL, cb);
                return;
            case SUPER_FRAME:
                if (!onHdmi) return;                              // stock: "currentSource is not HDMI, return"
                if (c.value == SerialCommand.FRAME_OFF) store.set(FeatureId.GAME_MODE, "off", Origin.SERIAL, cb);
                else if (c.value == SerialCommand.FRAME_BASIC || c.value == SerialCommand.FRAME_TOP) {
                    String speed = c.value == SerialCommand.FRAME_TOP ? SPEED_TOP : SPEED_BASIC;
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
