// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;

import org.lumen.projector.ui.DialogPanel;
import org.lumen.projector.ui.TextRow;
import org.lumen.projector.power.SleepAlarm;

/**
 * The sleep timer's warnings, as the stock com.xgimi.shutdown NoticeDialogProxy shows them: "Turning off in 5 minutes"
 * when 5 minutes are left (gone after 10 s) and the seconds countdown from 10 s left, updated every second. The one
 * button is focused: OK stops the timer (stock key 23 -> setTimePowerOff(0)), BACK only closes the notice and the timer
 * goes on (stock BACK on the 5 minute notice). The countdown never presses anything itself: the timer's own alarm does.
 */
final class SleepNotice extends DialogPanel {
    private static final long TICK_MS = 1000;
    private final Handler tick = new Handler(Looper.getMainLooper());
    private final Context app;
    private final long at;
    private TextRow title;

    private SleepNotice(Context app, CharSequence title, long at, long showMs) {
        super(title, null, app.getString(R.string.sleep_timer_stop), null, ok -> {
            if (ok) SleepAlarm.stopFromNotice(app);
        });
        this.app = app;
        this.at = at;
        setAutoHideMs(showMs);
    }

    static SleepNotice minutes(Context c) {
        Context app = c.getApplicationContext();
        return new SleepNotice(app, app.getString(R.string.sleep_warn_minutes), 0, Menu.SLEEP_NOTICE_MS);
    }

    /** The countdown to {@code at} (elapsedRealtime); it stays until the timer ends or the notice is closed. */
    static SleepNotice countdown(Context c, long at) {
        Context app = c.getApplicationContext();
        return new SleepNotice(app, seconds(app, at), at, Menu.SLEEP_COUNTDOWN_MS + 2 * TICK_MS);
    }

    private static String seconds(Context app, long at) {
        return app.getString(R.string.sleep_warn_seconds, Menu.sleepSecondsLeft(at, SystemClock.elapsedRealtime()));
    }

    /** DialogPanel's card: its first row is the title, kept for the countdown. */
    @Override
    protected View onCreateView(Context c) {
        View card = super.onCreateView(c);
        if (card instanceof ViewGroup && ((ViewGroup) card).getChildAt(0) instanceof TextRow) {
            title = (TextRow) ((ViewGroup) card).getChildAt(0);
        }
        return card;
    }

    @Override
    protected void onShown(View root) {
        super.onShown(root);
        if (at > 0) tick.postDelayed(this::update, TICK_MS);
    }

    private void update() {
        if (!isShowing() || title == null) return;
        title.setText(seconds(app, at));
        if (Menu.sleepSecondsLeft(at, SystemClock.elapsedRealtime()) > 0) tick.postDelayed(this::update, TICK_MS);
    }

    @Override
    protected void onDismissed() {
        tick.removeCallbacksAndMessages(null);
        super.onDismissed();
    }
}
