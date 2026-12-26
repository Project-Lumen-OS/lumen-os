// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.ui.theme.Theme;

import java.util.HashMap;
import java.util.Map;

/**
 * The motion of the game menu (plain Java, times of the uptime clock in ms): how far the menu has come in, an element is focused, a popup
 * is open and one of its rows is lit. It is the one of the quick menu D: 300 ms on the stock ease for a focus.
 */
final class GmMotion {
    private static final long FOCUS_MS = Theme.Motion.MS300;
    /** Popup focus move (prototype .po transition: the accent fill fades between rows in 200 ms). */
    private static final long ROW_MS = 200;

    private final Map<String, Long> focusAt = new HashMap<>(), blurAt = new HashMap<>();
    private long enterAt, popupAt, rowAt;
    private int rowFrom = -1;

    GmMotion(String focused, long now) { focusAt.put(focused, now); }

    static float ease(float t) {
        t = Math.max(0f, Math.min(1f, t));
        // cubic-bezier(0,0,.58,1) is close to an ease-out cubic
        float u = 1 - t;
        return 1 - u * u * u;
    }

    void entered(long now) { enterAt = now; }

    /** What the menu still has to go to its place, 1..0. */
    float toEnter(long now) { return 1 - ease((now - enterAt) / 340f); }

    void focusMoved(String from, String to, long now) {
        blurAt.put(from, now);
        focusAt.remove(from);
        focusAt.put(to, now);
        blurAt.remove(to);
    }

    /** The element that has the focus look, null for none. */
    String focused() {
        String cur = null;
        for (String id : focusAt.keySet()) cur = id;
        return cur;
    }

    boolean focused(String id) { return focusAt.containsKey(id); }

    /** Focus progress 0..1 of element {@code id}: it grows in the focused one and falls in the one that it left. */
    float focus(String id, long now) {
        Long f = focusAt.get(id);
        if (f != null) return ease((now - f) / (float) FOCUS_MS);
        Long b = blurAt.get(id);
        if (b != null) {
            float t = (now - b) / (float) FOCUS_MS;
            if (t >= 1) { blurAt.remove(id); return 0; }
            return 1 - ease(t);
        }
        return 0;
    }

    /** A popup opened or closed. */
    void popup(long now) {
        popupAt = now;
        rowFrom = -1;
        rowAt = 0;
    }

    float toPopup(long now) { return 1 - ease((now - popupAt) / 260f); }

    /** The focus of the popup left row {@code from}. */
    void rowMoved(int from, long now) {
        rowFrom = from;
        rowAt = now;
    }

    /** Accent fill 0..1 of popup row {@code i} while {@code focused} has the focus: that one fades in, the row it left fades out. */
    float row(int i, int focused, long now) {
        float e = rowAt == 0 ? 1f : ease((now - rowAt) / (float) ROW_MS);
        if (i == focused) return rowFrom == i ? 1f : e;
        return i == rowFrom ? 1f - e : 0f;
    }

    /** Something is still on its way: the next frame is another one. */
    boolean running(long now) {
        for (Long f : focusAt.values()) if (now - f < FOCUS_MS + 20) return true;
        return !blurAt.isEmpty() || now - enterAt < 400 || now - popupAt < 300 || rowAt != 0 && now - rowAt < ROW_MS + 20;
    }
}
