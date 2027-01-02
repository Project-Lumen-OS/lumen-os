// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import java.util.Arrays;
import java.util.Collection;
import java.util.Map;

import org.junit.runner.RunWith;
import org.lumen.menu.FeatureId;
import org.robolectric.ParameterizedRobolectricTestRunner;
import org.robolectric.annotation.Config;

/** The menus of the Z9X HB, on its own unit and on the two sisters that its image runs on too, and of the two Z6X. */
@RunWith(ParameterizedRobolectricTestRunner.class)
@Config(qualifiers = "w1920dp-h1080dp-mdpi", shadows = FakeServices.class)
public final class AidlLiveMenusTest extends LiveMenus {
    private static final FeatureId[] ONLY_G0130 = {FeatureId.BOOST, FeatureId.PICTURE_COLOR_TEMP, FeatureId.PICTURE_CUSTOM_NEW, FeatureId.PICTURE_CUSTOM_BASE,
            FeatureId.PICTURE_CUSTOM_DELETE};
    /** What the stock of each has not: model_features.tsv. */
    private static final Map<String, FeatureId[]> WITHOUT = Map.of("G0130", new FeatureId[] {FeatureId.PICTURE_ANTI_RBE}, "G0118", ONLY_G0130, "G0148", ONLY_G0130,
            "G0147", new FeatureId[0], "G0113", new FeatureId[0]);

    @ParameterizedRobolectricTestRunner.Parameters(name = "{1}")
    public static Collection<Object[]> units() {
        return Arrays.asList(new Object[][] {{"g0130", "G0130"}, {"g0130", "G0118"}, {"g0130", "G0148"}, {"g0147", "G0147"}, {"g0113", "G0113"}});
    }

    private final String unit;

    public AidlLiveMenusTest(String code, String unit) {
        super(new AidlFamily(unit), code);
        this.unit = unit;
    }

    @Override FeatureId[] sisters() { return WITHOUT.get(unit); }
}
