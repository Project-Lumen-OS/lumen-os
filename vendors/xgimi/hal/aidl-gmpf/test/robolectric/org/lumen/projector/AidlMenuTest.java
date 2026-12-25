// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import org.junit.Test;
import org.robolectric.annotation.Config;

/** The menu of the Z9X HB, recorded: menu/g0130.txt. */
@Config(shadows = FakeServices.class)
public final class AidlMenuTest extends MenuTrace {
    public AidlMenuTest() { super(new AidlFamily()); }

    @Override @Test public void everyRowAsRecorded() throws Exception { compare("g0130", "vendors/xgimi/hal/aidl-gmpf/test/menu/g0130.txt"); }
}
