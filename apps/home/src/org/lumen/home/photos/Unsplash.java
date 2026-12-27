// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.photos;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.ToNumberPolicy;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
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
    private static final Gson GSON = new GsonBuilder().setObjectToNumberStrategy(ToNumberPolicy.LONG_OR_DOUBLE).create();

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
        String name = trim(text(location, "name"));
        if (!name.isEmpty()) return name;
        String city = trim(text(location, "city")), country = trim(text(location, "country"));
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
            if (Boolean.TRUE.equals(p.get("premium")) || Boolean.TRUE.equals(p.get("plus"))) continue;   // Unsplash+: not free
            String id = text(p, "id"), raw = text(map(p, "urls"), "raw");
            String name = trim(text(map(p, "user"), "name"));
            int w = whole(p, "width"), h = whole(p, "height");
            if (id == null || raw == null || !raw.startsWith(CDN) || name.isEmpty()) continue;
            if (w <= 0 || h <= 0 || w < h * MIN_RATIO) continue;
            int[] sz = PhotoSize.cover(w, h, scrW, scrH, KenBurns.ZOOM);
            out.add(new GalleryArt(SOURCE, id, imageUrl(raw, sz[0]), place(map(p, "location")), name, "",
                    track(text(map(p, "links"), "download_location"), api)));
        }
        return out;
    }

    static Map<?, ?> map(Map<?, ?> m, String key) { return m != null && m.get(key) instanceof Map<?, ?> v ? v : null; }

    static String text(Map<?, ?> m, String key) { return m != null && m.get(key) instanceof String v ? v : null; }

    /** 0 for what is no whole number. */
    static int whole(Map<?, ?> m, String key) { return m.get(key) instanceof Long v ? v.intValue() : 0; }

    static Object parseJson(String json) {
        try {
            return GSON.fromJson(json, Object.class);
        } catch (JsonParseException e) {
            return null;
        }
    }

    static String trim(String s) {
        return s == null ? "" : s.replaceAll("\\s+", " ").trim();
    }

    static String enc(String s) { return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8); }
}
