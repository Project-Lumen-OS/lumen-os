// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;
import org.lumen.menu.MenuRequest;
import org.lumen.ui.TvFocus;
import org.lumen.projector.power.SleepAlarm;

/**
 * org.lumen.projector.action.SHOW_PANEL from Lumen Home (its Projector tab tiles and the header's settings button;
 * Home sends it here on the X50, proj/ProjectorTarget). Guarded by org.lumen.projector.permission.SHOW_PANEL
 * (signature, defined by this app on the X50 image; Lumen Home is on the same g0111 platform key). HomePanel says what
 * a request does: the menu on a row (past the eye-protection check of KeyReceiver.openMenu), auto focus as the remote's
 * focus key, or "Sleep" = the normal standby as the power key (the sleep timer's stock expiry; a pending sleep timer is
 * cancelled first, else its alarm would press the power key again during standby). The remote's 3D key
 * (org.lumen.menu.MenuRequest.QUICK_3D, lumen-remote key action "3d", sent by this app to itself) opens the 3D popup
 * past the same check, the other key actions of the stock custom keys (MenuRequest.PICTURE_PRO, BRIGHTNESS, GAME_MODE,
 * GAME_MENU) their place. A place in the menu's own address forms (MenuRequest.addressed: a page, a row, the Lumen
 * Store's pin of a module row to the quick menu or a remote key) goes to the shared menu as it is.
 */
public final class PanelReceiver extends BroadcastReceiver {
    static final String ACTION = "org.lumen.projector.action.SHOW_PANEL";

    @Override public void onReceive(Context c, Intent i) {
        if (i == null || !App.isX50()) return;
        if (MenuRequest.ours(i.getAction())) {
            String place = MenuRequest.place(i.getAction(), null);
            Log.i(App.TAG, "remote key action: " + place);
            KeyReceiver.openMenu(c, null, place);
            return;
        }
        if (!ACTION.equals(i.getAction())) return;
        String section = i.getStringExtra("section");
        if (MenuRequest.addressed(section)) {                  // the menu's own address (the Store's pin, a page, a row)
            Log.i(App.TAG, "menu place: " + section);
            KeyReceiver.openMenu(c, null, section);
            return;
        }
        HomePanel.Target t = HomePanel.of(i.getStringExtra("section"), i.getStringExtra("action"));
        Log.i(App.TAG, "home panel: " + t);
        switch (t.kind) {
            case AUTO_FOCUS:
                KeyReceiver.focusNotice(c);
                KeyReceiver.autoFocus(c);
                return;
            case STANDBY:
                standby(c);
                return;
            default:
                KeyReceiver.openMenu(c, t.row);
        }
    }

    private void standby(Context c) {
        SleepAlarm.set(c, 0);
        Standby.press("home sleep tile", goAsync());
    }
}
