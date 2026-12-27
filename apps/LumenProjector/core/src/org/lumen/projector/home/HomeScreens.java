// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.home;

import android.content.Context;
import android.util.Log;

import org.lumen.menu.ProjectorFeatures.Confirm;
import org.lumen.projector.panel.HomeRows;
import org.lumen.projector.recents.RecentsActivity;
import org.lumen.system.HomeApp;

import java.util.function.Consumer;

/** The projector app behind the menu's rows of the home screen and the recent apps, on every projector. */
public final class HomeScreens implements HomeRows.Owner {
    private final Context app;

    public HomeScreens(Context c) { app = c.getApplicationContext(); }

    @Override public boolean choice() { return HomeApp.choice(app); }

    @Override public Boolean classic() {
        HomeApp now = LauncherSwitcher.current(app);
        return now == null ? null : now == HomeApp.CLASSIC;
    }

    @Override public Confirm question(boolean classic) {
        return new Confirm("launcher_row", classic ? "launcher_confirm_classic" : "launcher_confirm_lumen", "launcher_switch");
    }

    @Override public void choose(boolean classic, Consumer<Boolean> done) {
        HomeApp mode = classic ? HomeApp.CLASSIC : HomeApp.LUMEN;
        LauncherSwitcher.apply(app, mode, true, "menu", (ok, holder, err) -> {
            Log.i("LumenMenu", "home screen " + mode.id + " -> " + ok + " " + holder);
            done.accept(ok);
        });
    }

    @Override public void openRecents() { RecentsActivity.open(app); }
}
