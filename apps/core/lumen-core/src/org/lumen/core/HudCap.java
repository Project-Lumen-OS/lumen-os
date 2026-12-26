// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import org.lumen.moduleapi.CoreProtocol;

/**
 * The line at the top of the picture (capability "hud"), Core's side of the Store module Picture HUD
 * (picture-hud in lumen-modules): {@code HDR10 | APL 2.5% P99.5 81% | Laser 553/1000 (L=0.55) | FFTB ARM}. The module reads
 * and words the line, Core owns its window and draws it.
 *
 * <p>{@code hud.line} (level 13): ONE module, whose own row is on, gives the line; it calls again at least once per
 * {@link CoreProtocol#HUD_LINE_TTL_MS}, also with the same text, and the line is gone with it ({@link #clientGone}) or
 * when it falls silent ({@link #tick}). {@code hud.put} (level 9): any other module adds at most
 * {@link CoreProtocol#HUD_FIELDS} fields ({@code KEY=TEXT}), drawn after the line, kept {@link CoreProtocol#HUD_TTL_MS}
 * after their last put. The HUD is on while a module gives the line; every change is the event
 * {@link CoreProtocol#EV_HUD}, so the others compute their fields only then.
 *
 * <p>Drawn at most every {@link CoreProtocol#CARD_RATE_MS} and only when the text changed; hidden while a Lumen panel,
 * menu, tool screen or notice is up or the screen is off ({@link #setHidden}), and back with its last text at once. The
 * HUD writes nothing: no picture, light or DBLE setting. Plain Java, any thread.
 */
public final class HudCap implements CoreCalls.Capability {
    private static final Pattern KEY = Pattern.compile("[a-z][a-z0-9_]{0,15}");
    private static final String SEP = " | ";
    /** A module that calls at the line's own pace is a few ms early or late: a draw may come this much sooner. */
    static final long SLACK_MS = 30L;

    /** Draws the line, null: none. Called in the order of the changes; it must return at once (post to a thread). */
    public interface Sink {
        void line(String text);

        /** A module gives the line now, or none does any more ({@link #tick} is needed while one does). */
        default void on(boolean on) {}
    }

    /** The light on screen as Core reads it for its light governor (a read, never a write). */
    public interface Light {
        /** Now, per mille of {@link #full}; negative when it cannot be read or the family has none. */
        int shown();

        int full();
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
    private final Predicate<Object> rowOn;
    private final Light light;
    private final Sink sink;
    private final Map<Object, String> names = new HashMap<>();
    private final Map<String, Put> puts = new TreeMap<>();
    /** Who gives the line, its text and when it called last; null: nobody, the HUD is off. */
    private Object holder;
    private String own = "";
    private long ownAt;
    private String hiddenBy = "", drawn;
    private long drawnAt = Long.MIN_VALUE / 2;

    /** @param rowOn the caller's own row (the module's switch) is on: only then its line is taken */
    public HudCap(CoreEvents events, LongSupplier clock, Predicate<Object> rowOn, Light light, Sink sink) {
        this.events = events;
        this.clock = clock;
        this.rowOn = rowOn;
        this.light = light;
        this.sink = sink;
    }

    @Override public String[] verbs() {
        return new String[] {CoreProtocol.HUD_INFO, CoreProtocol.HUD_PUT, CoreProtocol.HUD_LINE};
    }

    @Override public Map<String, String> limits() {
        Map<String, String> m = new TreeMap<>();
        m.put("fields", String.valueOf(CoreProtocol.HUD_FIELDS));
        m.put("field_chars", String.valueOf(CoreProtocol.HUD_FIELD_CHARS));
        m.put("ttl_ms", String.valueOf(CoreProtocol.HUD_TTL_MS));
        m.put("line_chars", String.valueOf(CoreProtocol.HUD_LINE_CHARS));
        m.put("line_ttl_ms", String.valueOf(CoreProtocol.HUD_LINE_TTL_MS));
        m.put(CoreProtocol.KEY_RATE_MS, String.valueOf(CoreProtocol.CARD_RATE_MS));
        return m;
    }

    /** A module gives the line now (it may be hidden by a menu). */
    public synchronized boolean on() {
        return holder != null;
    }

    @Override public Map<String, Object> call(String verb, Map<String, Object> args, Object client) {
        switch (verb) {
            case CoreProtocol.HUD_INFO: return info(client);
            case CoreProtocol.HUD_LINE: return line(args == null ? null : args.get(CoreProtocol.KEY_TEXT), client);
            case CoreProtocol.HUD_PUT: {
                Object v = args == null ? null : args.get(CoreProtocol.KEY_FIELDS);
                String[] texts = v instanceof String[] ? texts((String[]) v) : null;
                if (texts == null) return refused(CoreProtocol.WHY_SIZE);
                synchronized (this) {
                    String name = nameOf(client);
                    names.put(client, name);
                    if (texts.length == 0) puts.remove(name);
                    else puts.put(name, new Put(texts, clock.getAsLong()));
                }
                Map<String, Object> r = new HashMap<>();
                r.put(CoreProtocol.KEY_ON, on());
                return r;
            }
            default:
                return null;
        }
    }

    private static Map<String, Object> refused(String why) {
        Map<String, Object> r = new HashMap<>();
        r.put(CoreProtocol.KEY_REFUSED, true);
        r.put(CoreProtocol.KEY_REASON, why);
        return r;
    }

    /** What the HUD's module needs to know at every step, in one answer: is it seen, and the light on screen. */
    private Map<String, Object> info(Object client) {
        Map<String, Object> r = new HashMap<>();
        synchronized (this) {
            r.put(CoreProtocol.KEY_ON, holder != null);
            r.put(CoreProtocol.KEY_SHOWN, client.equals(holder) && hiddenBy.isEmpty());
            r.put(CoreProtocol.KEY_HIDDEN_BY, hiddenBy);
        }
        int full = light.full(), now = light.shown();                   // outside the lock: it may ask the vendor
        if (now >= 0 && full > 0) {
            r.put(CoreProtocol.KEY_LIGHT, now);
            r.put(CoreProtocol.KEY_LIGHT_FULL, full);
        }
        return r;
    }

    private Map<String, Object> line(Object text, Object client) {
        String t = text instanceof String ? ((String) text).trim() : null;
        if (t == null || t.length() > CoreProtocol.HUD_LINE_CHARS || t.contains("\n")) return refused(CoreProtocol.WHY_SIZE);
        if (!rowOn.test(client)) return refused(CoreProtocol.WHY_ROW_OFF);
        synchronized (this) {
            if (holder != null && !CoreCalls.sameApp(holder, client)) tick();       // unless that module is silent, it stays
            if (holder != null && !CoreCalls.sameApp(holder, client)) return refused(CoreProtocol.WHY_REPLACED);
            boolean began = holder == null;
            holder = client;
            own = t;
            ownAt = clock.getAsLong();
            if (began) turned(true);
            draw();
        }
        return info(client);
    }

    /** The module that gives the line fell silent (it hangs): the line goes. Once a second while the HUD is on. */
    public synchronized void tick() {
        if (holder != null && clock.getAsLong() - ownAt > CoreProtocol.HUD_LINE_TTL_MS) end();
    }

    @Override public synchronized void clientGone(Object client) {
        String name = names.remove(client);
        if (name != null && !names.containsValue(name)) puts.remove(name);      // else it is back, and the fields are new ones
        if (client.equals(holder)) end();
    }

    private void end() {
        holder = null;
        own = "";
        draw();
        turned(false);
    }

    private void turned(boolean on) {
        sink.on(on);
        if (events != null) events.post(CoreProtocol.EV_HUD, on ? "on" : "off");
    }

    /** The menus' and the screen's say ({@code by}: "menu", "screen", "" = nothing hides the line). */
    public synchronized void setHidden(String by) {
        hiddenBy = by == null ? "" : by;
        draw();
    }

    /** Under the lock: the line now, only when it changed and its pace allows it; none when hidden or empty. */
    private void draw() {
        long now = clock.getAsLong();
        String text = holder == null || !hiddenBy.isEmpty() ? "" : text(now);
        if (text.isEmpty()) {
            if (drawn != null) sink.line(null);
            drawn = null;
            drawnAt = Long.MIN_VALUE / 2;                               // the next one comes at once, not at the pace
            return;
        }
        if (text.equals(drawn) || now - drawnAt < CoreProtocol.CARD_RATE_MS - SLACK_MS) return;
        drawn = text;
        drawnAt = now;
        sink.line(text);
    }

    /** The whole line: its module's text, then the fields of the other modules still alive, in package order. */
    private String text(long now) {
        List<String> parts = new ArrayList<>();
        if (!own.isEmpty()) parts.add(own);
        puts.values().removeIf(p -> now - p.at > CoreProtocol.HUD_TTL_MS);
        for (Put p : puts.values()) Collections.addAll(parts, p.texts);
        return String.join(SEP, parts);
    }

    /** "KEY=TEXT" fields to their texts, null when one breaks the rules (the whole put is refused). */
    static String[] texts(String[] fields) {
        if (fields.length > CoreProtocol.HUD_FIELDS) return null;
        String[] out = new String[fields.length];
        for (int i = 0; i < fields.length; i++) {
            String[] f = fields[i] == null ? new String[0] : fields[i].split("=", 2);
            if (f.length != 2 || !KEY.matcher(f[0]).matches()) return null;
            String t = f[1].trim();
            if (t.isEmpty() || t.length() > CoreProtocol.HUD_FIELD_CHARS || t.contains("|") || t.contains("\n")) return null;
            out[i] = t;
        }
        return out;
    }

    private static String nameOf(Object client) {
        if (client instanceof CoreCalls.Caller && ((CoreCalls.Caller) client).pkg != null) return ((CoreCalls.Caller) client).pkg;
        return String.valueOf(client);
    }

    /**
     * The feed's transfer (CoreProtocol TRANSFER_*) from the signal reader's HDR kind (lumen-signal SignalFormat: 0 SDR,
     * 1 HDR10, 2 Dolby Vision, 4 HLG, 5 HDR10+, 6 HDR Vivid): SDR gamma, PQ for HDR10 and HDR10+, HLG; "" where the
     * kind does not tell the curve (Dolby Vision, HDR Vivid, unread).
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
}
