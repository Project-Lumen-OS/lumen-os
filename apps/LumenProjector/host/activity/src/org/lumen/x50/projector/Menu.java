// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.hdmi.EdidModes;
import org.lumen.menu.FeatureId;
import org.lumen.projector.geometry.Placement;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The gear-key menu of the X50 (plain Java, host-tested): its sections and rows in stock order (newsettings Focus page,
 * keystone page, projection page, picture, sound, HDMI, eye protection), what each key does on a row and the rules the UI
 * (MenuActivity) follows. The texts live in res/values/strings.xml (and its 17 locale folders) under the row's key.
 */
final class Menu {
    private Menu() {}

    static List<MenuRow> rows() {
        List<MenuRow> l = new ArrayList<>();
        Collections.addAll(l, MenuRow.values());
        return l;
    }

    /**
     * The rows of this projector's menu: {@link #rows()} without LIGHT and DYNAMIC_BLACK where this model's stock has
     * no such row (StockLight: any model without a row has neither, fail closed), and without the geometry and
     * projection rows the model does not have (ModelMenu.lacks, the model's absent list: the Dangbei G0153 has no corners,
     * no keystone reset, no zoom and lens shift, no level angles, no projection page), so this menu reads and sends
     * nothing for them either.
     */
    static List<MenuRow> rows(String bootModel) {
        List<MenuRow> l = rows();
        if (!StockLight.has(bootModel, FeatureId.LAMP)) l.remove(MenuRow.LIGHT);
        if (!StockLight.has(bootModel, FeatureId.PICTURE_DYNAMIC_BLACK)) l.remove(MenuRow.DYNAMIC_BLACK);
        l.removeIf(r -> feature(r) != null && ModelMenu.lacks(bootModel, feature(r)));
        return l;
    }

    /** The model feature an old-menu row acts on, where a model may lack it (null: every model has the row). */
    static FeatureId feature(MenuRow r) {
        switch (r) {
            case MANUAL_KEYSTONE: return FeatureId.KEYSTONE_MANUAL;
            case ZOOM_SHIFT: return FeatureId.ZOOM;
            case KEYSTONE_RESET: return FeatureId.KEYSTONE_RESTORE;
            case HORIZONTAL_ANGLE: return FeatureId.KEYSTONE_ANGLE_H;
            case VERTICAL_ANGLE: return FeatureId.KEYSTONE_ANGLE_V;
            case PLACEMENT: return FeatureId.PROJECTION_MODE;
            case REAR: return FeatureId.PROJECTION_REAR;
            default: return null;
        }
    }

    /** Read-only rows take no focus (the focus only lands on rows a key can change). */
    static boolean focusable(MenuRow r) {
        return r.kind != RowKind.INFO;
    }

    /**
     * DPAD_CENTER / ENTER = OK; LEFT / RIGHT change choices and sliders and flip switches (stock rows). The manual focus
     * row opens the manual focus overlay (FocusActivity) on OK, LEFT and RIGHT: stock newsettings MANUAL_FOCUS opens the
     * SystemUI FocusAdjust overlay, where the lens moves while LEFT / RIGHT is held (the menu row no longer moves it).
     * A LIST row (picture mode, placement) opens its list on OK or RIGHT, as the stock image_mode_4_state and
     * projection_settings sub-pages (t14 live: the blind LEFT / RIGHT walk could not be followed and seemed to skip
     * modes; t18: the placement has three stock radios, one of them flipping on a second OK).
     */
    static MenuAct act(MenuRow r, MenuKey k) {
        if (r == MenuRow.MANUAL_FOCUS) return MenuAct.OPEN;
        switch (r.kind) {
            case ACTION: return k == MenuKey.OK ? MenuAct.RUN : null;
            case TOGGLE:
            case SWITCH: return MenuAct.FLIP;
            case CHOICE: return k == MenuKey.LEFT ? MenuAct.PREV : MenuAct.NEXT;
            case LIST: return k == MenuKey.LEFT ? null : MenuAct.PICK;
            case SLIDER:
                if (k == MenuKey.LEFT) return MenuAct.DEC;
                if (k == MenuKey.RIGHT) return MenuAct.INC;
                return null;
            case LINK: return k == MenuKey.OK ? MenuAct.OPEN : null;
            default: return null; // INFO: read only
        }
    }

    /** Eye-protection text key from the two vendor reads (62 switch, 127 mode); unreadable = null values. */
    static String eyeKey(Boolean on, Integer mode) {
        if (on == null) return "eye_unknown";
        if (!on) return "eye_off";
        if (mode == null) return "eye_on";
        if (mode == Hal.EYE_MODE_FOLLOW) return "eye_on_follow";
        if (mode == Hal.EYE_MODE_FULL) return "eye_on_full";
        return "eye_on";
    }

    /** Text key of a placement radio (Auto = the Z9X panel's panel_proj_auto text, the stock auto_turn radio). */
    static String placementKey(Placement p) {
        if (p == null) return "unavailable";
        switch (p) {
            case AUTO: return "put_auto";
            case DESK: return "put_desk";
            case CEILING: return "put_ceiling";
            default: return "unavailable";
        }
    }

    /**
     * The placement row's value: the radio stock shows checked (Placement.shown), so "Auto" while the auto
     * flip is on, never the orientation it chose; auto unreadable (null) = "not available".
     */
    static String placementKey(Boolean auto, int put) {
        if (auto == null) return "unavailable";
        return placementKey(Placement.shown(put, auto));
    }

    /** Put mode text key (0..3). */
    static String putKey(int put) {
        switch (put) {
            case Placement.FRONT_DESK: return "put_front_desk";
            case Placement.FRONT_CEILING: return "put_front_ceiling";
            case Placement.REAR_DESK: return "put_rear_desk";
            case Placement.REAR_CEILING: return "put_rear_ceiling";
            default: return "unavailable";
        }
    }

    /**
     * Picture mode text key of a vendor id (34 read back): "pm_" + the token of the model's own modes (ModelMenu), and
     * the names of the other stock ids the vendor may report (standard, movie, game, user, performance, HDR Vivid);
     * anything else is "other", never the raw number.
     */
    static String pictureModeKey(ModelMenu m, int id) {
        String token = m.pictureToken(id);
        if (token != null) return "pm_" + token;
        switch (id) {
            case 1: return "pm_standard";
            case 7: return "pm_movie";
            case 4: return "pm_game";
            case 3: return "pm_user";
            case 5: return "pm_performance";
            case 26: return "pm_hdr_vivid";
            default: return "pm_other";
        }
    }

    /** Why the dynamic black row is greyed: the office / PC picture mode, else (HDR Vivid) just "not available". */
    static String dynamicBlackBlockedKey(int pictureMode) {
        return pictureMode == 6 || pictureMode == 25 ? "black_not_office" : "unavailable";
    }

    /**
     * Sound mode text key of a stock SoundEnum value: the X50 list (Sequences.SOUND_MODES; 3 is the stock
     * sound_mode_ai "AI", the text of LumenProjector panel_sound_ai) and, only to name a mode the vendor reports, the
     * other SoundEnum values (news, vocal, game), which this menu never sends.
     */
    /** The light row's value: the level 1..10 as a number, "light_boost" for the boost (11), null when unknown. */
    static String lightText(int level) {
        if (level == Hal.LIGHT_BOOST) return "light_boost";
        return level >= Hal.LIGHT_MIN && level <= Hal.LIGHT_MAX ? String.valueOf(level) : null;
    }

    static String soundKey(int mode) {
        switch (mode) {
            case 3: return "sound_ai";
            case 2: return "sound_music";
            case 1: return "sound_movie";
            case 4: return "sound_karaoke";
            case 12: return "sound_sports";
            case 20: return "sound_standard";
            case 5: return "sound_news";
            case 22: return "sound_game";
            case 21: return "sound_vocal";
            default: return "unavailable";
        }
    }

    /**
     * The text of the byte autoKst() returns (stock KeyStoneManager.autoKeystone ignores it; the vendor's own AK shows
     * its pattern, runs its auto focus inside the AK and ends by itself). 1 = the vendor took the request and the
     * correction runs: X50 libxgimi AK3_Process::startAutoKeystone returns 1, the HB (same stock caller, same AIDL
     * gmpf) returned 1 on every working AK (device tests 2.10) and the X50 t13 trial too. Any other value: it did not
     * start. Never the raw number.
     */
    static final int AK_STARTED = 1;

    static String akResultKey(int v) {
        return v == AK_STARTED ? "ak_running" : "ak_not_started";
    }

    /** x50-hdmi: the text key of a sound output kind (AudioRules kinds); eARC when the soundbar is linked over eARC. */
    static String outKey(String kind, boolean earc) {
        if (AudioRules.ARC.equals(kind)) return earc ? "out_earc" : "out_arc";
        if (AudioRules.SPEAKER.equals(kind)) return "out_speaker";
        if (AudioRules.OPTICAL.equals(kind)) return "out_optical";
        if (AudioRules.BT.equals(kind)) return "out_bt";
        if (AudioRules.WIRED.equals(kind)) return "out_wired";
        if (AudioRules.USB.equals(kind)) return "out_usb";
        return "out_auto";
    }

    /** The text key of a digital_output_format wire value (stock PCM / Passthrough / Auto). */
    static String formatKey(String wire) {
        if ("bypass".equals(wire)) return "fmt_bypass";
        if ("auto".equals(wire)) return "fmt_auto";
        return "fmt_pcm";
    }

    /** HDMI mode shown for a TV 39 read (stock getHdmiVersion: Enhanced for 1 only, else Compatible). */
    static String edidKey(int read) {
        return HdmiHal.EDID.row(read) == EdidModes.ENHANCED ? "edid_20" : "edid_14";
    }

    static String rangeKey(int r) {
        switch (r) {
            case 0: return "range_auto";
            case 1: return "range_full";
            case 2: return "range_limited";
            default: return "unavailable";
        }
    }

    static String gameKey(int level) {
        switch (level) {
            case AudioRules.GAME_OFF: return "game_off";
            case AudioRules.GAME_ON: return "game_on";
            case AudioRules.GAME_AUTO: return "game_auto";
            default: return "unavailable";
        }
    }

    /**
     * ALLM row value from TV 130: true = "on ALLM signal" (stock game content, timing 0; vendor default), false = "on a
     * game console" (stock game device, timing 1). Texts = LumenProjector panel_allm_signal / panel_allm_device.
     */
    /** Game speed row value from DM 77 (HdmiSequences.topSpeed: 2 / 3 = top speed); -1 = unreadable. */
    static String speedKey(int option) {
        if (option < 0 || option > HdmiHal.GAME_OPTION_MAX) return "unavailable";
        return HdmiSequences.topSpeed(option) ? "speed_top" : "speed_standard";
    }

    static String allmKey(boolean allm) {
        return allm ? "allm_signal" : "allm_device";
    }

    /** Sleep timer choices in minutes (0 = off). */
    static final int[] SLEEP_MINUTES = {0, 15, 30, 60, 90, 120};

    static int sleepStep(int current, int dir) {
        int i = 0;
        for (int k = 0; k < SLEEP_MINUTES.length; k++) if (SLEEP_MINUTES[k] == current) i = k;
        int n = (i + (dir < 0 ? SLEEP_MINUTES.length - 1 : 1)) % SLEEP_MINUTES.length;
        return SLEEP_MINUTES[n];
    }

    /**
     * Whether the sleep timer's alarm may press the power key: only for a timer still pending (at > 0: a power press,
     * the Home Sleep tile or "Off" in the menu clear it) and only while the projector is on (interactive). Pressed in
     * standby, the injected power key would turn the projector back on.
     */
    static boolean sleepMayPress(long at, boolean interactive) {
        return at > 0 && interactive;
    }

    /** Stock shutdown PowerDialog.onTick: the notice when 300 s are left (msg 103, "Auto shutdown in 5 minutes"). */
    static final long SLEEP_WARN_BEFORE_MS = 300_000;
    /** Stock PowerDialog.onTick: the seconds countdown from 10 s left (msg 104, "Auto shutdown in %d seconds"). */
    static final long SLEEP_COUNTDOWN_MS = 10_000;
    /** Stock NoticeDialogProxy.showDialog: the 5 minute notice stays 10 s (WorkRequest.MIN_BACKOFF_MILLIS). */
    static final long SLEEP_NOTICE_MS = 10_000;

    /** When the notice of a timer ending at {@code at} is due ({@code before} ahead of it), -1 when that time has passed. */
    static long sleepNoticeAt(long at, long before, long now) {
        long t = at - before;
        return at > 0 && t > now ? t : -1;
    }

    /** Whole seconds left until {@code at}, rounded up as the stock countdown shows them, never below 0. */
    static long sleepSecondsLeft(long at, long now) {
        return at <= now ? 0 : (at - now + 999) / 1000;
    }

    /** A level angle as the stock dialog shows it: one decimal and a degree sign (AngleMonitorDialog "%.1f" + "°"). */
    static String angleText(float deg) {
        return String.format(java.util.Locale.ROOT, "%.1f°", deg);
    }


    /** Stock AngleMonitorDialog reads the angles every 500 ms while it is open. */
    static final long ANGLE_REFRESH_MS = 500;

    /** The stock corner reset key: KeyStoneWind.onKey resets on KEYCODE_MENU (82) ACTION_UP (1) only. */
    static final int KEYCODE_MENU = 82;
    static final int ACTION_UP = 1;

    static boolean cornerResetKey(int keyCode, int action) {
        return keyCode == KEYCODE_MENU && action == ACTION_UP;
    }

    /** Where a key opens the menu (KeyReceiver extra "row"); unknown names open at the top. */
    static MenuRow rowOf(String name) {
        if (name == null) return null;
        for (MenuRow r : MenuRow.values()) if (r.name().equals(name)) return r;
        return null;
    }

    /**
     * The eye-protection fail-safe (apps/eyeguard): over its cover the menu opens on the eye-protection row (t13
     * live: the gear was refused there and the unit was stuck; turning protection off there ends the cover, as stock
     * projects without detection then). The menu is a translucent activity (MenuTheme), so the black cover
     * stays visible and started under it and the picture stays covered. Fail closed: when the activity in front cannot
     * be read, the menu does not open. t12: the app runs as android.uid.system, so the read of the front task
     * (REAL_GET_TASKS) is always allowed.
     */
    static final String EYEGUARD_PKG = "org.lumen.x50.eyeguard";

    static boolean mayOpenOver(String topPackage) {
        return topPackage != null && !topPackage.isEmpty();
    }

    /** The row the menu opens on: the eye-protection row over LumenEyeGuard, else the one asked for (null = the top). */
    static MenuRow rowOver(String topPackage, MenuRow asked) {
        return EYEGUARD_PKG.equals(topPackage) ? MenuRow.EYE : asked;
    }

    /** A long gear press opens Android settings, except over LumenEyeGuard (an opaque app would only hide the cover). */
    static boolean longGearOpensSettings(String topPackage) {
        return !EYEGUARD_PKG.equals(topPackage);
    }

    /**
     * What the eye switch row sends once its confirm dialog has an answer (null = nothing), wasOn = 62 before.
     * Nothing is sent when the dialog opens. Stock newsettings MoreRepository.setHumanDetectOnOff(false) turns
     * protection off at once (61(false) + persist.sys.humandetect.enable=false) and then asks; its "close" sends off
     * again 300 ms later, while "cancel", Back and every other dismiss turn it back on (OnDismissListener ->
     * setHumandetect(true); the 300 ms only orders "close" after that). End states, stock and here: off only after an
     * explicit "turn off"; anything else leaves it on. Lumen sends nothing before the answer: one call instead of off
     * then on again, and no moment without detection while the dialog is up (t13 live: a cover over the dialog hid its
     * Cancel). After "turn off" the picture stays on, as stock (LumenEyeGuard covers nothing while 62 reads off).
     * Switching on (camera solution: stock asks first): "turn on" = on; "cancel", Back and a dismiss send off again
     * as stock (setHumandetect(false), already off).
     */
    static Boolean eyeAfter(boolean wasOn, ConfirmAnswer a) {
        if (wasOn) return a == ConfirmAnswer.CONFIRM ? Boolean.FALSE : null;
        return a == ConfirmAnswer.CONFIRM ? Boolean.TRUE : Boolean.FALSE;
    }

    /** The gear key while the menu is in front closes it (stock: the settings key toggles the panel). */
    static boolean gearCloses(String topPackage, String ownPackage) {
        return topPackage != null && topPackage.equals(ownPackage);
    }

    // ------------------------------------------------------------------ the shared quick menu D (X50Menu)

    /** This app's old menu activity, kept only as the menu over LumenEyeGuard's cover. */
    static final String MENU_ACTIVITY = "org.lumen.x50.projector.MenuActivity";

    static GearOpen menuOver(String topPackage) {
        if (!mayOpenOver(topPackage)) return GearOpen.NOTHING;
        return EYEGUARD_PKG.equals(topPackage) ? GearOpen.COVER : GearOpen.QUICK;
    }

    static GearAction gear(String topPackage, String topClass, String ownPackage, boolean longPress) {
        GearOpen o = menuOver(topPackage);
        if (o == GearOpen.NOTHING) return GearAction.NOTHING;
        if (o == GearOpen.COVER) return GearAction.COVER_MENU;
        if (longPress) return GearAction.LONG;
        if (gearCloses(topPackage, ownPackage) && MENU_ACTIVITY.equals(topClass)) return GearAction.CLOSE_OLD_MENU;
        return GearAction.QUICK_MENU;
    }

    /**
     * The section of the quick menu D (lumen-menu MenuSpec section keys) a row of this menu opens on: keys, Lumen Home
     * tiles and the screens' BACK name rows; null = the card. The HDMI version and range are on D's picture page, the
     * game rows on its game page, the system rows in All settings (general); the light row is D's light bar.
     */
    static String sectionOf(MenuRow r) {
        if (r == null) return null;
        switch (r) {
            case LIGHT: return "lamp";
            case HDMI_VERSION: case HDMI_RANGE: return "picture";
            case GAME_MODE: case ALLM: case GAME_SPEED: return "game";
            case HDMI_INPUTS: return null;
            default:
                break;
        }
        switch (r.section) {
            case FOCUS: return "focus";
            case KEYSTONE: return "keystone";
            case PROJECTION: return "projection";
            case PICTURE: return "picture";
            case SOUND: return "sound";
            case EYE: return "eye";
            case SYSTEM: return "general";
            default: return null;
        }
    }

    /**
     * The stock question behind an Mt9681Features confirmation text (string resource names): {title, message, OK}; the
     * other button is "cancel". The same texts as the old menu's dialogs. Null for an unknown text (nothing asked,
     * nothing written).
     */
    static String[] question(String text) {
        if (text == null) return null;
        switch (text) {
            case "eye_off_desc": return new String[] {"eye_off_title", "eye_off_desc", "eye_off_confirm"};
            case "eye_on_desc": return new String[] {"eye_on_title", "eye_on_desc", "eye_on_confirm"};
            case "speed_top_confirm": return new String[] {"speed_top", "speed_top_confirm", "speed_switch"};
            case "ceiling_desc": return new String[] {"ceiling_title", "ceiling_desc", "ceiling_confirm"};
            case "pm_performance_desc": return new String[] {"pm_performance", "pm_performance_desc", "pm_performance_confirm"};
            default: return null;
        }
    }

    /** True for a question whose stock dialog opens with the focus on its OK button (RS30 Performance: Switch). */
    static boolean okFirst(String text) {
        return "pm_performance_desc".equals(text);
    }
}
