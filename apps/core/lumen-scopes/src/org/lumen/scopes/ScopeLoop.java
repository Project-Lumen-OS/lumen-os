// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.scopes;

import java.util.HashMap;
import java.util.Map;
import java.util.function.LongSupplier;

import org.lumen.moduleapi.CoreProtocol;
import org.lumen.moduleapi.CorePort;

/**
 * One scope module's work while Lumen Core runs it (its row on, Android awake): ask Core's analysis feed for the next
 * frame, turn it into the scope's card and hand the card to Core's overlay host, never faster than the host takes cards
 * ({@code rate_ms}, at least {@link #MIN_MS}: four a second at most). Nothing here writes a picture, light or DBLE
 * setting, and it never opens a capture or a window: both are Core's.
 * <ul>
 * <li>Gate: Core API level 9 with the feed (frames verbs list {@code feed}) and the overlay host; otherwise the module shows
 *     nothing at all ({@link #supported} false, the loop ends): a projector without a frame capture has no scopes.</li>
 * <li>A menu or panel in front: Core keeps the card hidden ({@code shown} false); the module stops asking for frames
 *     (frames.close, the capture may stop) and asks overlay.info once every {@link #HIDDEN_MS} until the card shows
 *     again.</li>
 * <li>Another module's card holds the one panel ({@code replaced}): the module waits {@link #REPLACED_MS} before it
 *     tries again; its row turned off ({@code row_off}) or its session gone ends the loop.</li>
 * <li>Protected video: the card says so (no plot).</li>
 * </ul>
 * Plain Java: {@link #step} is the body of the loop and returns how long to wait before the next step (the feed call
 * itself waits in Core for the next frame), so host tests drive it with their own clock.
 */
public final class ScopeLoop {
    /** The card pace floor (Core's CARD_RATE_MS), the wait while hidden, after a replace, after a failed call. */
    public static final long MIN_MS = CoreProtocol.CARD_RATE_MS, HIDDEN_MS = 1000, REPLACED_MS = 2000, RETRY_MS = 1000;
    /** {@link #step}'s answer: the loop ends. */
    public static final long STOP = -1;

    private final CorePort core;
    private final Scopes.Scope scope;
    private final Words words;
    private final LongSupplier clock;
    private final String pkg;
    private final Reads reads = new Reads();
    private boolean supported, started, hidden, feeding;
    private long seq = -1, lastShow = Long.MIN_VALUE, waitUntil = Long.MIN_VALUE, rateMs = MIN_MS;
    private int shows;

    public ScopeLoop(CorePort core, Scopes.Scope scope, Words words, LongSupplier clock, String pkg) {
        this.core = core;
        this.scope = scope;
        this.words = words;
        this.clock = clock;
        this.pkg = pkg;
    }

    /** Checks what this unit's Core gives and reads the scope's rows; false: nothing to do here. */
    public boolean start() {
        started = true;
        Map<String, Object> info = core.call(CoreProtocol.OP_INFO, new HashMap<>());
        supported = CorePort.ok(info) && CorePort.i(info, CoreProtocol.KEY_API, 0) >= 9 && caps();
        if (!supported) return false;
        for (String id : scope.rows()) {
            Map<String, Object> r = core.call(CoreProtocol.CAP_ROWS + "." + CoreProtocol.ROWS_VALUE, one(CoreProtocol.KEY_ID, id));
            Object v = CorePort.ok(r) ? r.get(CoreProtocol.KEY_VALUE) : null;
            if (v instanceof String) scope.row(id, (String) v);
        }
        Map<String, Object> o = core.call(CoreProtocol.CAP_OVERLAY + "." + CoreProtocol.OVERLAY_INFO, new HashMap<>());
        if (CorePort.ok(o)) rateMs = Math.max(MIN_MS, CorePort.i(o, CoreProtocol.KEY_RATE_MS, (int) MIN_MS));
        return true;
    }

    /** The feed and the overlay host are listed by caps (frames with its feed verb, overlay with show; verbs "a|b"). */
    private boolean caps() {
        Map<String, Object> c = core.call(CoreProtocol.OP_CAPS, new HashMap<>());
        if (!CorePort.ok(c)) return false;
        Object names = c.get(CoreProtocol.KEY_NAMES), verbs = c.get(CoreProtocol.KEY_VERBS);
        if (!(names instanceof String[]) || !(verbs instanceof String[])) return false;
        String[] n = (String[]) names, v = (String[]) verbs;
        boolean feed = false, overlay = false;
        for (int i = 0; i < n.length && i < v.length; i++) {
            java.util.List<String> vs = java.util.Arrays.asList(v[i].split("\\|"));
            if (CoreProtocol.CAP_FRAMES.equals(n[i])) feed = vs.contains(CoreProtocol.FRAMES_FEED);
            if (CoreProtocol.CAP_OVERLAY.equals(n[i])) overlay = vs.contains(CoreProtocol.OVERLAY_SHOW);
        }
        return feed && overlay;
    }

    public boolean supported() { return supported; }

    /** A Core event (ModuleService.onEvent): a change of one of the scope's rows. */
    public void event(String name, String value) {
        if (!CoreProtocol.EV_FEATURE.equals(name) || value == null) return;
        String prefix = pkg + "/";
        int eq = value.indexOf('=');
        if (!value.startsWith(prefix) || eq < 0) return;
        String id = value.substring(prefix.length(), eq);
        for (String r : scope.rows()) if (r.equals(id)) scope.row(id, value.substring(eq + 1));
    }

    /** One step; the answer is how long to wait before the next one, {@link #STOP} to end. */
    public long step() {
        if (!started && !start()) return STOP;
        if (!supported) return STOP;
        long now = clock.getAsLong();
        if (waitUntil != Long.MIN_VALUE && now < waitUntil) return waitUntil - now;
        if (hidden) return whileHidden(now);
        Map<String, Object> a = new HashMap<>();
        a.put(CoreProtocol.KEY_WANT, scope.want());
        a.put(CoreProtocol.KEY_AFTER, seq);
        a.put(CoreProtocol.KEY_WAIT_MS, CoreProtocol.FEED_WAIT_MS);
        Feed f = Feed.of(core.call(CoreProtocol.CAP_FRAMES + "." + CoreProtocol.FRAMES_FEED, a));
        feeding = true;
        now = clock.getAsLong();
        if (f == null) return pause(now, RETRY_MS);
        if (f.refused == null) {
            if (f.seq <= seq) return 0;                        // no newer frame within Core's wait: ask again
            seq = f.seq;
        }
        if (lastShow != Long.MIN_VALUE && now - lastShow < rateMs) return lastShow + rateMs - now;
        if (scope.reads()) reads.refresh(core, now);
        Card card = scope.card(f, reads, words);
        if (card == null) return 0;
        Map<String, Object> r = core.call(CoreProtocol.CAP_OVERLAY + "." + CoreProtocol.OVERLAY_SHOW, card.args());
        lastShow = now;
        shows++;
        return answer(r, now);
    }

    private long answer(Map<String, Object> r, long now) {
        Object refused = r == null ? null : r.get(CoreProtocol.KEY_REFUSED);
        String reason = r == null ? null : r.get(CoreProtocol.KEY_REASON) instanceof String
                ? (String) r.get(CoreProtocol.KEY_REASON) : refused instanceof String ? (String) refused : null;
        if (Boolean.TRUE.equals(refused) || (refused instanceof String && !((String) refused).isEmpty())) {
            if (CoreProtocol.WHY_ROW_OFF.equals(reason) || CoreProtocol.WHY_NO_SESSION.equals(reason)) {
                supported = false;
                return STOP;
            }
            if (CoreProtocol.WHY_REPLACED.equals(reason)) return pause(now, REPLACED_MS);
            if (CoreProtocol.WHY_HIDDEN.equals(reason)) return hide(now);
            return pause(now, rateMs);
        }
        if (!CorePort.ok(r)) return pause(now, RETRY_MS);
        if (r.containsKey(CoreProtocol.KEY_SHOWN) && !CorePort.b(r, CoreProtocol.KEY_SHOWN)) return hide(now);
        return 0;
    }

    /** The card waits behind a menu: no frames meanwhile, the host asked once a second. */
    private long hide(long now) {
        hidden = true;
        closeFeed();
        return pause(now, HIDDEN_MS);
    }

    private long whileHidden(long now) {
        Map<String, Object> o = core.call(CoreProtocol.CAP_OVERLAY + "." + CoreProtocol.OVERLAY_INFO, new HashMap<>());
        Object by = CorePort.ok(o) ? o.get(CoreProtocol.KEY_HIDDEN_BY) : null;
        if (CorePort.b(o, CoreProtocol.KEY_SHOWN) || (CorePort.ok(o) && (by == null || "".equals(by)))) {
            hidden = false;
            return 0;
        }
        return pause(now, HIDDEN_MS);
    }

    private long pause(long now, long ms) {
        waitUntil = now + ms;
        return ms;
    }

    private void closeFeed() {
        if (!feeding) return;
        feeding = false;
        core.call(CoreProtocol.CAP_FRAMES + ".close", new HashMap<>());
    }

    /** Cards handed to Core so far (host tests). */
    public int shows() { return shows; }

    public boolean hidden() { return hidden; }

    private static Map<String, Object> one(String k, Object v) {
        Map<String, Object> m = new HashMap<>();
        m.put(k, v);
        return m;
    }
}
