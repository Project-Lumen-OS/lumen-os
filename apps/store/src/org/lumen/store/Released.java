// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import java.time.Instant;
import java.time.ZoneId;

/**
 * When the newest version of an entry came out, as the screens say it now. It is only shown: nothing is offered, sorted or installed by it. Plain Java.
 *
 * @param at       the time, in milliseconds since 1970
 * @param recent   it came out in the last {@link #NEW_DAYS} days
 * @param withYear the year has to be said: it is another one, and the last weeks do not tell which
 */
record Released(long at, boolean recent, boolean withYear) {
    static final int NEW_DAYS = 14;
    private static final long DAY = 86_400_000L;
    /** No package of the Store is older. A server that does not know the time of a file says 1970. */
    private static final long FIRST = Instant.parse("2026-01-01T00:00:00Z").toEpochMilli();

    /** Null for a time that cannot be true, 0 for one that nobody has said yet among them. A day is left for clocks that differ. */
    static Released of(long at, long now, ZoneId zone) {
        if (at < FIRST || at > now + DAY) return null;
        boolean recent = now - at < NEW_DAYS * DAY;
        return new Released(at, recent, !recent && year(at, zone) != year(now, zone));
    }

    private static int year(long at, ZoneId zone) { return Instant.ofEpochMilli(at).atZone(zone).getYear(); }
}
