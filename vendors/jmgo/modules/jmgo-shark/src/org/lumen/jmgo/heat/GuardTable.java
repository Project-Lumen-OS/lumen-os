// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.heat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The numbers of the {@link HeatGuard}: data of the line, hal/heat_guard.tsv, where each row has its meaning and its source. Times in milliseconds. */
public final class GuardTable {
    /** One step of the fans. */
    static final class Fans {
        /** The hottest laser from here on; a laser that cools down comes to this step under {@code back}. */
        final double from, back;
        final int[] duty;

        Fans(double from, double back, int[] duty) {
            this.from = from;
            this.back = back;
            this.duty = duty;
        }
    }

    private static final Map<String, Integer> ROWS = Map.of("look", 3, "count", 3, "countdown", 1, "nonsense", 1, "laser", 2, "lower", 1, "iris", 1, "floor", 2);

    final long lookMs, wrongMs, fansMs, earlyMs;
    final int count, countEarly, countdown, lower, iris;
    final double nonsense, dimAt, endAt;
    final int[] floor;
    /** The coolest first. */
    final List<Fans> fans;

    private GuardTable(Map<String, double[]> rows, List<Fans> fans) {
        double[] look = rows.get("look"), counts = rows.get("count"), laser = rows.get("laser");
        lookMs = ms(look[0]);
        wrongMs = ms(look[1]);
        fansMs = ms(look[2]);
        count = (int) counts[0];
        countEarly = (int) counts[1];
        earlyMs = ms(counts[2]);
        countdown = (int) rows.get("countdown")[0];
        nonsense = rows.get("nonsense")[0];
        dimAt = laser[0];
        endAt = laser[1];
        lower = (int) rows.get("lower")[0];
        iris = (int) rows.get("iris")[0];
        floor = whole(rows.get("floor"), 0);
        this.fans = Collections.unmodifiableList(fans);
    }

    /** Looks in a row before something is done, {@code now} after the start of the projector. */
    int count(long now) { return now < earlyMs ? countEarly : count; }

    /** Every row once, the fans in the order of their temperatures; # begins a comment. A table with a hole in it is none. */
    public static GuardTable parse(String text) {
        Map<String, double[]> rows = new HashMap<>();
        List<Fans> fans = new ArrayList<>();
        for (String line : text.split("\n")) {
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] f = line.split("\t");
            double[] n = Arrays.stream(f).skip(1).mapToDouble(Double::parseDouble).toArray();
            if (f[0].equals("fan")) {
                Fans before = fans.isEmpty() ? null : fans.get(fans.size() - 1);
                if (n.length != 4 || n[1] < n[0] || before != null && n[0] <= before.back) throw new IllegalArgumentException("fans: " + line);
                fans.add(new Fans(n[0], n[1], whole(n, 2)));
            } else if (!Integer.valueOf(n.length).equals(ROWS.get(f[0])) || rows.put(f[0], n) != null) {
                throw new IllegalArgumentException("guard: " + line);
            }
        }
        if (rows.size() != ROWS.size() || fans.isEmpty()) throw new IllegalArgumentException("the guard has only " + rows.keySet() + " and " + fans.size() + " steps of the fans");
        GuardTable t = new GuardTable(rows, fans);
        if (t.lookMs < 1 || t.wrongMs < 1 || t.fansMs < 1 || t.count < 1 || t.countEarly < t.count || t.lower < 1 || t.iris < 1 || t.endAt < t.dimAt || t.dimAt <= t.nonsense) {
            throw new IllegalArgumentException("a guard that never acts");
        }
        return t;
    }

    private static long ms(double seconds) { return Math.round(seconds * 1000); }

    private static int[] whole(double[] n, int from) { return Arrays.stream(n).skip(from).mapToInt(d -> (int) d).toArray(); }
}
