// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.Context;
import android.view.View;

import org.lumen.projector.R;
import org.lumen.projector.Ui;
import org.lumen.projector.ui.DialogPanel;
import org.lumen.projector.ui.Stay;

/**
 * Why the projector turned itself off, at the next start. The user has read it once he closes it, or once it has stood on the screen for {@value #READ_MS} ms: an app that comes in
 * front takes it away sooner, and Android may never open its window at all. Main thread.
 */
final class HeatWord extends DialogPanel {
    static final long READ_MS = 5_000;

    private final Runnable read, gone;

    /** {@code read} may run more than once. {@code gone}: the window goes, read or not. */
    HeatWord(Context app, CharSequence text, Runnable read, Runnable gone) {
        super(app.getString(R.string.heat_was_off), text, app.getString(R.string.lumen_close), null, ok -> { if (ok) read.run(); });
        this.read = read;
        this.gone = gone;
        stays(Stay.OPEN);
    }

    @Override protected void onShown(View root) {
        super.onShown(root);
        Ui.main().postDelayed(read, READ_MS);
    }

    @Override protected boolean onBack() {
        read.run();
        return false;
    }

    @Override protected void onDismissed() {
        Ui.main().removeCallbacks(read);
        super.onDismissed();
        gone.run();
    }
}
