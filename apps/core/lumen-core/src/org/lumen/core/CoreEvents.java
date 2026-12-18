// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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

    private static final class Event {
        final long seq;
        final String name, value;

        Event(long seq, String name, String value) {
            this.seq = seq;
            this.name = name;
            this.value = value;
        }
    }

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
        Map<String, String> m = new LinkedHashMap<>();
        m.put("keep", String.valueOf(KEEP));
        m.put("names", String.join(",", CoreProtocol.EV_SCREEN, CoreProtocol.EV_SOURCE, CoreProtocol.EV_FEATURE,
                CoreProtocol.EV_PICTURE_MODE, CoreProtocol.EV_SIGNAL, CoreProtocol.EV_LIGHT_BACK, CoreProtocol.EV_STEREO,
                CoreProtocol.EV_HUD));
        return m;
    }

    @Override public synchronized Map<String, Object> call(String verb, Map<String, Object> args, Object client) {
        if (!"poll".equals(verb)) return null;
        long since = 0;
        Object s = args == null ? null : args.get(CoreProtocol.KEY_SINCE);
        if (s instanceof Long) since = (Long) s;
        else if (s instanceof Integer) since = (Integer) s;
        List<String> names = new ArrayList<>(), values = new ArrayList<>();
        StringBuilder seqs = new StringBuilder();
        long first = kept.isEmpty() ? seq + 1 : kept.peekFirst().seq;
        for (Event e : kept) {
            if (e.seq <= since) continue;
            names.add(e.name);
            values.add(e.value);
            if (seqs.length() > 0) seqs.append(',');
            seqs.append(e.seq);
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put(CoreProtocol.KEY_SEQ, seq);
        r.put(CoreProtocol.KEY_NAMES, names.toArray(new String[0]));
        r.put(CoreProtocol.KEY_VALUES, values.toArray(new String[0]));
        r.put(CoreProtocol.KEY_SEQS, seqs.toString());
        r.put("lost", since < seq && since + 1 < first);
        return r;
    }
}
