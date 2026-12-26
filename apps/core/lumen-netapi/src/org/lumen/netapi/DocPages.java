// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.netapi;

import static org.lumen.netapi.Answers.notFound;

import java.util.LinkedHashMap;
import java.util.Map;

/** The documentation that the projector serves itself, open to everybody. */
final class DocPages {
    /** Path to its file in assets/lumen_netapi/. */
    static final Map<String, String> PAGES = Router.map("/docs", "docs.html", "/docs.css", "docs.css", "/docs.js", "docs.js",
            "/openapi.json", "openapi.json");

    /** The pages' own policy: their script and style only, calls only to this projector. */
    static final String PAGE_CSP = "default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'; "
            + "img-src 'self' data:; base-uri 'none'; form-action 'none'; frame-ancestors 'none'";

    private final Router.Pages files;

    DocPages(Router.Pages files) {
        this.files = files;
    }

    static Http.Response redirect(String to) {
        return new Http.Response(302, null, "", new LinkedHashMap<>()).with("Location", to);
    }

    Http.Response page(String file) throws Http.Bad {
        String text = files.get(file);
        if (text == null) throw notFound();
        return new Http.Response(200, type(file), text, new LinkedHashMap<>())
                .with("Content-Security-Policy", PAGE_CSP).with("X-Content-Type-Options", "nosniff");
    }

    static String type(String file) {
        if (file.endsWith(".html")) return "text/html; charset=utf-8";
        if (file.endsWith(".css")) return "text/css; charset=utf-8";
        if (file.endsWith(".js")) return "text/javascript; charset=utf-8";
        return Http.JSON;
    }
}
