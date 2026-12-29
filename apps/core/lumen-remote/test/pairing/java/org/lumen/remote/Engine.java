// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote;

import android.content.Context;

import lumen.fake.Hooks;
import lumen.fake.Subject;
import lumen.fake.World;

/** The pairing of the module with the least that an app gives it. */
public final class Engine implements Subject {
    private static final RemoteHost HOST = new RemoteHost() {
        @Override public void remoteChanged(Context app) { Hooks.setupEvents++; }

        @Override public int promptGate(Context app) { return FREE; }

        @Override public boolean inStandby() { return false; }

        @Override public String[] remoteNames() { return World.remoteNames; }
    };

    @Override public void start() { RemotePairing.install(World.context(), HOST); }

    @Override public void pair() { RemotePairing.startPairing(World.context()); }

    @Override public String state() {
        RemoteState s = RemotePairing.state(World.context());
        return "connected=" + s.connected + " bonded=" + s.bonded + " mode=" + s.mode;
    }
}
