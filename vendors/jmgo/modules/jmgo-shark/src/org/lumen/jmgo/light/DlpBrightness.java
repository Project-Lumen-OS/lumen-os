// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.light;

import org.lumen.jmgo.shark.Shark;
import org.lumen.jmgo.shark.SharkCall;
import org.lumen.jmgo.shark.SharkException;

import java.util.Arrays;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The light level of a JMGO DLP projector, as the row of its stock settings (LightCfg70: levels 1 to 10; hippo set(512) ->
 * BaseDisplayPolicy.setBrightness): the currents of the level in one text, id 201, in steps of at most 20 % at 30 a second.
 *
 * <p><b>The limit.</b> The stock lowers the light when a laser gets hot, limits it while the iris is nearly closed, and drives the fan by
 * these temperatures (JmGOSystemCheckThread, LinkageConfig aperture_birghtness_limit, GeneralFanPolicy). None of it runs under Lumen. So
 * the light never gets brighter than the projector itself had it when Lumen looked first in this boot ({@link Boot}): the user may lower it
 * and take that back, laser by laser, and nothing else. Currents that no level of the table holds are no light that Lumen knows: then it
 * reads nothing and writes nothing.
 */
public final class DlpBrightness {
    /** BaseDisplayPolicy.setBrightness: one step of the fade is at most this many per cent of the range, at 30 steps a second. */
    static final int STEP_PERCENT = 20;
    static final long STEP_MS = 1000 / 30;
    private static final Pattern CURRENTS = Pattern.compile("R(\\d{1,4})G(\\d{1,4})B(\\d{1,4})C(\\d{1,4})");

    /** The currents at the first look of this boot, kept over a restart of the app. */
    public interface Boot {
        /** Null while this boot has none. */
        String first();

        /** On disk when it returns true, or this boot has no name to keep it under. False: no level may be written, for the next start would take it for the first. */
        boolean keep(String currents);
    }

    /** Waits on the thread of the calls. */
    public interface Pause {
        void ms(long ms);
    }

    /** The level now and the brightest one that may be chosen. */
    public static final class Level {
        public final int now, top;

        Level(int now, int top) {
            this.now = now;
            this.top = top;
        }
    }

    private final Shark shark;
    private final LightTable table;
    private final Boot boot;
    private final Pause pause;
    private final Consumer<String> log;

    public DlpBrightness(Shark shark, LightTable table, Boot boot, Pause pause, Consumer<String> log) {
        this.shark = shark;
        this.table = table;
        this.boot = boot;
        this.pause = pause;
        this.log = log;
    }

    /** Null when the light cannot be read, or is none that the table holds. */
    public Level read() {
        int[] now = currents(), limit = limit(now);
        return limit == null ? null : new Level(Math.min(table.nearest(now), table.nearest(limit)), table.nearest(limit));
    }

    /** True when the light reads as {@code level} afterwards. */
    public boolean set(int level) {
        int[] now = currents(), limit = limit(now);
        if (limit == null || level < 1 || level > table.nearest(limit)) {
            log.accept("light level " + level + " refused, limit " + (limit == null ? "unknown" : text(limit)));
            return false;
        }
        if (boot.first() == null && !boot.keep(text(limit))) {
            log.accept("light level " + level + " not written: the limit " + text(limit) + " is not on the disk");
            return false;
        }
        int[] to = level == table.nearest(limit) ? limit : lower(table.at(level), limit);
        int steps = steps(now, to);
        for (int i = 1; i <= steps; i++) {
            if (i > 1) pause.ms(STEP_MS);
            if (!put(between(now, to, i, steps))) return false;
        }
        boolean there = Arrays.equals(currents(), to);
        log.accept("light level " + level + ": " + text(to) + (there ? "" : " not read back"));
        return there;
    }

    /** The currents of the first look of this boot; null while the light is none that Lumen knows. */
    private int[] limit(int[] now) {
        if (now == null || !table.holds(now)) return null;
        int[] first = parse(boot.first());
        if (first != null) return table.holds(first) ? first : null;
        boot.keep(text(now));
        return now;
    }

    private static int[] lower(int[] a, int[] b) {
        int[] out = new int[LightTable.LASERS];
        Arrays.setAll(out, i -> Math.min(a[i], b[i]));
        return out;
    }

    /** BaseDisplayPolicy.setBrightnessAnim. */
    private int steps(int[] from, int[] to) {
        int[] low = table.at(1), high = table.at(table.size());
        int most = 0;
        for (int i = 0; i < LightTable.LASERS; i++) {
            if (high[i] > low[i]) most = Math.max(most, Math.abs(to[i] - from[i]) * 100 / (high[i] - low[i]));
        }
        return most <= STEP_PERCENT ? 1 : most / STEP_PERCENT + 1;
    }

    private static int[] between(int[] from, int[] to, int step, int steps) {
        int[] out = new int[LightTable.LASERS];
        Arrays.setAll(out, i -> (to[i] - from[i]) * step / steps + from[i]);
        return out;
    }

    private boolean put(int[] currents) {
        try {
            if (shark.putText(SharkCall.DISPLAY_SET_BRIGHTNESS, text(currents)) >= 0) return true;
            log.accept("light " + text(currents) + " refused by the vendor");
        } catch (SharkException e) {
            log.accept("light " + text(currents) + ": " + e.getMessage());
        }
        return false;
    }

    private int[] currents() {
        try {
            return parse(shark.getText(SharkCall.DISPLAY_GET_BRIGHTNESS));
        } catch (SharkException e) {
            log.accept("light not read: " + e.getMessage());
            return null;
        }
    }

    /** BaseDisplayPolicy.toBrightnessValueStr. */
    private static String text(int[] c) { return "R" + c[0] + "G" + c[1] + "B" + c[2] + "C" + c[3]; }

    private static int[] parse(String text) {
        Matcher m = CURRENTS.matcher(text == null ? "" : text.trim());
        if (!m.matches()) return null;
        int[] out = new int[LightTable.LASERS];
        Arrays.setAll(out, i -> Integer.parseInt(m.group(i + 1)));
        return out;
    }
}
