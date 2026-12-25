// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.remote;

import android.content.Context;

import org.lumen.remote.RemoteHost;

/**
 * What of this app keeps the reminder of the remote off the picture: nothing. There is no standby with the display on, no HDMI-CEC wake, no
 * cover of an eye protection and no auto keystone on this projector, and Lumen Setup asks its app nothing yet.
 */
public final class JmgoRemoteHost implements RemoteHost {
    @Override public void remoteChanged(Context app) {}

    @Override public int promptGate(Context app, boolean bondedCase) { return FREE; }

    @Override public boolean inStandby() { return false; }
}
