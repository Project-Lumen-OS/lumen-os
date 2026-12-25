// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import java.util.Collection;

import org.junit.runner.RunWith;
import org.lumen.menu.Model;
import org.robolectric.ParameterizedRobolectricTestRunner;
import org.robolectric.annotation.Config;

/** The menus of the Z9X, the Dangbei D7X Pro, the RS 20 line and the T10. */
@RunWith(ParameterizedRobolectricTestRunner.class)
@Config(qualifiers = "w1920dp-h1080dp-mdpi", shadows = {FakeHwBinder.class, FakeHwParcel.class, FakeHwBlob.class})
public final class HidlLiveMenusTest extends LiveMenus {
    @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
    public static Collection<Object[]> models() { return Model.on("vendors/xgimi/hal/hidl-gmpf"); }

    public HidlLiveMenusTest(String code) { super(new HidlFamily(), code); }
}
