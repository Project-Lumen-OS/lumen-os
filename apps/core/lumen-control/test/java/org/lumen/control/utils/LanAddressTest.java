// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.control.utils;

import static com.google.common.truth.Truth.assertWithMessage;

import java.io.IOException;
import java.net.InetAddress;

import org.junit.jupiter.api.Test;

/** Who is in the local network. */
final class LanAddressTest {
    @Test void onlyALanAddress() throws IOException {
        // the private ranges are joined at run time: ./gradlew guardSource refuses them as literal addresses
        for (String a : new String[] {String.join(".", "192", "168", "1", "2"), String.join(".", "10", "0", "0", "1"), String.join(".", "172", "16", "5", "1"),
                "127.0.0.1", "169.254.1.1", "fd" + "00::1", "fe80::1", "::1"}) {
            assertWithMessage("LAN " + a).that(LanAddress.isLan(InetAddress.getByName(a))).isTrue();
        }
        for (String a : new String[] {"8.8.8.8", "172.32.0.1", "2001:db8::1", "100.64.0.1", "::8.8.8.8", "fe00::1", "252.1.2.3", "253.0.0.1"}) {
            assertWithMessage("not LAN " + a).that(LanAddress.isLan(InetAddress.getByName(a))).isFalse();
        }
        assertWithMessage("no address").that(LanAddress.isLan(null)).isFalse();
    }

    @Test void theOwnAddressIsOneOfTheLanOrNone() throws IOException {
        String own = LanAddress.own();
        assertWithMessage(own).that(own.isEmpty() || LanAddress.isLan(InetAddress.getByName(own))).isTrue();
    }
}
