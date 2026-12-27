// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import android.content.Context;
import android.content.Intent;
import android.util.Log;

import org.lumen.moduleapi.ModuleRows;
import org.lumen.parental.Door;
import org.lumen.parental.ParentalClient;
import org.lumen.system.ProjectorApp;
import org.lumen.ui.TvFocus;

import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * Where a module's page sends the user: the module's own screen or app, its row's page in the projector menu, and its
 * row pinned to the quick menu (the projector app adds it where the card has room and shows the card) or to a remote
 * key (Remote buttons waits for the key that is to run it). The menu's places go through the projector app's menu
 * request (lumen-system ProjectorApp, lumen-menu MenuRequest, signature permission SHOW_PANEL that this
 * platform-signed app holds: without it the broadcast never reached the projector app, so both pin buttons did
 * nothing), so the Store never writes the menu's own settings itself; Lumen Core has no call for them. An app starts through the child lock
 * (lumen-parental), as its tile in Lumen Home does.
 */
final class Opener {
    /** Lumen Home answers for the child lock, so the main thread does not wait for it. */
    static Executor door = Executors.newSingleThreadExecutor(r -> new Thread(r, "lumen-store-door"));

    private Opener() {}

    /** Runs OPEN, PIN_QUICK or PIN_KEY for an installed module; false when there is nowhere to go. */
    static boolean run(Context c, Actions.Action a, ModulePackage mp) {
        if (a == Actions.Action.OPEN) {
            Intent i = mp.open(c);
            if (i != null) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                if (mp.isApp() && !ParentalClient.open(c, mp.pkg())) {
                    door.execute(() -> ask(c, mp.pkg(), i));
                    return true;
                }
                if (start(c, i)) return true;
            }
        }
        ModuleRows.Row r = mp.row();
        if (a == Actions.Action.OPEN) return ProjectorApp.show(c, Actions.page(r == null ? null : r.section));
        return ProjectorApp.show(c, Actions.pin(a, mp.pkg(), mp.rows));
    }

    private static void ask(Context c, String pkg, Intent i) {
        Door answer = ParentalClient.door(c, pkg, i);
        Log.i(Engine.TAG, "the child lock says " + answer + " to " + pkg);
        if (answer == Door.OPEN) start(c, i);
        else if (answer == Door.UNKNOWN) TvFocus.toast(c, R.string.lumen_try_again, true);
    }

    private static boolean start(Context c, Intent i) {
        try {
            c.startActivity(i);
            return true;
        } catch (RuntimeException e) {
            Log.w(Engine.TAG, "open: " + e);
            return false;
        }
    }
}
