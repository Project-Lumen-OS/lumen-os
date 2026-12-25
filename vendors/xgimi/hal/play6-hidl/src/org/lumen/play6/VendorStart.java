// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.play6;

import android.content.Context;

/** The door to {@link BootHandshake}, which stays as it was proven on the projector. */
public final class VendorStart {
    private VendorStart() {}

    /** The stock boot handshake on its own thread, once per process. */
    public static void run(Context c) { BootHandshake.start(c); }
}
