// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;

import android.app.Application;

import java.util.Set;
import java.util.TreeSet;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.Model;
import org.lumen.projector.device.BatteryFacts;
import org.lumen.projector.panel.JmgoFeatures;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The menu of the KD11CN and the adapter under it speak of the same rows. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class JmgoMenuTest {
    private final Application app = RuntimeEnvironment.getApplication();
    private final Model model = Model.of("kd11cn");

    @Test public void theMenuAndTheAdapterNameTheSameRows() {
        Set<FeatureId> named = new TreeSet<>();
        for (FeatureId f : model.menu.features()) if (!f.own()) named.add(f);
        assertThat(named).containsExactlyElementsIn(new JmgoFeatures(app).implemented());
    }

    /** What nobody has proven stays off: no motor, no camera, no eye protection that might miss somebody, and no light above the stock's table. */
    @Test public void noRowMovesAMotorOrPromisesAnEyeProtection() {
        assertThat(model.menu.problems()).isEmpty();
        for (FeatureId f : new FeatureId[] {FeatureId.EYE, FeatureId.FOCUS_MANUAL, FeatureId.FOCUS_AF_NOW, FeatureId.ZOOM, FeatureId.ZOOM_MOVE, FeatureId.KEYSTONE_MANUAL,
                FeatureId.PICTURE_IRIS, FeatureId.BOOST}) assertThat(model.menu.has(f)).isFalse();
    }

    @Test public void theProjectionStandsOnThePageOfTheKeystone() {
        assertThat(model.spec.rowsOf(MenuSpec.KEYSTONE)).containsExactly(FeatureId.PROJECTION_MODE, FeatureId.PROJECTION_REAR).inOrder();
        assertThat(model.spec.hasSection(MenuSpec.PICTURE)).isFalse();
        assertThat(model.spec.hasSection(MenuSpec.EYE)).isFalse();
        assertThat(model.spec.hasSection(MenuSpec.SOUND)).isTrue();
    }

    @Test public void itHasNoBattery() { assertThat(Family.battery()).isEqualTo(BatteryFacts.NONE); }
}
