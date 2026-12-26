/*
 * Copyright (C) 2026 Lumen OS
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.lumen.airplay;

import static com.google.common.truth.Truth.assertThat;
import static org.lumen.airplay.NetworkAddresses.Change.FIRST;
import static org.lumen.airplay.NetworkAddresses.Change.OTHER;
import static org.lumen.airplay.NetworkAddresses.Change.SAME;

import org.junit.jupiter.api.Test;

/** Only another address is a reason to announce the projector again. */
final class NetworkAddressesTest {
    private final NetworkAddresses<String> a = new NetworkAddresses<>();

    @Test void theFirstLookIsTheOneAtTheStart() {
        assertThat(a.any()).isFalse();
        a.put("wifi", "wlan0:192.0.2.7,");
        assertThat(a.any()).isTrue();
        assertThat(a.look()).isEqualTo(FIRST);
        assertThat(a.look()).isEqualTo(SAME);
        a.clear();
        assertThat(a.any()).isFalse();
        assertThat(a.look()).isEqualTo(FIRST);
    }

    @Test void theOrderOfTheNetworksSaysNothing() {
        a.put("wifi", "wlan0:192.0.2.7,");
        a.put("cable", "eth0:192.0.2.8,");
        a.look();
        a.remove("wifi");
        a.put("wifi", "wlan0:192.0.2.7,");
        assertThat(a.look()).isEqualTo(SAME);
        a.put("cable", "eth0:192.0.2.9,");
        assertThat(a.look()).isEqualTo(OTHER);
        a.remove("cable");
        assertThat(a.look()).isEqualTo(OTHER);
        a.remove("wifi");
        assertThat(a.look()).isEqualTo(OTHER);
        assertThat(a.any()).isFalse();
    }
}
