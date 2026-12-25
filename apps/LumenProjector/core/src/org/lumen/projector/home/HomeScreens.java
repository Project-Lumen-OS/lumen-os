// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.home;

import android.content.Context;
import android.util.Log;

import org.lumen.menu.ProjectorFeatures.Confirm;
import org.lumen.projector.panel.HomeRows;
import org.lumen.projector.recents.RecentsActivity;

/** The projector app behind the menu's rows of the home screen and the recent apps, on every projector. */
public final class HomeScreens implements HomeRows.Owner {
    private final Context app;

    public HomeScreens(Context c) { app = c.getApplicationContext(); }

    @Override public boolean choice() { return LauncherSwitcher.choiceAvailable(app); }

    @Override public boolean classic() { return LauncherSwitcher.MODE_CLASSIC.equals(LauncherSwitcher.currentMode(app)); }

    @Override public Confirm question(boolean classic) {
        return new Confirm("launcher_row", classic ? "launcher_confirm_classic" : "launcher_confirm_lumen", "launcher_switch");
    }

    @Override public void choose(boolean classic) {
        String mode = classic ? LauncherSwitcher.MODE_CLASSIC : LauncherSwitcher.MODE_LUMEN;
        LauncherSwitcher.apply(app, mode, true, "menu", (ok, holder, err) -> Log.i("LumenMenu", "home screen " + mode + " -> " + ok + " " + holder));
    }

    @Override public void openRecents() { RecentsActivity.open(app); }
}
