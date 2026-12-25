// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import java.util.EnumMap;
import java.util.Map;
import java.util.Set;

/**
 * What one client wants to know of the signal, and how fresh: the card, the full panel, Lumen Core's readings. The state
 * ({@link SignalState}) reads the union of all needs, each item at the shortest period anybody named, and nothing that
 * nobody named. Which items a model has, and which make sense on the source on screen, is not the client's business: a need
 * may name them all. Immutable, plain Java.
 */
public final class Need {
    /** Not wanted. */
    static final long NEVER = -1;
    /** Once per signal: again only when the signal changed. */
    public static final long ONCE = Long.MAX_VALUE;
    /** The panel's periods: the card's moving values, the settings and the full panel's rows. */
    static final long FAST_MS = 2_000L, SLOW_MS = 10_000L;

    private static final Map<SignalItem, Long> EMPTY = new EnumMap<>(SignalItem.class);

    private final Map<SignalItem, Long> every;
    private final boolean films;

    private Need(Map<SignalItem, Long> every, boolean films) {
        this.every = every;
        this.films = films;
    }

    /** {@code items}, each at most {@code ms} old. */
    public static Need of(long ms, SignalItem... items) {
        return new Need(EMPTY, false).and(ms, items);
    }

    /** This need and {@code items} too, each at most {@code ms} old. */
    public Need and(long ms, SignalItem... items) {
        Map<SignalItem, Long> m = new EnumMap<>(SignalItem.class);
        m.putAll(every);
        for (SignalItem i : items) m.put(i, ms);
        return new Need(m, films);
    }

    /** The HDR kind over the projector's apps too, a local film's (the HUD, the scopes); the panel names none there. */
    public Need localHdr() { return new Need(every, true); }

    /** The same items, each as old as this signal: for a client whose items are kept fresh already. */
    Need once() { return new Need(EMPTY, films).and(ONCE, every.keySet().toArray(new SignalItem[0])); }

    /** The panel in {@code mode} on a model that reads {@code items}; the receiver at the user's own pace. */
    static Need panel(Set<SignalItem> items, PanelMode mode, SignalRefresh refresh) {
        Map<SignalItem, Long> m = new EnumMap<>(SignalItem.class);
        if (mode.visible()) {
            for (SignalItem i : items) {
                if (i.card() || mode == PanelMode.DETAIL) m.put(i, i == SignalItem.HDMI_FORMAT ? refresh.periodMs : period(i.speed));
            }
        }
        return new Need(m, false);
    }

    private static long period(ReadSpeed s) { return s == ReadSpeed.ONCE ? ONCE : s == ReadSpeed.CARD ? FAST_MS : SLOW_MS; }

    /**
     * How old {@code i} may be with an HDMI input on screen or the apps ({@code hdmi} false), {@link #NEVER} when it is not
     * wanted. Here an HDMI item over the apps and a film's rate over HDMI end: no client can get one in the other's unit.
     */
    long every(SignalItem i, boolean hdmi) {
        Long ms = every.get(i);
        if (ms == null || (hdmi ? i.appsOnly() : i.hdmiOnly && !(films && i == SignalItem.HDR))) return NEVER;
        return ms;
    }
}
