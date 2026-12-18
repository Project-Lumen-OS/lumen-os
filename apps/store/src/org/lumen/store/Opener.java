// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.util.Log;

import java.util.List;

import org.lumen.moduleapi.ModuleRows;

/**
 * Where a module's page sends the user: the module's own screen or app, its row's page in the projector menu, and its
 * row pinned to the quick menu (the projector app adds it where the card has room and shows the card) or to a remote
 * key (Remote buttons waits for the key that is to run it). The menu's places go through the projector app's menu
 * request (org.lumen.projector.action.SHOW_PANEL, lumen-menu MenuRequest, signature permission SHOW_PANEL that this
 * platform-signed app holds: without it the broadcast never reached the projector app, so both pin buttons did
 * nothing), so the Store never writes the menu's own settings itself; Lumen Core has no call for them.
 */
final class Opener {
    static final String SHOW_PANEL = "org.lumen.projector.action.SHOW_PANEL";
    static final String EXTRA_SECTION = "section";

    private Opener() {}

    /** Runs OPEN, PIN_QUICK or PIN_KEY for an installed module; false when there is nowhere to go. */
    static boolean run(Context c, Actions.Action a, ModulePackage mp) {
        if (a == Actions.Action.OPEN) {
            Intent i = mp.open(c);
            if (i != null) {
                try {
                    c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    return true;
                } catch (RuntimeException e) {
                    Log.w(Engine.TAG, "open: " + e);
                }
            }
        }
        ModuleRows.Row r = mp.row();
        if (a == Actions.Action.OPEN) return menu(c, Actions.page(r == null ? null : r.section));
        return menu(c, Actions.pin(a, mp.pkg(), mp.rows));
    }

    /** Asks the projector app to show a menu place. */
    static boolean menu(Context c, String place) {
        Intent i = new Intent(SHOW_PANEL);
        List<ResolveInfo> to = c.getPackageManager().queryBroadcastReceivers(i, 0);
        if (to.isEmpty() || to.get(0).activityInfo == null) return false;
        i.setPackage(to.get(0).activityInfo.packageName);
        if (place != null) i.putExtra(EXTRA_SECTION, place);
        try {
            c.sendBroadcast(i);
            return true;
        } catch (RuntimeException e) {
            Log.w(Engine.TAG, "menu " + place + ": " + e);
            return false;
        }
    }
}
