// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.speech;

import android.content.Context;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;

import org.lumen.download.HttpRequest;
import org.lumen.privacy.NoContact;

/** How a pack is fetched: https only, nothing about the projector in the request, and not from our own copy while "No contact with Lumen servers" is on. */
final class Net implements HttpRequest.Opener {
    private final Context app;

    Net(Context c) { app = c.getApplicationContext(); }

    @Override public HttpURLConnection open(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15_000);
        c.setReadTimeout(30_000);
        c.setRequestProperty("User-Agent", "Lumen-Speech/1.0");
        return c;
    }

    @Override public boolean allowed(URL u) { return "https".equals(u.getProtocol()) && NoContact.allows(app, u.toString()); }
}
