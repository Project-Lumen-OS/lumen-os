// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ambient;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;

import org.lumen.projector.Hal;
import org.lumen.projector.dream.Screensaver;
import org.lumen.projector.power.LampLevel;
import org.lumen.projector.power.LampLoan;
import org.lumen.projector.power.LevelLoan;
import org.lumen.projector.power.StandbyState;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.projector.ui.Panel;
import org.lumen.ui.theme.Theme;

/**
 * Play 6 ambient light (stock analysis of the stock v1.7.116 path, design notes "P3 stock features").
 *
 * What stock does on the G0058: the stand has NO separate atmosphere LED (system.ini has no atmosLightCfgPath, so
 * the vendor library creates no AtmosLightControl; lamplight.ini is the single MCU status LED). The "ambient speaker" light
 * of stock (SystemUI AmbientLightSettingActivity + the stock FM app AtmosphereLightService) is the projector
 * itself drawing a full-screen coloured animation: colours orange, blue, yellow, green, pink, purple, colourful
 * (cycles the six) and none (picture off, IGmpf 195(false)); effects standard (steady, pulses with music), always
 * (steady), rhythm (breathing 2.5 s in, 4 s hold, 2.5 s out; pulses with music). The choice lives in
 * Settings.Global ambient_light_data as {"color":..., "mode":...} (default orange / standard); stock UP / DOWN
 * cycle the colour, LEFT / RIGHT / OK send the media keys 88 / 87 / 85. No IGmpf2 atmosphere (95..112) call is
 * made by stock on the Play 6, and none is made here (the setters reach a NULL device on the G0058; status 4 is
 * a factory state).
 *
 * Lumen opens it from the quick panel (Ambient light page) instead of the closing of the device (that trigger is
 * the vendor music-player event, IGmpf 227, not reviewed: see design notes). The same Global key and values are used,
 * so a choice survives the way stock keeps it. Differences: "none" is not offered here (the Bluetooth speaker
 * mode has its own "light off"); the music pulse follows a fixed beat while media plays (AudioManager.isMusicActive,
 * no RECORD_AUDIO for a Visualizer); the night light use: an optional lower projector brightness while the light
 * shows (IGmpf 176, only ever lower than the level read with 177 before, so the vendor's battery power saving is
 * never turned off by it), the level read back and restored at the end only while it is still ours (a marker
 * covers a process death).
 *
 * The choice is kept by {@link AmbientChoice}, the light itself is drawn by {@link AmbientView}; this is their window.
 *
 * HAL: IGmpf 177 read, 176(1..10) write, both existing Play6Gmpf methods, on p6-hal. Log tag P6Ambient.
 */
public final class AmbientLight extends Panel {
    static final String TAG = "LumenAmbient";

    /** The brightness and, without a colour, the lamp: both go back to the user at the end. */
    private static final LevelLoan LOAN = new LevelLoan(TAG);
    private static final LampLoan LAMP = new LampLoan(TAG, "ambient light");
    private static final long RECOVER_DELAY_MS = 7_000;

    private static volatile AmbientLight sOpen;

    private final Context app;
    private int color;
    private int mode;

    private AmbientLight(Context app) {
        this.app = app;
    }

    // ================================================================== open / close (main thread)
    public static boolean isOpen() { return sOpen != null; }

    /** Shows the ambient light. Main thread. */
    public static void open(Context ctx) {
        Context app = ctx.getApplicationContext();
        if (sOpen != null) return;
        Screensaver.end("ambient light");                                // the light goes down from the level of the user
        AmbientLight p = new AmbientLight(app);
        p.color = AmbientChoice.colorIndex(app);
        p.mode = AmbientChoice.modeIndex(app);
        if (!OverlayHost.get(app).show(p)) {
            Log.w(TAG, "window could not be added");
            return;
        }
        sOpen = p;
        Log.i(TAG, "on: color " + AmbientChoice.COLORS[p.color] + ", effect " + AmbientChoice.MODES[p.mode] + ", level " + AmbientChoice.level(app));
        final int want = AmbientChoice.level(app);
        if (want > 0) Hal.run((g, g2) -> dim(app, Hal.lampLevel(g), want));
    }

    /** The light window is shown: its next colour (the remote's shortcut key). Main thread. */
    public static void nextColorShown() {
        AmbientLight p = sOpen;
        if (p == null || p.view == null) return;
        p.view.nextColor();
        p.colorChosen();
    }

    /** Closes the ambient light if it is shown (the speaker mode, a HOME press). Main thread. */
    public static void close() {
        AmbientLight p = sOpen;
        if (p != null) p.dismiss();
    }

    /**
     * Play6Modules at the start gate: a brightness that a dead process left lowered is restored after the next IGmpf
     * (re)connect, only while 177 still reads the level we set, and a lamp that it left out is lit.
     */
    public static void install(Context ctx) {
        final Context app = ctx.getApplicationContext();
        LAMP.recover(() -> prefs(app), () -> sOpen != null);
        Hal.addConnectedListener(() -> {
            if (!LevelLoan.owed(prefs(app))) return;
            Hal.runDelayed((g, g2) -> {
                if (sOpen == null && !sHeldBySpeaker) LOAN.giveBack(prefs(app), Hal.lampLevel(g), "connect");
            }, RECOVER_DELAY_MS);
        });
    }

    /** The speaker mode shows its own ambient light and holds the brightness choice (main thread writes). */
    private static volatile boolean sHeldBySpeaker;

    /**
     * Lumen 1.0.6, one "Ambient speaker" mode (stock parity, 2026-10-24): the speaker mode's ambient light uses
     * the same brightness choice as this window. On: 176 to the chosen level when lower (marker first, as here); off:
     * the level back when this window is not open either.
     */
    public static void holdLevel(Context ctx, boolean on) {
        final Context app = ctx.getApplicationContext();
        sHeldBySpeaker = on;
        if (on) {
            final int want = AmbientChoice.level(app);
            if (want > 0) Hal.run((g, g2) -> dim(app, Hal.lampLevel(g), want));
        } else if (sOpen == null && LevelLoan.owed(prefs(app))) {
            Hal.run((g, g2) -> LOAN.giveBack(prefs(app), Hal.lampLevel(g), "speaker light off"));
        }
    }

    /** p6-hal: the light down to {@code want}, and back at once when the light was closed before this ran. */
    private static void dim(Context app, LampLevel g, int want) {
        LOAN.dim(prefs(app), g, want);
        if (sOpen == null && !sHeldBySpeaker) LOAN.giveBack(prefs(app), g, "closed meanwhile");
    }

    // ================================================================== window
    private AmbientView view;

    @Override
    protected WindowManager.LayoutParams onCreateLayoutParams(Context c) {
        return fullscreen(c);
    }

    /** Full-screen focusable overlay over the real display size, screen kept on (also the speaker mode's). */
    public static WindowManager.LayoutParams fullscreen(Context c) {
        WindowManager.LayoutParams lp = OverlayHost.fullscreenParams();
        try {
            android.graphics.Point real = new android.graphics.Point();
            c.getSystemService(WindowManager.class).getDefaultDisplay().getRealSize(real);
            if (real.x > 0 && real.y > 0) { lp.width = real.x; lp.height = real.y; }
        } catch (Throwable t) {
            Log.w(TAG, "real display size: " + t);
        }
        lp.x = 0;
        lp.y = 0;
        lp.flags |= WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
        return lp;
    }

    @Override
    protected long autoHideMs() { return 0; }                            // stays until BACK / HOME

    @Override
    protected View onCreateView(Context c) {
        view = new AmbientView(c, color, mode);
        return view;
    }

    @Override
    protected void onShown(View root) {
        root.setAlpha(0f);
        root.animate().alpha(1f).setDuration(Theme.Motion.MS600).start();
        view.start();
        if (color == AmbientChoice.NONE && !StandbyState.isActive()) LAMP.putOut(prefs(app));
    }

    @Override
    protected void animateOut(View root, Runnable end) {
        root.animate().cancel();
        root.animate().alpha(0f).setDuration(Theme.Motion.MS300).withEndAction(end).start();
    }

    @Override
    protected void onDismissed() {
        if (sOpen == this) sOpen = null;
        if (view != null) view.stop();
        Log.i(TAG, "off");
        LAMP.giveBack(prefs(app), "end");
        if (LevelLoan.owed(prefs(app)) && !Hal.run((g, g2) -> LOAN.giveBack(prefs(app), Hal.lampLevel(g), "off"))) {
            Log.w(TAG, "brightness restore not queued: left to the connect hook");
        }
    }

    /** BACK closes the light, except while the projector is closed (2026-10-24): then only opening it does. */
    @Override
    protected boolean onBack() {
        if (org.lumen.projector.speaker.Lid.isClosed()) {
            Log.i(TAG, "BACK ignored: the projector is closed");
            return true;
        }
        return false;
    }

    /** Stock keys: UP / DOWN colour, LEFT / RIGHT / OK media keys 88 / 87 / 85; BACK closes (Panel). */
    @Override
    protected boolean onKeyEvent(KeyEvent ev) {
        boolean used = view != null && view.onKey(ev);
        if (used) colorChosen();
        return used;
    }

    /** From "None" to a colour: it needs the lamp. */
    private void colorChosen() {
        if (LAMP.out() && view.color() != AmbientChoice.NONE) LAMP.giveBack(prefs(app), "color");
    }

    private static SharedPreferences prefs(Context c) { return AmbientChoice.prefs(c); }
}
