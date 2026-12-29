// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.remote;

import android.content.Context;
import android.os.SystemProperties;

import org.lumen.projector.setup.SetupState;
import org.lumen.remote.RemoteHost;

/**
 * What of this app keeps the reminder of the remote off the picture: nothing. There is no standby with the display on, no HDMI-CEC wake, no
 * cover of an eye protection and no auto keystone on this projector.
 */
public final class JmgoRemoteHost implements RemoteHost {
    @Override public void remoteChanged(Context app) { SetupState.remote(app); }

    @Override public int promptGate(Context app) { return FREE; }

    @Override public boolean inStandby() { return false; }

    /** The stock pairs by these names, "RemoteControl,JMGO Controller" on the KD11CN. */
    @Override public String[] remoteNames() { return SystemProperties.get("jmgo.value.btRemoteName", "").split(","); }
}
