// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.light;

import android.content.Context;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;

import org.lumen.projector.R;
import org.lumen.projector.Ui;
import org.lumen.projector.ui.DialogPanel;
import org.lumen.projector.ui.Stay;
import org.lumen.projector.ui.TextRow;

import java.util.function.IntFunction;

/** Why the projector is about to turn off, with the seconds that are left. Closing it stops nothing. Main thread. */
final class HeatNotice extends DialogPanel {
    private static final long TICK_MS = 1000;

    private final IntFunction<String> text;
    private final long at;
    private final Runnable tick = this::tick;
    private TextRow message;

    /** {@code now}: the button, which does not wait for the end. */
    HeatNotice(Context app, CharSequence title, IntFunction<String> text, int seconds, Runnable now) {
        super(title, text.apply(seconds), app.getString(R.string.lumen_power_off), null, ok -> { if (ok) now.run(); });
        this.text = text;
        at = SystemClock.elapsedRealtime() + seconds * TICK_MS;
        stays(Stay.OPEN);
    }

    /** The second row of the dialog's card is the message: the seconds are written there. */
    @Override protected View onCreateView(Context c) {
        View card = super.onCreateView(c);
        if (card instanceof ViewGroup && ((ViewGroup) card).getChildAt(1) instanceof TextRow) message = (TextRow) ((ViewGroup) card).getChildAt(1);
        return card;
    }

    @Override protected void onShown(View root) {
        super.onShown(root);
        Ui.main().postDelayed(tick, TICK_MS);
    }

    private void tick() {
        if (!isShowing() || message == null) return;
        long left = Math.max(0, (at - SystemClock.elapsedRealtime() + TICK_MS - 1) / TICK_MS);
        message.setText(text.apply((int) left));
        if (left > 0) Ui.main().postDelayed(tick, TICK_MS);
    }

    @Override protected void onDismissed() {
        Ui.main().removeCallbacks(tick);
        super.onDismissed();
    }
}
