// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.app.ActivityManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.KeyEvent;

import java.util.ArrayList;
import java.util.List;
import org.lumen.menu.LampOffKey;
import org.lumen.menu.MenuRequest;
import org.lumen.menu.KeyTools;
import org.lumen.projector.AfTipsOverlay;
import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.projector.power.PowerKey;
import org.lumen.projector.recents.RecentsActivity;
import org.lumen.ui.TvFocus;

/**
 * The projector keys of the X50 remotes (framework global keys, LumenPowerOverlay res/xml/global_keys.xml, send
 * ACTION_GLOBAL_BUTTON here; the key layouts of LayerEditKeys.kt of image-plan name the stock scancodes):
 *  - SETTINGS (gear, stock MOVE_HOME): short = what the user picked (General, Short press of the settings button:
 *    the shared quick menu D by default on every model, or All settings on Picture; X50Menu: lumen-menu MenuController in its
 *    activity host; a second press closes it), long (>= 800 ms) = the profile's long gear action (the game menu while
 *    game mode runs), else Android settings. Over LumenEyeGuard's cover both open the old menu (MenuActivity) on its
 *    eye-protection row (Menu.gear, Menu.rowOver): the only place the old menu still opens. While a Lumen tool is in
 *    front (manual focus, the four-corner and lens screens: org.lumen.menu.KeyTools) both presses are its menu key
 *    (the corner and lens screens reset on a held gear, as stock MENU), never the menu over it.
 *  - TV_MEDIA_CONTEXT_MENU (the remote's own gear hold: stock MENU, BT scancode 127 of 000d:3840 / 3838 / 3843 and IR /
 *    keypad 139, the base key layouts map it here): the same long gear press as a held SETTINGS (stock xhplayer
 *    InputActivity: MENU UP opens the game menu; stock KeyStoneWind: MENU resets the corners), so the game menu while
 *    game mode runs on HDMI, else Android settings (a tool in front takes it, as above). A hold the remote reports both
 *    ways fires once (LONG_ONCE_MS).
 *  - FOCUS (stock FOCUS_AUTO / FOCUS_AUTO_NEW, the focus key pressed): auto focus = stock SystemUI FocusUIV2
 *    sendFocusStatus(44); while the manual focus overlay is on screen the key only closes it and nothing is sent
 *    (stock FocusAdjust hides on the focus key and consumes it, t17; t16 also started an auto focus).
 *  - TV_CONTENTS_MENU (stock FOCUS_MAN_NEW: the remote sends it when the focus key is HELD; BT scancode 62, keypad /
 *    ucontrol 280): the manual focus overlay FocusActivity at the first DOWN, as stock FocusUIV2 (AF_AK type 7 ->
 *    message 14 -> FocusAdjust.showFocusAdjust); its UP and repeats do nothing (stock: the first FOCUS_MAN_NEW key in
 *    the overlay is ignored). Never the menu.
 *  - MEDIA_STEP_BACKWARD / FORWARD (stock RC_FOCUS_LEFT / RIGHT, IR FOCUS_LEFT / RIGHT): the overlay's LEFT / RIGHT
 *    (stock FocusAdjust takes the focus left / right keys like DPAD left / right): the overlay opens if needed and the
 *    lens moves nearer / farther while the key is held (Focuser: 1 / 0 at DOWN, 2 at UP).
 *  - TV_NETWORK (IR KEYSTONE, LENS): the menu on its keystone page.
 *  The places a remote key opens (TV_NETWORK, the picture keys below, the key actions of PanelReceiver) carry
 *  MenuRequest.key: BACK on that page closes the menu at once, as stock newsettings closes a page a key opened.
 *  - SEARCH (voice F5): Lumen Home voice search, push-to-talk (DOWN opens, UP = MIC_UP), the Z9X HomeSearch protocol.
 *  - TV_SATELLITE_SERVICE (AMBIENT, stock screen saver key): the screen saver now (Lumen equivalent of Ambient mode).
 *  - TV_TERRESTRIAL_ANALOG / _DIGITAL, TV_SATELLITE / _BS / _CS (stock app slots VIDEO0..4, Chinese apps): the app list.
 *  - TV_AUDIO_DESCRIPTION (stock MUSIC_SOUNDERMODE 64): stock com.xgimi.soundermodeservice (NewSounderMode) turns the
 *    projector into a Bluetooth speaker; not ported yet, so the key only shows "not available" and sends nothing
 *    (t16 stepped the sound mode, a vendor-store write stock never makes from this key).
 *  - TV_DATA_SERVICE (stock RC_LOW_BATTERY 88, IR_LOW_BATTERY 81; the 3843 remote's unmapped 88): the remote's low
 *    battery report, not a key: dropped before every other rule (lumen-remote LowBattery, as the stock window
 *    manager consumes it), a "remote battery low" notice at most once per 30 min.
 *  - STB_POWER (rs30-power: the XGIMI BT remotes' own power keys, stock KPPOWER 113 / SECONDARY_POWER 185): the
 *    core's PowerKey, also for a press that began asleep.
 *  - The RS30 remote's picture keys (B870C 000d:3840, LayerEditMenuKeys.kt of image-plan; keycodes no other layout
 *    of the image sends): TV_ZOOM_MODE (stock PICTURE_MODE 172, Settings image/mode) = the picture mode popup,
 *    TV_TIMER_PROGRAMMING (stock PRO_SETTING 217, image/mode_setting) = the professional settings page above the
 *    picture page (MenuRequest.PRO_PAGE, the place of the remote's Professional settings action), TV_NUMBER_ENTRY
 *    (stock BRIGHTNESS 234, brightness_misckey) = the light level bar ("lamp"; the card where the model has none).
 *    SHORTCUT_1 / SHORTCUT_2 (135 / 136, stock custom keys) stay unmapped.
 * While the light is off the focus keys do nothing (the shared LampOff rule). A key that began while the screen was off
 * does nothing (EXTRA_BEGAN_FROM_NON_INTERACTIVE; the power key's rule is told and drops it too).
 */
public final class KeyReceiver extends BroadcastReceiver {
    private static final String EXTRA_BEGAN_FROM_NON_INTERACTIVE = "EXTRA_BEGAN_FROM_NON_INTERACTIVE";
    static final long LONG_PRESS_MS = 800;
    /** One hold = one long gear action, even when the remote reports it as a held SETTINGS and as its MENU scancode. */
    static final long LONG_ONCE_MS = 1_200;
    private static long sLastLongAt = -LONG_ONCE_MS;
    static final String HOME = "org.lumen.home";
    static final String ACTION_VOICE = "org.lumen.home.action.VOICE_SEARCH";
    static final String ACTION_MIC_UP = "org.lumen.home.action.MIC_UP";

    private static volatile boolean sMicDown;

    @Override public void onReceive(Context c, Intent i) {
        if (!Intent.ACTION_GLOBAL_BUTTON.equals(i.getAction()) || !App.isX50()) return;
        // the stock gear (MOVE_HOME) of any input device is the gear (lumen-menu GearPress.STOCK_GEAR)
        KeyEvent e = org.lumen.projector.panel.GearEvent.of(i.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent.class));
        if (e == null) return;
        // the remote's low battery report (lumen-remote LowBattery), not a key: dropped before every other rule, as
        // the stock window manager consumes it; the notice at most once per LowBattery.NOTICE_EVERY_MS
        int battery = org.lumen.remote.keys.LowBattery.take(e.getKeyCode() == KeyEvent.KEYCODE_TV_DATA_SERVICE,
                e.getAction() == KeyEvent.ACTION_UP, SystemClock.uptimeMillis());
        if (battery != org.lumen.remote.keys.LowBattery.NOT_IT) {
            if (battery == org.lumen.remote.keys.LowBattery.NOTICE) TvFocus.toast(c, R.string.remote_battery_low, true);
            return;
        }
        boolean beganAsleep = i.getBooleanExtra(EXTRA_BEGAN_FROM_NON_INTERACTIVE, false);
        if (e.getKeyCode() == KeyEvent.KEYCODE_STB_POWER) {
            PowerKey.on(c, e, beganAsleep);
            return;
        }
        if (beganAsleep) return;
        // "Remote buttons" (apps/core/lumen-remote keys, the same handler on every model): a key the user gave an app
        // opens it, a held one asks which app; while that screen waits for a key it gets every key. A key without an
        // app goes on below exactly as before. No first setup on the X50 family.
        if (org.lumen.remote.keys.KeyBind.onGlobalKey(c, e, true)) return;
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (isFocusKey(e.getKeyCode())
                && X50LampOff.get(c).eats(LampOffKey.FOCUS, down, e.getRepeatCount(), e.getDownTime())) return;
        boolean up = e.getAction() == KeyEvent.ACTION_UP;
        // an auto keystone, also the vendor's own, runs the focus motor itself, and its camera measures the pattern on the
        // wall: a focus key does nothing then and shows nothing, only the end of a held one still stops the lens
        if (isFocusKey(e.getKeyCode()) && GeometryOwner.keystoneRuns()) {
            if (up) Focuser.stop();
            return;
        }
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_TV_INPUT:                 // Source: lumen-source, the first DOWN as stock
                if (down && e.getRepeatCount() == 0) SourceReceiver.press(c, "key");
                return;
            case KeyEvent.KEYCODE_SETTINGS:
                if (up) gear(c, e.getEventTime() - e.getDownTime() >= LONG_PRESS_MS);
                return;
            case KeyEvent.KEYCODE_TV_MEDIA_CONTEXT_MENU:
                if (up) gear(c, true);
                return;
            case KeyEvent.KEYCODE_FOCUS:
                if (up) {
                    if (FocusActivity.closeOnFocusKey()) return;     // stock FocusAdjust: close only, no auto focus
                    autoFocus(c, true);
                }
                return;
            case KeyEvent.KEYCODE_TV_CONTENTS_MENU:
                if (down && e.getRepeatCount() == 0) FocusActivity.open(c);
                return;
            case KeyEvent.KEYCODE_MEDIA_STEP_BACKWARD:
            case KeyEvent.KEYCODE_MEDIA_STEP_FORWARD:
                focusKey(c, e, e.getKeyCode() == KeyEvent.KEYCODE_MEDIA_STEP_BACKWARD ? Hal.FOCUS_NEAR : Hal.FOCUS_FAR);
                return;
            case KeyEvent.KEYCODE_TV_NETWORK:
                if (up) keyMenu(c, MenuRow.AUTO_KEYSTONE);
                return;
            case KeyEvent.KEYCODE_SEARCH:
                if (down && e.getRepeatCount() == 0) voice(c);
                else if (up && sMicDown) micUp(c);
                return;
            case KeyEvent.KEYCODE_TV_SATELLITE_SERVICE:
                if (up) dream(c);
                return;
            case KeyEvent.KEYCODE_TV_TERRESTRIAL_ANALOG:
            case KeyEvent.KEYCODE_TV_TERRESTRIAL_DIGITAL:
            case KeyEvent.KEYCODE_TV_SATELLITE:
            case KeyEvent.KEYCODE_TV_SATELLITE_BS:
            case KeyEvent.KEYCODE_TV_SATELLITE_CS:
                if (up) start(c, new Intent(Intent.ACTION_ALL_APPS));
                return;
            case KeyEvent.KEYCODE_TV_AUDIO_DESCRIPTION:
                if (up) {
                    Log.i(App.TAG, "speaker mode key: Bluetooth speaker mode not ported, nothing sent");
                    TvFocus.toast(c, R.string.unavailable, false);
                }
                return;
            case KeyEvent.KEYCODE_TV_ZOOM_MODE:
                if (up) keyMenu(c, MenuRow.PICTURE_MODE);
                return;
            case KeyEvent.KEYCODE_TV_TIMER_PROGRAMMING:
                if (up) keyMenu(c, MenuRow.PICTURE_MODE, MenuRequest.PRO_PAGE);
                return;
            case KeyEvent.KEYCODE_TV_NUMBER_ENTRY:
                if (up) keyMenu(c, MenuRow.LIGHT);
                return;
            default:
        }
    }

    /** The focus keys of the X50 remotes (auto, manual, the two steps): the shared LampOff eats them in the dark. */
    static boolean isFocusKey(int code) {
        return code == KeyEvent.KEYCODE_FOCUS || code == KeyEvent.KEYCODE_TV_CONTENTS_MENU
                || code == KeyEvent.KEYCODE_MEDIA_STEP_BACKWARD || code == KeyEvent.KEYCODE_MEDIA_STEP_FORWARD;
    }

    private static void gear(Context c, boolean longPress) {
        if (longPress && !firstLong(SystemClock.uptimeMillis())) {
            Log.i(App.TAG, "gear long press: the same hold reported twice, once is enough");
            return;
        }
        ComponentName front = top(c);
        String top = front == null ? null : front.getPackageName();
        GearAction a = Menu.gear(top, front == null ? null : front.getClassName(), c.getPackageName(), longPress);
        // a Lumen tool in front takes the gear as its menu key; never over LumenEyeGuard's cover or an unknown front
        if (a != GearAction.NOTHING && a != GearAction.COVER_MENU && KeyTools.menuKey(longPress)) return;
        switch (a) {
            case NOTHING:
                Log.i(App.TAG, "gear: the activity in front is unknown, no menu");
                return;
            case COVER_MENU:
                openCoverMenu(c, null);
                return;
            case LONG:
                X50Menu.gearLong(c, () -> gearLongFallback(c));
                return;
            case CLOSE_OLD_MENU:
                c.startActivity(new Intent(c, MenuActivity.class).putExtra(MenuActivity.EXTRA_CLOSE, true)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
                return;
            default:
                X50Menu.gearShort(c);
        }
    }

    /** The long gear press without a game menu: Android settings (the corner screen's reset is its tool menu key). */
    private static void gearLongFallback(Context c) {
        start(c, new Intent(Settings.ACTION_SETTINGS));
    }

    /** A long gear press at {@code now} is a new hold (none in the last LONG_ONCE_MS). Main thread. */
    static boolean firstLong(long now) {
        if (now - sLastLongAt < LONG_ONCE_MS) return false;
        sLastLongAt = now;
        return true;
    }

    /**
     * The menu on a row (keys, Lumen Home, the screens' BACK): the quick menu D on that row's page (Menu.sectionOf).
     * Over LumenEyeGuard's cover the old menu instead, on its eye-protection row (Menu.menuOver).
     */
    static void openMenu(Context c, MenuRow asked) {
        openMenu(c, asked, Menu.sectionOf(asked), false);
    }

    /** As {@link #openMenu(Context, MenuRow)}; {@code fullPage}: the row's whole section page above its popup. */
    static void openMenu(Context c, MenuRow asked, boolean fullPage) {
        openMenu(c, asked, Menu.sectionOf(asked), fullPage);
    }

    /**
     * {@code asked}'s place as a remote key opens it (the picture keys, the keystone key): BACK on that page closes the
     * menu at once, as stock (MenuRequest.key, lumen-menu KeyEntry).
     */
    static void keyMenu(Context c, MenuRow asked) {
        keyMenu(c, asked, Menu.sectionOf(asked));
    }

    /** {@code section} as a remote key opens it, past the same front-app check. */
    static void keyMenu(Context c, MenuRow asked, String section) {
        openMenu(c, asked, MenuRequest.key(section), false);
    }

    /** The menu on {@code section} (a menu section or popup, MenuRequest.place), past the same front-app check. */
    static void openMenu(Context c, MenuRow asked, String section) {
        openMenu(c, asked, section, false);
    }

    /** {@code fullPage}: the whole page of {@code section} above its popup. */
    static void openMenu(Context c, MenuRow asked, String section, boolean fullPage) {
        String top = topPackage(c);
        switch (Menu.menuOver(top)) {
            case NOTHING:
                Log.i(App.TAG, "menu: the activity in front is unknown, no menu");
                return;
            case COVER:
                openCoverMenu(c, asked);
                return;
            default:
                if (fullPage) X50Menu.showPage(c, section);
                else X50Menu.show(c, section);
        }
    }

    /**
     * The old menu over LumenEyeGuard's cover, on the eye-protection row (Menu.rowOver): it is translucent, the black
     * cover stays under it, and the user can switch protection on there.
     */
    private static void openCoverMenu(Context c, MenuRow asked) {
        MenuRow row = Menu.rowOver(Menu.EYEGUARD_PKG, asked);
        Log.i(App.TAG, "menu over the eye-protection cover: the old menu on the eye-protection row");
        Intent m = new Intent(c, MenuActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (row != null) m.putExtra(MenuActivity.EXTRA_ROW, row.name());
        c.startActivity(m);
    }

    /**
     * The notice of an autofocus Lumen starts (the focus key, the menu row, the home panel tile). On the models whose
     * projector draws its own autofocus tips (stock Autofocus.ini noPicAFUIType 1: the X50 and TITAN lines, focus event
     * 336) the stock pill at once, which the projector's 336 then keep or take away (AfTipsOverlay): stock SystemUI shows
     * nothing of its own there, and the short "Focusing..." card under the stock pill read as a second bar (a tester's X50,
     * beta32). Every other model keeps the short notice; the projector shows its autofocus card on its own events.
     */
    static void focusNotice(Context c) {
        if (ModelMenu.of(App.bootModel()).afTips()) AfTipsOverlay.started(c);
        else TvFocus.toast(c, R.string.focusing, false);
    }

    /**
     * Auto focus as the stock remote key: sendFocusStatus(44) on the focus thread, after a stop of a lens that a held
     * focus key may still move (Focuser keeps the order). False, and nothing is sent: an auto keystone or a lens move
     * without a page has the motors and focuses by itself; no note over the pattern that the projector measures.
     * {@code notice}: {@link #focusNotice} first.
     */
    static boolean autoFocus(Context c, boolean notice) {
        GeometryOwner.Refusal why = GeometryOwner.refusal();
        if (why != null) {
            Log.i(App.TAG, "auto focus ignored: " + why);
            return false;
        }
        if (notice) focusNotice(c);
        Focuser.stop();
        Focuser.run("auto", () -> Sequences.autoFocus(new Gmpf()));
        return true;
    }

    /** A remote focus left / right key: hold to move, through the overlay (stock FocusAdjust). */
    private static void focusKey(Context c, KeyEvent e, int dir) {
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            if (e.getRepeatCount() > 0) Focuser.feed();
            else if (FocusActivity.open(c)) Focuser.press(dir);
        } else if (e.getAction() == KeyEvent.ACTION_UP) {
            Focuser.stop();
        }
    }

    /** Push-to-talk voice search in Lumen Home (org.lumen.home.permission.MIC, signature: same g0111 platform key). */
    private static void voice(Context c) {
        Intent v = new Intent(ACTION_VOICE).setPackage(HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION)
                .putExtra("held", true).putExtra("down_uptime", SystemClock.uptimeMillis());
        sMicDown = start(c, v) || start(c, new Intent(android.app.SearchManager.INTENT_ACTION_GLOBAL_SEARCH).setPackage(HOME));
    }

    private static void micUp(Context c) {
        sMicDown = false;
        try {
            c.sendBroadcast(new Intent(ACTION_MIC_UP).setPackage(HOME).putExtra("up_uptime", SystemClock.uptimeMillis()));
        } catch (RuntimeException ex) {
            Log.w(App.TAG, "MIC_UP: " + ex);
        }
    }

    /** The screen saver now (Lumen Ambient equivalent): SystemUI Somnambulator, else nothing. */
    private static void dream(Context c) {
        PowerManager pm = c.getSystemService(PowerManager.class);
        if (pm != null && !pm.isInteractive()) return;
        start(c, new Intent(Intent.ACTION_MAIN).setClassName("com.android.systemui", "com.android.systemui.Somnambulator"));
    }

    private static boolean start(Context c, Intent i) {
        try {
            c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        } catch (RuntimeException ex) {
            Log.w(App.TAG, "start " + i + ": " + ex);
            return false;
        }
    }

    /** The package of the activity in front (REAL_GET_TASKS; the app is android.uid.system), null when unknown. */
    /** The package of the default home screen (Lumen Home), null when none resolves. */
    static String homePackage(Context c) {
        try {
            android.content.pm.ResolveInfo r = c.getPackageManager().resolveActivity(new Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_HOME), android.content.pm.PackageManager.MATCH_DEFAULT_ONLY);
            return r == null || r.activityInfo == null ? null : r.activityInfo.packageName;
        } catch (RuntimeException e) {
            Log.w(App.TAG, "home screen: " + e);
            return null;
        }
    }

    static String topPackage(Context c) {
        ComponentName top = top(c);
        return top == null ? null : top.getPackageName();
    }

    /** As {@link #topPackage}, past the recent apps, which ask what is under them while they open. */
    static String packageUnderRecents(Context c) {
        for (ComponentName a : front(c, 2)) {
            if (a == null) return null;
            if (!RecentsActivity.class.getName().equals(a.getClassName())) return a.getPackageName();
        }
        return null;
    }

    private static ComponentName top(Context c) {
        List<ComponentName> t = front(c, 1);
        return t.isEmpty() ? null : t.get(0);
    }

    /** The activities on top of the first {@code n} tasks, the front one first; none when Android does not say. */
    private static List<ComponentName> front(Context c, int n) {
        List<ComponentName> out = new ArrayList<>();
        try {
            for (ActivityManager.RunningTaskInfo t : c.getSystemService(ActivityManager.class).getRunningTasks(n)) out.add(t.topActivity);
        } catch (RuntimeException e) {
            Log.w(App.TAG, "front task: " + e);
        }
        return out;
    }
}
