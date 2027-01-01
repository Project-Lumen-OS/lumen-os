// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.lumen.moduleapi.CoreProtocol;

/**
 * Lumen Core's capability "events": what happened on the unit, for modules that
 * must follow it (Android asleep or awake, a source change, a menu feature changed, the light taken back, the signal,
 * the picture mode). The projector app posts ({@link #post}); a module asks "events.poll" with the last sequence number
 * it saw and gets what came after it. Every Core answer carries the newest sequence number (CoreCalls.eventSeq), so a
 * module looks only when something happened. The newest {@link #KEEP} events are kept; a module that fell further
 * behind gets the oldest kept ones and {@code lost}. Plain Java, any thread.
 */
public final class CoreEvents implements CoreCalls.Capability {
    /** Events kept for slow modules. */
    static final int KEEP = 64;

    private record Event(long seq, String name, String value) { }

    private final Deque<Event> kept = new ArrayDeque<>();
    private long seq;

    /** An event from the projector app (name: CoreProtocol.EV_*, value: free text, "" when none). */
    public synchronized void post(String name, String value) {
        if (name == null || name.isEmpty()) return;
        kept.addLast(new Event(++seq, name, value == null ? "" : value));
        while (kept.size() > KEEP) kept.removeFirst();
    }

    /** The newest sequence number (0 before the first event). */
    public synchronized long seq() { return seq; }

    @Override public String[] verbs() { return new String[] {"poll"}; }

    @Override public Map<String, String> limits() {
        return Map.of("keep", String.valueOf(KEEP), "names", String.join(",", CoreProtocol.EV_SCREEN, CoreProtocol.EV_SOURCE, CoreProtocol.EV_FEATURE,
                CoreProtocol.EV_PICTURE_MODE, CoreProtocol.EV_SIGNAL, CoreProtocol.EV_LIGHT_BACK, CoreProtocol.EV_STEREO, CoreProtocol.EV_HUD, CoreProtocol.EV_GLASSES));
    }

    @Override public synchronized Map<String, Object> call(String verb, Map<String, Object> args, Object client) {
        if (!"poll".equals(verb)) return null;
        long since = args != null && args.get(CoreProtocol.KEY_SINCE) instanceof Number n ? n.longValue() : 0;
        List<Event> news = kept.stream().filter(e -> e.seq() > since).toList();
        return Map.of(CoreProtocol.KEY_SEQ, seq, CoreProtocol.KEY_NAMES, news.stream().map(Event::name).toArray(String[]::new),
                CoreProtocol.KEY_VALUES, news.stream().map(Event::value).toArray(String[]::new),
                CoreProtocol.KEY_SEQS, news.stream().map(e -> String.valueOf(e.seq())).collect(Collectors.joining(",")),
                "lost", since < seq - kept.size());                // the newest are kept, without a gap
    }
}
