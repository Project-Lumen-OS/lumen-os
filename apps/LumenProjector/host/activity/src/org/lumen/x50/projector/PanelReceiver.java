// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;
import org.lumen.menu.MenuRequest;
import org.lumen.menu.MenuSpec;
import org.lumen.projector.power.PowerActions;
import org.lumen.projector.power.PowerKey;
import org.lumen.projector.recents.RecentsActivity;
import org.lumen.system.FirstSetup;

/**
 * The menu requests of other apps on this family, as the core's home.PanelRequestReceiver: {@link MenuRequest#SHOW_PANEL}
 * of Lumen Home, the old settings screens and the Store, and the actions of the remote's keys (lumen-remote, sent by this
 * app to itself). Guarded by org.lumen.projector.permission.SHOW_PANEL (signature, defined by this app). Extra "section"
 * is a place of the menu ({@link MenuRequest#homePlace}); it opens past the eye cover rule ({@link EyeCover}) of
 * KeyReceiver.openMenu. Extra "action" is a tile of Home: "autofocus" = the remote's focus key, "lamp_standby" (Home's
 * Sleep) = the normal standby as the power key (this family has no lamp-only standby), "sleep_timer" = the sleep timer,
 * "recents" = the recent apps.
 */
public final class PanelReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if (i == null || !App.isX50()) return;
        if (!MenuRequest.SHOW_PANEL.equals(i.getAction()) && !MenuRequest.ours(i.getAction())) return;
        String action = i.getStringExtra("action");
        Log.i(App.TAG, "panel request: " + i.getAction() + " " + action + "/" + i.getStringExtra("section"));
        if ("autofocus".equals(action)) {
            if (EyeCover.allows(c, "auto focus")) KeyReceiver.autoFocus(c, true);
        } else if ("lamp_standby".equals(action)) {
            PowerActions.sleep("Lumen Home tile");
        } else if ("sleep_timer".equals(action)) {
            PowerKey.showTimer(c);
        } else if ("recents".equals(action)) {
            if (FirstSetup.done(c)) RecentsActivity.open(c);
        } else {
            KeyReceiver.openMenu(c, place(i.getAction(), action, i.getStringExtra("section")));
        }
    }

    /** The place of the menu a request opens, null = the card (an action this app does not know too). */
    static String place(String intent, String action, String section) {
        if (action != null && !action.isEmpty()) return null;
        String place = MenuRequest.place(intent, section);
        return "manual_keystone".equals(place) ? MenuSpec.KEYSTONE : place;     // its screen opens from that page only
    }
}
