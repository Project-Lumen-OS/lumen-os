// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.lumen.menu.FeatureId;
import org.lumen.menu.HdrFormat;
import org.lumen.menu.FeatureKind;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.projector.home.LauncherSwitcher;
import org.lumen.projector.Device;
import org.lumen.projector.Hal;
import org.lumen.projector.KeyReceiver;
import org.lumen.projector.R;
import org.lumen.projector.Ui;
import org.lumen.projector.audio.AudioOutputChoice;
import org.lumen.projector.game.GameMode;
import org.lumen.projector.hal.Play6Gmpf2;
import org.lumen.projector.hal.Play6Gmpf;
import org.lumen.projector.hal.Play6Values;
import org.lumen.projector.hal.PqItem;
import org.lumen.projector.power.PowerMenu;
import org.lumen.projector.ui.ScreenReturnActivity;

import java.util.Set;
import java.util.function.Consumer;

/**
 * XGIMI Play 6 (dragon_healthy): the device adapter of the shared projector menu (apps/core/lumen-menu
 * sections 4 and 10; profile devices/dragon_healthy/menu.json; facts the design notes). It
 * replaces the old Play 6 quick panel (Play6PanelController) and keeps its calls and rules: every read and write
 * goes through the Play 6 HIDL facade (Hal.query on p6-hal: IGmpf / IGmpf2 through Play6Gmpf / Play6Gmpf2, the start
 * gate, the IGmpf2 identity guard all or nothing), no HAL code the old panel did not send.
 *  - values: Play6Snapshot (one read of every part the menu shows), mapped by Play6MenuGates.state: a row the
 *    current picture mode or input does not have is hidden (rule: never a value of another mode);
 *  - before a press: Play6MenuGates.blocked (the game page off HDMI, the picture mode in Game) and .confirm (the
 *    stock questions: Performance heat warning, picture flip, HDMI mode, keystone restore, picture reset, home
 *    screen, power saving the first time); the module asks them inside the menu;
 *  - writes: refused without a call where the stock tree has no such row now (Play6MenuGates.refusal), every mode
 *    or input bound setter reads the mode or IGmpf 696 again on p6-hal right before the call, then everything is
 *    read back.
 * Values cross as the profile's tokens (Play6MenuGates tables); the menu never sees a code.
 */
public final class Play6Features implements ProjectorFeatures, ProjectorFeatures.LensSteps {
    static final String TAG = "LumenMenu";
    /** Every part the menu shows (KEYSTONE adds only the zoom / rotation probes: their screens check themselves). */
    private static final int PARTS = Play6Snapshot.ROOT | Play6Snapshot.FOCUS | Play6Snapshot.LAMP
            | Play6Snapshot.PICTURE | Play6Snapshot.SOUND | Play6Snapshot.PROJECTION | Play6Snapshot.GAME
            | Play6Snapshot.EYE;
    /** boolean: the user confirmed turning power saving on (off) once; stock asks the first time only. */
    private static final String KEY_ECO_ON_CONFIRMED = "eco_on_confirmed", KEY_ECO_OFF_CONFIRMED = "eco_off_confirmed";

    final Context app;
    final SharedPreferences prefs;
    private final boolean eyeReady;
    /** Last read (main thread). */
    private volatile Play6MenuGates.Read last;
    private final Play6GeneralRows general;
    private final Play6PictureRows picture;
    private final Play6HdmiRows hdmi;
    private final Play6SoundRows sound;
    private final Play6ProjectionRows projection;
    /** The sections a write or an action goes to; each answers {@link Play6Rows#OTHER} / false for another's feature. */
    private final Play6Rows[] sections;
    /** The rows of the old Projector settings page (power-on, voice, statistics, diagnostics). */
    private final SettingsRows rows;

    public Play6Features(Context ctx, boolean eyeReady) {
        app = ctx.getApplicationContext();
        prefs = app.getSharedPreferences(QuickPanel.PREFS, Context.MODE_PRIVATE);
        this.eyeReady = eyeReady;
        general = new Play6GeneralRows(this);
        picture = new Play6PictureRows(this);
        hdmi = new Play6HdmiRows(this);
        sound = new Play6SoundRows(this);
        projection = new Play6ProjectionRows(this);
        sections = new Play6Rows[]{general, new Play6KeystoneRows(this), new Play6FocusRows(this), picture, hdmi, sound,
                new Play6GameRows(this), projection};
        rows = new SettingsRows(app, new org.lumen.projector.Play6SettingsDevice(app));
    }

    Play6MenuGates.Read last() { return last; }

    // ================================================================== presence and the v3 hooks

    @Override
    public Set<FeatureId> implemented() { return Play6MenuGates.implemented(); }

    @Override
    public boolean ready() { return Hal.isReady(); }

    @Override
    public boolean available(FeatureId feature) {
        if (SettingsRows.mine(feature)) return rows.available(feature);
        boolean launcher = false;
        if (FeatureId.SETTINGS_LAUNCHER == feature) {
            try {
                launcher = LauncherSwitcher.choiceAvailable(app);
            } catch (Throwable t) {
                Log.w(TAG, "launcher: " + t);
            }
        }
        return Play6MenuGates.available(feature, eyeReady, launcher, Device.hasBattery());
    }

    @Override
    public boolean setupDone() { return KeyReceiver.isSetupComplete(app); }

    @Override
    public Note blocked(FeatureId feature, String value, MenuState now) { return Play6MenuGates.blocked(feature, value, last); }

    @Override
    public Note blockedPage(String section, MenuState now) {
        return Play6MenuGates.gameSection(section) ? Play6MenuGates.gamePage(last) : ProjectorFeatures.super.blockedPage(section, now);
    }

    @Override
    public Confirm confirm(FeatureId feature, String value, MenuState now) {
        return Play6MenuGates.confirm(feature, value, last, prefs.getBoolean(KEY_ECO_ON_CONFIRMED, false),
                prefs.getBoolean(KEY_ECO_OFF_CONFIRMED, false));
    }

    @Override
    public void setConfirmed(FeatureId feature, String value, Consumer<Result> cb) {
        // power saving: stock asks the first time each way only
        if (FeatureId.LAMP_ECO == feature) {
            prefs.edit().putBoolean("on".equals(value) ? KEY_ECO_ON_CONFIRMED : KEY_ECO_OFF_CONFIRMED, true).apply();
        }
        set(feature, value, true, cb);
    }

    // ================================================================== read

    @Override
    public void read(Consumer<MenuState> cb) {
        Hal.query((g, g2) -> Play6Snapshot.read(g, g2, PARTS), sn -> {
            Play6MenuGates.Read r = sn == null || !Hal.isReady() ? null : convert(sn);
            last = r;
            rows.read(state(), cb);
        });
    }

    /** The signal format alone (620), while the menu is open: the picture page names it live. */
    @Override
    public void readFormat(Consumer<HdrFormat> cb) {
        Hal.query((g, g2) -> g.getHdrType(), hdr -> cb.accept(HdrFormat.ofHdrType(hdr)));
    }

    /** The input on screen (TV 4 getCurrentInputSource), InputCopy's key: null when it could not be read. */
    @Override public void readInput(Consumer<Integer> cb) {
        Hal.query((g, g2) -> g.getCurrentInputSource(), in -> cb.accept(in));
    }

    /** Main thread: the plain values of a snapshot, plus the Android-side ones (outputs, home screen). */
    private Play6MenuGates.Read convert(Play6Snapshot sn) {
        Play6MenuGates.Read r = new Play6MenuGates.Read();
        r.source = sn.source;
        r.hdr = sn.hdr;
        r.pictureMode = sn.pictureMode;
        r.lamp = sn.lamp;
        r.eco = sn.eco;
        r.temperature = sn.temperature;                 // FeatureId.SETTINGS_TEMPERATURE, Play6MenuGates.state
        r.soundEffect = sn.soundEffect;
        r.putMode = sn.putMode;
        r.autoReverse = sn.autoReverse;
        r.eye = sn.eye;
        r.powerOnAk = sn.powerOnAk;
        r.moveAk = sn.moveAk;
        r.smartAf = sn.smartAf;
        r.memc = sn.memc;
        r.colorTemp = sn.colorTemp;
        r.dynContrast = sn.dynContrast;
        System.arraycopy(sn.pq, 0, r.pq, 0, r.pq.length);
        r.aspect = sn.aspect;
        r.hdmiInfo = sn.hdmiInfo;
        r.hdmiRange = sn.hdmiRange;
        r.edid = sn.edid;
        r.earc = sn.earc;
        r.gmpf2 = sn.gmpf2 && Hal.hasGmpf2();
        r.gameMode = sn.gameProp == null ? -1 : GameMode.modeOf(sn.gameProp);
        r.eqOk = sn.eqOk;
        try {
            r.outputKind = AudioOutputChoice.kind(app).name();
            java.util.List<String> kinds = new java.util.ArrayList<>();
            for (AudioOutputChoice.Option o : AudioOutputChoice.options(app)) {
                kinds.add(o.kind.name());
                if (o.label != null && o.label.length() > 0) r.outputLabels.put(o.kind.name(), o.label.toString());
            }
            r.outputKinds = kinds;
        } catch (Throwable t) {
            Log.w(TAG, "output: " + t);
        }
        try {
            if (LauncherSwitcher.choiceAvailable(app)) {
                r.launcher = LauncherSwitcher.MODE_CLASSIC.equals(LauncherSwitcher.currentMode(app)) ? "classic" : "lumen";
            }
        } catch (Throwable t) {
            Log.w(TAG, "launcher: " + t);
        }
        return r;
    }

    MenuState state() { return rows.with(deviceState()); }

    private MenuState deviceState() { return Play6MenuGates.state(last, this::text); }

    /** A string of the app by resource name (the name itself when it does not exist: never a crash). */
    private String text(String name) {
        int id = app.getResources().getIdentifier(name, "string", app.getPackageName());
        return id == 0 ? name : app.getString(id);
    }

    // ================================================================== set

    @Override
    public void set(FeatureId feature, String value, Consumer<Result> cb) { set(feature, value, false, cb); }

    private void set(FeatureId feature, String value, boolean confirmed, Consumer<Result> cb) {
        if (!ProjectorFeatures.offers(implemented(), feature)) { refuse(cb, null); return; }   // a slider by its row
        if (rows.set(feature, value, this, cb)) return;
        if (!Hal.isReady()) { Ui.main().post(() -> cb.accept(Result.notReady())); return; }
        Play6MenuGates.Read r = last;
        if (r == null) { refuse(cb, "toast_not_ready"); return; }
        String no = Play6MenuGates.refusal(feature, r);
        if (no != null) { refuse(cb, no.isEmpty() ? null : no); return; }
        boolean on = "on".equals(value);
        switch (feature) {
            case SOUND_OUTPUT: sound.setOutput(value, cb); return;
            case SETTINGS_LAUNCHER: general.setLauncher(value, cb); return;
            case LAMP_ECO: general.setEco(on, cb); return;
            case PICTURE_MODE: picture.setPictureMode(value, r, cb); return;
            case PROJECTION_MODE:
            case PROJECTION_REAR: projection.set(feature, value, confirmed, cb); return;
            case HDMI_EDID: hdmi.setEdid(value, r, cb); return;
            default: break;
        }
        write(feature + "=" + value, cb, (g, g2) -> writeHal(feature, value, on, g, g2));
    }

    /** A write on p6-hal: null = done, else the refusal note (string resource name, "" = no note). */
    interface Write {
        String run(Play6Gmpf g, Play6Gmpf2 g2) throws Exception;
    }

    /** A write on p6-hal that may also answer with a question; null = done. */
    interface Change {
        Result run(Play6Gmpf g, Play6Gmpf2 g2) throws Exception;
    }

    void write(String what, Consumer<Result> cb, Write w) {
        change(what, cb, (g, g2) -> {
            String no = w.run(g, g2);
            return no == null ? null : Result.refused(no.isEmpty() ? null : no, null);
        });
    }

    /** Runs {@code w} on p6-hal, then reads everything back; the result on the main thread. */
    void change(String what, Consumer<Result> cb, Change w) {
        Hal.query((g, g2) -> {
            Result r;
            try {
                r = w.run(g, g2);
                Log.i(TAG, what + (r == null ? "" : ": " + r));
            } catch (Throwable t) {
                Log.w(TAG, what + ": " + t);
                r = Result.failed(null);
            }
            return new Object[]{r, Play6Snapshot.read(g, g2, PARTS)};
        }, out -> {
            if (out == null) { cb.accept(Result.notReady()); return; }
            Result r = (Result) out[0];
            last = convert((Play6Snapshot) out[1]);
            MenuState after = state();
            cb.accept(r == null ? Result.done(after) : r.with(after));
        });
    }

    void refuse(Consumer<Result> cb, String reason) {
        Ui.main().post(() -> cb.accept(Result.refused(reason, state())));
    }

    /** p6-hal: one feature write, by the section whose feature it is. */
    private String writeHal(FeatureId feature, String value, boolean on, Play6Gmpf g, Play6Gmpf2 g2) throws Exception {
        if (feature.kind == FeatureKind.TOGGLE
                && !on && !"off".equals(value)) throw new IllegalArgumentException(feature + " " + value);
        if (feature.parent == FeatureId.PICTURE_PQ) return picture.setPq(feature.item, value, g);
        for (Play6Rows s : sections) {
            String r = s.writeHal(feature, value, on, g, g2);
            if (r != Play6Rows.OTHER) return r;
        }
        throw new IllegalArgumentException("no writer for " + feature);
    }

    // ================================================================== run

    @Override
    public void run(FeatureId action, Consumer<Result> cb) {
        if (!implemented().contains(action)) { refuse(cb, null); return; }
        for (Play6Rows s : sections) if (s.run(action, cb)) return;
        refuse(cb, null);
    }

    // ================================================================== open

    @Override
    public boolean open(FeatureId screen, Runnable back) {
        if (!implemented().contains(screen)) return false;
        // BACK from a device screen: the module's way back to the row that opened it; Play6Menu keeps the menu while
        // such a screen is up (it is dropped when no menu window is left otherwise)
        switch (screen) {
            case KEYSTONE_MANUAL:
                Play6KeystonePanel.open(app, Play6Menu.holdFor(app, back));             // checks everything on p6-hal itself
                return true;
            case KEYSTONE_ROTATION:
                RotatePanel.open(app, Play6Menu.holdFor(app, back));
                return true;
            case ZOOM_DIGITAL:
                Play6ZoomShiftPanel.open(app, Play6Menu.holdFor(app, back));
                return true;
            case FOCUS_MANUAL:
                Hal.openManualFocus(app);
                return true;
            case SETTINGS_SYSTEM:
                if (!setupDone("system settings")) return false;
                Ui.wakeFromDream(app);
                if (ScreenReturnActivity.androidSettings(app, Play6Menu.holdFor(app, back))) return true;
                Ui.toast(app, R.string.toast_failed);
                return false;
            case SETTINGS_RECENTS:
                if (!setupDone("recent apps")) return false;
                org.lumen.projector.recents.RecentsActivity.open(app);
                return true;
            case SETTINGS_SLEEP_TIMER:
                PowerMenu.show(app, true);                                          // as Home's Sleep timer tile
                return true;
            case BLUETOOTH:
            case NETWORK:
            case INPUT:
                // the menu's own tiles: it opens their Android pages and its input picker itself, never this adapter
                Log.i(TAG, "open " + screen + ": a tile the menu opens itself, not a screen");
                return false;
            case PICTURE_PRO:
            case SOUND_EQ:
            case SETTINGS_AMBIENT_SPEAKER:
                // pages inside the menu, not screens: Play6MenuPages gives them through MenuController.Pages
                Log.i(TAG, "open " + screen + ": a page of the menu, not a screen");
                return false;
            case MIRRORING:
                // the menu's own popup over the receiver (lumen-menu QpdMirror, org.lumen.miracast), shown only where the
                // receiver's control provider resolves, i.e. this unit has Wi-Fi Direct (LumenMiracast ControlGate)
                Log.i(TAG, "open " + screen + ": the menu's screen mirroring popup, not a screen");
                return false;
            default:
                if (SettingsRows.mine(screen)) return rows.open(screen);
                Log.i(TAG, "open " + screen + ": not a screen of the Play 6 adapter");
                return false;
        }
    }

    // ================================================================== helpers

    private boolean setupDone(String what) {
        if (KeyReceiver.isSetupComplete(app)) return true;
        Log.i(TAG, "setup not complete: " + what + " ignored");
        Ui.toast(app, R.string.toast_setup_running);
        return false;
    }

    // ------------------------------------------------------------------ lens steps (ProjectorFeatures.LensSteps)

    /** The focus steps of the remote's focus keys, shared by the gmpf families and the Play 6 (MotorSteps). */
    @Override public java.util.Set<String> lensMotors() { return org.lumen.projector.MotorSteps.MOTORS; }

    @Override public String lensBusy() { return org.lumen.projector.MotorSteps.busy(); }

    @Override public Result lensStep(String motor, String dir, int steps) {
        return org.lumen.projector.MotorSteps.step(app, motor, dir, steps);
    }
}
