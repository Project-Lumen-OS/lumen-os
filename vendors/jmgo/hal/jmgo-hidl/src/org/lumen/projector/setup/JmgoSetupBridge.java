// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.setup;

import android.content.Context;
import android.os.Bundle;

import org.lumen.remote.RemotePairing;

/**
 * What Lumen Setup may ask on a JMGO projector: is the remote there, the name of the projector, the home screen. Lumen moves neither the focus nor the
 * keystone here (devices/kd11cn/README.md), so the setup has no step for them, and every question about them gets "unsupported".
 */
public final class JmgoSetupBridge extends SetupBridge {
    public JmgoSetupBridge() { super("LumenJmgoBridge"); }

    @Override protected boolean placesPicture() { return false; }

    @Override protected Bundle hardware(Context app, String method, String arg, Bundle x) {
        return "remote_state".equals(method) ? RemotePairing.state(app).bundle() : null;
    }
}
