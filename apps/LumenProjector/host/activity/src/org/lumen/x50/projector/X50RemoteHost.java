// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import org.lumen.projector.Family;
import org.lumen.projector.ak.AkScreen;
import org.lumen.projector.cec.HdmiWake;
import org.lumen.remote.RemoteHost;
import org.lumen.remote.RemotePairing;

/**
 * The remote module's host in the X50 family and RS30 app (apps/core/lumen-remote README): the remote state goes to
 * Lumen Setup as a SETUP_STATE "remote" event (the fields of the Setup bridge's remote_state; this app defines
 * SETUP_BRIDGE, Setup's receiver needs the sender to hold it), and its blockers of the reminder: a wake by an HDMI device,
 * the cover of the eye protection, which is an activity of LumenEyeGuard that every overlay window lies above, and an auto
 * keystone, whose camera reads the pattern on the wall. This app has no standby screen.
 */
final class X50RemoteHost implements RemoteHost {
    static final String SETUP_PKG = "org.lumen.setup";
    static final String ACTION_SETUP_STATE = "org.lumen.projector.action.SETUP_STATE";

    @Override public void remoteChanged(Context app) {
        Bundle e = RemotePairing.state(app).bundle();
        e.remove("ok");
        e.putString("what", "remote");
        app.sendBroadcast(new Intent(ACTION_SETUP_STATE).setPackage(SETUP_PKG)
                .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY).putExtras(e));
    }

    @Override public int promptGate(Context app, boolean bondedCase) {
        if (bondedCase && HdmiWake.active()) return SKIP;            // woken by an HDMI device: the user may only watch
        return Family.eyeCovered(app) || AkScreen.isActive() ? LATER : FREE;
    }

    @Override public boolean inStandby() {
        return false;
    }
}
