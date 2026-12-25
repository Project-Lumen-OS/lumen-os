// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.jmgo.light.DlpBrightness;
import org.lumen.jmgo.light.LightTable;
import org.lumen.jmgo.picture.DlpFlip;
import org.lumen.jmgo.power.DlpLight;
import org.lumen.jmgo.shark.Shark;
import org.lumen.jmgo.shark.SharkHidl;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.projector.R;
import org.lumen.projector.Ui;
import org.lumen.projector.geometry.Placement;
import org.lumen.projector.light.FirstLight;
import org.lumen.projector.power.JmgoLampOff;
import org.lumen.projector.ui.ScreenReturnActivity;
import org.lumen.system.FirstSetup;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * The shared menu's adapter on the JMGO HIDL family: the rows whose stock calls are known (jmgo-shark), and the doors to Android that every
 * projector has. What the stock has beside them and why it is not here says {@code off} in the menu.json of the model. Every call runs on the
 * one thread of the bridge ({@link DlpLight#thread}), so none of them comes between the calls of a sleep.
 */
public final class JmgoFeatures implements ProjectorFeatures {
    private static final String TAG = "LumenJmgoMenu";
    /** The table of the model: devices/&lt;code&gt;/hal/light.tsv. */
    static final String LIGHT_TABLE = "lumen_jmgo/light.tsv";
    private static final Set<FeatureId> ROWS = Collections.unmodifiableSet(EnumSet.of(FeatureId.LAMP, FeatureId.LAMP_OFF, FeatureId.PROJECTION_MODE,
            FeatureId.PROJECTION_REAR, FeatureId.BLUETOOTH, FeatureId.NETWORK, FeatureId.MIRRORING, FeatureId.SETTINGS_SYSTEM));
    /** The put modes of {@link Placement} in the numbers of this vendor, and back: the two in the middle change places. */
    private static final int[] FLIP = {DlpFlip.FRONT, DlpFlip.FRONT_CEILING, DlpFlip.REAR, DlpFlip.REAR_CEILING};

    private final Context app;
    private final Executor thread, main;
    /** Null when the model has no table: then its light has no row. */
    private final DlpBrightness light;
    private final DlpFlip flip;

    public JmgoFeatures(Context app) { this(app, new SharkHidl(), DlpLight.get(app).thread(), r -> Ui.main().post(r)); }

    JmgoFeatures(Context app, Shark shark, Executor thread, Executor main) {
        this.app = app;
        this.thread = thread;
        this.main = main;
        LightTable table = table(app);
        light = table == null ? null : new DlpBrightness(shark, table, new FirstLight(app), SystemClock::sleep, m -> Log.i(TAG, m));
        flip = new DlpFlip(shark, SystemClock::sleep, SystemClock::elapsedRealtime, m -> Log.i(TAG, m));
    }

    private static LightTable table(Context app) {
        try (InputStream in = app.getAssets().open(LIGHT_TABLE)) {
            return LightTable.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (Exception e) {
            Log.e(TAG, "no light level: " + e);
            return null;
        }
    }

    @Override public Set<FeatureId> implemented() { return ROWS; }

    /** Each call finds the vendor's service by itself. */
    @Override public boolean ready() { return true; }

    @Override public boolean setupDone() { return FirstSetup.done(app); }

    @Override public void read(Consumer<MenuState> cb) {
        thread.execute(() -> {
            MenuState now = state();
            main.execute(() -> cb.accept(now));
        });
    }

    /** On the thread of the bridge. The row of the light is there only while there is something to choose, never above the light of the start. */
    private MenuState state() {
        MenuState.Builder b = MenuState.builder();
        DlpBrightness.Level level = light == null ? null : light.read();
        if (level == null || level.top == 1) b.hide(FeatureId.LAMP);
        else b.number(FeatureId.LAMP, level.now).top(FeatureId.LAMP, level.top);
        Integer mode = flip.read(), put = mode == null ? null : (Integer) swap(mode);
        return b.put(FeatureId.PROJECTION_MODE, Placement.token(put, false)).on(FeatureId.PROJECTION_REAR, Placement.rearShown(put)).build();
    }

    /** From the numbers of {@link Placement} to those of the vendor and back. */
    private static int swap(int mode) { return FLIP[mode]; }

    @Override public void set(FeatureId feature, String value, Consumer<Result> cb) {
        switch (feature) {
            case LAMP: write(() -> light != null && light.set(Integer.parseInt(value)), cb); return;
            case PROJECTION_MODE: write(() -> turn(now -> Placement.of(value).from(now, false)), cb); return;
            case PROJECTION_REAR: write(() -> turn(now -> Placement.rear(now, "on".equals(value), false)), cb); return;
            default: cb.accept(Result.refused(null, null));
        }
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

    /** {@code write} and what the projector says afterwards, on the thread of the bridge. */
    private void write(BooleanSupplier write, Consumer<Result> cb) {
        thread.execute(() -> {
            boolean ok = false;
            try {
                ok = write.getAsBoolean();
            } catch (RuntimeException e) {
                Log.w(TAG, "not written: " + e);
            }
            MenuState after = state();
            Result r = ok ? Result.done(after) : Result.failed(after);
            main.execute(() -> cb.accept(r));
        });
    }

    @Override public void run(FeatureId action, Consumer<Result> cb) {
        if (action == FeatureId.LAMP_OFF) JmgoLampOff.get(app).run(cb);
        else cb.accept(Result.refused(null, null));
    }

    /** Bluetooth, the network and the mirroring are tiles whose pages the menu opens itself. */
    @Override public boolean open(FeatureId screen, Runnable back) {
        if (screen != FeatureId.SETTINGS_SYSTEM) return false;
        if (!setupDone()) {
            Ui.toast(app, R.string.toast_setup_running);
            return false;
        }
        Ui.wakeFromDream(app);
        if (ScreenReturnActivity.androidSettings(app, back)) return true;
        Ui.toast(app, R.string.toast_failed);
        return false;
    }
}
