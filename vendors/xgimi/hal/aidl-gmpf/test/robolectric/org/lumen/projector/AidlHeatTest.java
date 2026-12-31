// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import org.robolectric.annotation.Config;

/** The guard over the heat of the Z9X HB line, of whose Z6X Pro Flagship the words were read. */
@Config(shadows = FakeServices.class)
public final class AidlHeatTest extends HeatSession {
    public AidlHeatTest() { super(new AidlFamily(), "g0147", "Temperature 1(callback)"); }

    @Override public void says(int type, String text) { FakeServices.heatEvent(type, text); }
}
