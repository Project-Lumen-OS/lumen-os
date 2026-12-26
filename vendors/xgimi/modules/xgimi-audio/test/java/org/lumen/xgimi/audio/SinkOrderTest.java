// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.xgimi.audio;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/** The order of the HAL sink. */
final class SinkOrderTest {
    @Test
    void aNewerDecisionWins() {
        SinkOrder o = new SinkOrder();
        int a = o.ticket(), b = o.ticket();
        assertWithMessage("tickets grow").that(b > a).isTrue();
        assertWithMessage("newer ticket goes").that(o.claim(b, 3, 3)).isTrue();
        assertWithMessage("older ticket after a newer one sent: dropped").that(!o.claim(a, 3, 3)).isTrue();
        assertWithMessage("newest sent").that(o.written()).isEqualTo(b);
        int c = o.ticket();
        assertWithMessage("decided for another route: dropped").that(!o.claim(c, 0, 3)).isTrue();
        assertWithMessage("a dropped ticket is not recorded").that(o.written()).isEqualTo(b);
        assertWithMessage("the same ticket twice: once")
                .that(o.claim(o.ticket(), 3, 3) && !o.claim(o.written(), 3, 3)).isTrue();
        SinkOrder u = new SinkOrder();
        assertWithMessage("unknown route (first report of the process) does not block")
                .that(u.claim(u.ticket(), 0, SinkOrder.ROUTE_UNKNOWN)).isTrue();
        SinkOrder w = new SinkOrder();
        int s = w.ticket();
        int t = w.ticket();
        assertWithMessage("a newer ticket that was dropped does not block an older valid one")
                .that(!w.claim(t, 0, 3) && w.claim(s, 3, 3)).isTrue();
    }
}
