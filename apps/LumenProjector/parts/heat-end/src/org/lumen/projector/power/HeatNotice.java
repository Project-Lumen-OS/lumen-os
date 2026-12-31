// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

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

/**
 * Why the projector is about to turn off, with the seconds that are left. It only shows them: the end comes without it too ({@link HeatEnd}). BACK does nothing, as in the
 * stock of XGIMI, for whoever could close it would think that he has called the end off. Main thread.
 */
final class HeatNotice extends DialogPanel {
    private static final long TICK_MS = 1000;

    private final IntFunction<String> text;
    private final long at;
    private final Runnable tick = this::tick;
    private TextRow message;

    /** {@code at}: when the end comes, in the time since the start of the projector. {@code now}: the button, which does not wait for it. */
    HeatNotice(Context app, CharSequence title, IntFunction<String> text, long at, Runnable now) {
        super(title, text.apply(left(at)), app.getString(R.string.lumen_power_off), null, ok -> { if (ok) now.run(); });
        this.text = text;
        this.at = at;
        stays(Stay.OPEN);
    }

    /** The seconds until {@code at}, 0 at the end. */
    private static int left(long at) { return (int) Math.max(0, (at - SystemClock.elapsedRealtime() + TICK_MS - 1) / TICK_MS); }

    /** The second row of the dialog's card is the message: the seconds are written there. */
    @Override protected View onCreateView(Context c) {
        View card = super.onCreateView(c);
        if (card instanceof ViewGroup && ((ViewGroup) card).getChildAt(1) instanceof TextRow) message = (TextRow) ((ViewGroup) card).getChildAt(1);
        return card;
    }

    @Override protected boolean onBack() { return true; }

    @Override protected void onShown(View root) {
        super.onShown(root);
        Ui.main().postDelayed(tick, TICK_MS);
    }

    private void tick() {
        if (!isShowing() || message == null) return;
        int left = left(at);
        message.setText(text.apply(left));
        if (left > 0) Ui.main().postDelayed(tick, TICK_MS);
    }

    @Override protected void onDismissed() {
        Ui.main().removeCallbacks(tick);
        super.onDismissed();
    }
}
