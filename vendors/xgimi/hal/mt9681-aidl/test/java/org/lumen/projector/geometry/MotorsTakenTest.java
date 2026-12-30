// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.lumen.menu.FeatureId;
import org.lumen.projector.geometry.GeometryOwner.Tool;
import org.lumen.projector.panel.Mt9681Rules;
import org.lumen.projector.parts.zoom.MovingVendor;

/** An auto keystone runs the focus and the zoom motor by itself: nothing starts under it, and it starts under nothing. */
public final class MotorsTakenTest {
    private static final String KEYSTONE = "autoKeystone[]";

    private final MovingVendor vendor = new MovingVendor();

    @AfterEach
    public void free() {
        GeometryOwner.keystone(() -> false);
        GeometryOwner.closed(this);
    }

    @Test
    public void theMenuMovesNothingUnderAnAutoKeystone() {
        assertThat(Mt9681Rules.taken(FeatureId.ZOOM)).isNull();
        GeometryOwner.keystone(() -> true);                             // the vendor started it by itself
        for (FeatureId f : new FeatureId[] {FeatureId.ZOOM, FeatureId.ZOOM_SHIFT, FeatureId.ZOOM_MOVE, FeatureId.ZOOM_MEMORY, FeatureId.KEYSTONE_MANUAL,
                FeatureId.KEYSTONE_ROTATION, FeatureId.KEYSTONE_RESTORE, FeatureId.KEYSTONE_AK_NOW, FeatureId.FOCUS_MANUAL, FeatureId.FOCUS_AF_NOW}) {
            assertThat(Mt9681Rules.taken(f)).isEqualTo("lumen_auto_keystone_is_running_try");
        }
        assertThat(Mt9681Rules.taken(FeatureId.PICTURE_MODE)).isNull();
    }

    @Test
    public void aLensOnItsWayToAStoredPositionIsNamed() {
        GeometryOwner.take(Tool.MEMORY, this);
        assertThat(Mt9681Rules.taken(FeatureId.FOCUS_MANUAL)).isEqualTo("lm_moving");
    }

    @Test
    public void anAutoKeystoneWaitsForThePageThatIsOpen() throws Exception {
        GeometryOwner.opened(Tool.FOCUS, this);
        assertThat(GeometrySequences.autoKeystoneIfFree(vendor.hal)).isEqualTo(GeometrySequences.AK_TAKEN);
        assertThat(GeometrySequences.screenFitIfFree(vendor.hal)).isEqualTo(GeometrySequences.AK_TAKEN);
        assertThat(vendor.sent).isEmpty();
        GeometryOwner.closed(this);
        GeometrySequences.autoKeystoneIfFree(vendor.hal);
        assertThat(vendor.sent).containsExactly(KEYSTONE);
        assertThat(GeometryOwner.busy()).isFalse();
    }
}
