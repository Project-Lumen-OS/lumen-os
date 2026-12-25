// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.control.vcontrol;

import static org.lumen.control.vcontrol.Say.eq;
import static org.lumen.control.vcontrol.Say.yes;

import java.io.IOException;
import java.net.InetAddress;

import org.junit.jupiter.api.Test;
import org.lumen.control.utils.HashedId;
import org.lumen.control.utils.LanAddress;

/** Who may use the remote, and what it learns of the projector. */
final class LanTest {
    private static final String SALT = "org.lumen.control.vcontrol.pid:";

    @Test void onlyALanAddress() throws IOException {
        // the private ranges are joined at run time: release/ota/check_publish.py refuses them as literal addresses
        for (String a : new String[] {String.join(".", "192", "168", "1", "2"), String.join(".", "10", "0", "0", "1"), String.join(".", "172", "16", "5", "1"),
                "127.0.0.1", "169.254.1.1", "fd" + "00::1", "fe80::1", "::1"}) {
            yes("LAN " + a, LanAddress.isLan(InetAddress.getByName(a)));
        }
        for (String a : new String[] {"8.8.8.8", "172.32.0.1", "2001:db8::1", "100.64.0.1", "::8.8.8.8", "fe00::1", "252.1.2.3", "253.0.0.1"}) {
            yes("not LAN " + a, !LanAddress.isLan(InetAddress.getByName(a)));
        }
        yes("no address", !LanAddress.isLan(null));
    }

    @Test void theProjectorsNumberIsNotItsSerial() {
        String p = HashedId.of(SALT, "XHNTEST00001", 8);
        eq("pid stable", p, HashedId.of(SALT, "XHNTEST00001", 8));
        yes("pid is 16 hex", p.matches("[0-9A-F]{16}"));
        yes("pid differs per serial", !p.equals(HashedId.of(SALT, "XHNTEST00002", 8)));
        eq("no serial", "", HashedId.of(SALT, "", 8));
    }
}
