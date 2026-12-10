// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** After a restart and after the Store itself was updated: the daily check is scheduled. */
public final class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        UpdateJob.schedule(c);
    }
}
