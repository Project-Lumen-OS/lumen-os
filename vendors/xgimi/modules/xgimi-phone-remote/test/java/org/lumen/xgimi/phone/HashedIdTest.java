// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.xgimi.phone;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/** What the phone learns of the projector. */
final class HashedIdTest {
    private static final String SALT = "org.lumen.control.vcontrol.pid:";

    @Test void theProjectorsNumberIsNotItsSerial() {
        String p = HashedId.of(SALT, "XHNTEST00001", 8);
        assertWithMessage("pid stable").that(HashedId.of(SALT, "XHNTEST00001", 8)).isEqualTo(p);
        assertWithMessage("pid is 16 hex").that(p.matches("[0-9A-F]{16}")).isTrue();
        assertWithMessage("pid differs per serial").that(p.equals(HashedId.of(SALT, "XHNTEST00002", 8))).isFalse();
        assertWithMessage("no serial").that(HashedId.of(SALT, "", 8)).isEqualTo("");
    }
}
