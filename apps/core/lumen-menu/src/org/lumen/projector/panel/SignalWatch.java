// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.util.Log;

import org.lumen.menu.FeatureStore;
import org.lumen.menu.MenuState;
import org.lumen.projector.Ui;

import java.util.function.BooleanSupplier;

/**
 * While the menu is open, reads the signal format alone (ProjectorFeatures.readFormat, one getter) and asks for a
 * full re-read when it differs from the shown state, so the picture page names the format live and options with a
 * stock support list grey and ungrey (SignalRule). Stops by itself once the menu is closed.
 */
final class SignalWatch implements Runnable {
    static final long POLL_MS = 1_500;

    private final FeatureStore store;
    private final BooleanSupplier open;

    SignalWatch(FeatureStore store, BooleanSupplier open) {
        this.store = store;
        this.open = open;
    }

    /** (Re)starts the watch; a no-op chain when the menu is closed. */
    void start() {
        Ui.main().removeCallbacks(this);
        run();
    }

    @Override
    public void run() {
        if (!open.getAsBoolean()) return;
        try {
            store.device().readFormat(now -> {
                MenuState st = store.now();
                if (now != null && open.getAsBoolean() && st != null && now != st.format()) store.refresh();
            });
        } catch (Throwable t) {
            Log.w(MenuController.TAG, "signal: " + t);
        }
        Ui.main().postDelayed(this, POLL_MS);
    }
}
