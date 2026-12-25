// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.Collections;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.lumen.menu.FeatureStore;
import org.lumen.menu.ProjectorFeatures;

/** The {@link FeatureStore} of a projector app on Android. The app's menu owner keeps the one it makes. */
public final class AppStore {
    private AppStore() {}

    public static FeatureStore of(Context c, ProjectorFeatures dev) {
        Context app = c.getApplicationContext();
        return new FeatureStore(dev, MenuController.profile(app), Collections.emptyList(), new OnAndroid(), FeatureWatch::changed);
    }

    private static final class OnAndroid implements FeatureStore.Threads {
        private final Handler main = new Handler(Looper.getMainLooper());
        private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "lumen-menu-store");
            t.setDaemon(true);
            return t;
        });

        @Override public void main(Runnable r) { main.post(r); }

        @Override public void later(Runnable r, long ms) { main.postDelayed(r, ms); }

        @Override public void work(Runnable r) { worker.execute(r); }

        @Override public long now() { return SystemClock.uptimeMillis(); }
    }
}
