// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import org.robolectric.annotation.Config;

/** The Z9X HB and the Z6X Pro Flagship, which have a reset for each page of colours too. */
@Config(shadows = FakeServices.class)
public final class AidlPictureTraceTest extends PictureTrace {
    public AidlPictureTraceTest() { super(new AidlFamily(), "vendors/xgimi/hal/aidl-gmpf"); }

    @Override protected boolean oneReset() { return true; }
}
