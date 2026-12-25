// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.light;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The light levels of a model as its stock has them: the currents of the red, green, blue and white laser for each step of its light row,
 * the darkest first (hippo_configs.xml DISPLAY_BRIGHTNESS_INTERPOLATOR, which the stock's row asks at 0, 11, 22 ... 88 and 100 %, the points
 * of that table). Data of the model: devices/&lt;code&gt;/hal/light.tsv.
 */
public final class LightTable {
    static final int LASERS = 4;

    private final List<int[]> levels;

    private LightTable(List<int[]> levels) { this.levels = levels; }

    /** Rows of four numbers behind the level; # begins a comment. A table that does not get brighter from row to row is refused. */
    public static LightTable parse(String text) {
        List<int[]> out = new ArrayList<>();
        for (String line : text.split("\n")) {
            if (line.isEmpty() || line.startsWith("#")) continue;
            int[] row = Arrays.stream(line.split("\t")).mapToInt(Integer::parseInt).toArray();
            if (row.length != LASERS + 1 || row[0] != out.size() + 1) throw new IllegalArgumentException("light level: " + line);
            int[] currents = Arrays.copyOfRange(row, 1, row.length);
            if (!out.isEmpty() && !within(out.get(out.size() - 1), currents)) throw new IllegalArgumentException("darker than the level before: " + line);
            out.add(currents);
        }
        if (out.isEmpty()) throw new IllegalArgumentException("no light level");
        return new LightTable(out);
    }

    int size() { return levels.size(); }

    /** The currents of {@code level}, 1 the darkest. */
    int[] at(int level) { return levels.get(level - 1).clone(); }

    /** The currents are between the darkest and the brightest level, laser by laser. */
    boolean holds(int[] currents) { return within(at(1), currents) && within(currents, at(size())); }

    /** The level nearest to {@code currents}, the darker one of two. */
    int nearest(int[] currents) {
        int best = 1;
        for (int level = 2; level <= size(); level++) if (distance(level, currents) < distance(best, currents)) best = level;
        return best;
    }

    private int distance(int level, int[] currents) {
        int sum = 0;
        for (int i = 0; i < LASERS; i++) sum += Math.abs(levels.get(level - 1)[i] - currents[i]);
        return sum;
    }

    /** No laser of {@code low} has more than in {@code high}. */
    static boolean within(int[] low, int[] high) {
        for (int i = 0; i < LASERS; i++) if (low[i] > high[i]) return false;
        return true;
    }
}
