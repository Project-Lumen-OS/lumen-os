// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;
import org.lumen.moduleapi.CoreProtocol;

/**
 * The picture HUD of Core (Core API level 9, capability "hud"): one thin
 * line at the top of the picture, a Lumen feature, off by default (2026-12-15, a tester on beta25 asked for the
 * line a third-party app showed): {@code HDR10 | APL 2.5% P99.5 81% | Laser 553/1000 (L=0.55) | LUT 1.81x | FFTB ARM}.
 *
 * <p>Core's own fields come from what Core already reads (the signal reader, the analysis feed, the light level the
 * light governor reads): {@link #line}. A module adds at most {@link CoreProtocol#HUD_FIELDS} fields with
 * {@code hud.put} ({@code KEY=TEXT}), kept {@link CoreProtocol#HUD_TTL_MS} after its last put, gone with the module
 * ({@link #clientGone}). A field nobody can read is left out, never shown empty. The HUD writes nothing: no picture,
 * light or DBLE setting. {@link #draw}: whether the line is redrawn now (shown, at most every
 * {@link CoreProtocol#CARD_RATE_MS} and only when its text changed). Plain Java, any thread.
 */
public final class HudCap implements CoreCalls.Capability {
    private static final Pattern KEY = Pattern.compile("[a-z][a-z0-9_]{0,15}");
    private static final String SEP = " | ";

    /** What Core itself reads for the line; -1 (or null) = not readable on this unit now, the field is left out. */
    public static final class Reading {
        public final String signal;
        public final int aplPermille, p995, laser, laserFull;

        public Reading(String signal, int aplPermille, int p995, int laser, int laserFull) {
            this.signal = signal;
            this.aplPermille = aplPermille;
            this.p995 = p995;
            this.laser = laser;
            this.laserFull = laserFull;
        }
    }

    private static final class Put {
        final String[] texts;
        final long at;

        Put(String[] texts, long at) {
            this.texts = texts;
            this.at = at;
        }
    }

    private final CoreEvents events;
    private final LongSupplier clock;
    private final Map<Object, String> names = new HashMap<>();
    private final Map<String, Put> puts = new TreeMap<>();
    private boolean on;
    private String drawn;
    private long drawnAt = Long.MIN_VALUE / 2;

    public HudCap(CoreEvents events, LongSupplier clock) {
        this.events = events;
        this.clock = clock;
    }

    @Override public String[] verbs() {
        return new String[] {CoreProtocol.HUD_INFO, CoreProtocol.HUD_PUT};
    }

    @Override public Map<String, String> limits() {
        Map<String, String> m = new TreeMap<>();
        m.put("fields", String.valueOf(CoreProtocol.HUD_FIELDS));
        m.put("field_chars", String.valueOf(CoreProtocol.HUD_FIELD_CHARS));
        m.put("ttl_ms", String.valueOf(CoreProtocol.HUD_TTL_MS));
        return m;
    }

    /** The user's HUD row (off by default); every change is the event {@link CoreProtocol#EV_HUD} on / off. */
    public void setOn(boolean want) {
        synchronized (this) {
            if (on == want) return;
            on = want;
            drawn = null;
        }
        if (events != null) events.post(CoreProtocol.EV_HUD, want ? "on" : "off");
    }

    public synchronized boolean on() {
        return on;
    }

    @Override public Map<String, Object> call(String verb, Map<String, Object> args, Object client) {
        Map<String, Object> r = new HashMap<>();
        switch (verb) {
            case CoreProtocol.HUD_INFO:
                r.put(CoreProtocol.KEY_ON, on());
                return r;
            case CoreProtocol.HUD_PUT: {
                Object v = args.get(CoreProtocol.KEY_FIELDS);
                String[] texts = v instanceof String[] ? texts((String[]) v) : null;
                if (texts == null) {
                    r.put(CoreProtocol.KEY_REFUSED, true);
                    r.put(CoreProtocol.KEY_REASON, CoreProtocol.WHY_SIZE);
                    return r;
                }
                synchronized (this) {
                    String name = nameOf(client);
                    names.put(client, name);
                    if (texts.length == 0) puts.remove(name);
                    else puts.put(name, new Put(texts, clock.getAsLong()));
                }
                r.put(CoreProtocol.KEY_ON, on());
                return r;
            }
            default:
                return null;
        }
    }

    @Override public synchronized void clientGone(Object client) {
        String name = names.remove(client);
        if (name != null) puts.remove(name);
    }

    /** "KEY=TEXT" fields to their texts, null when one breaks the rules (the whole put is refused). */
    static String[] texts(String[] fields) {
        if (fields.length > CoreProtocol.HUD_FIELDS) return null;
        String[] out = new String[fields.length];
        for (int i = 0; i < fields.length; i++) {
            String f = fields[i];
            int eq = f == null ? -1 : f.indexOf('=');
            if (eq < 0 || !KEY.matcher(f.substring(0, eq)).matches()) return null;
            String t = f.substring(eq + 1).trim();
            if (t.isEmpty() || t.length() > CoreProtocol.HUD_FIELD_CHARS || t.indexOf('|') >= 0 || t.indexOf('\n') >= 0) return null;
            out[i] = t;
        }
        return out;
    }

    private static String nameOf(Object client) {
        if (client instanceof CoreCalls.Caller && ((CoreCalls.Caller) client).pkg != null) return ((CoreCalls.Caller) client).pkg;
        return String.valueOf(client);
    }

    /** The modules' fields still alive at {@code now}, in package order. */
    public synchronized List<String> moduleTexts(long now) {
        List<String> out = new ArrayList<>();
        puts.values().removeIf(p -> now - p.at > CoreProtocol.HUD_TTL_MS);
        for (Put p : puts.values()) Collections.addAll(out, p.texts);
        return out;
    }

    /** The line: Core's fields then the modules'; "" when nothing is readable. */
    public String line(Reading r, long now) {
        List<String> parts = new ArrayList<>();
        if (r != null) {
            if (r.signal != null && !r.signal.isEmpty()) parts.add(r.signal);
            String frame = frame(r.aplPermille, r.p995);
            if (frame != null) parts.add(frame);
            if (r.laser >= 0 && r.laserFull > 0) {
                parts.add(String.format(Locale.ROOT, "Laser %d/%d (L=%.2f)", r.laser, r.laserFull, (double) r.laser / r.laserFull));
            }
        }
        parts.addAll(moduleTexts(now));
        return String.join(SEP, parts);
    }

    /** "APL 2.5% P99.5 81%" from the feed's APL (per mille of 255) and P99.5 (a Y' code); null when unreadable. */
    static String frame(int aplPermille, int p995) {
        String apl = aplPermille < 0 ? null : String.format(Locale.ROOT, "APL %.1f%%", aplPermille / 10.0);
        String p = p995 < 0 ? null : "P99.5 " + Math.round(p995 * 100.0 / 255) + "%";
        if (apl == null) return p;
        return p == null ? apl : apl + " " + p;
    }

    /**
     * The signal field from the signal reader's HDR kind (lumen-signal SignalFormat: 0 SDR, 1 HDR10, 2 Dolby Vision,
     * 4 HLG, 5 HDR10+, 6 HDR Vivid); null (left out) when unread or a kind the reader does not name.
     */
    public static String signalName(Integer hdrType) {
        if (hdrType == null) return null;
        switch (hdrType) {
            case 0: return "SDR";
            case 1: return "HDR10";
            case 2: return "DV";
            case 4: return "HLG";
            case 5: return "HDR10+";
            case 6: return "Vivid";
            default: return null;
        }
    }

    /**
     * The feed's transfer (CoreProtocol TRANSFER_*) from the same kind: SDR gamma, PQ for HDR10 and HDR10+, HLG; ""
     * where the kind does not tell the curve (Dolby Vision, HDR Vivid, unread).
     */
    public static String transfer(Integer hdrType) {
        if (hdrType == null) return "";
        switch (hdrType) {
            case 0: return CoreProtocol.TRANSFER_SDR;
            case 1:
            case 5: return CoreProtocol.TRANSFER_PQ;
            case 4: return CoreProtocol.TRANSFER_HLG;
            default: return "";
        }
    }

    /**
     * Whether the HUD draws {@code text} now: it is on, nothing hides it ({@code hidden}: a Lumen panel, menu, tool
     * screen or notice is up, or the screen is off), the text changed and the last draw is at least
     * {@link CoreProtocol#CARD_RATE_MS} ago. A hidden HUD forgets its text, so it draws again the moment it may.
     */
    public synchronized boolean draw(String text, boolean hidden, long now) {
        if (!on || hidden || text == null || text.isEmpty()) {
            drawn = null;
            return false;
        }
        if (text.equals(drawn) || now - drawnAt < CoreProtocol.CARD_RATE_MS) return false;
        drawn = text;
        drawnAt = now;
        return true;
    }

    /** Whether the line shows at all (on, not hidden, something readable): else the view goes away. */
    public synchronized boolean shows(String text, boolean hidden) {
        return on && !hidden && text != null && !text.isEmpty();
    }
}
