// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import android.os.SystemClock;
import android.util.Log;

import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Keyless IP geolocation with one provider chain, shared by Lumen Home (weather) and Lumen Setup
 * (time zone). Blocking: call it from a worker thread only.
 *
 * Providers, in order (each one is skipped for 6 h after an HTTP 429 or 403 in this process):
 *  1. https://ipwho.is/          (HTTPS)
 *  2. https://ipapi.co/json/     (HTTPS)
 *  3. http://ip-api.com/json/    (cleartext: the app's network_security_config must allow ip-api.com only)
 *
 * Only the device IP (implicitly) is sent: no identifiers, no cookies. Setup adds its own Gservices
 * ip_timezone fallback on top of this; that is not part of the shared chain.
 */
public final class GeoIp {
    private GeoIp() {}

    private static final String TAG = "LumenGeoIp";

    private static final long BACKOFF_MS = 6L * 3600_000L;
    private static final int MAX_BYTES = 64 * 1024;

    /** One service: its name in the results, its address and what it answers (null: it does not know). */
    private enum Provider {
        IPWHO("ipwho", "https://ipwho.is/?fields=success,city,region,country_code,latitude,longitude,timezone") {
            @Override Result read(JSONObject o) {
                if (!o.optBoolean("success", false)) return null;
                String zone = o.opt("timezone") instanceof JSONObject tz ? tz.optString("id") : o.optString("timezone");
                return new Result(source, o.optString("city"), o.optString("region"), o.optString("country_code"),
                        zone, o.optDouble("latitude", 0), o.optDouble("longitude", 0), System.currentTimeMillis());
            }
        },
        IPAPI("ipapi", "https://ipapi.co/json/") {
            @Override Result read(JSONObject o) {
                if (o.optBoolean("error", false)) return null;
                return new Result(source, o.optString("city"), o.optString("region"), o.optString("country_code"),
                        o.optString("timezone"), o.optDouble("latitude", 0), o.optDouble("longitude", 0), System.currentTimeMillis());
            }
        },
        IP_API("ip-api", "http://ip-api.com/json/?fields=status,city,regionName,countryCode,lat,lon,timezone") {
            @Override Result read(JSONObject o) {
                if (!"success".equals(o.optString("status"))) return null;
                return new Result(source, o.optString("city"), o.optString("regionName"), o.optString("countryCode"),
                        o.optString("timezone"), o.optDouble("lat", 0), o.optDouble("lon", 0), System.currentTimeMillis());
            }
        };

        final String source, url;
        /** By SystemClock.elapsedRealtime: the first network sets the clock of the wall. */
        volatile long backoffUntil;

        Provider(String source, String url) {
            this.source = source;
            this.url = url;
        }

        abstract Result read(JSONObject o);
    }

    /** One lookup result. Strings are never null (empty when unknown). */
    public static final class Result {
        public final String source;
        public final String city;
        public final String region;
        public final String countryCode;
        public final String timezone;
        public final double lat;
        public final double lon;
        public final long time;

        public Result(String source, String city, String region, String countryCode, String timezone,
                      double lat, double lon, long time) {
            this.source = nn(source);
            this.city = nn(city);
            this.region = nn(region);
            this.countryCode = nn(countryCode);
            this.timezone = nn(timezone);
            this.lat = lat;
            this.lon = lon;
            this.time = time;
        }

        public boolean hasLocation() {
            return !(lat == 0 && lon == 0) && !Double.isNaN(lat) && !Double.isNaN(lon);
        }

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("src", source).put("city", city).put("region", region).put("cc", countryCode)
                        .put("tz", timezone).put("lat", lat).put("lon", lon).put("t", time);
            } catch (Exception ignored) {
                // a place that is no number: what stands before it is kept
            }
            return o;
        }

        public static Result fromJson(JSONObject o) {
            if (o == null) return null;
            return new Result(o.optString("src"), o.optString("city"), o.optString("region"),
                    o.optString("cc"), o.optString("tz"), o.optDouble("lat", 0), o.optDouble("lon", 0),
                    o.optLong("t", 0));
        }

        @Override
        public String toString() {
            return "src=" + source + " city=" + city + " cc=" + countryCode + " tz=" + timezone;
        }
    }

    /** Tries the providers in order; null if every one failed. */
    public static Result lookup(int timeoutMs, String userAgent) {
        long now = SystemClock.elapsedRealtime();                       // the wait goes on while the projector sleeps
        for (Provider p : Provider.values()) {
            if (p.backoffUntil > now) continue;
            try {
                JSONObject o = get(p.url, timeoutMs, userAgent, p);
                Result r = o == null ? null : p.read(o);
                if (r != null && (r.hasLocation() || !r.timezone.isEmpty())) {
                    Log.i(TAG, "geo ok " + r);
                    return r;
                }
            } catch (Throwable t) {
                Log.w(TAG, "geo " + p.source + " failed: " + t);
            }
        }
        return null;
    }

    /** GET a small JSON document. Also used by the apps for other keyless JSON APIs. */
    public static JSONObject getJson(String url, int timeoutMs, String userAgent) throws Exception {
        return get(url, timeoutMs, userAgent, null);
    }

    /** {@code asked}: the provider that waits when it refuses, null for another service. */
    private static JSONObject get(String url, int timeoutMs, String ua, Provider asked) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(timeoutMs);
            c.setReadTimeout(timeoutMs);
            c.setUseCaches(false);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("Accept", "application/json");
            if (ua != null) c.setRequestProperty("User-Agent", ua);
            int code = c.getResponseCode();
            if (code == 429 || code == 403) {
                if (asked != null) asked.backoffUntil = SystemClock.elapsedRealtime() + BACKOFF_MS;
                Log.w(TAG, "http " + code + " " + host(url) + ", backing off");
                return null;
            }
            if (code != 200) {
                Log.w(TAG, "http " + code + " " + host(url));
                return null;
            }
            try (InputStream in = c.getInputStream()) {
                byte[] body = in.readNBytes(MAX_BYTES + 1);
                if (body.length > MAX_BYTES) throw new IllegalStateException("response too large");
                return new JSONObject(new String(body, StandardCharsets.UTF_8));
            }
        } finally {
            c.disconnect();
        }
    }

    private static String host(String url) {
        try {
            return new URL(url).getHost();
        } catch (Exception e) {
            return "?";
        }
    }

    private static String nn(String s) {
        return s == null || "null".equals(s) ? "" : s;
    }
}
