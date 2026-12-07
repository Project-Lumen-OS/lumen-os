// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.shark;

/** A shark call that did not reach the HAL or got no answer (no service, transact failed, bad reply). */
public final class SharkException extends Exception {
    public SharkException(String message) {
        super(message);
    }

    public SharkException(String message, Throwable cause) {
        super(message, cause);
    }
}
