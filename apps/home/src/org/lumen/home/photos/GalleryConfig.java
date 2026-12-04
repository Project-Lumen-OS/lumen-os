// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.photos;

/**
 * The Gallery screensaver's Unsplash access (asset gallery/unsplash.conf, key=value lines): {@code access_key} (the
 * Access Key of Lumen OS's application at unsplash.com/oauth/applications), {@code api} (another address that answers
 * as api.unsplash.com, such as a Lumen server that adds the key itself; https only) and {@code topics} (Unsplash topic
 * ids, comma separated; default Nature). The file is not part of the public source (docs/repo/export_repo.py keeps it
 * private): a build without it uses Wikimedia Commons only. Plain Java.
 */
final class GalleryConfig {
    static final String ASSET = "gallery/unsplash.conf";

    final String key, api, topics;

    private GalleryConfig(String key, String api, String topics) {
        this.key = key;
        this.api = api;
        this.topics = topics;
    }

    static GalleryConfig parse(String text) {
        String key = "", api = Unsplash.API, topics = Unsplash.NATURE;
        if (text != null) {
            for (String line : text.split("\n")) {
                int eq = line.indexOf('=');
                if (line.trim().startsWith("#") || eq < 0) continue;
                String k = line.substring(0, eq).trim(), v = line.substring(eq + 1).trim();
                if (k.equals("access_key")) key = v;
                else if (k.equals("api") && v.startsWith("https://")) api = v.endsWith("/") ? v : v + "/";
                else if (k.equals("topics") && v.matches("[A-Za-z0-9_,-]+")) topics = v;
            }
        }
        return new GalleryConfig(key, api, topics);
    }

    /** Unsplash can be asked: a key, or an address of our own that holds it. */
    boolean unsplash() {
        return !key.isEmpty() || !api.equals(Unsplash.API);
    }
}
