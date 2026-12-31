// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.jmgo.light.DlpBrightness;
import org.lumen.jmgo.picture.DlpFlip;
import org.lumen.jmgo.power.DlpLight;
import org.lumen.jmgo.shark.Shark;
import org.lumen.jmgo.shark.SharkHidl;
import org.lumen.jmgo.tv.TvBinder;
import org.lumen.jmgo.tv.TvPicture;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.PictureSettingsRule;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.menu.ResultKind;
import org.lumen.projector.R;
import org.lumen.projector.Ui;
import org.lumen.projector.audio.JmgoPeq;
import org.lumen.projector.audio.PeqEngine;
import org.lumen.projector.audio.PeqProfile;
import org.lumen.projector.diag.DiagnosticsRow;
import org.lumen.projector.diag.JmgoDiagnostics;
import org.lumen.projector.geometry.Placement;
import org.lumen.projector.light.JmgoGuard;
import org.lumen.projector.light.JmgoHeat;
import org.lumen.projector.light.JmgoLight;
import org.lumen.projector.light.LightWish;
import org.lumen.projector.power.JmgoLampOff;
import org.lumen.projector.ui.ScreenReturnActivity;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntFunction;
import java.util.function.Supplier;

/**
 * The shared menu's adapter on the JMGO HIDL family: the rows whose stock calls are known (jmgo-shark for the light engine, jmgo-tv for the picture),
 * and the doors to Android that every projector has. What the stock has beside them and why it is not here says {@code off} in the menu.json of the
 * model. Every call to the light engine runs on the one thread of its bridge ({@link DlpLight#thread}), so none of them comes between the calls of a
 * sleep. The picture has a thread of its own: a TV service that does not answer must not hold up the light.
 */
public final class JmgoFeatures implements ProjectorFeatures {
    private static final String TAG = "LumenJmgoMenu";
    private static final Set<FeatureId> ROWS;
    static {
        EnumSet<FeatureId> rows = EnumSet.of(FeatureId.LAMP, FeatureId.LAMP_OFF, FeatureId.PROJECTION_MODE, FeatureId.PROJECTION_REAR, FeatureId.BLUETOOTH,
                FeatureId.NETWORK, FeatureId.MIRRORING, FeatureId.SOUND_EQ, FeatureId.SETTINGS_SYSTEM, FeatureId.SETTINGS_DIAGNOSTICS);
        rows.addAll(JmgoPicture.ROWS);
        ROWS = Collections.unmodifiableSet(rows);
    }
    /** The put modes of {@link Placement} in the numbers of this vendor, and back: the two in the middle change places. */
    private static final int[] FLIP = {DlpFlip.FRONT, DlpFlip.FRONT_CEILING, DlpFlip.REAR, DlpFlip.REAR_CEILING};

    private final Context app;
    private final Executor thread, tvThread, main;
    /** Null when the model has no table: then its light has no row. */
    private final DlpBrightness light;
    /** Why the light goes no further than to a level, null when nothing holds it. */
    private final IntFunction<String> why;
    private final LightWish wish;
    private final DlpFlip flip;
    /** The light had a level since the start of the app: one that is not read now has failed. On {@link #thread}. */
    private boolean lit;
    private final JmgoPicture picture;
    private final DiagnosticsRow diagnostics;

    public JmgoFeatures(Context app) {
        this(app, new SharkHidl(), JmgoLight.get(app), why(JmgoGuard.get(app)), new TvPicture(new TvBinder(), SystemClock::sleep, m -> Log.i(TAG, m)), DlpLight.get(app).thread(),
                Executors.newSingleThreadExecutor(r -> new Thread(r, "LumenJmgoTv")), r -> Ui.main().post(r));
    }

    private static IntFunction<String> why(JmgoGuard guard) { return guard == null ? top -> null : guard::why; }

    JmgoFeatures(Context app, Shark shark, DlpBrightness light, IntFunction<String> why, TvPicture tv, Executor thread, Executor tvThread, Executor main) {
        this.app = app;
        this.thread = thread;
        this.tvThread = tvThread;
        this.main = main;
        this.light = light;
        this.why = why;
        wish = new LightWish(app);
        picture = new JmgoPicture(tv);
        diagnostics = new DiagnosticsRow(app, new JmgoDiagnostics(app, shark, JmgoHeat.of(app, shark), thread, main));
        flip = new DlpFlip(shark, SystemClock::sleep, SystemClock::elapsedRealtime, m -> Log.i(TAG, m));
    }

    @Override public Set<FeatureId> implemented() { return ROWS; }

    /** Each call finds its service of the vendor by itself. */
    @Override public boolean ready() { return true; }

    /** Both services, each on its thread, and then the answer. */
    @Override public void read(Consumer<MenuState> cb) {
        thread.execute(() -> {
            MenuState engine = state();
            tvThread.execute(() -> {
                MenuState now = engine.with(picture.read());
                main.execute(() -> cb.accept(now));
            });
        });
    }

    /** On the thread of the bridge. The row of the light is there while there is something to choose, or a reason why there is not. */
    private MenuState state() {
        MenuState.Builder b = MenuState.builder();
        DlpBrightness.Level level = light == null ? null : light.read();
        String held = level == null || level.top == light.levels() ? null : why.apply(level.top);
        boolean there = level != null && (level.top > 1 || held != null);
        if (there) b.number(FeatureId.LAMP, level.now).top(FeatureId.LAMP, level.top).note(FeatureId.LAMP, held);
        else b.hideIf(FeatureId.LAMP, level != null || !lit);
        lit |= there;
        PeqEngine eq = JmgoPeq.usable() ? PeqEngine.get() : null;
        if (eq == null) b.hide(FeatureId.SOUND_EQ);
        else b.put(FeatureId.SOUND_EQ, PeqPage.text(app, PeqPage.name(eq.setting(PeqProfile.ANY_MODE).preset)));
        Integer mode = flip.read(), put = mode == null ? null : (Integer) swap(mode);
        return b.put(FeatureId.PROJECTION_MODE, Placement.token(put, false)).on(FeatureId.PROJECTION_REAR, Placement.rearShown(put)).build();
    }

    /** From the numbers of {@link Placement} to those of the vendor and back. */
    private static int swap(int mode) { return FLIP[mode]; }

    @Override public void set(FeatureId feature, String value, Consumer<Result> cb) {
        switch (feature) {
            case LAMP: write(() -> choose(Integer.parseInt(value)), cb); return;
            case PROJECTION_MODE: write(() -> turn(now -> Placement.of(value).from(now, false)), cb); return;
            case PROJECTION_REAR: write(() -> turn(now -> Placement.rear(now, "on".equals(value))), cb); return;
            default:
                if (ProjectorFeatures.offers(JmgoPicture.ROWS, feature)) onTv(() -> picture.set(feature, value), cb);
                else cb.accept(Result.refused(null, null));
        }
    }

    private boolean choose(int level) {
        if (light == null || !light.set(level)) return false;
        wish.chosen(level);
        return true;
    }

    /** What a choice makes of the put mode now. */
    private interface Turn {
        Placement.Move from(int now);
    }

    private boolean turn(Turn way) {
        Integer now = flip.read();
        if (now == null) return false;
        int to = way.from(swap(now)).putMode;
        return to == Placement.STAYS || flip.set(swap(to));
    }

    /** {@code write} on the thread of the bridge, and what the projector says afterwards. */
    private void write(BooleanSupplier write, Consumer<Result> cb) {
        send(thread, () -> write.getAsBoolean() ? ResultKind.DONE : ResultKind.FAILED, cb);
    }

    /** The same for a row of the picture, on the thread of the TV service. */
    private void onTv(Supplier<ResultKind> write, Consumer<Result> cb) { send(tvThread, write, cb); }

    private void send(Executor on, Supplier<ResultKind> write, Consumer<Result> cb) {
        on.execute(() -> {
            ResultKind became = ResultKind.FAILED;
            try {
                became = write.get();
            } catch (RuntimeException e) {
                Log.w(TAG, "not written: " + e);
            }
            ResultKind kind = became;
            read(after -> cb.accept(new Result(kind, null, after)));
        });
    }

    @Override public Confirm confirm(FeatureId feature, String value, MenuState now) { return PictureSettingsRule.resetQuestion(feature); }

    @Override public void run(FeatureId action, Consumer<Result> cb) {
        if (action == FeatureId.LAMP_OFF) JmgoLampOff.get(app).run(cb);
        else if (action == FeatureId.PICTURE_RESET) onTv(picture::reset, cb);
        else cb.accept(Result.refused(null, null));
    }

    /** Bluetooth, the network and the mirroring are tiles whose pages the menu opens itself. */
    @Override public boolean open(FeatureId screen, Runnable back) {
        if (screen == FeatureId.SETTINGS_DIAGNOSTICS) return diagnostics.open(screen, back);
        if (screen != FeatureId.SETTINGS_SYSTEM) return false;
        Ui.wakeFromDream(app);
        if (ScreenReturnActivity.androidSettings(app, back)) return true;
        Ui.toast(app, R.string.toast_failed);
        return false;
    }
}
