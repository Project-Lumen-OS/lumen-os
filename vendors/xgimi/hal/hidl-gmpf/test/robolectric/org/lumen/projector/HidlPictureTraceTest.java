// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import org.robolectric.annotation.Config;

/** The Z9X, the Dangbei D7X Pro, the RS 20 line and the T10, whose sliders and professional settings have a reset each. */
@Config(shadows = {FakeHwBinder.class, FakeHwParcel.class, FakeHwBlob.class})
public final class HidlPictureTraceTest extends PictureTrace {
    public HidlPictureTraceTest() { super(new HidlFamily(), "vendors/xgimi/hal/hidl-gmpf"); }

    @Override protected boolean oneReset() { return false; }
}
