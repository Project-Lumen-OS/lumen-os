// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.remote;

import android.content.Context;

import org.lumen.projector.Family;
import org.lumen.projector.ak.AkOverlay;
import org.lumen.projector.cec.HdmiWake;
import org.lumen.projector.power.PowerActions;
import org.lumen.projector.power.StandbyState;
import org.lumen.projector.setup.SetupState;
import org.lumen.remote.RemoteHost;

/**
 * The remote module's host in every projector app (apps/core/lumen-remote README): what Lumen Setup hears, and what
 * keeps the reminder of the remote and its battery notice away (a standby, a wake by an HDMI device, an auto keystone, the
 * curtain of a wake, the eye protection). The pairing itself is the shared RemotePairing.
 */
public final class ProjectorRemoteHost implements RemoteHost {
    @Override public void remoteChanged(Context app) { SetupState.remote(app); }

    @Override public int promptGate(Context app, boolean bondedCase) {
        if (inStandby()) return SKIP;
        if (bondedCase && HdmiWake.active()) return SKIP;    // woken by an HDMI device: the user may only watch
        if (AkOverlay.isActive() || PowerActions.covered() || Family.eyeCovered(app)) return LATER;
        return FREE;
    }

    @Override public boolean inStandby() {
        return StandbyState.isActive() || StandbyState.shutdownInFlight();
    }
}
