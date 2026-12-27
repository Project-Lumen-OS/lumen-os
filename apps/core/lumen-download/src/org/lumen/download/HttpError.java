// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.download;

import java.io.IOException;

/** An HTTP answer other than the one asked for, with its status code. */
public final class HttpError extends IOException {
    public final int code;

    public HttpError(int code, String msg) {
        super(msg);
        this.code = code;
    }

    /** The file is not on the server, and asking again does not bring it. */
    public boolean gone() { return code == 404 || code == 410; }
}
