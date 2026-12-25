// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.eye;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;

import org.lumen.eye.EyeMaskView;
import org.lumen.projector.Family;
import org.lumen.projector.Hal;
import org.lumen.projector.R;
import org.lumen.projector.Ui;
import org.lumen.projector.panel.MenuController;
import org.lumen.projector.ui.Notify;
import org.lumen.projector.ui.OverlayHost;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * MODULE "eye" (v6.2b): runtime side of smart eye protection on Z9X (ToF source 4, vendor class
 * HumDet_Process, thread "hd_mult-tof"). stock analysis,
 * verdict.corrected_decisions; v6.3 requirements 2 (fix B: our UI, no XGIMI binaries).
 *
 * Vendor sequence (libxgimi HumDet_Process::setHumanDetectScreenOnOffMultTof, VERIFIED):
 *   person close -> focusEvent 500 "humDetByMultTof"
 *                -> nuiCommand "1;generalGraphics;{..HDNativeUI_MultTof.bmp..}" (stock nativeui drew a
 *                   black card; on this GSI the init service lumen_nui_fifo only acknowledges it)
 *                -> the vendor dims the light, then focusEvent 501 (statistics JSON)
 *   restore (person gone, 148(true), or UI watchdog timeout) -> "3;generalGraphics; " -> 601.
 *
 * | event           | meaning                                       | UI                                  |
 * |-----------------|-----------------------------------------------|-------------------------------------|
 * | 500             | person detected, vendor dims the light        | opaque black mask, eats keys        |
 * | 601             | light restored by the vendor                  | mask removed                        |
 * | 501             | statistics JSON                               | none                                |
 * | 608             | "brightnessAdjust" (distance dimming thread)  | notice, at most once per 30 min     |
 * | 502/503/602/603 | cutout-class models (not seen on Z9X)         | 502 a notice once a day, 503        |
 * |                 |                                               | transparent key layer (BACK         |
 * |                 |                                               | restores), 602/603 remove it        |
 *
 * The mask is the eye protection window of Lumen OS (apps/core/lumen-eye), the same as LumenEyeGuard shows on the MT9681
 * family. This class owns when it is there and what the keys do.
 *
 * The user always gets the picture back:
 *  - on the mask: BACK / ESC / OK / ENTER (key UP of a press that began on the mask) -> mask off +
 *    148 setHumanDetectScreenOnOff(TRUE);
 *  - gear (GLOBAL_BUTTON, via KeyReceiver -> {@link #onGlobalKey}): short -> same as BACK; held ->
 *    148(true), then 152 setHumanDetectOnOff(false) and a "turned off" notice. {@link EyeKeys} has the rule and where a
 *    model differs, and the hint on the mask says it;
 *  - on the HIDL gmpf family the vendor UI watchdog is armed while the opaque mask is up: 115
 *    uiHeartBeatSet("NativeUIWatch", 1, 3000) and 114 uiHeartBeatDo every 1 s; if this process dies the vendor
 *    restores the light itself (heartBeat -> vtable+0x34 = setHumanDetectScreenOnOff(1), VERIFIED). 115(name, 0) on hide.
 *    114/115 run on their own "lumen-eye" thread (Hal.runEye), never queued behind a slow lumen-hal
 *    task; a beat that completes later than period/2 is logged (tune on the device). A 115(0)
 *    refused because sys.lumen.nui_fifo was not "ready" is retried every 1 s (up to 30 s) once it is.
 *  - SCREEN_OFF (or a 500 while the screen is off) removes the mask without 148; the vendor may
 *    still hold the light dimmed. Unless a 601 arrives first, the next lamp-on (LampControl.lit,
 *    after SCREEN_ON) sends one gated 148(true) unconditionally (harmless when the light is on;
 *    PowerPolicy's own 147 -> 148 check covers only the no-STR path with 196 false).
 * The vendor UI watchdog (114 / 115) is the family's (Family.eyeWatchdog: eye/EyeWatchdog on the HIDL gmpf
 * family). The Z9X HB and the Play 6 have none, its calls are banned there until their own review: if the process
 * dies while the mask is up, the light stays dimmed until the next 148(true) at lamp-on or the vendor's own 601.
 * Gate (Family.nuiReaderReady, sys.lumen.nui_fifo == ready, set by the lumen_nui_fifo service): 148, 152, 114
 * and 115 are sent only while the fifo reader is up, because without it they block a HAL thread
 * (and ours) inside nuiCommand until reboot. Without the reader the mask is still shown on 500 (it
 * alone removes the image light) and BACK still removes it; nothing is sent. Never 148(false), 87, 88.
 *
 * Main thread (Hal focus listeners and GLOBAL_BUTTON run there); HAL I/O only through Hal.run
 * (148 / 152) and Hal.runEye (114 / 115).
 */
public final class EyeGuard {
    private static final String TAG = Family.TAG_PREFIX + "Eye";
    private static final String PREFS = Family.THREAD_PREFIX + "_eye";
    private static final String KEY_NOTICE_DAY = "follow_notice_day";
    /** 608 notice at most this often. */
    private static final long BRIGHT_NOTICE_GAP_MS = 30 * 60_000L;

    /** Opaque black card on 500 (Z9X multi-ToF) or the transparent key layer on 503 (cutout). */
    private static final int MODE_NONE = 0, MODE_MASK = 1, MODE_LAYER = 2;

    private static Context sApp;
    private static View sView;
    private static int sMode = MODE_NONE;
    /** Masked (or 500) at screen-off and no 601 since: 148(true) at the next lamp-on. */
    private static volatile boolean sRestoreAtLampOn;
    private static long sLastBrightNotice = -BRIGHT_NOTICE_GAP_MS;
    private static final EyeKeys KEYS = new EyeKeys();
    /** What the gear key does on this model, read once (null: not read yet). */
    private static EyeKeys.GearOff sGearOff;

    private EyeGuard() {}

    /** App.onCreate, main thread. */
    public static void install(Context ctx) {
        if (sApp != null) return;
        sApp = ctx.getApplicationContext();
        Hal.addFocusEventListener(EyeGuard::onFocusEvent);
        try {
            BroadcastReceiver off = new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent i) {
                    try {
                        if (sMode == MODE_MASK) sRestoreAtLampOn = true;
                        if (sMode != MODE_NONE) hide("screen off");
                    } catch (Throwable t) {
                        Log.w(TAG, "screen off: " + t);
                    }
                }
            };
            sApp.registerReceiver(off, new IntentFilter(Intent.ACTION_SCREEN_OFF), Context.RECEIVER_EXPORTED);
        } catch (Throwable t) {
            Log.w(TAG, "screen-off receiver: " + t);
        }
    }

    /** True while the mask or the key layer is up. Main thread. */
    public static boolean isActive() { return sMode != MODE_NONE; }

    private static void onFocusEvent(int type, String value) {
        try {
            switch (type) {
                case 500:
                    if (!interactive()) {
                        Log.i(TAG, "500 while the screen is off: no mask, 148(true) at the next lamp-on");
                        sRestoreAtLampOn = true;
                        break;
                    }
                    Log.i(TAG, "500 person in front of the lens (" + value + "): mask up, nui="
                            + Family.nuiReaderReady());
                    show(MODE_MASK);
                    break;
                case 601:
                    Log.i(TAG, "601 light restored by the vendor");
                    sRestoreAtLampOn = false;
                    if (sMode == MODE_MASK) hide("601");
                    break;
                case 501:
                    break;                                          // statistics JSON
                case 608:
                    brightnessNotice(value);
                    break;
                case 502:
                    Log.i(TAG, "502 mask on (follow)");
                    followNoticeOncePerDay();
                    break;
                case 503:
                    Log.i(TAG, "503 mask on (safe): key layer up, BACK restores the light");
                    show(MODE_LAYER);
                    break;
                case 602:
                    Log.i(TAG, "602 mask off (follow)");
                    if (sMode == MODE_LAYER) hide("602");
                    break;
                case 603:
                    Log.i(TAG, "603 mask off (safe)");
                    if (sMode == MODE_LAYER) hide("603");
                    Notify.show(sApp, sApp.getString(R.string.eye_notice_exit));
                    break;
                default:
                    break;
            }
        } catch (Throwable t) {
            Log.e(TAG, "event " + type, t);
        }
    }

    /**
     * v6.5 StandbyController (main thread): lamp-only standby started / ended. The display stays on in
     * standby, so there is no SCREEN_OFF: entering it is handled like one (mask removed without 148,
     * 148(true) at the next lamp-on if the mask was up), and {@link #interactive} reports false while
     * it lasts, so a 500 in standby raises no mask.
     */
    public static void onStandbyChanged(boolean standby) {
        if (!standby) return;
        try {
            if (sMode == MODE_MASK) sRestoreAtLampOn = true;
            if (sMode != MODE_NONE) hide("standby");
        } catch (Throwable t) {
            Log.w(TAG, "standby: " + t);
        }
    }

    private static boolean interactive() {
        if (org.lumen.projector.power.StandbyState.isActive()) return false;
        try {
            PowerManager pm = sApp.getSystemService(PowerManager.class);
            return pm == null || pm.isInteractive();
        } catch (Throwable t) {
            return true;
        }
    }

    /**
     * LampControl.lit (any thread): the lamp is confirmed on after a wake. If the screen went off
     * under the mask (or a 500 came while it was off) and no 601 followed, the vendor may still hold
     * the light dimmed: send one gated 148(true). Skipped while a new mask is up (the user restores).
     */
    public static void onLampOn() {
        if (!sRestoreAtLampOn) return;
        Ui.main().post(() -> {
            try {
                if (!sRestoreAtLampOn) return;
                sRestoreAtLampOn = false;
                if (sMode == MODE_MASK) {
                    Log.i(TAG, "lamp on: a new mask is up, no 148 (Back restores)");
                    return;
                }
                if (!Family.nuiReaderReady()) {
                    Log.w(TAG, "lamp on after a masked screen-off: no NUI fifo reader, 148 not sent");
                    return;
                }
                boolean queued = Hal.run((g, g2) ->
                        Log.i(TAG, "lamp on after a masked screen-off: 148(true) -> " + g.restoreEyeProtectionScreen()));
                if (!queued) Log.w(TAG, "lamp on after a masked screen-off: HAL not available, 148 not sent");
            } catch (Throwable t) {
                Log.w(TAG, "onLampOn: " + t);
            }
        });
    }

    // ------------------------------------------------------------------ notices
    private static void followNoticeOncePerDay() {
        String today = new SimpleDateFormat("yyyyMMdd", Locale.ROOT).format(new Date());
        SharedPreferences p = sApp.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (today.equals(p.getString(KEY_NOTICE_DAY, null))) return;
        p.edit().putString(KEY_NOTICE_DAY, today).apply();
        Notify.show(sApp, sApp.getString(R.string.panel_eye), sApp.getString(gearOff() == EyeKeys.GearOff.NEVER
                ? R.string.eye_notice_none : R.string.eye_notice_where));
    }

    /** 608 "brightnessAdjust": stock HighTemperatureTipsDialog-like tip, rate-limited, never over the mask. */
    private static void brightnessNotice(String value) {
        Log.i(TAG, "608 " + value);
        if (value == null || !value.contains("brightnessAdjust") || sMode != MODE_NONE) return;
        long now = SystemClock.elapsedRealtime();
        if (now - sLastBrightNotice < BRIGHT_NOTICE_GAP_MS) return;
        sLastBrightNotice = now;
        Notify.show(sApp, sApp.getString(R.string.eye_bright_reduced));
    }

    // ------------------------------------------------------------------ mask / layer
    private static void show(int mode) {
        if (sMode == mode) return;
        if (sMode != MODE_NONE) hide("replaced");
        View v = mode == MODE_MASK ? new Mask(sApp) : new KeyLayer(sApp);
        WindowManager.LayoutParams lp = OverlayHost.fullscreenParams();
        lp.setTitle(mode == MODE_MASK ? Family.TAG_PREFIX + "EyeMask" : Family.TAG_PREFIX + "EyeLayer");
        OverlayHost host = OverlayHost.get(sApp);
        host.dismissAll(false);                                     // the mask must get key focus
        if (!host.addStatic(v, lp)) {
            Log.e(TAG, "mask could not be added");
            return;
        }
        sView = v;
        sMode = mode;
        KEYS.reset();
        v.requestFocus();
        if (mode == MODE_MASK) Family.eyeWatchdog(true);
    }

    /** Removes the mask / layer and disarms the watchdog. Sends no 148. */
    private static void hide(String why) {
        if (sMode == MODE_NONE) return;
        View v = sView;
        sView = null;
        sMode = MODE_NONE;
        Log.i(TAG, "mask removed (" + why + ")");
        if (v != null) {
            try { OverlayHost.get(sApp).removeStatic(v); } catch (Throwable t) { Log.w(TAG, "remove: " + t); }
        }
        Family.eyeWatchdog(false);
    }

    /**
     * User action: mask off, then (only with the fifo reader up) 148(true); turnOff also sends
     * 152(false) after it and shows "turned off". Main thread.
     */
    private static void restoreByUser(String why, final boolean turnOff) {
        hide(why);
        if (!Family.nuiReaderReady()) {
            Log.w(TAG, why + ": no NUI fifo reader (" + Family.NUI_READY_PROP
                    + " != ready): 148" + (turnOff ? "/152" : "") + " not sent (would block in nuiCommand)");
            if (turnOff) Notify.show(sApp, sApp.getString(R.string.eye_unavailable));
            return;
        }
        boolean queued = Hal.run((g, g2) -> {
            try {
                Log.i(TAG, why + ": 148(true) -> " + g.restoreEyeProtectionScreen());
            } catch (Exception e) {
                Log.w(TAG, why + ": 148(true) failed: " + e);
            }
            if (turnOff) {
                boolean r = false;
                try {
                    r = g.setEyeProtection(false);
                    Log.i(TAG, why + ": 152(false) -> " + r);
                } catch (Exception e) {
                    Log.w(TAG, why + ": 152(false) failed: " + e);
                }
                Notify.show(sApp, sApp.getString(r ? R.string.eye_off_done : R.string.toast_failed));
            }
        });
        if (!queued) Log.w(TAG, why + ": HAL not available, 148 not sent");
    }

    // ------------------------------------------------------------------ keys
    /** What the gear key does on this model, for the keys, the hint and the notice. Read once; the mask comes up without it. */
    private static EyeKeys.GearOff gearOff() {
        try {
            if (sGearOff == null) sGearOff = EyeKeys.GearOff.of(MenuController.profile(sApp));
            return sGearOff;
        } catch (Throwable t) {
            Log.w(TAG, "menu profile: " + t);
            return EyeKeys.GearOff.NEVER;
        }
    }

    /**
     * KeyReceiver, every GLOBAL_BUTTON after the power key, main thread. Returns true (consumed)
     * while the mask or layer is up: the gear gives the picture back ({@link EyeKeys#global}); every other global key is
     * eaten so no panel or app opens behind the mask.
     */
    public static boolean onGlobalKey(KeyEvent ev) {
        if (sMode == MODE_NONE) return false;
        try {
            String key = KeyEvent.keyCodeToString(ev.getKeyCode());
            act(KEYS.global(ev, gearOff()), "global " + key, ev);
        } catch (Throwable t) {
            Log.w(TAG, "global key: " + t);
        }
        return true;
    }

    /** A key of the mask or the layer, which has the key focus: every key is eaten. */
    private static boolean onWindowKey(KeyEvent ev, boolean okToo) {
        try {
            act(KEYS.window(ev, okToo), KeyEvent.keyCodeToString(ev.getKeyCode()), ev);
        } catch (Throwable t) {
            Log.w(TAG, "key: " + t);
        }
        return true;
    }

    private static void act(EyeKeys.Act act, String key, KeyEvent ev) {
        if (act != EyeKeys.Act.EAT) {
            restoreByUser(key, act == EyeKeys.Act.PICTURE_AND_OFF);
        } else if (ev.getAction() == KeyEvent.ACTION_DOWN && ev.getRepeatCount() == 0) {
            Log.i(TAG, "key " + key + " down, eaten (mask up)");
        }
    }

    // ------------------------------------------------------------------ views
    /** The line on the mask that says what the keys do on this model. */
    private static CharSequence hint(Context c) {
        String back = c.getString(R.string.eye_mask_hint);
        switch (gearOff()) {
            case PRESS: return back + " · " + c.getString(R.string.eye_mask_hint_gear);
            case HELD: return back + " · " + c.getString(R.string.eye_mask_hint_gear_held);
            default: return back;
        }
    }

    /** 500: the eye protection window of Lumen OS (lumen-eye) with the keys that give the picture back. */
    private static final class Mask extends FrameLayout {
        Mask(Context c) {
            super(c);
            setFocusable(true);
            setFocusableInTouchMode(true);
            setDefaultFocusHighlightEnabled(false);
            addView(new EyeMaskView(c, c.getText(R.string.eye_mask_title), c.getText(R.string.lumen_eye_person), hint(c)));
        }

        @Override public boolean dispatchKeyEvent(KeyEvent e) {
            return onWindowKey(e, true);
        }
    }

    /** 503 (cutout models): transparent, draws nothing, takes key focus; BACK (UP) restores. */
    private static final class KeyLayer extends View {
        KeyLayer(Context c) {
            super(c);
            setFocusable(true);
            setFocusableInTouchMode(true);
            setDefaultFocusHighlightEnabled(false);
            setWillNotDraw(true);
        }

        @Override public boolean dispatchKeyEvent(KeyEvent e) {
            return onWindowKey(e, false);
        }
    }
}
