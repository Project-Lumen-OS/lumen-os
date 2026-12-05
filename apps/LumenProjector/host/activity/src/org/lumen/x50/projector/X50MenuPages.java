// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.Context;

import org.lumen.menu.FeatureId;
import org.lumen.projector.cec.CecPage;
import org.lumen.projector.panel.MenuController;
import org.lumen.projector.ui.CheckRow;
import org.lumen.projector.ui.Page;

import java.util.ArrayList;
import java.util.List;
import org.lumen.projector.power.SleepAlarm;

/**
 * The X50 pages inside the shared quick menu D (MenuController.Pages), the first with no
 * vendor call, as the old menu's row (Pair remote and Remote buttons are lumen-menu module rows, as on every model):
 * <ul>
 *   <li>settings.sleep_timer: Off and the old row's steps (Menu.SLEEP_MINUTES), the pending one marked; a pick =
 *       SleepAlarm.set (AlarmManager, the power key at the end; Off cancels).</li>
 *   <li>settings.cec: the shared HDMI-CEC page (apps/core/lumen-cec) over the X50 driver X50Cec, its calls on the
 *       menu's HAL thread.</li>
 * </ul>
 * Built once per menu (X50Menu rebuilds the menu on a locale change). No mirroring receiver on the X50 image: null.
 */
public final class X50MenuPages implements MenuController.Pages {
    private final Context app;
    private final List<CheckRow> sleepRows = new ArrayList<>();
    private Page sleep, cec;

    public X50MenuPages(Context c) {
        app = c.getApplicationContext();
    }

    @Override
    public Page page(FeatureId id, MenuController menu) {
        switch (id) {
            case SETTINGS_SLEEP_TIMER: return sleep();
            case SETTINGS_CEC: return cec(menu);
            default: return null;
        }
    }

    /** The shared HDMI-CEC page (apps/core/lumen-cec) with the stock X50 rows of its driver X50Cec. */
    private Page cec(MenuController menu) {
        if (cec == null) {
            cec = CecPage.build(app, new CecPage.Host() {
                @Override public void refreshPage(Page page) { menu.refreshPage(page); }
                @Override public void closeThen(Runnable r) { menu.closeThen(r); }
                @Override public void openHdmiOptions() { menu.showHdmiPage(); }
                @Override public boolean setupDone(String what) { return menu.setupDone(what); }
            }, new X50Cec(X50Menu.halThread()));
        }
        return cec;
    }

    private Page sleep() {
        if (sleep == null) {
            sleep = new Page(app.getString(R.string.row_sleep_timer));
            for (int m : Menu.SLEEP_MINUTES) {
                CharSequence label = m == 0 ? app.getString(R.string.off) : app.getString(R.string.sleep_minutes, m);
                sleepRows.add(sleep.add(new CheckRow(app, label, false, () -> {
                    SleepAlarm.set(app, m);
                    markSleep();
                })));
            }
            sleep.setOnShown(this::markSleep);
        }
        markSleep();
        return sleep;
    }

    /** The pending timer's choice marked, Off when none is pending. */
    private void markSleep() {
        int chosen = SleepAlarm.minutesLeft(app) > 0 ? SleepAlarm.chosenMinutes(app) : 0;
        for (int i = 0; i < sleepRows.size(); i++) sleepRows.get(i).setChecked(Menu.SLEEP_MINUTES[i] == chosen);
        if (sleep != null) sleep.setInitialFocus(Math.max(0, indexOf(chosen)));
    }

    private static int indexOf(int minutes) {
        for (int i = 0; i < Menu.SLEEP_MINUTES.length; i++) if (Menu.SLEEP_MINUTES[i] == minutes) return i;
        return -1;
    }
}
