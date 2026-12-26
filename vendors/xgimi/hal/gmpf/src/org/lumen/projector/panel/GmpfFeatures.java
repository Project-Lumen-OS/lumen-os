// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.audio.SoundOutput;
import org.lumen.hdmiports.HdmiPorts;
import org.lumen.menu.FeatureId;
import org.lumen.menu.HdrFormat;
import org.lumen.menu.MenuProfile;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.MenuState;
import org.lumen.menu.PictureSettingsRule;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.menu.ResultKind;
import org.lumen.menu.ValueSource;
import org.lumen.menu.sound.OutputRows;
import org.lumen.projector.Family;
import org.lumen.projector.GmpfPart;
import org.lumen.projector.Hal;
import org.lumen.projector.MotorSteps;
import org.lumen.projector.Parts;
import org.lumen.projector.R;
import org.lumen.projector.SettingsDevice;
import org.lumen.projector.Ui;
import org.lumen.projector.ak.AkOverlay;
import org.lumen.projector.audio.AiSoundEngine;
import org.lumen.projector.audio.GmpfAudioPath;
import org.lumen.projector.audio.StockMelody;
import org.lumen.projector.diag.DiagnosticsRow;
import org.lumen.projector.eye.EyeGuard;
import org.lumen.projector.game.GamePicture;
import org.lumen.projector.game.GameState;
import org.lumen.projector.geometry.LevelAngles;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.hal.SoundEffect;
import org.lumen.projector.picture.ContrastHold;
import org.lumen.projector.ui.Notify;
import org.lumen.projector.ui.ScreenReturnActivity;
import org.lumen.system.FirstSetup;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * The menu of every gmpf projector on the shared menu: one read of everything, the rules of its stock ({@link GmpfRules},
 * {@link GmpfStock}), and one way to write. The sections send the calls; what only one family has is its own section
 * ({@link GmpfOwnRows}). The pages of the menu that need the vendor are {@link GmpfMenuPages}.
 */
public final class GmpfFeatures implements ProjectorFeatures, ProjectorFeatures.LensSteps, ProjectorFeatures.Live {
    static final String TAG = "LumenFeatures";
    private static final Set<String> LENS_AND_FOCUS = Set.of(FOCUS, ZOOM);

    final Context app;
    final SharedPreferences prefs;
    final GmpfStock stock;
    final GamePending pending = new GamePending();
    /** The menu of the model: what only some models of a family have is read for a row that is there. */
    private final MenuProfile rows;
    private final GmpfOwnRows own;
    private final LevelAngles angles;
    private final GmpfProRows professional;
    private final GmpfRows[] sections;
    private final DiagnosticsRow diagnostics;
    /** For a caller that is not given a state: a screen, a page, the game rows. The rules answer from the state itself. */
    private volatile Snapshot last;
    /** HAL thread: what the vendor answered last, and when it was asked for everything. */
    private Snapshot newest;
    private long wholeAt;
    private Consumer<Snapshot> page;

    GmpfFeatures(Context c, GmpfStock stock, Function<GmpfFeatures, GmpfOwnRows> family) {
        app = c.getApplicationContext();
        prefs = app.getSharedPreferences(QuickPanel.PREFS, Context.MODE_PRIVATE);
        this.stock = stock;
        rows = MenuController.profile(app);
        own = family.apply(this);
        angles = own.angles();
        professional = new GmpfProRows(this, own);
        sections = new GmpfRows[] {own, new GmpfGeneralRows(this), new GmpfGeometryRows(this, own), new GmpfPictureRows(this, own), professional,
                new GmpfHdmiRows(this), new GmpfSoundRows(this), new GmpfGameRows(this, own)};
        diagnostics = SettingsDevice.diagnostics(app);
        StockMelody.follow(app, SettingsDevice.melody());
    }

    /** What the last read found, null when the vendor did not answer. */
    Snapshot last() { return last; }

    /** The menu of this model has the row. */
    boolean has(FeatureId f) { return rows.has(f); }

    /** The list of this model's row has the option. */
    boolean has(FeatureId f, String option) { return rows.options(f).contains(option); }

    /** The page that follows every read, on the main thread. */
    void onRead(Consumer<Snapshot> page) { this.page = page; }

    @Override public Set<FeatureId> implemented() { return stock.features(); }

    @Override public List<ValueSource> sources() { return Collections.singletonList(diagnostics); }

    @Override public boolean ready() { return Hal.isReady(); }

    @Override public boolean available(FeatureId f) {
        if (f == FeatureId.EYE) return EyeGuard.offered();
        return f != FeatureId.BOOST || Family.boostStep();
    }

    @Override public boolean setupDone() { return FirstSetup.done(app); }

    @Override public String footer(String section) { return MenuSpec.GENERAL.equals(section) ? stock.footer() : null; }

    String text(String name, Object... args) {
        int id = app.getResources().getIdentifier(name, "string", app.getPackageName());
        if (id == 0) { Log.w(TAG, "no string " + name); return ""; }
        return args.length == 0 ? app.getString(id) : app.getString(id, args);
    }

    // ================================================================== read

    @Override public void read(Consumer<MenuState> cb) { Hal.query(this::readNow, in -> cb.accept(state(in))); }

    @Override public void readFormat(Consumer<HdrFormat> cb) { Hal.query((g, g2) -> g.getHdrType(), hdr -> cb.accept(HdrFormat.ofHdrType(hdr))); }

    @Override public void readInput(Consumer<Integer> cb) { Hal.query((g, g2) -> g.getCurrentInputSource(), cb::accept); }

    /** HAL thread. */
    Snapshot readNow(GmpfClient g, Gmpf2Client g2) {
        Snapshot in = SnapshotReader.read(g, g2);
        in.picture = own.picture(in, g);
        in.hdmiShown = HdmiPorts.showing(app);
        if (GmpfCorners.pausedForAngles(app)) in.keystoneOnMove = true;
        own.read(in, g, g2);
        in.pathReported = GmpfAudioPath.isActive(g);
        in.path = GmpfAudioPath.confirmedPath();
        if (GmpfRules.page(stock, FeatureId.PICTURE_PRO, in) == null) in.pro = SnapshotReader.professional(in, professional.level(), g, g2);
        wholeAt = SystemClock.uptimeMillis();
        return newest = in;
    }

    /** Main thread: what the app keeps goes on top of a read (null: the vendor did not answer), and the menu gets its state. */
    MenuState state(Snapshot read) {
        Snapshot in = read;
        if (in == null) {
            in = new Snapshot();
            in.failed = true;
        }
        pending.show(in);
        SoundEffect ai = AiSoundEngine.shownSubMode();
        if (ai != null) in.aiSound = ai.wire;
        in.equalizer = GmpfMenuPages.preset(in);
        in.holdsContrast = ContrastHold.on();
        in.color = professional.color();
        AiSoundEngine.noteMode(in.soundEffect, "menu read-back");
        last = read;
        if (page != null) {
            try { page.accept(read); } catch (RuntimeException e) { Log.e(TAG, "page after a read", e); }
        }
        MenuState.Builder b = MenuState.builder();
        OutputRows.put(b, SoundOutput.state());
        return GmpfRules.state(stock, in, this::text).with(b.build());
    }

    // ================================================================== rules

    /** What the state was read from, null when nothing was read. */
    private static Snapshot of(MenuState now) { return now == null ? null : (Snapshot) now.source(); }

    @Override public Note blocked(FeatureId f, String value, MenuState now) {
        if (FeatureId.EYE == f && !GmpfClient.nuiReaderReady()) {             // nobody would hear the vendor: never switched then
            Log.w(TAG, "eye protection refused: " + GmpfClient.NUI_READY_PROP + " is not ready");
            return Note.of("eye_unavailable");
        }
        if (FeatureId.KEYSTONE_RESTORE == f && keystoneRuns()) return Note.toast("toast_kst_busy");
        return stock.refusal(f, value, of(now));
    }

    static boolean keystoneRuns() { return Hal.isKeystoneRunning() || AkOverlay.isActive(); }

    @Override public Note locked(FeatureId f, MenuState now) { return GmpfRules.page(stock, f, of(now)); }

    @Override public Note blockedPage(String section, MenuState now) {
        return MenuSpec.GAME.equals(section) ? stock.gamePage(of(now)) : ProjectorFeatures.super.blockedPage(section, now);
    }

    @Override public Confirm confirm(FeatureId f, String value, MenuState now) { return stock.question(f, value); }

    // ================================================================== write

    /**
     * A write whose outcome only the value read back tells: the vendor said no, which it also does for a value that it took,
     * or its setter does not answer.
     */
    static final Result SEE = Result.failed(null);

    /** The vendor kept its old colour space under HDR, which the stock says and calls done. */
    static final Result KEPT_BY_HDR = Result.done(null, Note.titled("pro_cs_hdr_hb"));

    /** The calls of one change on the HAL thread: null when done, {@link #SEE}, or a result of its own. */
    interface Write { Result run(GmpfClient g, Gmpf2Client g2) throws Exception; }

    /** {@link #write(FeatureId, String, Write, Predicate, Consumer)} for calls that tell their outcome themselves. */
    void write(FeatureId f, String what, Write w, Consumer<Result> cb) { write(f, what, w, null, cb); }

    /**
     * Runs {@code w}, then reads everything again; the result comes to the main thread with those values. {@code f}: the row
     * that was changed, null for an action. {@code taken}: the values read show the change (asked after {@link #SEE}).
     */
    void write(FeatureId f, String what, Write w, Predicate<Snapshot> taken, Consumer<Result> cb) { write(f, what, w, this::readNow, taken, cb); }

    /** What of the professional settings is read again after the step of a slider. */
    interface Again { void read(ProValues p, GmpfClient g, Gmpf2Client g2); }

    /** {@link #step(FeatureId, String, Write, Again, Predicate, Consumer)} for calls that tell their outcome themselves. */
    void step(FeatureId f, String what, Write w, Again again, Consumer<Result> cb) { step(f, what, w, again, null, cb); }

    /**
     * {@link #write} for the step of a professional slider: only its own value is read again, as the stock does it. Everything
     * after every step is so much that the vendor falls behind a held key, and the picture flickers. What the other rows show is
     * from the last whole read then, {@value #WHOLE_MS} ms old at most.
     */
    void step(FeatureId f, String what, Write w, Again again, Predicate<Snapshot> taken, Consumer<Result> cb) {
        write(f, what, w, (g, g2) -> {
            if (newest == null || newest.pro == null || SystemClock.uptimeMillis() - wholeAt > WHOLE_MS) return readNow(g, g2);
            ProValues p = newest.pro.copy();
            again.read(p, g, g2);
            return newest = newest.with(p);
        }, taken, cb);
    }

    static final long WHOLE_MS = 5_000;

    private interface Reads { Snapshot read(GmpfClient g, Gmpf2Client g2); }

    private void write(FeatureId f, String what, Write w, Reads after, Predicate<Snapshot> taken, Consumer<Result> cb) {
        Hal.query((g, g2) -> {
            Result r = send(f, what, w, g, g2);
            Snapshot in = after.read(g, g2);
            if (r == SEE && taken != null && taken.test(in)) {
                r = null;
                keepInGame(f, g, g2);
            }
            Log.i(TAG, what + (r == null ? "" : " -> " + r));
            return new Object[] {r, in};
        }, out -> {
            if (out == null) { cb.accept(Result.notReady()); return; }
            answer((Result) out[0], (Snapshot) out[1], cb);
        });
    }

    /** HAL thread: the calls of {@code w}; one that throws has failed. */
    Result send(FeatureId f, String what, Write w, GmpfClient g, Gmpf2Client g2) {
        try {
            Result r = w.run(g, g2);
            if (r == null || r.kind == ResultKind.DONE && r != KEPT_BY_HDR) keepInGame(f, g, g2);
            return r;
        } catch (Throwable t) {
            Log.w(TAG, what + ": " + t);
            return Result.failed(null);
        }
    }

    /** Main thread: the outcome with the values read after it. */
    void answer(Result r, Snapshot in, Consumer<Result> cb) {
        MenuState after = state(in);
        cb.accept(r == null ? Result.done(after) : r.with(after));
    }

    /**
     * HAL thread, after the user's change of a row of the picture settings: while a game runs, the value is the user's own in
     * the game picture, where the vendor keeps one for it, and the style of the game picture is not sent over it any more
     * (GamePicture). Nothing is read before the app's store is there.
     */
    private void keepInGame(FeatureId f, GmpfClient g, Gmpf2Client g2) {
        if (f == null || !GamePicture.ownKept() || !PictureSettingsRule.onPage(stock.picturePages(), f)) return;
        try {
            if (GameState.running(g2.getGameModeProp())) GamePicture.edited(g.getCurrentInputSource(), g.getHdrType(), false);
        } catch (Exception e) {
            Log.d(TAG, "the value of " + f + " in the game picture: " + e);        // the style may go out over it again
        }
    }

    @Override public void set(FeatureId f, String v, Consumer<Result> cb) { set(f, v, false, cb); }

    @Override public void setConfirmed(FeatureId f, String v, Consumer<Result> cb) { set(f, v, true, cb); }

    private void set(FeatureId f, String v, boolean confirmed, Consumer<Result> cb) {
        if (ProjectorFeatures.offers(implemented(), f)) for (GmpfRows s : sections) if (s.set(f, v, confirmed, cb)) return;
        Log.w(TAG, "set " + f + "=" + v + ": no row or no value of this projector");
        cb.accept(Result.failed(null));
    }

    @Override public void run(FeatureId a, Consumer<Result> cb) {
        if (implemented().contains(a)) for (GmpfRows s : sections) if (s.run(a, cb)) return;
        Log.w(TAG, "run " + a + ": no action of this projector");
        cb.accept(Result.failed(null));
    }

    // ================================================================== screens

    @Override public boolean open(FeatureId s, Runnable back) {
        if (!implemented().contains(s)) return false;
        switch (s) {
            case KEYSTONE_MANUAL: GmpfCorners.open(app, back); return true;
            case ZOOM:
                if (refusedByTopSpeed()) return false;
                GmpfZoom.open(app, back);
                return true;
            case KEYSTONE_ROTATION: return !refusedByTopSpeed() && openPart(s, back);
            case FOCUS_MANUAL: Hal.openManualFocus(app); return true;
            case SETTINGS_SYSTEM: return androidSettings(back);
            default: return openPart(s, back);
        }
    }

    private boolean openPart(FeatureId s, Runnable back) {
        for (GmpfPart p : Parts.ALL) if (p.screen() == s) {
            p.open(app, back);
            return true;
        }
        return false;
    }

    /** The stock moves no picture while a game runs at top speed. */
    private boolean topSpeedHolds() {
        Snapshot in = last;
        return stock.topSpeedHoldsKeystone() && in != null && in.topSpeedRuns();
    }

    /** A screen that moves the picture does not open then, and the user is told why. */
    private boolean refusedByTopSpeed() {
        if (topSpeedHolds()) Notify.show(app, app.getString(R.string.panel_kst_game_mode));
        return topSpeedHolds();
    }

    private boolean androidSettings(Runnable back) {
        if (!setupDone()) {
            Ui.toast(app, R.string.toast_setup_running);
            return false;
        }
        Ui.wakeFromDream(app);
        if (ScreenReturnActivity.androidSettings(app, back)) return true;
        Ui.toast(app, R.string.toast_failed);
        return false;
    }

    /** The level angles are read while the keystone page is on screen. */
    @Override public void onScreen(String section, Consumer<MenuState> live) {
        if (angles != null) angles.onScreen(MenuSpec.KEYSTONE.equals(section) ? live : null);
    }

    // ================================================================== lens steps

    @Override public Set<String> lensMotors() { return implemented().contains(FeatureId.ZOOM) ? LENS_AND_FOCUS : MotorSteps.MOTORS; }

    @Override public String lensBusy() { return MotorSteps.busy(); }

    @Override public Result lensStep(String motor, String dir, int steps) {
        if (!ZOOM.equals(motor)) return MotorSteps.step(app, motor, dir, steps);
        return topSpeedHolds() ? Result.refused("panel_kst_game_mode", null) : GmpfZoom.step(app, dir, steps);
    }
}
