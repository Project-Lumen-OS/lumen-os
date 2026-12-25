// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import org.lumen.hdmi.RelinkSession;
import org.robolectric.annotation.Config;

/** The HDMI mode of the inputs of the Z9X, the RS 20 line and the T10. */
@Config(shadows = {FakeHwBinder.class, FakeHwParcel.class, FakeHwBlob.class}, instrumentedPackages = RelinkSession.OWN_CLASSES)
public final class HidlRelinkTest extends RelinkTrace {
    public HidlRelinkTest() { super(new HidlFamily(), "g0082", "660", "698"); }
}
