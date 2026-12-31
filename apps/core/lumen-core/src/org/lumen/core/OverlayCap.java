// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

import org.lumen.moduleapi.CorePort;
import org.lumen.moduleapi.CoreProtocol;

/**
 * Core's one overlay host for modules (Core API level 9, capability "overlay"
 * "Level 9"): a module never opens a window over the picture, it hands Core a declarative card (title, text lines, an
 * alpha8 image, bars with markers, a polyline, a grid) and Core draws it in its one passive overlay window.
 *
 * <p>Rules: ONE card at a time in the panel slot, the newest {@code overlay.show} of a module whose own row is on takes
 * it and the module that held it hears {@link CoreProtocol#WHY_REPLACED} on its shows until the panel is free again
 * (the holder hides, dies or is turned off) or it hides its own card. A sleep ends all modules and is no choice of the user: who was
 * pushed out before it does not push the other card out behind it, whoever starts first; one show per
 * {@link CoreProtocol#CARD_RATE_MS} a module; a card over the limits is refused ({@link #check}); while a Lumen panel,
 * menu, tool screen or notice is up, or the screen is off, the card is kept but not drawn ({@link #setHidden}) and comes
 * back by itself, so no menu screenshot ever shows it; the module's death, close or removal takes it away at once
 * ({@link #clientGone}). Plain Java; the drawing is the {@link Sink}'s (the projector app's OverlayHost).
 */
public final class OverlayCap implements CoreCalls.Capability {
    /**
     * Draws the card (null: none) on the main thread; never called while hidden. Called in the order of the changes, so that the end of
     * one module never takes the card of the next one away; it must return at once (post to a thread).
     */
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
    /** The apps that were pushed out when the screen went off, until they have the panel, end by themselves or find it free. */
    private final Set<Object> behind = new HashSet<>();
    /** What hides the card now, "" when nothing does. */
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
        return Map.of(CoreProtocol.KEY_MAX_W, String.valueOf(CoreProtocol.CARD_MAX_W_DP), CoreProtocol.KEY_MAX_H, String.valueOf(CoreProtocol.CARD_MAX_H_DP),
                CoreProtocol.KEY_RATE_MS, String.valueOf(CoreProtocol.CARD_RATE_MS));
    }

    @Override public Map<String, Object> call(String verb, Map<String, Object> args, Object client) {
        return switch (verb) {
            case CoreProtocol.OVERLAY_INFO -> info(client);
            case CoreProtocol.OVERLAY_SHOW -> show(args, client);
            case CoreProtocol.OVERLAY_HIDE -> {
                clientGone(client);
                yield info(client);
            }
            default -> null;
        };
    }

    private synchronized Map<String, Object> info(Object client) {
        return Map.of(CoreProtocol.KEY_SHOWN, client.equals(holder) && hiddenBy.isEmpty(), CoreProtocol.KEY_HIDDEN_BY, hiddenBy,
                CoreProtocol.KEY_MAX_W, CoreProtocol.CARD_MAX_W_DP, CoreProtocol.KEY_MAX_H, CoreProtocol.CARD_MAX_H_DP,
                CoreProtocol.KEY_RATE_MS, CoreProtocol.CARD_RATE_MS);
    }

    private Map<String, Object> show(Map<String, Object> args, Object client) {
        String why = check(args);
        synchronized (this) {
            if (why == null) why = refusal(client);
            if (why != null) return CoreCalls.refused(why);
            lastShow.put(client, clock.getAsLong());
            if (holder != null && !CoreCalls.sameApp(holder, client)) replaced.add(holder);
            holder = client;
            behind.remove(CoreCalls.app(client));
            card = new HashMap<>(args);
            card.remove(CoreProtocol.KEY_TOKEN);
            if (!hiddenBy.isEmpty()) return Map.of(CoreProtocol.KEY_SHOWN, false, CoreProtocol.KEY_REASON, CoreProtocol.WHY_HIDDEN);
            sink.card(card);
            return Map.of(CoreProtocol.KEY_SHOWN, true);
        }
    }

    /** Under the lock: why no card of {@code client} is taken now, null when one is. */
    private String refusal(Object client) {
        if (replaced.contains(client) || holder != null && behind.contains(CoreCalls.app(client))) return CoreProtocol.WHY_REPLACED;
        if (!rowOn.test(client)) return CoreProtocol.WHY_ROW_OFF;
        Long last = lastShow.get(client);
        return last != null && clock.getAsLong() - last < CoreProtocol.CARD_RATE_MS ? CoreProtocol.WHY_RATE : null;
    }

    @Override public synchronized void clientGone(Object client) {
        boolean held = client.equals(holder);
        if (CoreProtocol.HIDDEN_SCREEN.equals(hiddenBy)) replaced.stream().filter(r -> held || r.equals(client)).map(CoreCalls::app).forEach(behind::add);
        else if (held) behind.clear();
        else behind.remove(CoreCalls.app(client));
        lastShow.remove(client);
        replaced.remove(client);
        if (!held) return;
        holder = null;
        card = null;
        replaced.clear();                // the panel is free: the modules it pushed out may show again
        sink.card(null);
    }

    /**
     * The menus' and the screen's say ({@code by}: "menu", "screen", "" = nothing hides): hidden, the card is taken off
     * the screen and kept; back, it is drawn again.
     */
    public synchronized void setHidden(String by) {
        boolean was = !hiddenBy.isEmpty();
        hiddenBy = by == null ? "" : by;
        boolean hide = !hiddenBy.isEmpty();
        if (hide != was && card != null) sink.card(hide ? null : card);
    }

    private static final Set<Object> INKS = Set.of(CoreProtocol.INK_ACCENT, CoreProtocol.INK_ON_SURFACE, CoreProtocol.INK_WARNING, CoreProtocol.INK_MUTED);
    private static final Set<Object> GRIDS = Set.of(CoreProtocol.GRID_NONE, CoreProtocol.GRID_IRE, CoreProtocol.GRID_VECTOR);
    /** The parts of a card and what each has to be. A card may leave out any of them. */
    private static final Map<String, Predicate<Object>> PARTS = Map.of(
            CoreProtocol.KEY_TITLE, v -> v instanceof String s && s.length() <= CoreProtocol.CARD_TITLE_CHARS,
            CoreProtocol.KEY_TEXT, v -> v instanceof String[] lines && lines.length <= CoreProtocol.CARD_LINES
                    && Arrays.stream(lines).allMatch(s -> s != null && s.length() <= CoreProtocol.CARD_LINE_CHARS),
            CoreProtocol.KEY_BARS, v -> v instanceof int[] bars && bars.length <= CoreProtocol.CARD_BARS,
            CoreProtocol.KEY_MARKS, v -> v instanceof int[] marks && marks.length <= CoreProtocol.CARD_MARKS,
            CoreProtocol.KEY_MARK_LABELS, v -> v instanceof String[] labels && labels.length <= CoreProtocol.CARD_MARKS,
            CoreProtocol.KEY_CURVE, v -> v instanceof int[] points && points.length % 2 == 0 && points.length / 2 <= CoreProtocol.CARD_CURVE_POINTS,
            CoreProtocol.KEY_GRID, GRIDS::contains);

    /** Why a card breaks the limits (CoreProtocol CARD_*, MAX_BYTES), null when it may be drawn. */
    static String check(Map<String, Object> card) {
        boolean fits = card.entrySet().stream().allMatch(e -> !PARTS.containsKey(e.getKey()) || e.getValue() == null || PARTS.get(e.getKey()).test(e.getValue()))
                && (card.get(CoreProtocol.KEY_BARS) == null || CorePort.i(card, CoreProtocol.KEY_BARS_MAX, 0) > 0)
                && (card.get(CoreProtocol.KEY_IMG) == null || image(card))
                && bytes(card) <= CoreProtocol.MAX_BYTES;
        return fits ? null : CoreProtocol.WHY_SIZE;
    }

    /** One byte a pixel, and an ink of the theme if it names one. */
    private static boolean image(Map<String, Object> card) {
        int w = CorePort.i(card, CoreProtocol.KEY_IMG_W, 0), h = CorePort.i(card, CoreProtocol.KEY_IMG_H, 0);
        Object ink = card.get(CoreProtocol.KEY_IMG_INK);
        return w > 0 && h > 0 && w <= CoreProtocol.CARD_IMG && h <= CoreProtocol.CARD_IMG
                && card.get(CoreProtocol.KEY_IMG) instanceof byte[] pixels && pixels.length == w * h
                && (ink == null || INKS.contains(ink));
    }

    /** The card's payload: bytes of its image, 4 a number, 2 a char. */
    private static long bytes(Map<String, Object> c) {
        long n = 0;
        for (Object v : c.values()) {
            if (v instanceof byte[] b) n += b.length;
            else if (v instanceof int[] i) n += 4L * i.length;
            else if (v instanceof String s) n += 2L * s.length();
            else if (v instanceof String[] t) for (String s : t) n += s == null ? 0 : 2L * s.length();
        }
        return n;
    }
}
