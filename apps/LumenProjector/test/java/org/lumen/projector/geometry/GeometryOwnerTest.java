// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import static com.google.common.truth.Truth.assertThat;
import static org.lumen.projector.geometry.GeometryOwner.Tool.CORNERS;
import static org.lumen.projector.geometry.GeometryOwner.Tool.ZOOM;

import org.junit.jupiter.api.Test;

/** One geometry card at a time: the last one that opened owns the motors until it closes. */
public final class GeometryOwnerTest {
    @Test
    public void aCardThatWasReplacedDoesNotCloseTheNewOne() {
        Object zoom = new Object(), corners = new Object();
        assertThat(GeometryOwner.busy()).isFalse();
        GeometryOwner.opened(ZOOM, zoom);
        assertThat(GeometryOwner.isOpen(ZOOM)).isTrue();
        GeometryOwner.opened(CORNERS, corners);
        GeometryOwner.closed(zoom);                                     // its window goes after the new one came
        assertThat(GeometryOwner.holds(corners)).isTrue();
        assertThat(GeometryOwner.isOpen(ZOOM)).isFalse();
        GeometryOwner.closed(corners);
        assertThat(GeometryOwner.busy()).isFalse();
    }
}
