// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.app.DreamManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.InputDevice;
import android.view.KeyEvent;

import org.lumen.menu.GearPress;
import org.lumen.menu.KeyTools;
import org.lumen.menu.MenuRequest;
import org.lumen.menu.MenuSpec;
import org.lumen.projector.panel.GearEvent;
import org.lumen.projector.panel.QuickPanel;
import org.lumen.projector.ui.OverlayHost;

/**
 * Receiver for android.intent.action.GLOBAL_BUTTON (protected broadcast, explicit, sent only by
 * PhoneWindowManager/GlobalKeyManager). Manifest: exported="false", no intent-filter (system_server
 * may deliver to non-exported receivers). Every DOWN, every repeated DOWN (from 400 ms, every 50 ms)
 * and the UP arrive separately; an UP may carry FLAG_CANCELED (remote disconnected while held).
 * Runs on the main thread: cheap work only, never a HAL call here (HalController/MotorController
 * post to their own threads). What differs per HAL family is its Family: the power key (PowerUi on the gmpf
 * families, PowerKey's Android sleep on the Play 6), the focus motor and its refusal notice, the install guard,
 * the shortcut key (the Play 6 ambient speaker), the gear long press and the screensaver switch.
 *
 * Setup gate: while the first-run setup is not complete (Secure user_setup_complete and
 * tv_user_setup_complete both 1), keys that would open an app or a screensaver over SetupWraith
 * (app slots, Ambient) are ignored, like the framework does for its own keys. Autofocus, manual
 * focus and the keystone panel stay available (a sharp, straight picture helps during setup).
 *
 * Any other global key DOWN also stops a MEDIA_STEP focus move (no-op unless something moves):
 * there is no other early stop for a key-held move, and POWER never reaches this receiver.
 *
 * While the AK overlay is up (AkOverlay.isActive(), also for a vendor-started AK) every key is
 * ignored except the motor-stop path. A first DOWN of any key except Ambient ends a running
 * screensaver first (Ui.wakeFromDream), because global keys never reach the dream window.
 *
 * Lumen OS installer (2026-11-11): while its final install writes (sys.InstallGuard), every global key is ignored
 * right after the motor stop, also the power key; only a raised eye-protection mask still takes the gear.
 *
 * v6.1 (v6.1 design):
 *  - Gear (KEYCODE_SETTINGS, and the stock gear KEYCODE_MOVE_HOME of any input device as stock's key table does,
 *    GearEvent): UP without a long press -> QuickPanel.gearShort: the quick menu or Picture settings,
 *    as the user picked (General, Short press of the settings button; also during setup: the panel only changes
 *    projector settings); held (first repeated DOWN, ~400 ms+) -> the game menu while
 *    game mode runs on HDMI (panel.GameMenu, 2026-11-11), else close panels and open Android TV Settings
 *    (after setup only, like LineageParts KeyHandler did).
 *    Never acts on a key that began while the screen was off (EXTRA_BEGAN_FROM_NON_INTERACTIVE).
 *  - Source (KEYCODE_TV_INPUT): first DOWN -> lumen-source SourceKey (after setup), as stock.
 *  - KEYSTONE/LENS (KEYCODE_TV_NETWORK): UP -> QuickPanel.show(the Keystone page) as a remote key's place
 *    (MenuRequest.key: BACK on that page closes the menu at once, as stock).
 *
 * Lumen OS 1.0 (Google Assistant removed): the mic key (KEYCODE_SEARCH) opens Lumen Home
 * search. DOWN (after setup, display on): VOICE_SEARCH with held=true (push-to-talk); UP: MIC_UP.
 * A press that began with the display off wakes and opens search without voice (the first syllables
 * would be lost); in lamp standby PowerUi does the same.
 */
public final class KeyReceiver extends BroadcastReceiver {
    private static final String TAG = Family.TAG_PREFIX + "Keys";
    /** GlobalKeyIntent's extra (Lineage services/.../policy/GlobalKeyIntent.java:29-30, literal key). */
    private static final String EXTRA_BEGAN_FROM_NON_INTERACTIVE = "EXTRA_BEGAN_FROM_NON_INTERACTIVE";

    /** The gear key's press (short = quick menu, held = the long action), the rule every projector app shares. */
    private static final GearPress GEAR = new GearPress();
    /** Mic press that started voice search (its UP sends MIC_UP); main thread only. */
    private static long sMicDownTime = -1;

    @Override
    public void onReceive(Context ctx, Intent intent) {
        try {
            handle(ctx, intent);
        } catch (Throwable t) {
            Log.e(TAG, "onReceive", t);
        }
    }

    private static void handle(Context ctx, Intent intent) {
        if (intent == null || !Intent.ACTION_GLOBAL_BUTTON.equals(intent.getAction())) return;
        // the stock gear (MOVE_HOME) of any input device is the gear (GearPress.STOCK_GEAR)
        final KeyEvent ev = GearEvent.of(intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent.class));
        if (ev == null) return;
        final int action = ev.getAction();
        final boolean down = action == KeyEvent.ACTION_DOWN;
        final boolean firstDown = down && ev.getRepeatCount() == 0;
        final boolean up = action == KeyEvent.ACTION_UP;
        final boolean upOk = up && !ev.isCanceled();
        final int code = ev.getKeyCode();

        // the remote's low battery report (lumen-remote LowBattery), not a key: dropped before every other rule, as
        // the stock window manager consumes it (no motor stop, no fade abort, no screensaver wake, no Remote buttons key)
        int battery = org.lumen.remote.keys.LowBattery.take(code == KeyEvent.KEYCODE_TV_DATA_SERVICE, up,
                SystemClock.uptimeMillis());
        if (battery != org.lumen.remote.keys.LowBattery.NOT_IT) {
            if (battery == org.lumen.remote.keys.LowBattery.NOTICE) Log.i(TAG, "remote low battery report: dropped (as stock)");
            return;
        }

        if (firstDown && code != Z9xKeys.FOCUS_STEP_LEFT && code != Z9xKeys.FOCUS_STEP_RIGHT) {
            Family.motorStop(ctx);                                   // posts; sends 2 only if moving
        }

        // Lumen OS installer, final install (2026-11-11, sys.InstallGuard): its screen is locked by the system, but
        // global keys skip it, so every one is ignored here until the install ends: no panel, game menu, source
        // chooser, assistant, screensaver, app or power action opens over the progress or stops it. Only a raised
        // eye-protection mask still gives the picture back (gear); it never leaves the installer.
        if (Family.installing()) {
            if (!Family.eyeKey(ev) && firstDown) Log.i(TAG, "installing Lumen OS: key " + code + " ignored");
            return;
        }

        // the stock "Turn off screen" (lamp.off, org.lumen.menu.LampOff): while the light is off the power key gives it
        // back and does nothing else (no sleep, no power menu), the focus keys are eaten, any other key goes on
        if (Family.lampOff(ctx).eats(Z9xKeys.lampOffKey(code), down, ev.getRepeatCount(),
                ev.getDownTime())) return;

        // ===== v6.2 module "power" BEGIN =====
        // BT remote power key (KEYCODE_STB_POWER, BT .kl "STB_POWER WAKE") -> own short press (fade +
        // sleep) / long press (power menu); handled before the AK gate and before wakeFromDream (a
        // short press sleeps also during AK or a screensaver). For any other key's first DOWN it
        // aborts a running sleep-timer fade and lifts a wake curtain; the key then goes on as usual.
        // Z9X HB beta6: the power menu opening while deep sleep is blocked says why (StrNotice, no vendor call)
        Family.strNoticeKey(ctx, ev);
        if (Family.powerKey(ctx, intent, ev)) return;
        // ===== v6.2 module "power" END =====

        // ===== v6.2b module "eye" =====
        // While the eye-protection mask is up (focusEvent 500 / 503) the gear key gives the picture
        // back (held: also turns eye protection off) and every other global key is eaten, so no
        // panel, app or screensaver opens behind the mask. The power key above still works.
        if (Family.eyeKey(ev)) return;

        // While the auto keystone overlay is up (our AK or one the vendor started itself: power-on
        // AK, curtain / obstacle trigger) every key is ignored except the motor-stop path above and
        // a focus-step UP: the vendor AK runs its own TOF autofocus and zoom motor, any manualFocus
        // or 307(44) would interrupt it, and no panel / card may be photographed with the pattern.
        if (org.lumen.projector.ak.AkOverlay.isActive()) {
            if (up && (code == Z9xKeys.FOCUS_STEP_LEFT || code == Z9xKeys.FOCUS_STEP_RIGHT)) {
                Family.motorStop(ctx);
            }
            if (firstDown) Log.i(TAG, "AK overlay active: key " + code + " ignored");
            return;
        }

        // Global keys never reach the screensaver window, so wake it like any other key would;
        // otherwise everything we open below would stay hidden under the always-on-top dream.
        if (firstDown && code != Z9xKeys.AMBIENT) Ui.wakeFromDream(ctx);

        // "Remote buttons" (apps/core/lumen-remote keys, the same handler on every model): a key the user gave an app
        // opens it, a held one asks which app; while that screen waits for a key it gets every key. A key without an
        // app goes on below exactly as before.
        if (org.lumen.remote.keys.KeyBind.onGlobalKey(ctx, ev, isSetupComplete(ctx))) return;

        if (code == Z9xKeys.VOICE) {
            handleMic(ctx, intent, ev);                              // push-to-talk: DOWN starts, UP stops
            return;
        }
        if (code == Z9xKeys.AUTOFOCUS) {
            if (upOk) Family.requestAutofocus(ctx);                  // 1 s debounce inside
            return;
        }
        if (code == Z9xKeys.MANUAL_FOCUS) {
            if (firstDown) Family.openManualFocus(ctx);
            return;
        }
        if (code == Z9xKeys.FOCUS_STEP_LEFT || code == Z9xKeys.FOCUS_STEP_RIGHT) {
            if (up) {                                                // ANY UP, also canceled -> stop
                Family.motorStop(ctx);
                return;
            }
            if (!down || !fromXgimi(ev)) return;
            if (Family.focusStepRefused(ctx, firstDown)) return;     // feature off / start gate closed: its notice
            // stock LEFT 1, RIGHT 0; the first press starts the move, repeats feed the 700 ms watchdog
            Family.focusStep(ctx, code == Z9xKeys.FOCUS_STEP_LEFT ? 1 : 0, firstDown);
            return;
        }
        if (code == Z9xKeys.AMBIENT) {
            // the family's own use of the remote's shortcut key sent as the Ambient code (Play 6: scancode 184, the
            // ambient speaker, then the next colour)
            if (Family.isShortcutKey(ev)) {
                if (upOk && setupDone(ctx, "shortcut")) Family.shortcutKey(ctx);
                return;
            }
            if (upOk && setupDone(ctx, "ambient")) startAmbient(ctx);
            return;
        }
        if (code == Z9xKeys.GEAR_HOLD) {
            // the remote's own gear hold: one short press of the stock MENU scancode (BT 127, IR / keypad 139)
            if (firstDown && !intent.getBooleanExtra(EXTRA_BEGAN_FROM_NON_INTERACTIVE, false)) gearLong(ctx);
            return;
        }
        if (code == Z9xKeys.GEAR) {
            handleGear(ctx, intent, ev);
            return;
        }
        if (code == Z9xKeys.SOURCE) {
            if (firstDown && setupDone(ctx, "source")) org.lumen.source.SourceKey.press(ctx, "key");
            return;
        }
        if (code == Z9xKeys.PROJECTOR_PANEL) {
            if (upOk) QuickPanel.show(ctx, MenuRequest.key(MenuSpec.KEYSTONE));
            return;
        }
        for (int i = 0; i < Z9xKeys.APP_SLOTS.length; i++) {
            if (code == Z9xKeys.APP_SLOTS[i]) {
                if (upOk && setupDone(ctx, "app slot " + (i + 1))) AppSlots.launch(ctx, i + 1);
                return;
            }
        }
    }

    /**
     * Gear (org.lumen.menu.GearPress): DOWN(repeat 0) arms; the first repeated DOWN of the same press = long press;
     * UP without a long press = short press (QuickPanel.gearShort: the quick menu or Picture settings, the user's
     * choice). A canceled UP does nothing. While a Lumen tool is on screen
     * (manual focus, the fine corner adjustment, the zoom card: org.lumen.menu.KeyTools) both presses are its menu key.
     */
    private static void handleGear(Context ctx, Intent intent, KeyEvent ev) {
        if (intent.getBooleanExtra(EXTRA_BEGAN_FROM_NON_INTERACTIVE, false)) return;
        int action = ev.getAction();
        if (action == KeyEvent.ACTION_DOWN) {
            if (GEAR.down(ev.getRepeatCount(), ev.getDownTime())) gearLong(ctx);
            return;
        }
        if (action == KeyEvent.ACTION_UP && GEAR.up(ev.getDownTime(), ev.isCanceled()) && !KeyTools.menuKey(false)) {
            QuickPanel.gearShort(ctx);                               // no tool on screen took the menu key
        }
    }

    /**
     * The gear long press (a held gear: its first repeated DOWN, or the remote's own Z9xKeys.GEAR_HOLD). Lumen game
     * menu (2026-11-11, as stock xhplayer): while game mode runs on the HDMI input on screen the game menu
     * (again: closes it); otherwise Android settings as before.
     */
    private static void gearLong(Context ctx) {
        if (KeyTools.menuKey(true)) return;                          // a tool on screen took the menu key
        Family.gearLong(ctx, () -> {
            OverlayHost.get(ctx).dismissAll(false);
            if (setupDone(ctx, "gear long press")) openTvSettings(ctx);
        });
    }

    /** Android TV Settings (what LineageParts KeyHandler opened for KEYCODE_SETTINGS). */
    static void openTvSettings(Context ctx) {
        try {
            Intent i = new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            Ui.wakeFromDream(ctx);
            ctx.startActivity(i);
        } catch (Throwable t) {
            Log.w(TAG, "TvSettings: " + t);
        }
    }

    /** Both setup flags are 1 (SetupWraith writes both when it finishes). Any thread. */
    public static boolean isSetupComplete(Context ctx) {
        return Settings.Secure.getInt(ctx.getContentResolver(), Settings.Secure.USER_SETUP_COMPLETE, 0) == 1
                && Settings.Secure.getInt(ctx.getContentResolver(), Settings.Secure.TV_USER_SETUP_COMPLETE, 0) == 1;
    }

    /** Setup gate for keys that open apps / a dream: logs and shows a short hint when it fails. */
    private static boolean setupDone(Context ctx, String what) {
        if (isSetupComplete(ctx)) return true;
        Log.i(TAG, "setup not complete: " + what + " key ignored");
        Ui.toast(ctx, R.string.toast_setup_running);
        return false;
    }

    /**
     * Mic key. DOWN (repeat 0): setup gate; display off or the press began non-interactive ->
     * wake and keyboard search; else voice search (Lumen Home starts listening while the key is held).
     * UP of that press: MIC_UP. Never SearchManager.launchAssist (Katniss is gone; the ASSIST role is
     * ours = Recents).
     */
    /** The current mic press went to the voice assistant (not to Lumen Home search). Main thread. */
    private static boolean sMicAssistant;

    private static void handleMic(Context ctx, Intent intent, KeyEvent ev) {
        int action = ev.getAction();
        if (action == KeyEvent.ACTION_DOWN && ev.getRepeatCount() == 0) {
            sMicDownTime = -1;
            if (!isSetupComplete(ctx)) {
                Log.i(TAG, "setup not complete: mic key ignored");
                return;
            }
            PowerManager pm = ctx.getSystemService(PowerManager.class);
            boolean asleep = pm != null && !pm.isInteractive();
            if (asleep || intent.getBooleanExtra(EXTRA_BEGAN_FROM_NON_INTERACTIVE, false)) {
                if (asleep) {
                    try {
                        pm.wakeUp(SystemClock.uptimeMillis(), PowerManager.WAKE_REASON_WAKE_KEY, Family.THREAD_PREFIX + ":mic");
                    } catch (Throwable t) {
                        Log.w(TAG, "wakeUp: " + t);
                    }
                }
                Log.i(TAG, "mic key from sleep: search without voice");
                org.lumen.projector.home.HomeSearch.open(ctx, false, "mic from sleep");
                return;
            }
            Log.i(TAG, "mic down t=" + ev.getDownTime());
            // Lumen OS 1.0.5: the voice assistant (overlay over any app) where a speech recogniser exists; else
            // Lumen Home's search as before
            if (org.lumen.projector.voice.Assistant.micDown(ctx)) {
                sMicAssistant = true;
                sMicDownTime = ev.getDownTime();
                return;
            }
            sMicAssistant = false;
            if (org.lumen.projector.home.HomeSearch.open(ctx, true, "mic down")) sMicDownTime = ev.getDownTime();
            return;
        }
        if (action == KeyEvent.ACTION_UP && ev.getDownTime() == sMicDownTime) {
            sMicDownTime = -1;
            if (sMicAssistant) org.lumen.projector.voice.Assistant.micUp(ctx);
            else org.lumen.projector.home.HomeSearch.micUp(ctx);
        }
    }

    /** Screensaver (Ambient mode) only if enabled and not already dreaming: never risk a nap -> sleep. */
    static void startAmbient(Context ctx) {
        // v6.5: the user's switch (IdleOwner); Android's screensaver_enabled stays 1 and "off" makes
        // the blank standby dream active, which must not start from this key
        if (!Family.dreamEnabled(ctx)) {
            Log.i(TAG, "screensaver disabled: ambient key ignored");
            return;
        }
        DreamManager dm = ctx.getSystemService(DreamManager.class);
        if (dm != null && !dm.isDreaming()) dm.startDream();
    }

    /** Motor keys only from XGIMI input devices; rejects keyboards and 'input keyevent' (device -1). */
    static boolean fromXgimi(KeyEvent ev) {
        InputDevice d = InputDevice.getDevice(ev.getDeviceId());
        if (d == null) return false;
        int vid = d.getVendorId();
        for (int v : Z9xKeys.XGIMI_VENDOR_IDS) if (vid == v) return true;
        return false;
    }
}
