// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.eye;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.SystemClock;
import android.os.SystemProperties;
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
import org.lumen.projector.eye.EyeRequest.Cover;
import org.lumen.projector.panel.MenuController;
import org.lumen.projector.power.ScreenState;
import org.lumen.projector.power.StandbyState;
import org.lumen.projector.ui.Notify;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.ui.Newest;

import java.util.function.Consumer;

/**
 * The eye protection of the gmpf families while the projector runs: the window over the picture when somebody is near the lens,
 * and its keys. What has to be there is {@link EyeRequest}'s; this class puts it on the screen and talks to the vendor.
 *
 * | event           | meaning                                         | window                               |
 * |-----------------|-------------------------------------------------|--------------------------------------|
 * | 500 until 601   | the vendor dims its light (Z9X, HB, Play 6, T10)| black, or grey for a camera; eats keys|
 * | 502 until 602   | the vendor wants a silhouette drawn (RS 20)     | the same, over the whole picture     |
 * | 503 until 603   | the vendor switched its light off (its other mode)| transparent, BACK restores         |
 * | 501             | statistics JSON                                 | none, but see EyeRequest             |
 * | 608             | "brightnessAdjust" (distance dimming thread)    | notice, at most once per 30 min      |
 *
 * Vendor sequence of 500 (libxgimi HumDet_Process::setHumanDetectScreenOnOffMultTof, VERIFIED): focusEvent 500, then the command
 * "1;generalGraphics;{..HDNativeUI_MultTof.bmp..}" into its pipe (the stock nativeui drew a black card; here the init service
 * lumen_nui_fifo acknowledges it), then it dims the light, 501. Back (person gone, 148(true), or UI watchdog timeout):
 * "3;generalGraphics; ", 601. Of 502 (HumDet_Multtof_Cutout::humdet_by_multtof_cutout): {@link EyeRequest}.
 *
 * The mask is the eye protection window of Lumen OS (apps/core/lumen-eye), the same as LumenEyeGuard shows on the MT9681
 * family.
 *
 * The user always gets the picture back:
 *  - on the mask: BACK / ESC / OK / ENTER (key UP of a press that began on the mask) -> mask off, and where the vendor holds its
 *    light 148 setHumanDetectScreenOnOff(TRUE). Over a silhouette nothing is sent: the stock sends nothing there either, and the
 *    light is on;
 *  - gear (GLOBAL_BUTTON, via KeyReceiver -> {@link #onGlobalKey}): short -> same as BACK; held -> also
 *    152 setHumanDetectOnOff(false) and a "turned off" notice. {@link EyeKeys} has the rule and where a
 *    model differs, and the hint on the mask says it;
 *  - on the HIDL gmpf family the vendor UI watchdog is armed while the vendor holds its light and the mask is up: 115
 *    uiHeartBeatSet("NativeUIWatch", 1, 3000) and 114 uiHeartBeatDo every 1 s; if this process dies the vendor
 *    restores the light itself (heartBeat -> vtable+0x34 = setHumanDetectScreenOnOff(1), VERIFIED). 115(name, 0) on hide.
 *    114/115 run on their own "lumen-eye" thread (Hal.runEye), never queued behind a slow lumen-hal
 *    task; a beat that completes later than period/2 is logged (tune on the device). A 115(0)
 *    refused because sys.lumen.nui_fifo was not "ready" is retried every 1 s (up to 30 s) once it is.
 *  - SCREEN_OFF (or a 500 while the screen is off) removes the mask without 148; the vendor may
 *    still hold the light dimmed. Unless a 601 arrives first, the next lamp-on (LampControl.lit,
 *    after SCREEN_ON) sends one gated 148(true) unconditionally (harmless when the light is on;
 *    LampControl's own 147 -> 148 check covers only the no-STR path with 196 false).
 * Once a second it also looks at what the reader of the pipe says: init does not tell apps about properties. So the cover of a
 * silhouette comes without its event, in a process that has just started and while the reader is dead.
 *
 * The vendor UI watchdog (114 / 115) is the family's (Family.eyeWatchdog: eye/EyeWatchdog on the HIDL gmpf
 * family). The Z9X HB and the Play 6 have none, its calls are banned there: if the process
 * dies while the mask is up, the light stays dimmed until the next 148(true) at lamp-on or the vendor's own 601.
 * Gate (Family.nuiReaderReady, sys.lumen.nui_fifo == ready, set by the lumen_nui_fifo service): 148, 152, 114
 * and 115 are sent only while the fifo reader is up, because without it they block a HAL thread
 * (and ours) inside nuiCommand until reboot. Without the reader the mask is still shown (it
 * alone removes the image light) and BACK still removes it; nothing is sent. Never 148(false), 87, 88.
 *
 * Main thread (Hal focus listeners and GLOBAL_BUTTON run there); HAL I/O only through Hal.run
 * (148 / 151 / 152) and Hal.runEye (114 / 115).
 */
public final class EyeGuard {
    private static final String TAG = Family.TAG_PREFIX + "Eye";
    /** 608 notice at most this often. */
    private static final long BRIGHT_NOTICE_GAP_MS = 30 * 60_000L;

    private static final long LOOK_MS = 1_000L;

    private static Context sApp;
    private static EyeRequest sRequest = new EyeRequest();
    private static View sView;
    /** What {@link #sView} is there for. Written on the main thread. */
    private static volatile Cover sShown = Cover.NONE;
    /** The switch as the vendor told it since the reader of its pipe was found dead, null: not told yet. */
    private static Boolean sOn;
    private static boolean sAsking;
    private static final Newest SWITCH = new Newest();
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
            BroadcastReceiver screen = new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent i) {
                    if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) pictureOff("screen off");
                    else apply("screen on");
                }
            };
            IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_OFF);
            f.addAction(Intent.ACTION_SCREEN_ON);
            sApp.registerReceiver(screen, f, Context.RECEIVER_EXPORTED);
        } catch (Throwable t) {
            Log.w(TAG, "screen receiver: " + t);
        }
        LOOK.run();
    }

    /**
     * The menu has the switch: not on an image that refuses the vendor, because nobody draws there for its detector. An older image
     * may be such a one below a newer app. Any thread.
     */
    public static boolean offered() { return !EyeRequest.REFUSES.equals(SystemProperties.get(Family.NUI_READY_PROP, "")); }

    /** Looks at what the reader of the vendor's pipe says, once a second. */
    private static final Runnable LOOK = new Runnable() {
        @Override public void run() {
            try {
                String reader = SystemProperties.get(Family.NUI_READY_PROP, "");
                if (EyeRequest.DEAD.equals(reader)) askSwitch();
                else {
                    sOn = null;
                    sAsking = false;
                    SWITCH.drop();
                }
                sRequest.look(reader, SystemProperties.get(EyeRequest.HEARD_PROP, ""), sOn);
                apply("the reader is " + reader);
            } catch (Throwable t) {
                Log.w(TAG, "look: " + t);
            }
            Ui.main().postDelayed(this, LOOK_MS);
        }
    };

    /** Nobody hears the vendor: is the eye protection on at all? A read that never goes into its pipe. */
    private static void askSwitch() {
        if (sOn != null || sAsking) return;
        sAsking = true;
        Consumer<Boolean> told = SWITCH.only(on -> {                 // null: not read, or the vendor is away too. The next look asks again
            sAsking = false;
            sOn = on;
        });
        Hal.query((g, g2) -> g.getEyeProtection(), told::accept);
    }

    /** True while the mask or the key layer is up. Any thread: the steps of the network API ask on theirs. */
    public static boolean isActive() { return sShown != Cover.NONE; }

    private static void onFocusEvent(int type, String value) {
        try {
            switch (type) {
                case 500:
                    if (!interactive()) {
                        Log.i(TAG, "500 while the screen is off: no mask, 148(true) at the next lamp-on");
                        sRestoreAtLampOn = true;
                        return;
                    }
                    Log.i(TAG, "500 person in front of the lens (" + value + "), nui=" + Family.nuiReaderReady());
                    break;
                case 601:
                    Log.i(TAG, "601 light restored by the vendor");
                    sRestoreAtLampOn = false;
                    break;
                case 502: Log.i(TAG, "502 the vendor wants a silhouette: the picture is covered"); break;
                case 602: Log.i(TAG, "602 nobody there any more"); break;
                case 503: Log.i(TAG, "503 the vendor switched its light off: BACK restores it"); break;
                case 603:
                    Log.i(TAG, "603 light back on");
                    Notify.show(sApp, sApp.getString(R.string.eye_notice_exit));
                    break;
                case 608:
                    brightnessNotice(value);
                    return;
                case 501: break;
                default: return;
            }
            sRequest.event(type, value);
            apply(String.valueOf(type));
        } catch (Throwable t) {
            Log.e(TAG, "event " + type, t);
        }
    }

    /**
     * StandbyController (main thread): lamp-only standby started / ended. The display stays on in
     * standby, so there is no SCREEN_OFF: entering it is handled like one (mask removed without 148,
     * 148(true) at the next lamp-on if the mask was up), and {@link #interactive} reports false while
     * it lasts, so a 500 in standby raises no mask.
     */
    public static void onStandbyChanged(boolean standby) {
        if (standby) pictureOff("standby");
        else apply("standby over");
    }

    private static void pictureOff(String why) {
        try {
            if (sShown.lightDown()) sRestoreAtLampOn = true;
            sRequest.pictureOff();
            hide(why);
        } catch (Throwable t) {
            Log.w(TAG, why + ": " + t);
        }
    }

    /** Somebody may see the picture; a screen that cannot be read counts, or the mask would be missing for eyes near the lens. */
    private static boolean interactive() {
        return !StandbyState.isActive() && !ScreenState.now(sApp).isOff();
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
                sRestoreAtLampOn = false;                           // what does not reach the vendor is owed to the next lamp-on
                if (sShown.lightDown()) {
                    Log.i(TAG, "lamp on: a new mask is up, no 148 (Back restores)");
                    return;
                }
                if (!Family.nuiReaderReady()) {
                    sRestoreAtLampOn = true;
                    Log.w(TAG, "lamp on after a masked screen-off: no NUI fifo reader, 148 not sent");
                    return;
                }
                boolean queued = Hal.run((g, g2) -> {
                    try {
                        Log.i(TAG, "lamp on after a masked screen-off: 148(true) -> " + g.restoreEyeProtectionScreen());
                    } catch (Exception e) {
                        sRestoreAtLampOn = true;
                        Log.w(TAG, "lamp on after a masked screen-off: 148(true) failed: " + e);
                    }
                });
                if (!queued) {
                    sRestoreAtLampOn = true;
                    Log.w(TAG, "lamp on after a masked screen-off: HAL not available, 148 not sent");
                }
            } catch (Throwable t) {
                Log.w(TAG, "onLampOn: " + t);
            }
        });
    }

    // ------------------------------------------------------------------ notices
    /** 608 "brightnessAdjust": stock HighTemperatureTipsDialog-like tip, rate-limited, never over the mask. */
    private static void brightnessNotice(String value) {
        Log.i(TAG, "608 " + value);
        if (value == null || !value.contains("brightnessAdjust") || isActive()) return;
        long now = SystemClock.elapsedRealtime();
        if (now - sLastBrightNotice < BRIGHT_NOTICE_GAP_MS) return;
        sLastBrightNotice = now;
        Notify.show(sApp, sApp.getString(R.string.eye_bright_reduced));
    }

    // ------------------------------------------------------------------ mask / layer
    /** What {@link EyeRequest} wants is on the screen, as long as there is a picture. A window that could not be added is tried again. */
    private static void apply(String why) {
        Cover want = interactive() ? sRequest.cover() : Cover.NONE;
        if (want == sShown) return;
        if (want == Cover.NONE) hide(why);
        else show(want, why);
    }

    /** The new window is there before the old one goes. */
    private static void show(Cover what, String why) {
        boolean layer = what == Cover.LIGHT_OFF;
        View v = layer ? new KeyLayer(sApp) : new Mask(sApp, what);
        WindowManager.LayoutParams lp = OverlayHost.fullscreenParams();
        lp.setTitle(Family.TAG_PREFIX + (layer ? "EyeLayer" : "EyeMask"));
        OverlayHost host = OverlayHost.get(sApp);
        host.dismissAll(false);                                     // the mask must get key focus
        if (!host.addStatic(v, lp)) {
            Log.e(TAG, "mask could not be added");
            return;
        }
        Log.i(TAG, "mask up (" + why + "): " + what);
        remove(sView);
        sView = v;
        sShown = what;
        KEYS.reset();
        v.requestFocus();
        Family.eyeWatchdog(what.lightDown());
    }

    private static void remove(View v) {
        if (v == null) return;
        try { OverlayHost.get(sApp).removeStatic(v); } catch (Throwable t) { Log.w(TAG, "remove: " + t); }
    }

    /** Removes the mask / layer and disarms the watchdog. Sends no 148. */
    private static void hide(String why) {
        if (!isActive()) return;
        View v = sView;
        sView = null;
        sShown = Cover.NONE;
        Log.i(TAG, "mask removed (" + why + ")");
        remove(v);
        Family.eyeWatchdog(false);
    }

    /**
     * User action: mask off, then (only with the fifo reader up) 148(true) where the vendor holds its light; turnOff also sends
     * 152(false) after it and shows "turned off". Main thread.
     */
    private static void restoreByUser(String why, final boolean turnOff) {
        final boolean light = sShown.lightDown() || sShown == Cover.LIGHT_OFF;
        sRequest.takeBack();
        hide(why);
        if (!light && !turnOff) return;
        if (!Family.nuiReaderReady()) {
            Log.w(TAG, why + ": no NUI fifo reader (" + Family.NUI_READY_PROP
                    + " != ready): " + (light ? "148 " : "") + (turnOff ? "152 " : "") + "not sent (would block in nuiCommand)");
            if (turnOff) Notify.show(sApp, sApp.getString(R.string.eye_unavailable));
            return;
        }
        boolean queued = Hal.run((g, g2) -> {
            if (light) {
                try {
                    Log.i(TAG, why + ": 148(true) -> " + g.restoreEyeProtectionScreen());
                } catch (Exception e) {
                    Log.w(TAG, why + ": 148(true) failed: " + e);
                }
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
        if (!queued) Log.w(TAG, why + ": HAL not available, nothing sent");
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
        if (!isActive()) return false;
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

    /** The eye protection window of Lumen OS (lumen-eye) with the keys that give the picture back. */
    private static final class Mask extends FrameLayout {
        Mask(Context c, Cover what) {
            super(c);
            setFocusable(true);
            setFocusableInTouchMode(true);
            setDefaultFocusHighlightEnabled(false);
            boolean unheard = what == Cover.UNHEARD;                  // the switch cannot be written then
            addView(new EyeMaskView(c, c.getText(R.string.eye_mask_title), c.getText(unheard ? R.string.eye_unavailable : R.string.lumen_eye_person),
                    unheard ? c.getText(R.string.eye_mask_hint) : hint(c), what == Cover.LIGHT_DOWN_SEEN));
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
