// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Hands the Store an entitlement for this unit (Entitlement): action {@link #ACTION}, the token in extra
 * {@link #EXTRA_TOKEN}. The Store keeps it only when the Lumen module key signed it for this unit and it has not expired
 * (Engine.entitle), so the sender needs no trust of its own; the manifest still takes it only from a sender holding
 * INSTALL_PACKAGES (the shell, the image's privileged apps), never from an ordinary app.
 */
public final class EntitleReceiver extends BroadcastReceiver {
    static final String ACTION = "org.lumen.store.action.ENTITLE";
    static final String EXTRA_TOKEN = "token";

    @Override
    public void onReceive(Context c, Intent i) {
        String token = i == null || !ACTION.equals(i.getAction()) ? null : i.getStringExtra(EXTRA_TOKEN);
        if (token == null) return;
        PendingResult result = goAsync();
        Engine.get(c).entitle(token, result::finish);
    }
}
