// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.xgimi.phone;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** A stable id that does not reveal what it was made from: upper-case hex of SHA-256(salt + value), cut short. */
public final class HashedId {
    private HashedId() {}

    /** "" for an empty value. */
    public static String of(String salt, String value, int bytes) {
        if (value == null || value.isEmpty()) return "";
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest((salt + value).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().withUpperCase().formatHex(h, 0, Math.min(bytes, h.length));
        } catch (NoSuchAlgorithmException e) {
            return "";
        }
    }
}
