/*
 * Copyright (C) 2026 Lumen OS
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.lumen.airplay;

import java.util.HashMap;
import java.util.Map;
import java.util.TreeSet;

/** The addresses under which the phones find the projector, and whether they are other ones than before (plain Java). */
final class NetworkAddresses<N> {
    enum Change { FIRST, SAME, OTHER }

    private final Map<N, String> of = new HashMap<>();
    private String last;

    void put(N network, String addresses) { of.put(network, addresses); }

    void remove(N network) { of.remove(network); }

    void clear() {
        of.clear();
        last = null;
    }

    /** A network is up. */
    boolean any() { return !of.isEmpty(); }

    /** Compared with the look before. */
    Change look() {
        String now = String.join("|", new TreeSet<>(of.values())), was = last;
        last = now;
        return was == null ? Change.FIRST : was.equals(now) ? Change.SAME : Change.OTHER;
    }
}
