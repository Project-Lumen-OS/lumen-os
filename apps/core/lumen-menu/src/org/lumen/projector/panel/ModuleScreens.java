// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.util.Log;

import org.lumen.audio.BootSound;
import org.lumen.hdmiports.HdmiPort;
import org.lumen.hdmiports.HdmiPorts;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuProfile;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ValueSource;
import org.lumen.parental.ParentalClient;
import org.lumen.privacy.NoContact;
import org.lumen.privacy.OlderImage;
import org.lumen.privacy.StatisticsConsent;
import org.lumen.projector.R;
import org.lumen.projector.ui.ScreenReturnActivity;
import org.lumen.remote.FocusGuide;
import org.lumen.remote.RemotePairing;
import org.lumen.remote.RemoteReminder;
import org.lumen.remote.keys.KeyBindActivity;
import org.lumen.report.ReportScreen;
import org.lumen.sensors.SensorPanel;
import org.lumen.signal.SignalPanel;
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
import org.lumen.ui.LumenTheme;
import org.lumen.ui.ThemeMode;
import org.lumen.ui.TvFocus;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * The rows that the app keeps itself, without a device adapter ({@link FeatureId#own}): settings of Android, of the menu and of the shared
 * modules, and their screens. {@link #ROWS} has one line for each: whether it is there, what it reads, how it is written, what it opens.
 */
final class ModuleScreens implements ValueSource {
    private static final String TAG = "LumenMenu", ON = "on", OFF = "off";
    /** The casting screen (apps/airplay CastActivity): AirPlay, screen mirroring and DLNA on one page. */
    static final String CASTING_ACTION = "org.lumen.cast.SCREEN";

    /** One row. Without another word it is there on every model, has no value of its own, and what it opens is a page of the menu. */
    private static final class Own {
        Predicate<Context> there = c -> true;
        Function<Context, String> read = c -> null;
        BiPredicate<Context, String> write = (c, value) -> false;
        BiPredicate<Context, Runnable> open = (c, back) -> false;

        Own when(Predicate<Context> is) {
            there = is;
            return this;
        }

        Own opens(Predicate<Context> screen) { return leaves((c, back) -> screen.test(c)); }

        /** It opens a screen of Android or of another app, and BACK there runs {@code back}: the menu page it came from, as stock. */
        Own leaves(BiPredicate<Context, Runnable> screen) {
            open = screen;
            return this;
        }
    }

    private static final Map<FeatureId, Own> ROWS = new EnumMap<>(FeatureId.class);

    static {
        // the picture and the lens
        row(FeatureId.KEYSTONE_WALL_COLOR).when(c -> WallColorEntry.available()).leaves(WallColorEntry::open);
        row(FeatureId.FOCUS_SETTINGS);
        row(FeatureId.FOCUS_GUIDE);
        row(FeatureId.PICTURE_INPUTS);
        // the inputs, the network, Bluetooth
        row(FeatureId.SOURCE_LIST);
        row(FeatureId.SETTINGS_HDMI).when(c -> c.getPackageManager().resolveContentProvider(HdmiPorts.AUTHORITY, 0) != null);   // the image has the HDMI app
        row(FeatureId.BLUETOOTH_ADD).when(BtPage::available);
        toggle(FeatureId.BLUETOOTH_ABS_VOLUME, c -> BtAbsVolume.on(), (c, on) -> BtAbsVolume.set(on));
        row(FeatureId.NETWORK_WIFI).leaves((c, back) -> ScreenReturnActivity.open(c, ways(SettingsPage.NETWORK), back)).read = ModuleScreens::connection;
        row(FeatureId.NETWORK_HOTSPOT).write = ModuleScreens::switchHotspot;
        row(FeatureId.NETWORK_HOTSPOT_NAME).opens(c -> TextEditActivity.open(c, TextFields.HOTSPOT_NAME));
        row(FeatureId.NETWORK_HOTSPOT_PASSWORD).opens(c -> TextEditActivity.open(c, TextFields.HOTSPOT_PASSWORD));
        row(FeatureId.NETWORK_HOTSPOT_RESET);
        // the sound
        choice(FeatureId.SOUND_VOLUME, ModuleScreens::volume, ModuleScreens::setVolume).when(c -> audio(c) != null);
        toggle(FeatureId.SOUND_KEY_TONE, KeyTone::on, sent(KeyTone::set));
        toggle(FeatureId.POWER_ON_MUSIC, c -> BootSound.on(), sent(BootSound::set));
        // General
        page(FeatureId.SETTINGS_LANGUAGE, SettingsPage.LANGUAGE);
        page(FeatureId.SETTINGS_DATE_TIME, SettingsPage.DATE_TIME);
        page(FeatureId.SETTINGS_STORAGE, SettingsPage.STORAGE);
        page(FeatureId.SETTINGS_UPDATE, SettingsPage.UPDATE);
        page(FeatureId.SETTINGS_ABOUT, SettingsPage.ABOUT);
        row(FeatureId.SETTINGS_ADVANCED);
        row(FeatureId.SETTINGS_POWER_ON_OFF);
        choice(FeatureId.THEME, c -> LumenTheme.mode(c).id, (c, v) -> FeatureId.THEME.choices.has(v) && LumenTheme.setMode(c, ThemeMode.parse(v)));
        choice(FeatureId.SETTINGS_MENU_SIDE, c -> MenuLookPrefs.get(c, FeatureId.SETTINGS_MENU_SIDE), (c, v) -> MenuLookPrefs.set(c, FeatureId.SETTINGS_MENU_SIDE, v));
        choice(FeatureId.SETTINGS_MENU_DENSITY, c -> MenuLookPrefs.get(c, FeatureId.SETTINGS_MENU_DENSITY), (c, v) -> MenuLookPrefs.set(c, FeatureId.SETTINGS_MENU_DENSITY, v));
        choice(FeatureId.SETTINGS_MENU_ARROWS, c -> MenuLookPrefs.get(c, FeatureId.SETTINGS_MENU_ARROWS), (c, v) -> MenuLookPrefs.set(c, FeatureId.SETTINGS_MENU_ARROWS, v));
        choice(FeatureId.SETTINGS_ANIM_SPEED, AnimationSpeed::get, AnimationSpeed::set);
        choice(FeatureId.SETTINGS_COLOUR_VISION, ColourVision::get, ColourVision::set);
        choice(FeatureId.SETTINGS_POWER_KEY, PowerKeyPrefs::get, PowerKeyPrefs::set);
        choice(FeatureId.SETTINGS_GEAR_KEY, GearKeyPrefs::get, GearKeyPrefs::set);
        row(FeatureId.SETTINGS_SLEEP_TIMER).when(c -> SleepTimerPage.timer() != null).opens(c -> sleepTimer());
        row(FeatureId.SETTINGS_SCREENSAVER_NOW).opens(ScreensaverStart::now);
        choice(FeatureId.SETTINGS_SCREENSAVER_DELAY, ScreensaverDelay::get, ScreensaverDelay::set);
        choice(FeatureId.SETTINGS_SCREENSAVER_SHOW, ScreensaverDreams::get, ScreensaverDreams::set).when(c -> !ScreensaverDreams.options(c).isEmpty());
        row(FeatureId.SETTINGS_PARENTAL).when(ParentalClient::present);
        row(FeatureId.SETTINGS_CASTING).when(c -> casting().resolveActivity(c.getPackageManager()) != null)
                .leaves((c, back) -> ScreenReturnActivity.open(c, List.of(casting()), back));
        // the remote and the voice
        row(FeatureId.SETTINGS_REMOTE).opens(ModuleScreens::pairRemote);
        row(FeatureId.SETTINGS_REMOTE_KEYS).leaves((c, back) -> ScreenReturnActivity.open(c,
                List.of(new Intent(c, KeyBindActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)), back));
        toggle(FeatureId.SETTINGS_REMOTE_REMINDER, RemoteReminder::on, RemoteReminder::set);
        voice(FeatureId.VOICE_LANGUAGE);
        voice(FeatureId.VOICE_SPEAK);
        voice(FeatureId.VOICE_KEY).opens(VoiceRows::openKey);
        // help
        row(FeatureId.SETTINGS_REPORT).when(ReportScreen::available).opens(ReportScreen::open);
        row(FeatureId.SETTINGS_LICENCES);
        row(FeatureId.SETTINGS_SUPPORT).opens(SupportActivity::open);
        // the common choice, and in an older image the updater's own switch with it
        Own stats = toggle(FeatureId.SETTINGS_STATS, StatisticsConsent::on, OlderImage::choose);
        stats.read = c -> word(StatisticsConsent.on(c) || OlderImage.updaterOn());
        // the Store and the updater of an older image would not obey it
        toggle(FeatureId.SETTINGS_NO_CONTACT, NoContact::on, (c, on) -> !OlderImage.here() && NoContact.set(c, on)).when(c -> !OlderImage.here());
        // For developers
        row(FeatureId.SIGNAL_PANEL).when(SignalPanel::available).opens(SignalPanel::press);
        toggle(FeatureId.SIGNAL_PIN, SignalPanel::pinned, sent(SignalPanel::setPinned)).when(SignalPanel::available);
        choice(FeatureId.SIGNAL_REFRESH, SignalPanel::refresh, sent(SignalPanel::setRefresh)).when(SignalPanel::receiverInfo);
        row(FeatureId.SENSORS_PANEL).when(SensorPanel::available).opens(SensorPanel::press);
        row(FeatureId.MIRROR_DIAG).when(MirrorDiagPage::available);
        toggle(FeatureId.DEV_NETWORK_ADB, c -> NetworkAdb.on(), (c, on) -> NetworkAdb.set(on));
        page(FeatureId.DEV_ANDROID, SettingsPage.DEVELOPER);
    }

    private static Own row(FeatureId f) {
        Own row = new Own();
        ROWS.put(f, row);
        return row;
    }

    /** A switch. The write counts when the same is read after it. */
    private static Own toggle(FeatureId f, Predicate<Context> on, BiPredicate<Context, Boolean> set) {
        Own row = row(f);
        row.read = c -> word(on.test(c));
        row.write = (c, value) -> {
            boolean wanted = ON.equals(value);
            return (wanted || OFF.equals(value)) && set.test(c, wanted) && on.test(c) == wanted;
        };
        return row;
    }

    /** An option or a number, written in the same way. */
    private static Own choice(FeatureId f, Function<Context, String> read, BiPredicate<Context, String> set) {
        Own row = row(f);
        row.read = read;
        row.write = (c, value) -> set.test(c, value) && value.equals(read.apply(c));
        return row;
    }

    /** What the voice assistant keeps. */
    private static Own voice(FeatureId f) {
        return choice(f, c -> VoiceRows.get(c, f), (c, value) -> VoiceRows.set(c, f, value)).when(VoiceRows::available);
    }

    /** A settings screen of Android, only where this projector has it. */
    private static void page(FeatureId f, SettingsPage page) {
        row(f).when(c -> SystemPages.has(c, page)).leaves((c, back) -> ScreenReturnActivity.open(c, ways(page), back));
    }

    /** For a setter that does not say whether it took the value. */
    private static <T> BiPredicate<Context, T> sent(BiConsumer<Context, T> set) {
        return (c, value) -> {
            set.accept(c, value);
            return true;
        };
    }

    private static String word(boolean on) { return on ? ON : OFF; }

    private final Context app;
    private final MenuProfile profile;

    ModuleScreens(Context app, MenuProfile profile) {
        this.app = app;
        this.profile = profile;
    }

    @Override public Set<FeatureId> features() { return Collections.unmodifiableSet(ROWS.keySet()); }

    /**
     * The rows of the hotspot only where Android tethers the vendor's hotspot interface that the profile names, so an image or a chip
     * without it shows the Wi-Fi page at once.
     */
    @Override public boolean available(FeatureId f) {
        if (MenuSpec.HOTSPOT_ROWS.contains(f)) return Hotspot.supported(app, profile.text(FeatureId.NETWORK_HOTSPOT, "iface"));
        Own row = ROWS.get(f);
        return row != null && row.there.test(app);
    }

    /** The value of a row: "on" or "off", an option or a number; null for one that has none. */
    String value(FeatureId f) { return ROWS.get(f).read.apply(app); }

    @Override public void set(FeatureId f, String value, Consumer<Result> cb) {
        Own row = ROWS.get(f);
        cb.accept(row != null && row.write.test(app, value) ? Result.reads(value(f)) : Result.failed(null));
    }

    /** The hotspot's restore default: the first name and password again (stock network_ap_reset). */
    @Override public void run(FeatureId f, Consumer<Result> cb) {
        boolean ok = f == FeatureId.NETWORK_HOTSPOT_RESET
                && Hotspot.reset(app, profile.text(FeatureId.NETWORK_HOTSPOT, "name"), hotspotNotes(app));
        cb.accept(ok ? Result.done(null, Note.toast("lumen_m_hotspot_saved")) : Result.failed(null));
    }

    @Override public boolean open(FeatureId f, Runnable back) {
        Own row = ROWS.get(f);
        return row != null && row.open.test(app, back);
    }

    // ================================================================== what the lines above need more words for

    /** Every way to the Android settings screen {@code page}, best first (lumen-system's chain of ways). */
    private static List<Intent> ways(SettingsPage page) {
        List<Intent> out = new ArrayList<>();
        for (SystemIntent w : SystemIntent.chain(page)) {
            Intent i = new Intent(w.action);
            if (w.pkg != null) i.setPackage(w.pkg);
            if (w.extra != null) i.putExtra(w.extra, w.value);
            out.add(i);
        }
        return out;
    }

    private static Intent casting() { return new Intent(CASTING_ACTION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); }

    /** From outside the menu: its row opens the page there. */
    private static boolean sleepTimer() {
        if (SleepTimerPage.timer() == null) return false;
        SleepTimerPage.timer().show();
        return true;
    }

    /** A fast scan of 120 s with the module's own prompt. */
    private static boolean pairRemote(Context c) {
        RemotePairing.startPairing(c);
        return true;
    }

    private static AudioManager audio(Context c) { return (AudioManager) c.getSystemService(Context.AUDIO_SERVICE); }

    /** The top step of the volume: the one of the music stream, which the keys of the remote move. */
    static int volumeSteps(Context c) {
        AudioManager a = audio(c);
        return a == null ? 100 : Math.max(1, a.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
    }

    private static String volume(Context c) {
        AudioManager a = audio(c);
        return a == null ? null : Integer.toString(a.getStreamVolume(AudioManager.STREAM_MUSIC));
    }

    private static boolean setVolume(Context c, String value) {
        AudioManager a = audio(c);
        if (a == null) return false;
        try {
            a.setStreamVolume(AudioManager.STREAM_MUSIC, Integer.parseInt(value.trim()), 0);
            return true;
        } catch (RuntimeException e) {                         // no number, or Android does not let anybody touch the volume now
            return false;
        }
    }

    /** Android has the order (stock startTethering / stopTethering), a note says how it ended. */
    private static boolean switchHotspot(Context c, String value) {
        if (ON.equals(value)) Hotspot.start(c, hotspotNotes(c));
        else Hotspot.stop(c, hotspotNotes(c));
        return true;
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

    // ================================================================== reading

    /** The Show list: the dreams installed on this unit, each under its own name as TvSettings lists it. */
    private static void showOptions(Context c, MenuState.Builder b) {
        List<String> opts = ScreensaverDreams.options(c);
        b.options(FeatureId.SETTINGS_SCREENSAVER_SHOW, opts);
        for (String t : opts) {
            CharSequence l = ScreensaverDreams.label(c, ScreensaverShow.dream(t, c.getPackageName()));
            if (l != null) b.label(FeatureId.SETTINGS_SCREENSAVER_SHOW, t, l.toString());
        }
    }

    /** The network the projector is on: Ethernet first with its address, else the Wi-Fi network (stock shows a wired page under the Wi-Fi rows). */
    private static String connection(Context c) {
        String now = Hotspot.connection(c, c.getString(R.string.lumen_m_net_ethernet), c.getString(R.string.lumen_m_hotspot_wifi));
        return now != null ? now : c.getString(R.string.lumen_m_net_none);
    }

    /**
     * The hotspot's values in the Network popup: the switch, the name and password (stock shows both), greyed
     * name and password and no restore default while the hotspot is off (stock NetworkApViewModel). The first read
     * keeps the reset target, with the model's name in place of Android's made-up one.
     */
    private static void hotspot(Context c, MenuProfile p, MenuState.Builder b) {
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
        for (FeatureId f : ROWS.keySet()) part(f.id, () -> b.put(f, value(f)));
        if (profile.has(FeatureId.INPUT)) part("input", () -> input(app, b));
        if (profile.has(FeatureId.FOCUS_GUIDE)) part("focus guide", () -> b.hideIf(FeatureId.FOCUS_GUIDE, FocusGuide.hint(app, profile.hint(FeatureId.FOCUS_GUIDE)) == null));
        FeatureId delay = FeatureId.SETTINGS_SCREENSAVER_DELAY;       // a stored time outside the model's list stays readable
        part("screensaver delay", () -> b.options(delay, ScreensaverDelay.options(profile.options(delay), value(delay))));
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
