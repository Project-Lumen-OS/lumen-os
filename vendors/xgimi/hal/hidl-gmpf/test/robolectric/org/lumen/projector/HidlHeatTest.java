// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import org.robolectric.annotation.Config;

/** The guard over the heat of the Z9X, the RS 20 line and the T10. */
@Config(shadows = {FakeHwBinder.class, FakeHwParcel.class})
public final class HidlHeatTest extends HeatSession {
    public HidlHeatTest() { super(new HidlFamily(), "g0082", "432(pid, callback)", "440(pid, callback)"); }

    @Override public void says(int type, String text) { FakeHwBinder.heatEvent(type, text); }
}
