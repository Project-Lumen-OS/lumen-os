// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.lumen.menu.FeatureId;
import org.lumen.menu.HdrFormat;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.menu.Signal;
import org.lumen.projector.Hal;
import org.lumen.projector.KeyReceiver;
import org.lumen.projector.Ui;
import org.lumen.projector.ak.AkOverlay;
import org.lumen.projector.audio.AiSoundEngine;
import org.lumen.projector.audio.AudioOutputChoice;
import org.lumen.projector.audio.AudioPathReporter;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.hal.SoundEffect;
import org.lumen.projector.picture.ContrastHold;
import org.lumen.projector.power.PowerMenu;
import org.lumen.projector.source.TifHdmiState;
import org.lumen.projector.ui.ScreenReturnActivity;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import static org.lumen.menu.utils.MenuValues.uniqueToken;

/**
 * The Z9X adapter of the shared menu: every feature of
 * devices/horse_popular/menu.json with the same lumen-hal calls, side effects and stock notes as the Z9X 1.0.10 quick
 * panel (QuickPanelController of release/z9x-1.0.10, cited QPC:line). What the rows show, the refusals before a
 * press and the stock questions are the plain-Java {@link HidlMenuRules}; this class reads the projector into
 * {@link HidlMenuRules.In} and writes. Device pages (input list, expert picture, HDMI-CEC, fit, equalizer) are
 * {@link Z9xMenuPages}.
 */
public final class HidlFeatures implements ProjectorFeatures, ProjectorFeatures.LensSteps {
    static final String TAG = "LumenFeatures";
    static final String KEY_GAME_MODE = QuickPanel.KEY_GAME_MODE;
    static final String KEY_ULTRA_120 = QuickPanelController.KEY_ULTRA_120;

    /**
     * Every feature of devices/horse_popular/menu.json; the 1.0.10 quick panel had each of them but the sleep timer
     * row, which Lumen Home's Projector tab had (gone 2026-11-13).
     */
    static final Set<FeatureId> FEATURES = Collections.unmodifiableSet(new HashSet<>(java.util.Arrays.asList(
            FeatureId.EYE, FeatureId.KEYSTONE_AK_NOW, FeatureId.KEYSTONE_FIT_NOW, FeatureId.KEYSTONE_MANUAL,
            FeatureId.ZOOM, FeatureId.KEYSTONE_ROTATION, FeatureId.KEYSTONE_REALTIME, FeatureId.KEYSTONE_ON_MOVE,
            FeatureId.KEYSTONE_ON_POWER, FeatureId.KEYSTONE_CURTAIN, FeatureId.KEYSTONE_OBSTACLE, FeatureId.KEYSTONE_RESTORE,
            FeatureId.FOCUS_AF_NOW, FeatureId.FOCUS_MANUAL, FeatureId.FOCUS_SMART, FeatureId.LAMP, FeatureId.BOOST, FeatureId.PICTURE_MODE,
            FeatureId.PICTURE_PQ, FeatureId.PICTURE_COLOR_TEMP, FeatureId.PICTURE_MEMC, FeatureId.PICTURE_AI_CONTRAST,
            FeatureId.PICTURE_SUPER_RES, FeatureId.PICTURE_ULTRA120, FeatureId.PICTURE_PRO, FeatureId.PICTURE_RESET,
            FeatureId.PICTURE_RESET_ALL, FeatureId.PICTURE_3D, FeatureId.PICTURE_DBLE_OFF_3D,
            FeatureId.PICTURE_NATIVE_FPS_OFF_3D, FeatureId.HDMI_RANGE, FeatureId.HDMI_EDID, FeatureId.PICTURE_ASPECT,
            FeatureId.SOUND_ENHANCEMENT, FeatureId.SOUND_MODE, FeatureId.SOUND_EQ, FeatureId.SOUND_LEVELING,
            FeatureId.SOUND_EARC, FeatureId.SOUND_OUTPUT, FeatureId.SOUND_FORMAT, FeatureId.INPUT,
            FeatureId.BLUETOOTH, FeatureId.NETWORK, FeatureId.MIRRORING,
            FeatureId.GAME_MODE, FeatureId.GAME_SPEED, FeatureId.GAME_ALLM, FeatureId.PROJECTION_MODE,
            FeatureId.PROJECTION_REAR, FeatureId.SETTINGS_SYSTEM, FeatureId.SETTINGS_CEC,
            FeatureId.SETTINGS_RECENTS, FeatureId.SETTINGS_LAUNCHER, FeatureId.LAMP_OFF,
            FeatureId.SETTINGS_SLEEP_TIMER, FeatureId.POWER_ON_AC,
            FeatureId.VOICE_LANGUAGE, FeatureId.VOICE_SPEAK, FeatureId.VOICE_KEY,
            FeatureId.SETTINGS_UI_RESOLUTION, FeatureId.SETTINGS_DIAGNOSTICS,
            FeatureId.SETTINGS_TEMPERATURE)));

    final Context app;
    final SharedPreferences prefs;
    private final Set<FeatureId> implemented;
    private volatile HidlMenuRules.In last;
    /** The equalizer page (Z9xMenuPages) follows every read. */
    private Consumer<HidlMenuRules.In> eqListener;
    /** The output list the last read offered (tokens match HidlMenuRules.In.outTokens). */
    private volatile List<AudioOutputChoice.Option> outOptions;
    private final Z9xGameRows game;
    /** The sections a write or an action goes to; each answers false for a feature that is not its own. */
    private final Z9xRows[] sections;
    /** The rows of the old Projector settings page (power-on, voice, resolution, statistics, diagnostics). */
    private final SettingsRows rows;

    public HidlFeatures(Context c) {
        app = c.getApplicationContext();
        prefs = app.getSharedPreferences(QuickPanel.PREFS, Context.MODE_PRIVATE);
        implemented = FEATURES;
        game = new Z9xGameRows(this);
        sections = new Z9xRows[]{new Z9xGeneralRows(this), new Z9xKeystoneRows(this), new Z9xFocusRows(this),
                new Z9xPictureRows(this), new Z9xHdmiRows(this), new Z9xSoundRows(this), game, new Z9xProjectionRows(this)};
        rows = new SettingsRows(app, new org.lumen.projector.SettingsDevice(app));
    }

    void setEqListener(Consumer<HidlMenuRules.In> l) { eqListener = l; }

    HidlMenuRules.In last() { return last; }

    List<AudioOutputChoice.Option> outOptions() { return outOptions; }

    @Override public Set<FeatureId> implemented() { return implemented; }

    @Override public boolean ready() { return Hal.isReady(); }

    @Override public boolean available(FeatureId f) {
        if (SettingsRows.mine(f)) return rows.available(f);
        switch (f) {
            case BOOST: return org.lumen.projector.Family.boostStep();
            case SETTINGS_LAUNCHER: return org.lumen.projector.home.LauncherSwitcher.choiceAvailable(app);
            default: return true;
        }
    }

    @Override public boolean setupDone() { return KeyReceiver.isSetupComplete(app); }

    @Override public String footer(String section) {
        return MenuSpec.GENERAL.equals(section) ? HidlMenuRules.FOOTER_GENERAL : null;   // QPC:1484
    }

    // ================================================================== read

    @Override public void read(Consumer<MenuState> cb) {
        Hal.query(this::readNow, in -> rows.read(stateOf(in), cb));
    }

    /** The signal format alone (620): the picture page names it and the picture modes follow it while the menu is open. */
    @Override public void readFormat(Consumer<HdrFormat> cb) {
        Hal.query((g, g2) -> g.getHdrType(), hdr -> cb.accept(HdrFormat.ofHdrType(hdr)));
    }

    /** The input on screen (TV 4 getCurrentInputSource), InputCopy's key: null when it could not be read. */
    @Override public void readInput(Consumer<Integer> cb) {
        Hal.query((g, g2) -> g.getCurrentInputSource(), in -> cb.accept(in));
    }

    /** HAL thread: one Snapshot plus the tvinput session and the audio path (QPC:788 refresh). */
    private HidlMenuRules.In readNow(GmpfClient g, Gmpf2Client g2) {
        Snapshot sn = Snapshot.read(g, g2);
        if (sn == null) return null;
        sn.tifHdmi = TifHdmiState.read(app);
        sn.soundPathActive = AudioPathReporter.isActive(g);
        sn.soundPath = AudioPathReporter.confirmedPath();
        HidlMenuRules.In in = in(sn);
        // Turn off DBLE in 3D: its row where this projector has the dynamic black calls (no vendor call)
        in.dbleOff3d = g2 != null && g2.hasDynamicBlack() ? ContrastHold.on3d() : null;
        // Turn off Original frame rate in 3D: its row where this projector has the original frame rate calls
        in.fpsOff3d = g2 != null && g2.hasNativeFrameRate() ? ContrastHold.onFrame3d() : null;
        return in;
    }

    /** Main thread: the app stores on top of the read, the state the rows show. */
    private MenuState stateOf(HidlMenuRules.In in) {
        boolean ok = in != null;
        if (!ok) {                                                   // QPC apply(null): the app's stores are still known
            in = new HidlMenuRules.In();
            in.failed = true;
        }
        addStores(in);
        last = ok ? in : null;
        if (eqListener != null) {
            try { eqListener.accept(last); } catch (Throwable t) { Log.e(TAG, "equalizer", t); }
        }
        if (ok) AiSoundEngine.noteMode(in.soundEffect, "panel read-back");
        return rows.with(HidlMenuRules.state(in, this::text));
    }

    String text(String name, Object... args) {
        int id = app.getResources().getIdentifier(name, "string", app.getPackageName());
        if (id == 0) { Log.w(TAG, "no string " + name); return ""; }
        return args.length == 0 ? app.getString(id) : app.getString(id, args);
    }

    static HidlMenuRules.In in(Snapshot sn) {
        HidlMenuRules.In in = new HidlMenuRules.In();
        in.source = sn.source;
        in.hdr = sn.hdr;
        in.pictureMode = sn.pictureMode;
        in.lamp = sn.lamp;
        in.lumensMode = sn.lumensMode;
        in.memc = sn.memc;
        in.fmt3d = sn.fmt3d;
        in.gameOption = sn.gameOption;
        in.aspect = sn.aspect;
        in.soundEffect = sn.soundEffect;
        in.soundProcess = sn.soundProcess;
        in.putMode = sn.putMode;
        in.hdmiRange = sn.hdmiRange;
        in.edid = sn.edid;
        in.gameMode55 = sn.gameMode55;
        System.arraycopy(sn.pq, 0, in.pq, 0, Math.min(sn.pq.length, in.pq.length));
        in.is3dTo2d = sn.is3dTo2d;
        in.dtsOn = sn.dtsOn;
        in.eye = sn.eye;
        in.curtain = sn.curtain;
        in.obstacle = sn.obstacle;
        in.powerOnAk = sn.powerOnAk;
        in.powerOnAc = sn.powerOnAc;
        in.temperature = sn.temperature;
        in.moveAk = sn.moveAk;
        in.smartAf = sn.smartAf;
        in.autoReverse = sn.autoReverse;
        in.boost = sn.boost;
        in.aiContrast = sn.aiContrast;
        in.superRes = sn.superRes;
        in.ultra120 = sn.ultra120;
        in.nativeFps = sn.nativeFps;
        in.volumeBalance = sn.volumeBalance;
        in.earc = sn.earc;
        in.allm = sn.allm;
        in.gameActive55 = sn.gameActive55;
        in.tifHdmi = sn.tifHdmi;
        in.hdmiFpsCenti = sn.hdmiSignal != null && sn.hdmiSignal.plausible() ? sn.hdmiSignal.frameRateCenti : null;
        in.soundPathActive = sn.soundPathActive;
        in.soundPath = sn.soundPath;
        return in;
    }

    /** The colour temperatures of this line's stock map (the menu profile's options), read once. */
    private volatile List<String> ctOptions;

    private List<String> ctOptions() {
        List<String> o = ctOptions;
        if (o == null) {
            o = org.lumen.projector.panel.MenuController.profile(app).options(FeatureId.PICTURE_COLOR_TEMP);
            ctOptions = o;
        }
        return o;
    }

    /** The app's own stores the 1.0.10 panel read next to the HAL (prefs, pending changes, audio, home screen). */
    private void addStores(HidlMenuRules.In in) {
        in.ctOptions = ctOptions();
        in.storedGameMode = prefs.getInt(KEY_GAME_MODE, -1);
        boolean u120 = prefs.getBoolean(KEY_ULTRA_120, false);
        if (in.ultra120 != null && in.ultra120 != u120) prefs.edit().putBoolean(KEY_ULTRA_120, in.ultra120).apply();   // QPC:2126
        in.storedUltra120 = u120;
        game.addPending(in);
        try {
            List<AudioOutputChoice.Option> o = AudioOutputChoice.options(app);
            outOptions = o;
            Set<String> seen = new HashSet<>();
            for (int i = 0; i < o.size(); i++) {
                String tok = uniqueToken(outKind(o.get(i)), i, seen);
                in.outTokens.add(tok);
                in.outLabels.add(String.valueOf(o.get(i).label));
            }
            in.outSelected = AudioOutputChoice.selectedIndex(app, o);
            in.arcConnected = AudioOutputChoice.arcConnected(app);
            in.formatIndex = in.arcConnected ? AudioOutputChoice.formatIndex(app) : -1;
        } catch (Throwable t) {
            Log.w(TAG, "sound outputs: " + t);
        }
        in.launcherClassic = org.lumen.projector.home.LauncherSwitcher.MODE_CLASSIC.equals(
                org.lumen.projector.home.LauncherSwitcher.currentMode(app));
        SoundEffect sub = AiSoundEngine.shownSubMode();
        in.aiSubWire = sub == null ? 1 : sub.wire;
        in.eqPresetLabel = Z9xMenuPages.eqPresetLabel(app, in);
    }

    /** Output tokens: auto, speaker, then the kind of each connected device (arc, bt, wired, usb), unique. */
    private static String outKind(AudioOutputChoice.Option o) {
        return o.kind == null ? "out" : o.kind.name().toLowerCase(java.util.Locale.ROOT);   // auto speaker arc bt wired usb
    }

    // ================================================================== rules

    @Override public Note blocked(FeatureId f, String value, MenuState now) {
        if (FeatureId.EYE == f && !GmpfClient.nuiReaderReady()) {             // QPC:1935: no NUI fifo reader, no 152
            Log.w(TAG, "152 eye protection refused: " + GmpfClient.NUI_READY_PROP + " != ready");
            return Note.of("eye_unavailable");
        }
        if (FeatureId.KEYSTONE_RESTORE == f && (Hal.isKeystoneRunning() || AkOverlay.isActive())) {
            return Note.toast("toast_kst_busy");                                  // QPC:1970
        }
        return HidlMenuRules.blocked(f, value, last);
    }

    /** The closed look of the stock picture settings page rows (shared PictureSettingsRule, the last read). */
    @Override public Note locked(FeatureId f, MenuState now) { return HidlMenuRules.locked(f, last); }

    @Override public Note blockedPage(String section, MenuState now) {
        return MenuSpec.GAME.equals(section) ? HidlMenuRules.gamePage(last) : ProjectorFeatures.super.blockedPage(section, now);
    }

    @Override public Confirm confirm(FeatureId f, String value, MenuState now) { return HidlMenuRules.confirm(f, value, last); }

    // ================================================================== write

    /** One HAL task; the result carries the read-back of every value. */
    interface Write { Result run(GmpfClient g, Gmpf2Client g2) throws Exception; }

    /** QPC:751 change(): the write on the HAL thread, then one read; a throw is "Could not do that". */
    void write(String what, Write w, Consumer<Result> cb) {
        Hal.query((g, g2) -> {
            Result r;
            try {
                r = w.run(g, g2);
                Log.i(TAG, what + (r == null ? "" : " -> " + r));
            } catch (Throwable t) {
                Log.w(TAG, what + ": " + t);
                r = Result.failed(null);
            }
            return new Object[]{r, readNow(g, g2)};
        }, o -> {
            Object[] a = (Object[]) o;
            Result r = (Result) a[0];
            MenuState after = stateOf((HidlMenuRules.In) a[1]);
            cb.accept(r == null ? Result.done(after) : r.with(after));
        });
    }

    /**
     * A write the vendor needs a moment for (3D blacks the picture first): the read waits {@code readAfterMs} on the
     * main thread, never on the HAL thread; {@code onRead} sees it on the HAL thread (the 3D watch).
     */
    void writeThenRead(String what, Write w, long readAfterMs, Consumer<HidlMenuRules.In> onRead, Consumer<Result> cb) {
        Hal.query((g, g2) -> {
            Result r;
            try {
                r = w.run(g, g2);
                Log.i(TAG, what + (r == null ? "" : " -> " + r));
            } catch (Throwable t) {
                Log.w(TAG, what + ": " + t);
                r = Result.failed(null);
            }
            return new Result[]{r};
        }, a -> Ui.main().postDelayed(() -> Hal.query((g, g2) -> {
            HidlMenuRules.In in = readNow(g, g2);
            if (in != null) onRead.accept(in);
            return in;
        }, in -> {
            Result r = a == null ? Result.failed(null) : a[0];
            MenuState after = stateOf(in);
            cb.accept(r == null ? Result.done(after) : r.with(after));
        }), readAfterMs));
    }

    @Override public void set(FeatureId f, String v, Consumer<Result> cb) { set(f, v, false, cb); }

    @Override public void setConfirmed(FeatureId f, String v, Consumer<Result> cb) { set(f, v, true, cb); }

    private void set(FeatureId f, String v, boolean confirmed, Consumer<Result> cb) {
        if (rows.set(f, v, this, cb)) return;
        for (Z9xRows s : sections) if (s.set(f, v, confirmed, cb)) return;
        Log.w(TAG, "set " + f + "=" + v + ": not a Z9X feature or token");
        cb.accept(Result.failed(null));
    }

    // ================================================================== actions and screens

    @Override public void run(FeatureId a, Consumer<Result> cb) {
        for (Z9xRows s : sections) if (s.run(a, cb)) return;
        Log.w(TAG, "run " + a + ": not a Z9X action");
        cb.accept(Result.failed(null));
    }

    @Override public boolean open(FeatureId s, Runnable back) {
        try {
            switch (s) {
                case KEYSTONE_MANUAL: ManualKeystonePanel.open(app, back); return true;
                case ZOOM: OpticalZoomPanel.open(app, back); return true;
                case KEYSTONE_ROTATION: RotatePanel.open(app, back); return true;
                case FOCUS_MANUAL: Hal.openManualFocus(app); return true;
                case SETTINGS_RECENTS: org.lumen.projector.recents.RecentsActivity.open(app); return true;
                case SETTINGS_SLEEP_TIMER: PowerMenu.show(app, true); return true;   // as Home's Sleep timer tile
                case SETTINGS_SYSTEM:
                    Ui.wakeFromDream(app);
                    return ScreenReturnActivity.androidSettings(app, back);
                default:
                    return rows.open(s);
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "open " + s + ": " + e);
            Ui.toast(app, org.lumen.projector.R.string.lumen_m_toast_failed);
            return false;
        }
    }

    // ------------------------------------------------------------------ lens steps (ProjectorFeatures.LensSteps)

    /** The focus steps of the remote's focus keys, shared by the gmpf families and the Play 6 (MotorSteps). */
    @Override public java.util.Set<String> lensMotors() { return org.lumen.projector.MotorSteps.MOTORS; }

    @Override public String lensBusy() { return org.lumen.projector.MotorSteps.busy(); }

    @Override public Result lensStep(String motor, String dir, int steps) {
        return org.lumen.projector.MotorSteps.step(app, motor, dir, steps);
    }
}
