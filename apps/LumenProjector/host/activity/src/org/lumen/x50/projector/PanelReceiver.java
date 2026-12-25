// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;
import org.lumen.menu.MenuRequest;
import org.lumen.menu.MenuSpec;
import org.lumen.projector.power.SleepAlarm;

/**
 * The menu requests of other apps on this family, as the core's home.PanelRequestReceiver: {@link MenuRequest#SHOW_PANEL}
 * of Lumen Home, the old settings screens and the Store, and the actions of the remote's keys (lumen-remote, sent by this
 * app to itself). Guarded by org.lumen.projector.permission.SHOW_PANEL (signature, defined by this app). Extra "section"
 * is a place of the menu ({@link MenuRequest#homePlace}); it opens past the eye-protection check of
 * KeyReceiver.openMenu. Extra "action" is a tile of Home: "autofocus" = the remote's focus key, "lamp_standby" (Home's
 * Sleep) = the normal standby as the power key (this family has no lamp-only standby; a pending sleep timer is cancelled
 * first, else its alarm would press the power key again during standby), "sleep_timer" = All settings, where its row is.
 */
public final class PanelReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if (i == null || !App.isX50()) return;
        if (!MenuRequest.SHOW_PANEL.equals(i.getAction()) && !MenuRequest.ours(i.getAction())) return;
        String action = i.getStringExtra("action");
        Log.i(App.TAG, "panel request: " + i.getAction() + " " + action + "/" + i.getStringExtra("section"));
        if ("autofocus".equals(action)) {
            KeyReceiver.focusNotice(c);
            KeyReceiver.autoFocus(c);
        } else if ("lamp_standby".equals(action)) {
            SleepAlarm.set(c, 0);
            Standby.press("home sleep tile", goAsync());
        } else {
            KeyReceiver.openMenu(c, null, place(i.getAction(), action, i.getStringExtra("section")));
        }
    }

    /** The place of the menu a request opens, null = the card (an action this app does not know too). */
    static String place(String intent, String action, String section) {
        if ("sleep_timer".equals(action)) return MenuSpec.GENERAL;
        if (action != null && !action.isEmpty()) return null;
        String place = MenuRequest.place(intent, section);
        return "manual_keystone".equals(place) ? MenuSpec.KEYSTONE : place;     // its screen opens from that page only
    }
}
