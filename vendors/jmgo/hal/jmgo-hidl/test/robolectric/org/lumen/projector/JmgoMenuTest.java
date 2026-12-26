// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;

import android.app.Application;

import java.util.Collection;
import java.util.Set;
import java.util.TreeSet;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.Model;
import org.lumen.projector.panel.JmgoFeatures;
import org.robolectric.ParameterizedRobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The menu of every model with this adapter and the adapter under it speak of the same rows. */
@RunWith(ParameterizedRobolectricTestRunner.class)
@Config(sdk = 34)
public final class JmgoMenuTest {
    private final Application app = RuntimeEnvironment.getApplication();
    private final Model model;

    @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
    public static Collection<Object[]> models() { return Model.on("vendors/jmgo/hal/jmgo-hidl"); }

    public JmgoMenuTest(String code) { model = Model.of(code); }

    @Test public void theMenuAndTheAdapterNameTheSameRows() {
        Set<FeatureId> named = new TreeSet<>();
        for (FeatureId f : model.menu.features()) if (!f.own()) named.add(f);
        assertThat(named).containsExactlyElementsIn(new JmgoFeatures(app).implemented());
    }

    /** What nobody has proven stays off: no motor, no camera, no eye protection that might miss somebody, no light above the stock's table, no white balance, no EDID. */
    @Test public void noRowMovesAMotorOrPromisesAnEyeProtection() {
        assertThat(model.menu.problems()).isEmpty();
        for (FeatureId f : new FeatureId[] {FeatureId.EYE, FeatureId.FOCUS_MANUAL, FeatureId.FOCUS_AF_NOW, FeatureId.ZOOM, FeatureId.ZOOM_MOVE, FeatureId.KEYSTONE_MANUAL,
                FeatureId.PICTURE_IRIS, FeatureId.BOOST, FeatureId.PICTURE_WB, FeatureId.HDMI_EDID}) assertThat(model.menu.has(f)).isFalse();
    }

    @Test public void theProjectionStandsOnThePageOfTheKeystoneAndThePictureOnItsOwn() {
        assertThat(model.spec.rowsOf(MenuSpec.KEYSTONE)).containsExactly(FeatureId.PROJECTION_MODE, FeatureId.PROJECTION_REAR).inOrder();
        assertThat(model.spec.rowsOf(MenuSpec.PICTURE)).containsAtLeast(FeatureId.PICTURE_MODE, FeatureId.PICTURE_SETTINGS).inOrder();
        assertThat(model.spec.hasSection(MenuSpec.EYE)).isFalse();
        assertThat(model.spec.hasSection(MenuSpec.SOUND)).isTrue();
    }
}
