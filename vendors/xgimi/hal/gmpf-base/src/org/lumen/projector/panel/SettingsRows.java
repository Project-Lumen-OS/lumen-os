// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.util.Log;

import org.lumen.audio.BootSound;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.menu.ValueSource;
import org.lumen.projector.R;
import org.lumen.sensors.DiagPanel;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;
import java.util.function.Consumer;

/**
 * What the shared menu asks of the projector app itself on the Z9X, HB and Play 6: the diagnostics. What differs per model
 * is its {@link Device}. The power-on melody row is Lumen's own sound now (lumen-menu
 * module row, lumen-audio BootSound): here the unit's stock switch gives its first value and follows every change the
 * user makes, so the stock system obeys the same choice.
 */
public final class SettingsRows implements ValueSource {
    public static final Set<FeatureId> FEATURES = Collections.unmodifiableSet(EnumSet.of(FeatureId.SETTINGS_DIAGNOSTICS));
    private static final String TAG = "SettingsRows";

    /** The per-model part. Callbacks run on the main thread. */
    public interface Device {
        /** The stock power-on music switch (IGmpf 420 or the model's getter) on the app's HAL thread, null = no answer. */
        void music(Consumer<Boolean> cb);

        /** Writes the stock switch (419) and reads it back. */
        void setMusic(boolean on, Consumer<Boolean> cb);

        /** True when this build shows diagnostics. */
        boolean diagnostics();

        /** The diagnostic text; may call back again with a longer text. */
        void readDiagnostics(Consumer<String> cb);
    }

    private final Context app;
    private final Device dev;

    public SettingsRows(Context c, Device dev) {
        this.app = c.getApplicationContext();
        this.dev = dev;
        stockMusic();
    }

    /**
     * The unit's stock switch: read once for the first value of Lumen's sound (BootSound.adopt), written only when the
     * user changes the row (BootSound.stock), never at start.
     */
    private void stockMusic() {
        dev.music(v -> BootSound.adopt(app, v));
        BootSound.stock(on -> dev.setMusic(on, rb -> Log.i(TAG, "stock power-on music " + on + " -> " + rb)));
    }

    @Override public Set<FeatureId> features() { return FEATURES; }

    @Override public boolean available(FeatureId f) { return dev.diagnostics(); }

    /** The row opens a screen and has no value. */
    @Override public void read(MenuState now, MenuState.Builder b) { }

    @Override public void set(FeatureId f, String v, Consumer<ProjectorFeatures.Result> cb) { cb.accept(ProjectorFeatures.Result.failed(null)); }

    @Override public boolean open(FeatureId f, Runnable back) {
        DiagPanel.show(app, app.getString(R.string.lumen_m_diag), dev::readDiagnostics);
        return true;
    }
}
