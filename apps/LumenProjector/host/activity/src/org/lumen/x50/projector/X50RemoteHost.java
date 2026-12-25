// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import org.lumen.projector.cec.HdmiWake;
import org.lumen.projector.sys.BootReason;
import org.lumen.remote.RemoteHost;
import org.lumen.remote.RemotePairing;

/**
 * The remote module's host in the X50 family and RS30 app (apps/core/lumen-remote README): the remote state goes to
 * Lumen Setup as a SETUP_STATE "remote" event (the fields of the Setup bridge's remote_state; this app defines
 * SETUP_BRIDGE, Setup's receiver needs the sender to hold it), the boot reason rule of every model, and one blocker of
 * its own for the remote-lost prompt, a wake by an HDMI device (this app has no standby screen or full-screen overlay
 * of its own; eye protection is the separate LumenEyeGuard app, whose window the overlay host sees).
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

    @Override public String unattendedBootReason() {
        return BootReason.unattended(
                android.os.SystemProperties.get("sys.boot.reason", ""),
                android.os.SystemProperties.get("sys.boot.reason.last", ""),
                android.os.SystemProperties.get("persist.sys.boot.reason", ""),
                android.os.SystemProperties.get("ro.boot.bootreason", ""));
    }

    @Override public int promptGate(Context app, boolean bondedCase) {
        return bondedCase && HdmiWake.active() ? SKIP : FREE;            // woken by an HDMI device: the user may only watch
    }

    @Override public boolean inStandby() {
        return false;
    }
}
