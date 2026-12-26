// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.lumen.menu.FeatureStore;
import org.lumen.menu.MenuProfile;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.menu.ValueSource;
import org.lumen.system.FirstSetup;

/** The {@link FeatureStore} of a projector app on Android. The app's menu owner keeps the one it makes. */
public final class AppStore {
    private static final List<ValueSource> MODULES = new ArrayList<>();

    private AppStore() {}

    /**
     * Rows that a module of the app keeps itself (the screensaver, the consoles): where the module is, its rows are. At the
     * start of the app, before anybody asks for a value.
     */
    public static void add(ValueSource rows) { MODULES.add(rows); }

    /** {@code home}: the app's home screens and recent apps, null: it has no such rows. */
    public static FeatureStore of(Context c, ProjectorFeatures dev, HomeRows.Owner home) { return of(c, dev, home, new OnAndroid(c.getApplicationContext())); }

    static FeatureStore of(Context c, ProjectorFeatures dev, FeatureStore.Threads threads) { return of(c, dev, null, threads); }

    private static FeatureStore of(Context c, ProjectorFeatures dev, HomeRows.Owner home, FeatureStore.Threads threads) {
        Context app = c.getApplicationContext();
        MenuProfile p = MenuController.profile(app);
        InputPictures inputs = new InputPictures(app, dev, p);
        List<ValueSource> own = new ArrayList<>(MODULES);
        own.addAll(Arrays.asList(new ModuleScreens(app, p), new CustomPictures(app, dev, p), inputs));
        if (home != null) own.add(new HomeRows(app, home));
        FeatureStore s = new FeatureStore(dev, p, own, threads, FeatureWatch::changed);
        inputs.reread(s::refresh);
        return s;
    }

    private static final class OnAndroid implements FeatureStore.Threads {
        private final Context app;
        private final Handler main = new Handler(Looper.getMainLooper());
        private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "lumen-menu-store");
            t.setDaemon(true);
            return t;
        });

        OnAndroid(Context app) { this.app = app; }

        @Override public void main(Runnable r) { main.post(r); }

        @Override public void later(Runnable r, long ms) { main.postDelayed(r, ms); }

        @Override public void work(Runnable r) { worker.execute(r); }

        @Override public long now() { return SystemClock.uptimeMillis(); }

        @Override public boolean setupDone() { return FirstSetup.done(app); }
    }
}
