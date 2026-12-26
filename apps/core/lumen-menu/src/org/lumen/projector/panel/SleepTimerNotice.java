// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;

import org.lumen.menu.PowerAction;
import org.lumen.projector.R;
import org.lumen.projector.Ui;
import org.lumen.projector.ui.DialogPanel;
import org.lumen.projector.ui.PanelHost;
import org.lumen.projector.ui.Stay;
import org.lumen.projector.ui.TextRow;

/**
 * What the sleep timer says before its end. {@link #oneMinute}: a note on screen. {@link #fiveMinutes} and
 * {@link #countdown}: the stock warnings (NoticeDialogProxy), "Turning off in 5 minutes" (gone after
 * 10 s) and the seconds of the last ten; their one button has the focus: OK stops the timer (stock key 23 ->
 * setTimePowerOff(0)), BACK only closes the notice and the timer goes on. The countdown turns nothing off by itself.
 * Main thread.
 */
public final class SleepTimerNotice extends DialogPanel {
    private static final long TICK_MS = 1000;

    private final Context app;
    private final PanelHost windows;
    /** The end the seconds run to (elapsedRealtime), 0 for a notice that stands still. */
    private final long at;
    private final Runnable tick = this::tick;
    private TextRow title;

    private SleepTimerNotice(Context app, PanelHost windows, CharSequence title, long at, Runnable stop) {
        super(title, null, app.getString(R.string.lumen_turn_off_timer), null, ok -> { if (ok) stop.run(); });
        this.app = app;
        this.windows = windows;
        this.at = at;
        stays(at > 0 ? Stay.OPEN : Stay.NOTICE);                              // the countdown closes itself at its end
    }

    /** A note a minute before the end, with the press of the power key that opens the power menu's timer. */
    public static void oneMinute(Context app, PanelHost host) {
        String title = app.getString(R.string.lumen_m_timer_warn);
        if (PowerKeyPrefs.choice(app).hold() == PowerAction.MENU) host.note(title, app.getString(R.string.lumen_m_timer_warn_hold));
        else host.note(title);
    }

    /** The stock notice five minutes before the end; {@code stop} on its button. */
    public static void fiveMinutes(Context app, PanelHost host, Runnable stop) {
        host.show(new SleepTimerNotice(app, host, app.getString(R.string.lumen_m_timer_warn_5), 0, stop));
    }

    /** The stock seconds to {@code at} (elapsedRealtime); it stays until the end or until it is closed. */
    public static void countdown(Context app, PanelHost host, long at, Runnable stop) {
        host.show(new SleepTimerNotice(app, host, seconds(app, at), at, stop));
    }

    /** Whole seconds left, rounded up as the stock countdown shows them, never below 0. */
    static long secondsLeft(long at, long now) { return at <= now ? 0 : (at - now + 999) / 1000; }

    private static String seconds(Context app, long at) {
        return app.getString(R.string.lumen_m_timer_warn_seconds, secondsLeft(at, SystemClock.elapsedRealtime()));
    }

    /** The first row of the dialog's card is the title: the seconds are written there. */
    @Override protected View onCreateView(Context c) {
        View card = super.onCreateView(c);
        if (card instanceof ViewGroup && ((ViewGroup) card).getChildAt(0) instanceof TextRow) {
            title = (TextRow) ((ViewGroup) card).getChildAt(0);
        }
        return card;
    }

    @Override protected void onShown(View root) {
        super.onShown(root);
        if (at > 0) Ui.main().postDelayed(tick, TICK_MS);
    }

    private void tick() {
        if (!isShowing() || title == null) return;
        title.setText(seconds(app, at));
        if (SystemClock.elapsedRealtime() < at + TICK_MS) Ui.main().postDelayed(tick, TICK_MS);
        else windows.dismiss(this);
    }

    @Override protected void onDismissed() {
        Ui.main().removeCallbacks(tick);
        super.onDismissed();
    }
}
