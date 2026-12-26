// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.util.Log;

import org.lumen.audio.BootSound;
import org.lumen.parental.ParentalClient;
import org.lumen.hdmiports.HdmiPort;
import org.lumen.hdmiports.HdmiPorts;
import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureKind;
import org.lumen.menu.MenuProfile;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.Trait;
import org.lumen.menu.ValueSource;
import org.lumen.projector.R;
import org.lumen.projector.ui.ScreenReturnActivity;
import org.lumen.remote.FocusGuide;
import org.lumen.report.ReportScreen;
import org.lumen.sensors.SensorPanel;
import org.lumen.signal.SignalPanel;
import org.lumen.privacy.NoContact;
import org.lumen.privacy.OlderImage;
import org.lumen.privacy.StatisticsConsent;
import org.lumen.system.AnimationSpeed;
import org.lumen.system.BtAbsVolume;
import org.lumen.system.ColourVision;
import org.lumen.system.DeviceFacts;
import org.lumen.system.Hotspot;
import org.lumen.system.KeyTone;
import org.lumen.system.NetworkAdb;
import org.lumen.system.ScreensaverDelay;
import org.lumen.system.ScreensaverDreams;
import org.lumen.system.ScreensaverShow;
import org.lumen.system.ScreensaverStart;
import org.lumen.system.SettingsPage;
import org.lumen.system.SystemIntent;
import org.lumen.system.SystemPages;
import org.lumen.ui.TvFocus;

import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/** The screens and settings of shared modules that no device adapter has a part in ({@link FeatureId#own}). */
final class ModuleScreens implements ValueSource {
    private static final String TAG = "LumenMenu", ON = "on", OFF = "off";
    private static final Set<FeatureId> MINE = EnumSet.noneOf(FeatureId.class);

    static {
        for (FeatureId f : FeatureId.values()) {
            if (f.own() && !f.is(Trait.MODULE) && !InputPictures.ROWS.contains(f) && !HomeRows.ROWS.contains(f)) MINE.add(f);
        }
    }

    private final Context app;
    private final MenuProfile profile;

    ModuleScreens(Context app, MenuProfile profile) {
        this.app = app;
        this.profile = profile;
    }

    @Override public Set<FeatureId> features() { return Collections.unmodifiableSet(MINE); }

    @Override public boolean available(FeatureId f) { return available(app, profile, f); }

    @Override public void set(FeatureId f, String value, Consumer<Result> cb) {
        cb.accept(set(app, f, value) ? Result.reads(get(app, f)) : Result.failed(null));
    }

    /** The hotspot's restore default: the first name and password again (stock network_ap_reset). */
    @Override public void run(FeatureId f, Consumer<Result> cb) {
        boolean ok = f == FeatureId.NETWORK_HOTSPOT_RESET
                && Hotspot.reset(app, profile.text(FeatureId.NETWORK_HOTSPOT, "name"), hotspotNotes(app));
        cb.accept(ok ? Result.done(null, Note.toast("lumen_m_hotspot_saved")) : Result.failed(null));
    }

    @Override public boolean open(FeatureId f, Runnable back) { return open(app, f, back); }

    /** The Android settings screen a General or For developers row opens, null for another row. */
    private static SettingsPage page(FeatureId f) {
        switch (f) {
            case SETTINGS_LANGUAGE: return SettingsPage.LANGUAGE;
            case SETTINGS_DATE_TIME: return SettingsPage.DATE_TIME;
            case SETTINGS_STORAGE: return SettingsPage.STORAGE;
            case SETTINGS_UPDATE: return SettingsPage.UPDATE;
            case SETTINGS_ABOUT: return SettingsPage.ABOUT;
            case DEV_ANDROID: return SettingsPage.DEVELOPER;
            default: return null;
        }
    }

    private static android.media.AudioManager audio(Context c) {
        return (android.media.AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
    }

    /** The top step of a number setting of the module (the volume: the music stream's maximum). */
    static int max(Context c, FeatureId f) {
        android.media.AudioManager a = f == FeatureId.SOUND_VOLUME ? audio(c) : null;
        return a == null ? 100 : Math.max(1, a.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC));
    }

    /**
     * The module row is there on this model: the Network popup's rows only where Android tethers the profile's vendor
     * hotspot interface (Hotspot.supported), so an image or a chip without it shows the Wi-Fi page at once, as before.
     */
    static boolean available(Context c, MenuProfile p, FeatureId f) {
        if (f == FeatureId.NETWORK_WIFI) return true;
        if (MenuSpec.HOTSPOT_ROWS.contains(f)) return Hotspot.supported(c, p.text(FeatureId.NETWORK_HOTSPOT, "iface"));
        return available(c, f);
    }

    static boolean available(Context c, FeatureId f) {
        if (f == FeatureId.SOUND_VOLUME) return audio(c) != null;
        if (page(f) != null) return SystemPages.has(c, page(f));       // the row only where the screen is there
        if (f == FeatureId.DEV_NETWORK_ADB) return true;
        if (f == FeatureId.SOURCE_LIST) return true;                   // the Input tile's sources (MenuController)
        if (f == FeatureId.SETTINGS_HDMI) {                            // HdmiPage: where the image has the HDMI app
            return c.getPackageManager().resolveContentProvider(HdmiPorts.AUTHORITY, 0) != null;
        }
        if (f == FeatureId.BLUETOOTH_ADD) return BtPage.available(c);
        if (f == FeatureId.SIGNAL_PANEL || f == FeatureId.SIGNAL_PIN) return SignalPanel.available(c);
        if (f == FeatureId.SIGNAL_REFRESH) return SignalPanel.receiverInfo(c);
        if (f == FeatureId.KEYSTONE_WALL_COLOR) return WallColorEntry.available();
        if (f == FeatureId.SOUND_KEY_TONE || f == FeatureId.SETTINGS_COLOUR_VISION) return true;
        if (f == FeatureId.BLUETOOTH_ABS_VOLUME) return true;          // an Android property, every model's stock row
        if (f == FeatureId.SETTINGS_SCREENSAVER_NOW || f == FeatureId.SETTINGS_SCREENSAVER_DELAY) return true;
        if (f == FeatureId.SETTINGS_SCREENSAVER_SHOW) return !ScreensaverDreams.options(c).isEmpty();   // a dream to show
        if (f == FeatureId.SETTINGS_MENU_SIDE || f == FeatureId.SETTINGS_MENU_DENSITY) return true;
        if (f == FeatureId.SETTINGS_POWER_KEY) return true;            // PowerKeyPrefs: the app has the power key
        if (f == FeatureId.SETTINGS_GEAR_KEY) return true;             // GearKeyPrefs: every app has the gear
        if (f == FeatureId.POWER_ON_MUSIC) return true;                // BootSound: every image ships the sound and its rc
        if (f == FeatureId.SETTINGS_REMOTE || f == FeatureId.SETTINGS_REMOTE_KEYS) return true;
        if (f == FeatureId.SETTINGS_REMOTE_REMINDER) return true;      // RemoteReminder: every app with the remote module
        if (f == FeatureId.VOICE_LANGUAGE || f == FeatureId.VOICE_SPEAK || f == FeatureId.VOICE_KEY) return VoiceRows.available(c);
        if (f == FeatureId.SETTINGS_ANIM_SPEED) return true;           // AnimationSpeed: Android settings, every app
        if (f == FeatureId.SETTINGS_STATS) return true;
        // NoContact: one Android setting, every app. The Store and the updater of an older image would not obey it
        if (f == FeatureId.SETTINGS_NO_CONTACT) return !OlderImage.here();
        if (f.kind == FeatureKind.PAGE || f.kind == FeatureKind.INFO) return true;   // a page's row shows when a row of it is there
        if (f == FeatureId.SENSORS_PANEL) return SensorPanel.available(c);
        if (f == FeatureId.MIRROR_DIAG) return MirrorDiagPage.available(c);
        if (f == FeatureId.SETTINGS_LICENCES) return true;                // LicencesPage: the menu's own page, every model
        if (f == FeatureId.SETTINGS_SLEEP_TIMER) return SleepTimerPage.timer() != null;
        if (f == FeatureId.SETTINGS_PARENTAL) return ParentalClient.present(c);   // ParentalPage: Home answers it
        if (f == FeatureId.SETTINGS_CASTING) return screen(f).resolveActivity(c.getPackageManager()) != null;
        return f == FeatureId.SETTINGS_REPORT && ReportScreen.available(c);
    }

    /** The screen of another Lumen app a module row opens: the screen casting page of the AirPlay receiver app. */
    private static android.content.Intent screen(FeatureId f) {
        return new android.content.Intent(CASTING_ACTION).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
    }
    /** The casting screen (apps/airplay CastActivity): AirPlay, screen mirroring and DLNA on one page. */
    static final String CASTING_ACTION = "org.lumen.cast.SCREEN";

    /** Module screens that open over the menu (it steps aside and comes back after, as the stock text dialogs). */
    static boolean overMenu(FeatureId f) {
        return f == FeatureId.NETWORK_HOTSPOT_NAME || f == FeatureId.NETWORK_HOTSPOT_PASSWORD;
    }

    /**
     * Opens the module screen of {@code f}. A screen of another app (an Android settings page, the casting
     * page) goes through ScreenReturnActivity: BACK there runs {@code back} (the menu page it came from, as stock),
     * null = nothing.
     */
    static boolean open(Context c, FeatureId f, Runnable back) {
        if (f == FeatureId.NETWORK_WIFI) return ScreenReturnActivity.open(c, ways(SettingsPage.NETWORK), back);
        if (page(f) != null) return ScreenReturnActivity.open(c, ways(page(f)), back);
        if (f == FeatureId.NETWORK_HOTSPOT_NAME) return TextEditActivity.open(c, TextFields.HOTSPOT_NAME);
        if (f == FeatureId.NETWORK_HOTSPOT_PASSWORD) return TextEditActivity.open(c, TextFields.HOTSPOT_PASSWORD);
        if (f == FeatureId.SETTINGS_SLEEP_TIMER) {               // from outside the menu: its row opens the page there
            if (SleepTimerPage.timer() == null) return false;
            SleepTimerPage.timer().show();
            return true;
        }
        if (f == FeatureId.SIGNAL_PANEL) return SignalPanel.press(c);
        if (f == FeatureId.SENSORS_PANEL) return SensorPanel.press(c);
        if (f == FeatureId.SETTINGS_SCREENSAVER_NOW) return ScreensaverStart.now(c);
        if (f == FeatureId.KEYSTONE_WALL_COLOR) return WallColorEntry.open(c);
        if (f == FeatureId.VOICE_KEY) return VoiceRows.openKey(c);
        if (f == FeatureId.SETTINGS_REMOTE) {                    // 120 s fast LE scan with the module's own prompt
            org.lumen.remote.RemotePairing.startPairing(c);
            return true;
        }
        if (f == FeatureId.SETTINGS_REMOTE_KEYS) {               // give a remote key an app; BACK: this page again
            return ScreenReturnActivity.open(c, java.util.Collections.singletonList(new android.content.Intent(c,
                    org.lumen.remote.keys.KeyBindActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP)), back);
        }
        if (f == FeatureId.SETTINGS_CASTING) return ScreenReturnActivity.open(c, java.util.Collections.singletonList(screen(f)), back);
        return f == FeatureId.SETTINGS_REPORT && ReportScreen.open(c);
    }

    /** Every way to the Android settings screen {@code page}, best first (lumen-system's chain of ways). */
    static java.util.List<android.content.Intent> ways(SettingsPage page) {
        java.util.List<android.content.Intent> out = new java.util.ArrayList<>();
        for (SystemIntent w : SystemIntent.chain(page)) {
            android.content.Intent i = new android.content.Intent(w.action);
            if (w.pkg != null) i.setPackage(w.pkg);
            if (w.extra != null) i.putExtra(w.extra, w.value);
            out.add(i);
        }
        return out;
    }

    /** The stock notes at the end of a hotspot switch: on with its name, off, the unknown error. */
    static Hotspot.Done hotspotNotes(Context c) {
        Context app = c.getApplicationContext();
        return new Hotspot.Done() {
            @Override public void started(String name) { TvFocus.toast(app, app.getString(R.string.lumen_m_hotspot_on, name), false); }

            @Override public void stopped() { TvFocus.toast(app, R.string.lumen_m_hotspot_off, false); }

            @Override public void failed() { TvFocus.toast(app, R.string.lumen_m_hotspot_failed, false); }
        };
    }

    /** The module setting's value: "on" / "off" (TOGGLE) or an option token (CHOICE). */
    static String get(Context c, FeatureId f) {
        if (f == FeatureId.SIGNAL_PIN) return SignalPanel.pinned(c) ? ON : OFF;
        if (f == FeatureId.SIGNAL_REFRESH) return SignalPanel.refresh(c);
        if (f == FeatureId.SOUND_KEY_TONE) return KeyTone.on(c) ? ON : OFF;
        if (f == FeatureId.POWER_ON_MUSIC) return BootSound.on() ? ON : OFF;
        if (f == FeatureId.SETTINGS_COLOUR_VISION) return ColourVision.get(c);
        if (f == FeatureId.SETTINGS_ANIM_SPEED) return AnimationSpeed.get(c);
        if (f == FeatureId.SETTINGS_STATS) return StatisticsConsent.on(c) || OlderImage.updaterOn() ? ON : OFF;
        if (f == FeatureId.SETTINGS_NO_CONTACT) return NoContact.on(c) ? ON : OFF;
        if (f == FeatureId.SETTINGS_SCREENSAVER_DELAY) return ScreensaverDelay.get(c);
        if (f == FeatureId.SETTINGS_SCREENSAVER_SHOW) return ScreensaverDreams.get(c);
        if (f == FeatureId.SETTINGS_MENU_SIDE || f == FeatureId.SETTINGS_MENU_DENSITY) return MenuLookPrefs.get(c, f);
        if (f == FeatureId.SETTINGS_POWER_KEY) return PowerKeyPrefs.get(c);
        if (f == FeatureId.SETTINGS_GEAR_KEY) return GearKeyPrefs.get(c);
        if (f == FeatureId.SETTINGS_REMOTE_REMINDER) return org.lumen.remote.RemoteReminder.on(c) ? ON : OFF;
        if (f == FeatureId.VOICE_LANGUAGE || f == FeatureId.VOICE_SPEAK || f == FeatureId.VOICE_KEY) return VoiceRows.get(c, f);
        if (f == FeatureId.DEV_NETWORK_ADB) return NetworkAdb.on() ? ON : OFF;
        if (f == FeatureId.BLUETOOTH_ABS_VOLUME) return BtAbsVolume.on() ? ON : OFF;
        if (f == FeatureId.SOUND_VOLUME) {
            android.media.AudioManager a = audio(c);
            return a == null ? null : Integer.toString(a.getStreamVolume(android.media.AudioManager.STREAM_MUSIC));
        }
        return null;
    }

    /** Writes a module setting; false when {@code f} is not one or the setting did not take the value. */
    static boolean set(Context c, FeatureId f, String value) {
        if (f == FeatureId.SIGNAL_PIN) {
            SignalPanel.setPinned(c, ON.equals(value));
            return SignalPanel.pinned(c) == ON.equals(value);
        }
        else if (f == FeatureId.SIGNAL_REFRESH) {
            SignalPanel.setRefresh(c, value);
            return value.equals(SignalPanel.refresh(c));
        }
        else if (f == FeatureId.SOUND_KEY_TONE) {                  // stock VoiceRepository.setKeyTone, then the read
            KeyTone.set(c, ON.equals(value));
            return KeyTone.on(c) == ON.equals(value);
        }
        else if (f == FeatureId.POWER_ON_MUSIC) {                  // Lumen's power-on sound, then the read
            BootSound.set(c, ON.equals(value));
            return BootSound.on() == ON.equals(value);
        }
        else if (f == FeatureId.SETTINGS_COLOUR_VISION) {          // Android's colour correction, then the read
            return ColourVision.set(c, value) && value.equals(ColourVision.get(c));
        }
        else if (f == FeatureId.SETTINGS_STATS) {
            // the common choice, and in an older image the updater's own switch with it
            return OlderImage.choose(c, ON.equals(value)) && StatisticsConsent.on(c) == ON.equals(value);
        }
        else if (f == FeatureId.SETTINGS_NO_CONTACT) {             // Settings.Global lumen_no_contact, then the read
            return !OlderImage.here() && NoContact.set(c, ON.equals(value)) && NoContact.on(c) == ON.equals(value);
        }
        else if (f == FeatureId.SETTINGS_ANIM_SPEED) {             // Android's three animation scales, then the read
            return AnimationSpeed.set(c, value) && value.equals(AnimationSpeed.get(c));
        }
        else if (f == FeatureId.SETTINGS_SCREENSAVER_DELAY) {      // Android's idle time, then the read
            return ScreensaverDelay.set(c, value);
        }
        else if (f == FeatureId.SETTINGS_SCREENSAVER_SHOW) {       // Android's active dream, then the read
            return ScreensaverDreams.set(c, value);
        }
        else if (f == FeatureId.SETTINGS_MENU_SIDE || f == FeatureId.SETTINGS_MENU_DENSITY) {   // the menu's look, read back
            return MenuLookPrefs.set(c, f, value) && value.equals(MenuLookPrefs.get(c, f));
        }
        else if (f == FeatureId.SETTINGS_POWER_KEY) {              // the power key's short press, read back
            return PowerKeyPrefs.set(c, value) && value.equals(PowerKeyPrefs.get(c));
        }
        else if (f == FeatureId.SETTINGS_GEAR_KEY) {               // the settings button's short press, read back
            return GearKeyPrefs.set(c, value) && value.equals(GearKeyPrefs.get(c));
        }
        else if (f == FeatureId.SETTINGS_REMOTE_REMINDER) {        // lumen-remote's window by itself or not, read back
            if (!ON.equals(value) && !OFF.equals(value)) return false;
            return org.lumen.remote.RemoteReminder.set(c, ON.equals(value))
                    && org.lumen.remote.RemoteReminder.on(c) == ON.equals(value);
        }
        else if (f == FeatureId.VOICE_LANGUAGE || f == FeatureId.VOICE_SPEAK) return VoiceRows.set(c, f, value);   // read back
        else if (f == FeatureId.DEV_NETWORK_ADB) return NetworkAdb.set(ON.equals(value));   // the port, read back
        else if (f == FeatureId.BLUETOOTH_ABS_VOLUME) return BtAbsVolume.set(ON.equals(value));   // stock setBlueToothVolume
        else if (f == FeatureId.NETWORK_HOTSPOT) {                 // stock startTethering / stopTethering: Android has the order, a note at the end
            if (ON.equals(value)) Hotspot.start(c, hotspotNotes(c));
            else Hotspot.stop(c, hotspotNotes(c));
            return true;
        }
        else if (f == FeatureId.SOUND_VOLUME) {               // the level the remote's volume keys move (the music stream)
            android.media.AudioManager a = audio(c);
            if (a == null) return false;
            try {
                int level = Integer.parseInt(value.trim());
                a.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, level, 0);
                return a.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) == level;
            } catch (RuntimeException e) {                         // no number, or Android does not let anybody touch the volume now
                return false;
            }
        }
        return false;
    }

    /** The Show list: the dreams installed on this unit, each under its own name as TvSettings lists it. */
    private static void showOptions(Context c, MenuState.Builder b) {
        java.util.List<String> opts = ScreensaverDreams.options(c);
        b.options(FeatureId.SETTINGS_SCREENSAVER_SHOW, opts);
        for (String t : opts) {
            CharSequence l = ScreensaverDreams.label(c, ScreensaverShow.dream(t, c.getPackageName()));
            if (l != null) b.label(FeatureId.SETTINGS_SCREENSAVER_SHOW, t, l.toString());
        }
    }

    /**
     * The Network popup's values: the network the projector is on (Ethernet first with its address, else the Wi-Fi
     * network; stock shows a wired page under the Wi-Fi rows), the switch, the name and password (stock shows both), greyed
     * name and password and no restore default while the hotspot is off (stock NetworkApViewModel). The first read
     * keeps the reset target, with the model's name in place of Android's made-up one.
     */
    private static void hotspot(Context c, MenuProfile p, MenuState.Builder b) {
        String now = Hotspot.connection(c, c.getString(R.string.lumen_m_net_ethernet), c.getString(R.string.lumen_m_hotspot_wifi));
        b.put(FeatureId.NETWORK_WIFI, now != null ? now : c.getString(R.string.lumen_m_net_none));
        Hotspot.first(c, p.text(FeatureId.NETWORK_HOTSPOT, "name"));
        boolean on = Hotspot.on(c);
        b.put(FeatureId.NETWORK_HOTSPOT, on ? ON : OFF);
        String[] cfg = Hotspot.config(c);
        if (cfg != null) {
            b.put(FeatureId.NETWORK_HOTSPOT_NAME, cfg[0]);
            b.put(FeatureId.NETWORK_HOTSPOT_PASSWORD, cfg[1]);
        }
        if (on) return;
        b.disable(FeatureId.NETWORK_HOTSPOT_NAME).disable(FeatureId.NETWORK_HOTSPOT_PASSWORD);
        b.hide(FeatureId.NETWORK_HOTSPOT_RESET);
    }

    /** {@link FeatureId#INPUT} while no HDMI input is on screen; an input is {@link #PORT} and its number. */
    static final String HOME = "home", PORT = "hdmi";

    /** What is on screen, by the name of what is plugged in there; nothing while the HDMI app does not say it. */
    private static void input(Context c, MenuState.Builder b) {
        int[] open = HdmiPorts.shown(c);
        if (open == null) return;
        if (open.length == 0) {
            b.put(FeatureId.INPUT, HOME).label(FeatureId.INPUT, HOME, c.getString(R.string.lumen_m_input_android));
            return;
        }
        String name = "HDMI " + open[0];
        List<HdmiPort> ports = HdmiPorts.read(c);
        if (ports != null) for (HdmiPort p : ports) if (p.port == open[0]) name = p.title != null ? p.title : p.label;
        b.put(FeatureId.INPUT, PORT + open[0]).label(FeatureId.INPUT, PORT + open[0], name);
    }

    /** The hotspot is asked for only where this projector has its rows: no Android hotspot calls elsewhere. */
    @Override public void read(MenuState now, MenuState.Builder b) {
        if (profile.has(FeatureId.NETWORK_HOTSPOT) && available(FeatureId.NETWORK_HOTSPOT)) part("hotspot", () -> hotspot(app, profile, b));
        for (FeatureId f : MINE) part(f.id, () -> b.put(f, get(app, f)));
        if (profile.has(FeatureId.INPUT)) part("input", () -> input(app, b));
        if (profile.has(FeatureId.FOCUS_GUIDE)) part("focus guide", () -> b.hideIf(FeatureId.FOCUS_GUIDE, FocusGuide.hint(app, profile.hint(FeatureId.FOCUS_GUIDE)) == null));
        FeatureId delay = FeatureId.SETTINGS_SCREENSAVER_DELAY;       // a stored time outside the model's list stays readable
        part("screensaver delay", () -> b.options(delay, ScreensaverDelay.options(profile.options(delay), get(app, delay))));
        if (profile.has(FeatureId.SETTINGS_SCREENSAVER_SHOW)) part("screensavers", () -> showOptions(app, b));   // package lookups only where the row is
        if (Boolean.FALSE.equals(now.on(FeatureId.SETTINGS_SCREENSAVER))) {      // switched off: there is none to show or start
            b.disable(FeatureId.SETTINGS_SCREENSAVER_SHOW).disable(FeatureId.SETTINGS_SCREENSAVER_NOW);
        }
        part("network debugging", () -> { if (!NetworkAdb.usable(app)) b.disable(FeatureId.DEV_NETWORK_ADB); });   // grey without USB debugging, as Android
        part("facts", () -> facts(app, b));
    }

    /** Each part of Android answers for itself: one that throws costs the value of its own row, not of all of them. */
    private static void part(String what, Runnable read) {
        try {
            read.run();
        } catch (RuntimeException e) {
            Log.w(TAG, what + " not read: " + e);
        }
    }

    /** The short values of General's Android screens: the language, the time source, free space, version, model. */
    private static void facts(Context c, MenuState.Builder b) {
        b.put(FeatureId.SETTINGS_LANGUAGE, DeviceFacts.language());
        b.put(FeatureId.SETTINGS_DATE_TIME, DeviceFacts.autoTime(c) ? c.getString(R.string.lumen_m_date_auto)
                : android.text.format.DateFormat.getMediumDateFormat(c).format(new java.util.Date()));
        long free = DeviceFacts.freeBytes();
        if (free >= 0) {
            b.put(FeatureId.SETTINGS_STORAGE, c.getString(R.string.lumen_m_storage_free,
                    android.text.format.Formatter.formatShortFileSize(c, free)));
        }
        String v = DeviceFacts.version();
        if (v != null) b.put(FeatureId.SETTINGS_UPDATE, v);
        b.put(FeatureId.SETTINGS_ABOUT, DeviceFacts.model());
    }
}
