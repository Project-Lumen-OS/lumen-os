// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.photos;

import org.lumen.home.model.Json;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The Gallery screensaver's first source: Unsplash's API (unsplash.com/documentation), random landscape photos of
 * the Nature topic. Follows the API guidelines: the photo's own address on Unsplash's servers (photo.urls.raw with
 * the size asked, "hotlinking"), the download counted once when the projector keeps the photo
 * (links.download_location, as Unsplash's own wallpaper app does when a photo is set), and "Photo by NAME on
 * Unsplash" under the photo. Unsplash+ photos (a paid licence) are left out. Requests and answers as plain Java
 * (host test GalleryTest); {@link GalleryRefresh} runs them.
 */
final class Unsplash {
    private Unsplash() {}

    static final String SOURCE = "unsplash";
    static final String API = "https://api.unsplash.com/";
    /** Unsplash's Nature topic (unsplash.com/t/nature). */
    static final String NATURE = "6sMVjTLSkeQ";
    /** Photos per random request: the API's most. */
    static final int MAX_COUNT = 30;
    /** Wider than this (height over width) is no landscape for a 16:9 screen. */
    static final float MIN_RATIO = 1.2f;
    private static final String CDN = "https://images.unsplash.com/";

    /** GET photos/random: {@code count} landscape photos of {@code topics}, the strict content filter. */
    static String randomUrl(String api, String topics, int count) {
        return api + "photos/random?topics=" + enc(topics) + "&orientation=landscape&content_filter=high&count="
                + Math.max(1, Math.min(MAX_COUNT, count));
    }

    /** The headers of every API call: the app's key (none through a proxy that adds it) and API version 1. */
    static String[] headers(String key) {
        return key == null || key.isEmpty() ? new String[] {"Accept-Version", "v1"}
                : new String[] {"Authorization", "Client-ID " + key, "Accept-Version", "v1"};
    }

    /** The photo at {@code w} px wide in its own shape (Unsplash resizes on its servers; never bigger than the photo). */
    static String imageUrl(String raw, int w) {
        return raw + (raw.indexOf('?') >= 0 ? "&" : "?") + "w=" + w + "&fit=max&fm=jpg&q=80";
    }

    /** Where the photo was taken as the photographer wrote it: the name, else city and country; empty when unknown. */
    static String place(Map<?, ?> location) {
        String name = trim(Json.str(location, "name", null));
        if (!name.isEmpty()) return name;
        String city = trim(Json.str(location, "city", null)), country = trim(Json.str(location, "country", null));
        if (city.isEmpty()) return country;
        return country.isEmpty() ? city : city + ", " + country;
    }

    /** The download count address, through the same host as the other calls (a proxy that adds the key). */
    static String track(String downloadLocation, String api) {
        if (downloadLocation == null || !downloadLocation.startsWith(API)) return null;
        return api + downloadLocation.substring(API.length());
    }

    /** The photos of a random answer that the screensaver can show; {@code scrW} x {@code scrH}: the screen. */
    static List<GalleryArt> parse(String json, int scrW, int scrH, String api) {
        List<GalleryArt> out = new ArrayList<>();
        Object o = parseJson(json);
        if (!(o instanceof List)) return out;
        for (Object x : (List<?>) o) {
            if (!(x instanceof Map)) continue;
            Map<?, ?> p = (Map<?, ?>) x;
            if (Json.bool(p, "premium", false) || Json.bool(p, "plus", false)) continue;   // Unsplash+: not free
            String id = Json.str(p, "id", null), raw = Json.str(map(p, "urls"), "raw", null);
            String name = trim(Json.str(map(p, "user"), "name", null));
            int w = (int) Json.num(p, "width", 0), h = (int) Json.num(p, "height", 0);
            if (id == null || raw == null || !raw.startsWith(CDN) || name.isEmpty()) continue;
            if (w <= 0 || h <= 0 || w < h * MIN_RATIO) continue;
            int[] sz = PhotoSize.cover(w, h, scrW, scrH, KenBurns.ZOOM);
            out.add(new GalleryArt(SOURCE, id, imageUrl(raw, sz[0]), place(map(p, "location")), name, "",
                    track(Json.str(map(p, "links"), "download_location", null), api)));
        }
        return out;
    }

    static Map<?, ?> map(Map<?, ?> m, String key) {
        Object v = m == null ? null : m.get(key);
        return v instanceof Map ? (Map<?, ?>) v : null;
    }

    static Object parseJson(String json) {
        try {
            return json == null ? null : Json.parse(json);
        } catch (RuntimeException e) {
            return null;
        }
    }

    static String trim(String s) {
        return s == null ? "" : s.replaceAll("\\s+", " ").trim();
    }

    static String enc(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }
}
