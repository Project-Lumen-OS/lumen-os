// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.qr;

import io.nayuki.qrcodegen.QrCode;
import io.nayuki.qrcodegen.QrSegment;

import java.nio.charset.StandardCharsets;
import java.util.List;

/** The code of a text: bytes with error correction M, and no finer than version 10 (213 bytes), which a phone still reads off a wall. Any thread. */
public final class QrCodes {
    private static final int FINEST = 10;

    private QrCodes() {}

    /** Throws an IllegalArgumentException for a text that is too long. */
    public static QrCode of(String text) {
        return QrCode.encodeSegments(List.of(QrSegment.makeBytes(text.getBytes(StandardCharsets.UTF_8))), QrCode.Ecc.MEDIUM, QrCode.MIN_VERSION, FINEST, -1, false);
    }
}
