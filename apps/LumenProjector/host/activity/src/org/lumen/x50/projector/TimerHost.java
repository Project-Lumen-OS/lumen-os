// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.BroadcastReceiver;
import android.content.Context;

import org.lumen.projector.power.SleepHost;

/**
 * The X50 side of the shared sleep timer (core power/SleepAlarm, the family's Family.sleepHost): the stock offsets of
 * the 5 minute notice and the 10 s countdown (Menu.SLEEP_WARN_BEFORE_MS / SLEEP_COUNTDOWN_MS), the notices in the app's
 * one activity host (SleepNotice), the power key at the end (Standby.press, the app's one copy).
 */
public final class TimerHost implements SleepHost {
    @Override public boolean active() {
        return App.isX50();
    }

    @Override public long warnAt(long at, long now) {
        return Menu.sleepNoticeAt(at, Menu.SLEEP_WARN_BEFORE_MS, now);
    }

    @Override public long countdownAt(long at, long now) {
        return Menu.sleepNoticeAt(at, Menu.SLEEP_COUNTDOWN_MS, now);
    }

    @Override public boolean mayPress(long at, boolean interactive) {
        return Menu.sleepMayPress(at, interactive);
    }

    @Override public void notice(Context c, boolean minutes, long at) {
        X50Menu.host(c).show(minutes ? SleepNotice.minutes(c) : SleepNotice.countdown(c, at));
    }

    @Override public void stopped(Context c) {
        X50Menu.host(c).note(c.getString(R.string.sleep_timer_stopped));
    }

    @Override public void press(String why, BroadcastReceiver.PendingResult r) {
        Standby.press(why, r);
    }
}
