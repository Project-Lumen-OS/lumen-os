// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.Test;

/** How the game menu moves: what is focused grows in 300 ms while the element before it falls, and then nothing is drawn again. */
final class GmMotionTest {
    private static final long T = 5_000_000;

    private static GmMotion resting() {
        GmMotion m = new GmMotion(GmItem.LAT, T - 10_000);
        m.entered(T - 10_000);
        return m;
    }

    @Test void theMenuComesInOnce() {
        GmMotion m = new GmMotion(GmItem.LAT, T);
        m.entered(T);
        assertThat(m.toEnter(T)).isEqualTo(1f);
        assertThat(m.toEnter(T + 100)).isGreaterThan(m.toEnter(T + 200));
        assertThat(m.toEnter(T + 340)).isEqualTo(0f);
        assertThat(m.running(T + 399)).isTrue();
        assertThat(m.running(T + 400)).isFalse();
    }

    @Test void theFocusGrowsWhereItGoesAndFallsWhereItWas() {
        GmMotion m = resting();
        assertThat(m.focus(GmItem.LAT, T)).isEqualTo(1f);
        assertThat(m.focus(GmItem.VRR, T)).isEqualTo(0f);
        m.focusMoved(GmItem.LAT, GmItem.VRR, T);
        assertThat(m.focused()).isEqualTo(GmItem.VRR);
        assertThat(m.focus(GmItem.VRR, T)).isEqualTo(0f);
        assertThat(m.focus(GmItem.LAT, T)).isEqualTo(1f);
        assertThat(m.focus(GmItem.VRR, T + 150)).isWithin(1e-6f).of(0.875f);
        assertThat(m.focus(GmItem.LAT, T + 150)).isWithin(1e-6f).of(0.125f);
        assertThat(m.running(T + 150)).isTrue();
        assertThat(m.focus(GmItem.VRR, T + 300)).isEqualTo(1f);
        assertThat(m.focus(GmItem.LAT, T + 300)).isEqualTo(0f);
        assertThat(m.running(T + 320)).isFalse();
    }

    /** Back before the fall is over: the element grows anew, and the other one falls. */
    @Test void theFocusCanTurnBack() {
        GmMotion m = resting();
        m.focusMoved(GmItem.LAT, GmPreset.COMPETE, T);
        m.focusMoved(GmPreset.COMPETE, GmItem.LAT, T + 60);
        assertThat(m.focused(GmItem.LAT)).isTrue();
        assertThat(m.focused(GmPreset.COMPETE)).isFalse();
        assertThat(m.focus(GmItem.LAT, T + 60)).isEqualTo(0f);
        assertThat(m.focus(GmItem.LAT, T + 360)).isEqualTo(1f);
        assertThat(m.focus(GmPreset.COMPETE, T + 360)).isEqualTo(0f);
    }

    /** The row with the focus is lit at once when the popup opens, and fades only on its way to another row. */
    @Test void theLightOfAPopupGoesFromRowToRow() {
        GmMotion m = resting();
        m.popup(T);
        assertThat(m.toPopup(T)).isEqualTo(1f);
        assertThat(m.toPopup(T + 260)).isEqualTo(0f);
        assertThat(m.row(2, 2, T)).isEqualTo(1f);
        assertThat(m.row(1, 2, T)).isEqualTo(0f);
        m.rowMoved(2, T + 1_000);
        assertThat(m.row(3, 3, T + 1_000)).isEqualTo(0f);
        assertThat(m.row(2, 3, T + 1_000)).isEqualTo(1f);
        assertThat(m.row(3, 3, T + 1_100) + m.row(2, 3, T + 1_100)).isWithin(1e-6f).of(1f);
        assertThat(m.row(0, 3, T + 1_100)).isEqualTo(0f);
        assertThat(m.running(T + 1_219)).isTrue();
        assertThat(m.running(T + 1_220)).isFalse();
        assertThat(m.row(3, 3, T + 1_200)).isEqualTo(1f);
        m.popup(T + 2_000);
        assertThat(m.row(3, 3, T + 2_000)).isEqualTo(1f);
        assertThat(m.row(2, 3, T + 2_000)).isEqualTo(0f);
    }

    /** One row only, or a wrap onto itself: it stays lit. */
    @Test void aRowThatTheFocusDoesNotLeaveStaysLit() {
        GmMotion m = resting();
        m.popup(T);
        m.rowMoved(0, T + 500);
        assertThat(m.row(0, 0, T + 500)).isEqualTo(1f);
    }
}
