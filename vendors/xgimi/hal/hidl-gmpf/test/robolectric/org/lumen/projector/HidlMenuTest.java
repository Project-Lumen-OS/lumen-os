// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import org.junit.Test;
import org.robolectric.annotation.Config;

/** The menu of the Z9X, recorded: menu/g0082.txt. */
@Config(shadows = {FakeHwBinder.class, FakeHwParcel.class, FakeHwBlob.class})
public final class HidlMenuTest extends MenuTrace {
    public HidlMenuTest() { super(new HidlFamily()); }

    @Override @Test public void everyRowAsRecorded() throws Exception { compare("g0082", "vendors/xgimi/hal/hidl-gmpf/test/menu/g0082.txt"); }
}
