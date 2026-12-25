// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

/** The vendor's gmpf process of this connection died. Called once, on a binder thread: only post. */
public interface DeathListener {
    void onVendorDied();
}
