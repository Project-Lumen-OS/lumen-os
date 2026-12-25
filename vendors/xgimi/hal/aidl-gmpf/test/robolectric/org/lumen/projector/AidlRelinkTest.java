// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import org.lumen.hdmi.RelinkSession;
import org.robolectric.annotation.Config;

/** The HDMI mode of the inputs of the Z9X HB and the Z6X Pro Flagship. */
@Config(shadows = FakeServices.class, instrumentedPackages = RelinkSession.OWN_CLASSES)
public final class AidlRelinkTest extends RelinkTrace {
    public AidlRelinkTest() { super(new AidlFamily(), "g0130", "GmTv 40", "GmTv 3"); }
}
