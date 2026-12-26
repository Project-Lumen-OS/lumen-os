// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import org.lumen.moduleapi.CoreProtocol;

/**
 * Core's one overlay host for modules (Core API level 9, capability "overlay"
 * "Level 9"): a module never opens a window over the picture, it hands Core a declarative card (title, text lines, an
 * alpha8 image, bars with markers, a polyline, a grid) and Core draws it in its one passive overlay window.
 *
 * <p>Rules: ONE card at a time in the panel slot, the newest {@code overlay.show} of a module whose own row is on takes
 * it and the module that held it hears {@link CoreProtocol#WHY_REPLACED} on its shows until the panel is free again
 * (the holder hides, dies or is turned off) or it hides its own card; one show per
 * {@link CoreProtocol#CARD_RATE_MS} a module; a card over the limits is refused ({@link #check}); while a Lumen panel,
 * menu, tool screen or notice is up, or the screen is off, the card is kept but not drawn ({@link #setHidden}) and comes
 * back by itself, so no menu screenshot ever shows it; the module's death, close or removal takes it away at once
 * ({@link #clientGone}). Plain Java; the drawing is the {@link Sink}'s (the projector app's OverlayHost).
 */
public final class OverlayCap implements CoreCalls.Capability {
    /** Draws the card (null: none) on the main thread; never called while hidden. */
    public interface Sink {
        void card(Map<String, Object> card);
    }

    private final LongSupplier clock;
    private final Predicate<Object> rowOn;
    private final Sink sink;
    private final Map<Object, Long> lastShow = new HashMap<>();
    private Object holder;
    private Map<String, Object> card;
    private final Set<Object> replaced = new HashSet<>();
    private boolean hidden;
    private String hiddenBy = "";

    /** {@code rowOn}: the caller's own row (the module's switch) is on; a card of a module turned off is refused. */
    public OverlayCap(LongSupplier clock, Predicate<Object> rowOn, Sink sink) {
        this.clock = clock;
        this.rowOn = rowOn;
        this.sink = sink;
    }

    @Override public String[] verbs() {
        return new String[] {CoreProtocol.OVERLAY_INFO, CoreProtocol.OVERLAY_SHOW, CoreProtocol.OVERLAY_HIDE};
    }

    @Override public Map<String, String> limits() {
        Map<String, String> m = new TreeMap<>();
        m.put(CoreProtocol.KEY_MAX_W, String.valueOf(CoreProtocol.CARD_MAX_W_DP));
        m.put(CoreProtocol.KEY_MAX_H, String.valueOf(CoreProtocol.CARD_MAX_H_DP));
        m.put(CoreProtocol.KEY_RATE_MS, String.valueOf(CoreProtocol.CARD_RATE_MS));
        return m;
    }

    @Override public Map<String, Object> call(String verb, Map<String, Object> args, Object client) {
        switch (verb) {
            case CoreProtocol.OVERLAY_INFO: return info(client);
            case CoreProtocol.OVERLAY_SHOW: return show(args, client);
            case CoreProtocol.OVERLAY_HIDE: {
                drop(client);
                return info(client);
            }
            default: return null;
        }
    }

    private synchronized Map<String, Object> info(Object client) {
        Map<String, Object> r = new HashMap<>();
        r.put(CoreProtocol.KEY_SHOWN, client.equals(holder) && !hidden);
        r.put(CoreProtocol.KEY_HIDDEN_BY, hiddenBy);
        r.put(CoreProtocol.KEY_MAX_W, CoreProtocol.CARD_MAX_W_DP);
        r.put(CoreProtocol.KEY_MAX_H, CoreProtocol.CARD_MAX_H_DP);
        r.put(CoreProtocol.KEY_RATE_MS, CoreProtocol.CARD_RATE_MS);
        return r;
    }

    private Map<String, Object> show(Map<String, Object> args, Object client) {
        String why = check(args);
        Map<String, Object> draw = null;
        boolean drawNow = false;
        synchronized (this) {
            if (why == null && replaced.contains(client)) why = CoreProtocol.WHY_REPLACED;
            if (why == null && !rowOn.test(client)) why = CoreProtocol.WHY_ROW_OFF;
            long now = clock.getAsLong();
            Long last = lastShow.get(client);
            if (why == null && last != null && now - last < CoreProtocol.CARD_RATE_MS) why = CoreProtocol.WHY_RATE;
            if (why == null) {
                lastShow.put(client, now);
                if (holder != null && !CoreCalls.sameApp(holder, client)) replaced.add(holder);
                holder = client;
                card = new HashMap<>(args);
                card.remove(CoreProtocol.KEY_TOKEN);
                draw = card;
                drawNow = !hidden;
            }
        }
        Map<String, Object> r = new HashMap<>();
        if (why != null) {
            r.put(CoreProtocol.KEY_REFUSED, true);
            r.put(CoreProtocol.KEY_REASON, why);
            return r;
        }
        if (drawNow) sink.card(draw);
        r.put(CoreProtocol.KEY_SHOWN, drawNow);
        if (!drawNow) r.put(CoreProtocol.KEY_REASON, CoreProtocol.WHY_HIDDEN);
        return r;
    }

    private void drop(Object client) {
        boolean clear;
        synchronized (this) {
            lastShow.remove(client);
            replaced.remove(client);
            clear = client.equals(holder);
            if (clear) {
                holder = null;
                card = null;
                replaced.clear();        // the panel is free: the modules it pushed out may show again
            }
        }
        if (clear) sink.card(null);
    }

    @Override public void clientGone(Object client) {
        drop(client);
    }

    /**
     * The menus' and the screen's say ({@code by}: "menu", "screen", "" = nothing hides): hidden, the card is taken off
     * the screen and kept; back, it is drawn again.
     */
    public void setHidden(String by) {
        boolean hide = by != null && !by.isEmpty();
        Map<String, Object> draw;
        synchronized (this) {
            if (hide == hidden) {
                hiddenBy = hide ? by : "";
                return;
            }
            hidden = hide;
            hiddenBy = hide ? by : "";
            draw = card;
        }
        if (draw != null) sink.card(hide ? null : draw);
    }

    /** Why a card breaks the limits (CoreProtocol CARD_*, MAX_BYTES), null when it may be drawn. */
    static String check(Map<String, Object> c) {
        Object title = c.get(CoreProtocol.KEY_TITLE);
        if (title != null && (!(title instanceof String) || ((String) title).length() > CoreProtocol.CARD_TITLE_CHARS)) return CoreProtocol.WHY_SIZE;
        Object text = c.get(CoreProtocol.KEY_TEXT);
        if (text != null) {
            if (!(text instanceof String[]) || ((String[]) text).length > CoreProtocol.CARD_LINES) return CoreProtocol.WHY_SIZE;
            for (String s : (String[]) text) if (s == null || s.length() > CoreProtocol.CARD_LINE_CHARS) return CoreProtocol.WHY_SIZE;
        }
        Object img = c.get(CoreProtocol.KEY_IMG);
        if (img != null) {
            int w = num(c, CoreProtocol.KEY_IMG_W), h = num(c, CoreProtocol.KEY_IMG_H);
            if (!(img instanceof byte[]) || w <= 0 || h <= 0 || w > CoreProtocol.CARD_IMG || h > CoreProtocol.CARD_IMG
                    || ((byte[]) img).length != w * h) return CoreProtocol.WHY_SIZE;
            Object ink = c.get(CoreProtocol.KEY_IMG_INK);
            if (ink != null && !oneOf(ink, CoreProtocol.INK_ACCENT, CoreProtocol.INK_ON_SURFACE, CoreProtocol.INK_WARNING,
                    CoreProtocol.INK_MUTED)) return CoreProtocol.WHY_SIZE;
        }
        Object bars = c.get(CoreProtocol.KEY_BARS);
        if (bars != null && (!(bars instanceof int[]) || ((int[]) bars).length > CoreProtocol.CARD_BARS
                || num(c, CoreProtocol.KEY_BARS_MAX) <= 0)) return CoreProtocol.WHY_SIZE;
        Object marks = c.get(CoreProtocol.KEY_MARKS);
        if (marks != null && (!(marks instanceof int[]) || ((int[]) marks).length > CoreProtocol.CARD_MARKS)) return CoreProtocol.WHY_SIZE;
        Object labels = c.get(CoreProtocol.KEY_MARK_LABELS);
        if (labels != null && (!(labels instanceof String[]) || ((String[]) labels).length > CoreProtocol.CARD_MARKS)) return CoreProtocol.WHY_SIZE;
        Object curve = c.get(CoreProtocol.KEY_CURVE);
        if (curve != null && (!(curve instanceof int[]) || ((int[]) curve).length % 2 != 0
                || ((int[]) curve).length / 2 > CoreProtocol.CARD_CURVE_POINTS)) return CoreProtocol.WHY_SIZE;
        Object grid = c.get(CoreProtocol.KEY_GRID);
        if (grid != null && !oneOf(grid, CoreProtocol.GRID_NONE, CoreProtocol.GRID_IRE, CoreProtocol.GRID_VECTOR)) return CoreProtocol.WHY_SIZE;
        if (bytes(c) > CoreProtocol.MAX_BYTES) return CoreProtocol.WHY_SIZE;
        return null;
    }

    private static int num(Map<String, Object> c, String k) {
        Object v = c.get(k);
        return v instanceof Integer ? (Integer) v : -1;
    }

    private static boolean oneOf(Object v, String... names) {
        for (String n : names) if (n.equals(v)) return true;
        return false;
    }

    /** The card's payload: bytes of its image, 4 a number, 2 a char. */
    private static long bytes(Map<String, Object> c) {
        long n = 0;
        for (Object v : c.values()) {
            if (v instanceof byte[]) n += ((byte[]) v).length;
            else if (v instanceof int[]) n += 4L * ((int[]) v).length;
            else if (v instanceof String) n += 2L * ((String) v).length();
            else if (v instanceof String[]) for (String s : (String[]) v) n += s == null ? 0 : 2L * s.length();
        }
        return n;
    }
}
