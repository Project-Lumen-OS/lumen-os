// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.app.DreamManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.provider.Settings;
import android.util.Log;
import android.view.KeyEvent;

import org.lumen.menu.GearPress;
import org.lumen.projector.ui.KeyTools;
import org.lumen.menu.LampOff;
import org.lumen.projector.ak.AkOverlay;
import org.lumen.projector.host.KeyActions;
import org.lumen.projector.host.PartsStart;
import org.lumen.projector.panel.GearEvent;
import org.lumen.projector.panel.KeyPlaces;
import org.lumen.projector.panel.ProjectorMenu;
import org.lumen.projector.panel.QuickPanel;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.remote.LowBattery;
import org.lumen.remote.keys.KeyBind;
import org.lumen.source.SourceKey;
import org.lumen.system.FinalInstall;
import org.lumen.system.FirstSetup;

import java.util.ArrayList;
import java.util.List;

/**
 * The keys of the remote on every projector. The framework (GlobalKeyManager) sends each event of a global key here, whatever
 * is in front: the DOWN, its repeats (the first after 400 ms, then every 50 ms) and the UP, which is canceled when the remote
 * went away while the key was held.
 *
 * <p>First what may stop a key, in one order for all: the report of weak batteries is no key; the first DOWN of another key
 * stops a held focus motor; the final install of Lumen OS; the light that is off; the power key and what sleeps; the eye
 * protection; the pattern of an auto keystone; a screensaver, which only ends; the app that the user gave the key; the first
 * setup. Then the table of the keys. What a key does with the projector is the family's ({@link KeyActions}).
 *
 * <p>While the parts of the app are still to come (the user is not unlocked yet, or the start is busy), nothing here could do its work, and a
 * window that opens then would wait for the thread until Android stops the app. The last key pressed waits for them; the power key does not act
 * on such a press at all (power.PowerKey).
 *
 * <p>Main thread, cheap. Not final: older images name this receiver by the name of an older class, which an adapter keeps.
 */
public class KeyReceiver extends BroadcastReceiver {
    private static final String TAG = "LumenKeys";
    /** GlobalKeyIntent: the press went down while the projector was asleep. */
    private static final String BEGAN_ASLEEP = "EXTRA_BEGAN_FROM_NON_INTERACTIVE";

    private static final GearPress GEAR = new GearPress(Family.keys().gearHoldMs());
    /** The events of the last key pressed before the parts ran. */
    private static final List<Runnable> EARLY = new ArrayList<>();

    @Override public final void onReceive(Context c, Intent i) {
        try {
            if (i == null || !Intent.ACTION_GLOBAL_BUTTON.equals(i.getAction()) || !Family.modules().ours(c)) return;
            KeyEvent ev = GearEvent.of(i.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent.class));
            if (ev != null) heard(c.getApplicationContext(), Family.keys(), GEAR, ev, i.getBooleanExtra(BEGAN_ASLEEP, false));
        } catch (Throwable t) {
            Log.e(TAG, "key", t);
        }
    }

    /** One event of a key, now or as soon as the parts run. */
    static void heard(Context app, KeyActions keys, GearPress gear, KeyEvent ev, boolean beganAsleep) {
        if (!PartsStart.expects()) {
            key(app, keys, gear, ev, beganAsleep);
            return;
        }
        // the report of weak batteries comes again after the next key
        if (ev.getKeyCode() == KeyEvent.KEYCODE_TV_DATA_SERVICE) return;
        if (EARLY.isEmpty()) PartsStart.then(KeyReceiver::late);
        if (ev.getAction() == KeyEvent.ACTION_DOWN && ev.getRepeatCount() == 0) {
            Log.i(TAG, "the app is still starting: key " + ev.getKeyCode() + " waits");
            EARLY.clear();
        }
        EARLY.add(() -> key(app, keys, gear, ev, beganAsleep));
    }

    private static void late() {
        List<Runnable> events = new ArrayList<>(EARLY);
        EARLY.clear();
        for (Runnable r : events) {
            try {
                r.run();
            } catch (Throwable t) {
                Log.e(TAG, "early key", t);
            }
        }
    }

    private static void key(Context c, KeyActions keys, GearPress gear, KeyEvent ev, boolean beganAsleep) {
        int code = ev.getKeyCode();
        boolean firstDown = ev.getAction() == KeyEvent.ACTION_DOWN && ev.getRepeatCount() == 0;
        if (LowBattery.take(c, ev)) return;
        // nothing else stops a motor that a held step key moves
        if (firstDown && !Keys.focusStep(code)) keys.motorStop(c);
        if (taken(c, keys, ev, firstDown, beganAsleep)) {
            // somebody may be listening since before: the release always ends it
            if (code == Keys.VOICE && ev.getAction() == KeyEvent.ACTION_UP) keys.mic(c, ev, beganAsleep);
            return;
        }
        // no key reaches the window of a screensaver, and it stays over whatever opens
        if (firstDown && code != Keys.AMBIENT) Ui.wakeFromDream(c);
        // a key that the user gave an app opens it, a held one asks which app; on the page that waits for a key every key is its own
        if (KeyBind.onGlobalKey(c, ev, FirstSetup.done(c))) return;
        run(c, keys, gear, ev, beganAsleep);
    }

    /** Something else has the key, or nothing may open now. */
    private static boolean taken(Context c, KeyActions keys, KeyEvent ev, boolean firstDown, boolean beganAsleep) {
        int code = ev.getKeyCode();
        // The installer locks its screen while it writes, but these keys never reach it: no page, no source, no sleep in the
        // middle of the write. Only a picture that the eye protection covers comes back, and that leaves the installer alone.
        if (FinalInstall.writes(p -> SystemProperties.get(p, ""))) {
            if (!keys.eyeKey(c, ev) && firstDown) Log.i(TAG, "Lumen OS is being installed: key " + code + " ignored");
            return true;
        }
        LampOff light = keys.lampOff(c);
        if (light != null && light.eats(Keys.lampOffKey(code), ev.getAction() == KeyEvent.ACTION_DOWN, ev.getRepeatCount(), ev.getDownTime())) return true;
        if (keys.power(c, ev, beganAsleep) || keys.eyeKey(c, ev)) return true;
        if (!AkOverlay.isActive()) return false;
        // The vendor's camera measures the pattern on the wall, and its autofocus and zoom run: any call to a motor and any
        // window would spoil it. Only the end of a held step key goes through.
        if (ev.getAction() == KeyEvent.ACTION_UP && Keys.focusStep(code)) keys.motorStop(c);
        if (firstDown) Log.i(TAG, "auto keystone: key " + code + " ignored");
        return true;
    }

    private static void run(Context c, KeyActions keys, GearPress gear, KeyEvent ev, boolean beganAsleep) {
        boolean down = ev.getAction() == KeyEvent.ACTION_DOWN, first = down && ev.getRepeatCount() == 0;
        boolean pressed = ev.getAction() == KeyEvent.ACTION_UP && !ev.isCanceled();
        switch (ev.getKeyCode()) {
            case Keys.GEAR:
                if (!beganAsleep) gear(c, ev, down ? gear.down(ev.getRepeatCount(), ev.getDownTime()) : gear.up(ev.getDownTime(), ev.getEventTime(), ev.isCanceled()));
                return;
            case Keys.GEAR_HOLD:
                if (!beganAsleep) gear(c, ev, gear.hold(first, pressed, ev.getEventTime()));
                return;
            case Keys.SOURCE:
                if (first && setupDone(c, "source")) SourceKey.press(c, "key");
                return;
            case Keys.VOICE:
                // a release always goes on: somebody may be listening since before
                if (!down || FirstSetup.done(c)) keys.mic(c, ev, beganAsleep);
                else if (first) Log.i(TAG, "first setup: mic ignored");
                return;
            case Keys.AUTOFOCUS:
                if (pressed) keys.focusKey(c);
                return;
            case Keys.MANUAL_FOCUS:
                if (first) keys.manualFocus(c);
                return;
            case Keys.FOCUS_STEP_LEFT:
            case Keys.FOCUS_STEP_RIGHT:
                if (!down) keys.motorStop(c);                              // any UP, a canceled one too
                else if (keys.motorKey(ev) && !keys.focusStepRefused(c, first)) keys.focusStep(c, ev.getKeyCode() == Keys.FOCUS_STEP_LEFT ? 1 : 0, first);
                return;
            case Keys.AMBIENT:
                if (!pressed) return;
                if (keys.isShortcut(ev)) {
                    if (setupDone(c, "shortcut")) keys.shortcut(c);
                } else if (setupDone(c, "screensaver")) {
                    screensaver(c, keys);
                }
                return;
            case Keys.SPEAKER:
                if (pressed) keys.speaker(c);
                return;
            default:
                if (!pressed) return;
                String place = KeyPlaces.of(ev.getKeyCode());                 // the keys of a page of the menu, in the first setup too
                int slot = Keys.appSlot(ev.getKeyCode());
                if (place != null) QuickPanel.show(c, place);
                else if (slot > 0 && setupDone(c, "app key " + slot)) keys.appSlot(c, slot);
        }
    }

    /**
     * The gear: pressed, the quick menu or what the user chose (QuickPanel.gearShort); held, the long action of the model's
     * profile, else Android's settings. On a page that adjusts the picture (KeyTools) both are its menu key. Works in the first
     * setup too, where it changes nothing but the projector.
     */
    private static void gear(Context c, KeyEvent ev, GearPress.Press press) {
        if (press == GearPress.Press.NONE || KeyTools.menuKey(press == GearPress.Press.LONG)) return;
        // with the first frame of the menu (MenuView) this is what somebody waits after the key: tools/kt, kt measure
        Log.i(TAG, "gear " + press + " heard " + (SystemClock.uptimeMillis() - ev.getEventTime()) + " ms after the key");
        if (press == GearPress.Press.SHORT) {
            QuickPanel.gearShort(c);
            return;
        }
        ProjectorMenu.gearLong(c, () -> {
            OverlayHost.get(c).dismissAll(false);
            if (setupDone(c, "gear held")) androidSettings(c);
        });
    }

    private static void androidSettings(Context c) {
        Ui.wakeFromDream(c);
        c.startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    /** No app and no screensaver over the first setup. The focus and the keystone keys work there: a sharp, straight picture helps. */
    private static boolean setupDone(Context c, String what) {
        if (FirstSetup.done(c)) return true;
        Log.i(TAG, "first setup: " + what + " ignored");
        Ui.toast(c, R.string.toast_setup_running);
        return false;
    }

    /** Only when the user has it on: Android would go to sleep in its place. */
    private static void screensaver(Context c, KeyActions keys) {
        if (!keys.screensaver(c)) {
            Log.i(TAG, "the screensaver is off: its key ignored");
            return;
        }
        DreamManager dreams = c.getSystemService(DreamManager.class);
        if (dreams != null && !dreams.isDreaming()) dreams.startDream();
    }
}
