// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.Context;
import android.util.Log;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Callable;

/**
 * The ear for a vendor whose own service guards over the heat and only says that the projector has to turn off: in its stock an app counted down and did it, under Lumen
 * nobody did. The adapter gives {@link #heard} to the vendor with every connection and says how that went ({@link #registered}, {@link #missing}). The words that count are data
 * ({@link HeatWords}), the end is that of every projector ({@link HeatEnd}). The vendor repeats its word several times a second until the projector is off, so a callback that comes
 * late misses nothing.
 */
public final class HeatEvents {
    public static final String ASSET = "lumen_heat/events.tsv";

    /** An event of the vendor since the start of the app: how often it came, and its last text. */
    private static final class Came {
        int times;
        String text;
    }

    private static volatile HeatEnd sEnd;
    private static volatile HeatWords sWords;
    private static volatile String sCallback = "not registered: nobody has asked for it yet";
    /** By the type of the event, and those that end the projector by their word too. */
    private static final Map<String, Came> CAME = new LinkedHashMap<>();

    private HeatEvents() {}

    /** The start of the process, before the adapter gives the vendor its callbacks. */
    public static void install(Context c) {
        sEnd = HeatEnd.get(c);
        sEnd.log().now(() -> "Callback for the heat events of the vendor: " + describe());
        load(() -> c.getAssets().open(ASSET));
    }

    /** {@code asset} opens the words, {@link #ASSET} of the app. Without them no event can end anything, and the diagnostics say so. */
    public static void load(Callable<InputStream> asset) {
        try (InputStream in = asset.call()) {
            sWords = HeatWords.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (Exception e) {
            sWords = null;
            Log.e(HeatLog.TAG, ASSET + " cannot be read: no event turns the projector off", e);
        }
    }

    /** An event of the vendor, on its binder thread: the end first, then who writes about it. Never waits. */
    public static void heard(int type, String text) {
        HeatEnd end = sEnd;
        HeatWords words = sWords;
        HeatWords.End what = words == null ? null : words.of(type, text);
        if (end == null) return;
        if (what != null) end.in(what.fault(), what.seconds());
        if (first(type, text, what != null)) end.log().add("the vendor says " + type + " \"" + text + "\"" + (what == null ? ", which ends nothing" : ": " + what.fault()));
    }

    /** One line for each kind: the temperature comes as an event too, again and again with another number. */
    private static boolean first(int type, String text, boolean ends) {
        synchronized (CAME) {
            Came c = CAME.computeIfAbsent(ends ? type + " " + text : String.valueOf(type), k -> new Came());
            c.text = text;
            return ++c.times == 1;
        }
    }

    /** The vendor has taken the callback. Any thread. */
    public static void registered() { callback("registered"); }

    /** It has not, or it has ended. Any thread. */
    public static void missing(String why) { callback("not registered: " + why); }

    private static void callback(String now) {
        HeatEnd end = sEnd;
        String before = sCallback;
        sCallback = now;
        if (end != null && !now.equals(before)) end.log().add("callback " + now);
    }

    /** For the diagnostics and the reports: whether the vendor has the callback, and what it has said. Any thread. */
    public static String describe() {
        StringBuilder out = new StringBuilder(sCallback);
        if (sWords == null) out.append(", but its words cannot be read");
        synchronized (CAME) {
            if (CAME.isEmpty()) out.append(". No event yet");
            CAME.forEach((kind, c) -> out.append(". Event ").append(kind.split(" ")[0]).append(" \"").append(c.text).append("\", ").append(c.times).append(" times"));
        }
        return out.toString();
    }
}
