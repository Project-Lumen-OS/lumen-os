// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.tv;

/** A setting that was not read or not taken: no service, another version of it, a lost call, a refusal. */
public final class TvException extends Exception {
    public TvException(String message) { super(message); }

    public TvException(String message, Throwable cause) { super(message, cause); }
}
