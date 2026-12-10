// SPDX-License-Identifier: GPL-3.0-only
// ClipGuard by FenceMan (AVS Forum; github.com/peterbiancardi-fenceman/ClipGuard-Media-Player). This module is a port of
// the DBLE model of ClipGuard (unplugged-VideoRenderer Source/ClipGuard.h, branch clipguard-media-player) for Lumen OS,
// used with his permission under the GNU General Public License version 3 (LICENSE and NOTICE in this folder).
package org.lumen.module.clipguard;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** After a boot the chosen mode runs again (off by default: nothing starts). */
public final class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(i.getAction()) && GuardService.mode(c) != Guard.Mode.OFF) GuardService.apply(c);
    }
}
