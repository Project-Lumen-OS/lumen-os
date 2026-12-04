// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.photos;

import java.io.IOException;
import java.io.InputStream;

/**
 * The few HTTPS calls of the Gallery screensaver's daily refresh ({@link GalleryRefresh}: Unsplash, Wikimedia
 * Commons), behind one interface so the host test can answer them; the projector uses {@link UrlHttp}.
 * {@code headers}: request headers as name, value pairs.
 */
interface Http {
    final class Reply {
        final int code;
        final String body;

        Reply(int code, String body) {
            this.code = code;
            this.body = body == null ? "" : body;
        }

        boolean ok() {
            return code >= 200 && code < 300;
        }
    }

    Reply get(String url, String... headers) throws IOException;

    /** The bytes of {@code url} (a photo); the caller closes the stream. Throws on any answer but 200. */
    InputStream open(String url, String... headers) throws IOException;
}
