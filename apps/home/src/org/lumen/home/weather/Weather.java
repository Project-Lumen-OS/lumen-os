// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.weather;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.util.Log;

import org.json.JSONObject;
import org.lumen.system.GeoIp;
import org.lumen.home.App;
import org.lumen.home.Prefs;

import java.util.Locale;

/**
 * Weather by IP (user decision): IP geolocation (shared GeoIp chain) and
 * Open-Meteo, keyless. Fetched only while Home is visible: geo at most every 6 h, forecast at most every
 * 30 min. Readings are shown up to 3 h old. No identifiers are sent.
 * Attribution: "Weather: Open-Meteo.com (CC BY 4.0)" in Customize > About.
 */
public final class Weather {
    private Weather() {}

    public static final String FILE = "weather";
    private static final String UA = "Lumen-Home/1.0";
    /** Connect and read limit per request: a blocked server (open-meteo from some Russian lines) costs 3 s, not more. */
    private static final int TIMEOUT = 3000;
    /** After a request that timed out no new try for this long: a blocked server is not asked again on every start. */
    static final long FAIL_PAUSE_MS = 5 * 60_000L;
    private static volatile long sFailedAt;
    private static final long GEO_MAX_AGE = 6 * 3600_000L;
    private static final long FC_MAX_AGE = WeatherDue.FC_MAX_AGE;
    private static final long SHOW_MAX_AGE = 3 * 3600_000L;

    public static final class Now {
        public String temp;
        public int code;          // WMO weather code (condition text, living sky)
        public boolean day;
        public long time;
    }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    /** The reading to show, or null (weather off, nothing cached, or older than 3 h). Any thread. */
    public static Now current(Context c) {
        Prefs p = App.get().prefs();
        if (!p.weatherOn()) return null;
        SharedPreferences s = sp(c);
        long t = s.getLong("fc_time", 0);
        long age = System.currentTimeMillis() - t;
        if (t == 0 || age > SHOW_MAX_AGE || age < -3600_000L) return null;
        try {
            JSONObject fc = new JSONObject(s.getString("fc", "{}"));
            JSONObject cur = fc.getJSONObject("current");
            Now n = new Now();
            n.time = t;
            boolean day = cur.optInt("is_day", 1) == 1;
            n.code = cur.optInt("weather_code", 0);
            n.day = day;
            n.temp = deg(cur.optDouble("temperature_2m"));
            return n;
        } catch (Throwable e) {
            return null;
        }
    }

    private static String deg(double v) {
        if (Double.isNaN(v)) return "";
        return String.format(Locale.getDefault(), "%d°", Math.round(v));
    }

    public static JSONObject manualCity() {
        String m = App.get().prefs().str(Prefs.K_CITY, "");
        if (m.isEmpty()) return null;
        try {
            return new JSONObject(m);
        } catch (Exception e) {
            return null;
        }
    }

    public static boolean fahrenheit(Context c) {
        String u = App.get().prefs().units();
        if ("f".equals(u)) return true;
        if ("c".equals(u)) return false;
        // a manual city decides by its own country: an IP location behind a VPN says nothing about the room
        JSONObject manual = manualCity();
        String cc = manual != null ? manual.optString("cc") : sp(c).getString("cc", "");
        if (cc.isEmpty()) cc = Locale.getDefault().getCountry();
        return cc.equals("US") || cc.equals("LR") || cc.equals("MM");
    }

    /** The time of the stored forecast (0: none), for {@link WeatherDue#tick}. */
    public static long forecastTime(Context c) {
        return sp(c).getLong("fc_time", 0);
    }

    /**
     * A wake or a new network: a pause after a timed out request no longer holds, the request that timed out may have
     * been the last one before the sleep or the lost network.
     */
    public static void clearPause() {
        sFailedAt = 0;
    }

    /** Refreshes what is due (network lane only). Returns true if the shown reading changed. */
    public static boolean refresh(Context c) {
        Prefs p = App.get().prefs();
        if (!p.weatherOn()) return false;
        long up = SystemClock.elapsedRealtime();
        if (sFailedAt != 0 && up - sFailedAt < FAIL_PAUSE_MS) return false;
        long t0 = SystemClock.uptimeMillis();
        boolean[] failed = {false};
        boolean r = refresh(c, failed);
        long ms = SystemClock.uptimeMillis() - t0;
        // only a server that let us wait (a timeout) pauses the tries: a quick failure (no network yet) tries again soon
        boolean pause = failed[0] && ms >= TIMEOUT;
        sFailedAt = pause ? up : 0;
        if (failed[0] || ms > 1000) Log.i(App.TAG, "weather refresh ms=" + ms + (pause ? " failed, next try in 5 min" : failed[0] ? " failed" : ""));
        return r;
    }

    private static boolean refresh(Context c, boolean[] failed) {
        SharedPreferences s = sp(c);
        long now = System.currentTimeMillis();
        double lat, lon;
        JSONObject manual = manualCity();
        boolean changedPlace = false;
        if (manual != null) {
            lat = manual.optDouble("lat");
            lon = manual.optDouble("lon");
            String key = manual.optString("name") + "|" + lat + "|" + lon;
            changedPlace = !key.equals(s.getString("place_key", ""));
            if (changedPlace) s.edit().putString("place_key", key).apply();
        } else {
            long geoT = s.getLong("geo_time", 0);
            long geoAge = now - geoT;
            boolean due = geoT == 0 || geoAge > GEO_MAX_AGE || geoAge < 0
                    || !s.getString("place_key", "").startsWith("ip|");
            if (due) {
                GeoIp.Result r = GeoIp.lookup(TIMEOUT, UA);
                if (r != null && r.hasLocation()) {
                    String key = "ip|" + Math.round(r.lat * 10) + "|" + Math.round(r.lon * 10);
                    changedPlace = !key.equals(s.getString("place_key", ""));
                    s.edit().putString("geo", r.toJson().toString()).putLong("geo_time", now)
                            .putString("cc", r.countryCode).putString("place_key", key).apply();
                    Log.i(App.TAG, "weather geo src=" + r.source + " city=" + r.city + " ok");
                } else {
                    Log.w(App.TAG, "weather geo failed");
                    failed[0] = true;
                    if (geoT == 0) return false;
                }
            }
            try {
                GeoIp.Result g = GeoIp.Result.fromJson(new JSONObject(s.getString("geo", "{}")));
                lat = g.lat;
                lon = g.lon;
            } catch (Exception e) {
                return false;
            }
        }
        // the shared Авто theme takes sunrise and sunset at this place (org.lumen.ui.LumenTheme)
        if (!Double.isNaN(lat) && !Double.isNaN(lon)) org.lumen.ui.LumenTheme.setGeo(c, lat, lon);
        boolean f = fahrenheit(c);
        String unitKey = f ? "f" : "c";
        long fcT = s.getLong("fc_time", 0);
        if (!changedPlace && fcT > 0 && now - fcT < FC_MAX_AGE && now >= fcT
                && unitKey.equals(s.getString("fc_units", ""))) {
            return false;
        }
        long t0 = SystemClock.uptimeMillis();
        try {
            String url = "https://api.open-meteo.com/v1/forecast?latitude=" + fmt(lat) + "&longitude=" + fmt(lon)
                    + "&current=temperature_2m,weather_code,is_day&timezone=auto"
                    + (f ? "&temperature_unit=fahrenheit" : "");
            JSONObject fc = GeoIp.getJson(url, TIMEOUT, UA);
            if (fc == null || !fc.has("current")) {
                Log.w(App.TAG, "weather fc failed");
                failed[0] = true;
                return false;
            }
            s.edit().putString("fc", fc.toString()).putLong("fc_time", now).putString("fc_units", unitKey).apply();
            Log.i(App.TAG, "weather fc 200 ms=" + (SystemClock.uptimeMillis() - t0));
            return true;
        } catch (Throwable t) {
            Log.w(App.TAG, "weather fc: " + t);
            failed[0] = true;
            return false;
        }
    }

    private static String fmt(double v) {
        return String.format(Locale.ROOT, "%.3f", v);
    }
}
