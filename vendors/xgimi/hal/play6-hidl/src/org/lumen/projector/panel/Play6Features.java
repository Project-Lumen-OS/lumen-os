// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.lumen.audio.SoundOutput;
import org.lumen.menu.FeatureId;
import org.lumen.menu.HdrFormat;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.menu.ValueSource;
import org.lumen.menu.sound.OutputRows;
import org.lumen.projector.Device;
import org.lumen.projector.Hal;
import org.lumen.projector.MotorSteps;
import org.lumen.projector.Play6SettingsDevice;
import org.lumen.projector.R;
import org.lumen.projector.Ui;
import org.lumen.projector.audio.StockMelody;
import org.lumen.projector.diag.DiagnosticsRow;
import org.lumen.projector.geometry.NetworkSteps;
import org.lumen.projector.hal.Play6Gmpf2;
import org.lumen.projector.hal.Play6Gmpf;
import org.lumen.projector.picture.ContrastHold;
import org.lumen.projector.ui.ScreenReturnActivity;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * XGIMI Play 6 (dragon_healthy): the device adapter of the shared projector menu (apps/core/lumen-menu
 * sections 4 and 10; profile devices/g0058/menu.json). Every read and write
 * goes through the Play 6 HIDL facade (Hal.query on p6-hal: IGmpf / IGmpf2 through Play6Gmpf / Play6Gmpf2, the start
 * gate, the IGmpf2 identity guard all or nothing).
 *  - values: Play6Reader (one read of everything the menu shows), mapped by Play6MenuGates.state: a row the
 *    current picture mode or input does not have is hidden (rule: never a value of another mode);
 *  - before a press: Play6MenuGates.blocked (the game page off HDMI, the picture mode in Game) and .confirm (the
 *    stock questions: Performance heat warning, picture flip, HDMI mode, keystone restore, picture reset, home
 *    screen, power saving the first time); the module asks them inside the menu;
 *  - writes: refused without a call where the stock tree has no such row now (Play6MenuGates.refusal), every mode
 *    or input bound setter reads the mode or IGmpf 696 again on p6-hal right before the call (Play6Rows), then
 *    everything is read back.
 * Values cross as the profile's tokens (Play6MenuGates); the menu never sees a code.
 */
public final class Play6Features implements ProjectorFeatures, ProjectorFeatures.LensSteps {
    static final String TAG = "LumenMenu";

    final Context app;
    final SharedPreferences prefs;
    private final boolean eyeReady;
    /** Last read (main thread). */
    private volatile Play6MenuGates.Read last;
    /** Main thread: the rows that the vendor has had a value for since the start of the app. */
    private final Set<String> answered = new HashSet<>();
    private final Play6Rows rows;
    /** Its stock asks nothing: its list has no function that ends under the ceiling. */
    private final PlacementRows placement = new PlacementRows(() -> false);
    /** The diagnostics, in test builds only. */
    private final List<ValueSource> diagnostics;

    public Play6Features(Context ctx, boolean eyeReady) {
        app = ctx.getApplicationContext();
        prefs = app.getSharedPreferences(QuickPanel.PREFS, Context.MODE_PRIVATE);
        this.eyeReady = eyeReady;
        rows = new Play6Rows(this);
        diagnostics = Device.isTestBuild() ? Collections.singletonList(new DiagnosticsRow(app, new Play6SettingsDevice(app))) : Collections.emptyList();
        StockMelody.follow(app);
    }

    Play6MenuGates.Read last() { return last; }

    /** Made while the eye protection could be offered (Play6MenuParts). */
    boolean eyeReady() { return eyeReady; }

    // ================================================================== presence and the v3 hooks

    @Override
    public Set<FeatureId> implemented() { return Play6MenuGates.implemented(); }

    @Override
    public List<ValueSource> sources() { return diagnostics; }

    @Override
    public boolean ready() { return Hal.isReady(); }

    @Override
    public boolean available(FeatureId feature) { return Play6MenuGates.available(feature, eyeReady, Device.hasBattery()); }

    @Override
    public Note blocked(FeatureId feature, String value, MenuState now) { return Play6MenuGates.blocked(feature, value, Play6MenuGates.of(now)); }

    @Override
    public Note blockedPage(String section, MenuState now) {
        return MenuSpec.GAME.equals(section) ? Play6MenuGates.gamePage(Play6MenuGates.of(now)) : ProjectorFeatures.super.blockedPage(section, now);
    }

    @Override
    public Confirm confirm(FeatureId feature, String value, MenuState now) {
        return Play6MenuGates.confirm(feature, value, Play6MenuGates.of(now), prefs.getBoolean(EcoQuestion.answered(true), false),
                prefs.getBoolean(EcoQuestion.answered(false), false));
    }

    @Override
    public void setConfirmed(FeatureId feature, String value, Consumer<Result> cb) {
        // power saving: stock asks the first time each way only
        if (FeatureId.LAMP_ECO == feature) prefs.edit().putBoolean(EcoQuestion.answered("on".equals(value)), true).apply();
        set(feature, value, true, cb);
    }

    // ================================================================== read

    @Override
    public void read(Consumer<MenuState> cb) {
        Hal.query((g, g2) -> Play6Reader.read(g, g2, Play6Reader.What.MENU), r -> {
            last = r == null || !Hal.isReady() ? null : connected(r);
            cb.accept(state());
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

    /** IGmpf2 may have gone since the read. */
    private static Play6MenuGates.Read connected(Play6MenuGates.Read r) {
        r.gmpf2 &= Hal.hasGmpf2();
        return r;
    }

    /** The menu's state of the last read, null when the projector did not answer it. */
    MenuState state() {
        if (last == null) return null;
        last.holdsContrast = ContrastHold.on();
        MenuState s = Play6MenuGates.state(last, this::text, answered);
        answered.addAll(s.asMap().keySet());
        MenuState.Builder b = MenuState.builder();
        OutputRows.put(b, SoundOutput.state());
        return s.with(b.build());
    }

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
        if (!Hal.isReady()) { Ui.main().post(() -> cb.accept(Result.notReady())); return; }
        Play6MenuGates.Read r = last;
        if (r == null) { refuse(cb, "toast_not_ready"); return; }
        String no = Play6MenuGates.refusal(feature, r);
        if (no != null) { refuse(cb, no.isEmpty() ? null : no); return; }
        switch (feature) {
            case SOUND_OUTPUT:                                               // Android's side of the sound: no HAL
                output(SoundOutput.choose(OutputRows.kind(value)), cb);
                return;
            case SOUND_FORMAT:
                output(SoundOutput.chooseFormat(OutputRows.format(value)), cb);
                return;
            case PICTURE_KEEP_CONTRAST:
                cb.accept(ContrastHold.option("on".equals(value)) ? Result.done(state()) : Result.failed(state()));
                return;
            case PROJECTION_MODE:
            case PROJECTION_REAR:
                change(feature.id + " " + value, cb, (g, g2) -> placement.write(feature, value, confirmed, g, g2));
                return;
            default:
                break;
        }
        Play6Row<?> row = rows.row(feature);
        if (row != null && row.idle(value, r)) { refuse(cb, null); return; }
        change(feature + "=" + value, cb, (g, g2) -> {
            if (row == null) throw new IllegalArgumentException("no writer for " + feature);
            return row.write(value, g, g2);
        });
    }

    private void output(boolean chosen, Consumer<Result> cb) {
        if (chosen) read(st -> cb.accept(Result.done(st)));
        else refuse(cb, null);
    }

    /** A write on p6-hal: null = done, else the refusal or a question. */
    interface Change {
        Result run(Play6Gmpf g, Play6Gmpf2 g2) throws Exception;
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
            return new Object[]{r, Play6Reader.read(g, g2, Play6Reader.What.MENU)};
        }, out -> {
            if (out == null) { cb.accept(Result.notReady()); return; }
            Result r = (Result) out[0];
            last = connected((Play6MenuGates.Read) out[1]);
            MenuState after = state();
            cb.accept(r == null ? Result.done(after) : r.with(after));
        });
    }

    void refuse(Consumer<Result> cb, String reason) {
        Ui.main().post(() -> cb.accept(Result.refused(reason, state())));
    }

    // ================================================================== run

    @Override
    public void run(FeatureId action, Consumer<Result> cb) {
        Consumer<Consumer<Result>> job = implemented().contains(action) ? rows.action(action) : null;
        if (job == null) refuse(cb, null);
        else job.accept(cb);
    }

    // ================================================================== open

    @Override
    public boolean open(FeatureId screen, Runnable back) {
        if (!implemented().contains(screen)) return false;
        // BACK from a device screen: the module's way back to the row that opened it
        switch (screen) {
            case KEYSTONE_MANUAL:
                Play6PanelIo.openCorners(app, back);
                return true;
            case KEYSTONE_ROTATION:
                Play6PanelIo.openRotation(app, back);
                return true;
            case ZOOM_DIGITAL:
                Play6Zoom.open(app, back);
                return true;
            case FOCUS_MANUAL:
                Hal.openManualFocus(app);
                return true;
            case SETTINGS_SYSTEM:
                Ui.wakeFromDream(app);
                if (ScreenReturnActivity.androidSettings(app, back)) return true;
                Ui.toast(app, R.string.toast_failed);
                return false;
            default:
                // a tile, a page or a popup that the menu shows itself, never this adapter
                Log.i(TAG, "open " + screen + ": not a screen of the Play 6 adapter");
                return false;
        }
    }

    // ------------------------------------------------------------------ lens steps (ProjectorFeatures.LensSteps)

    /** The focus steps of the remote's focus keys, shared by the gmpf families and the Play 6 (MotorSteps). */
    @Override public Set<String> lensMotors() { return MotorSteps.MOTORS; }

    @Override public String lensBusy() { return NetworkSteps.busy(app); }

    @Override public Result lensStep(String motor, String dir, int steps) {
        return MotorSteps.step(app, motor, dir, steps);
    }

    @Override public CornerMoves corners() { return Play6PanelIo.cornerSteps(app); }
}
