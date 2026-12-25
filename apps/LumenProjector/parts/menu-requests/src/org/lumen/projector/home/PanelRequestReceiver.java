// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.home;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import org.lumen.menu.MenuRequest;
import org.lumen.projector.Family;
import org.lumen.projector.Ui;
import org.lumen.projector.panel.QuickPanel;
import org.lumen.projector.power.PowerActions;
import org.lumen.projector.power.PowerKey;
import org.lumen.projector.power.StandbyState;
import org.lumen.projector.recents.RecentsActivity;
import org.lumen.system.FirstSetup;

/**
 * The menu requests of other apps on every projector: Lumen Home's Projector tiles, the old settings screens of
 * org.lumen.tvinput, Lumen Home and Settings > About, the Store's pins, and the actions of the remote's keys
 * (lumen-remote, sent by this app to itself). Explicit broadcast {@link MenuRequest#SHOW_PANEL} or one of
 * {@link MenuRequest#ours}, signature permission org.lumen.projector.permission.SHOW_PANEL. Extras (one of):
 * <ul>
 * <li>{@code section}: a place of the menu ({@link MenuRequest#homePlace}); none or an unknown one = the card;</li>
 * <li>{@code action}: a tile that is no page, {@link TileAction}.</li>
 * </ul>
 * Nothing here can reach a HAL code that the menu itself cannot.
 */
public final class PanelRequestReceiver extends BroadcastReceiver {
    private static final String TAG = "LumenPanel";

    @Override
    public void onReceive(Context ctx, Intent i) {
        try {
            if (i == null || !(MenuRequest.SHOW_PANEL.equals(i.getAction()) || MenuRequest.ours(i.getAction()))) return;
            if (!Family.modules().ours(ctx)) return;
            final Context app = ctx.getApplicationContext();
            final String action = i.getStringExtra("action");
            final String place = MenuRequest.place(i.getAction(), i.getStringExtra("section"));
            Ui.main().post(() -> handle(app, action, place));
        } catch (Throwable t) {
            Log.w(TAG, "SHOW_PANEL: " + t);
        }
    }

    private static void handle(Context app, String action, String place) {
        try {
            String no = TileAction.refused(action, StandbyState.isActive(), StandbyState.msSinceWake());
            if (no != null) {
                Log.i(TAG, "SHOW_PANEL " + (action != null ? action : place) + " ignored: " + no);
                return;
            }
            if (action == null || action.isEmpty()) {
                QuickPanel.show(app, place);
                return;
            }
            switch (action) {
                case TileAction.AUTOFOCUS:
                    // as the focus key, with its gates; no note and no test picture over the eye protection
                    if (!Family.eyeCovered(app)) Family.keys().autofocus(app);
                    return;
                case TileAction.SLEEP:
                    PowerActions.sleep("Lumen Home tile");
                    return;
                case TileAction.SLEEP_TIMER:
                    PowerKey.showTimer(app);
                    return;
                case TileAction.RECENTS:
                    if (FirstSetup.done(app)) RecentsActivity.open(app);
                    return;
                default:
                    Log.w(TAG, "SHOW_PANEL: unknown action " + action);
            }
        } catch (Throwable t) {
            Log.w(TAG, "SHOW_PANEL " + action + "/" + place + ": " + t);
        }
    }
}
