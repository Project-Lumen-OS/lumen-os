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
 * <p><b>The limit.</b> As long as nobody looks at the heat the light never gets brighter than the projector itself had it when Lumen looked
 * first in this boot ({@link Boot}): the user may lower it and take that back, laser by laser, and nothing else. What is above that belongs
 * to the guard over the heat (org.lumen.jmgo.heat.HeatGuard), which opens it and holds the light down when it is hot ({@link #room}). Currents
 * that no level of the table holds are no light that Lumen knows: then it reads nothing and writes nothing, but for {@link #tame}.
 */
public final class DlpBrightness {
    /** BaseDisplayPolicy.setBrightness: one step of the fade is at most this many per cent of the range, at 30 steps a second. */
    static final int STEP_PERCENT = 20;
    static final long STEP_MS = 1000 / 30;
    /** {@link #room}: no more than the light of the start. */
    public static final int START = 0;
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

    /** What became of a light that may be too bright. */
    public enum Fit {
        /** It has no more than it may have. */
        KEPT,
        LOWERED,
        /** It cannot be read, or did not go down. */
        FAILED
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
    /** The word of the guard, on the thread of the calls: how far the light may go, and where it is held. */
    private int open = START, held;
    /** The first look of this process, for a boot that keeps none. */
    private int[] looked;

    public DlpBrightness(Shark shark, LightTable table, Boot boot, Pause pause, Consumer<String> log) {
        this.shark = shark;
        this.table = table;
        this.boot = boot;
        this.pause = pause;
        this.log = log;
        held = table.size();
    }

    /** How many levels the model has. */
    public int levels() { return table.size(); }

    /**
     * The word of the guard over the heat, until the next one. {@code open}: the light may go up to this level even if it was darker at the start,
     * {@link #START} for no more than that. {@code held}: and in no case over this one, {@link #levels} for none.
     */
    public void room(int open, int held) {
        this.open = open;
        this.held = held;
    }

    /** The level nearest to the light as it is, whatever it may have; 0 when it cannot be read. */
    public int level() {
        int[] now = currents();
        return now == null || !table.holds(now) ? 0 : table.nearest(now);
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
        if (boot.first() == null && !boot.keep(text(looked))) {
            log.accept("light level " + level + " not written: the limit " + text(looked) + " is not on the disk");
            return false;
        }
        return go(level, now, level == table.nearest(limit) ? limit : lower(table.at(level), limit));
    }

    /**
     * What somebody has lent goes back: {@code level}, or as near to it as the light may go. False when more has to follow: the light was not taken, or
     * nobody has looked at the heat yet.
     */
    public boolean back(int level) {
        Level now = read();
        return now != null && set(Math.min(level, now.top)) && (level <= now.top || open > START);
    }

    /** Down to what the light may have now. This way needs no mark on the disk. A light darker than the table is none of Lumen's, and stays. */
    public Fit fit() {
        int[] now = currents(), limit = limit(now);
        if (limit == null) return now != null && !table.holds(now) && LightTable.within(now, table.at(levels())) ? Fit.KEPT : Fit.FAILED;
        if (table.nearest(now) <= table.nearest(limit)) return Fit.KEPT;
        return go(table.nearest(limit), now, limit) ? Fit.LOWERED : Fit.FAILED;
    }

    /**
     * No laser has more than at the brightest level: one that has goes down to that. The performance mode of the stock is such a light (BRIGHTNESS_VALUE,
     * mode 16), and the stock keeps it for the next start. False while the light cannot be read, or was not taken.
     */
    public boolean tame() {
        int[] now = currents(), top = table.at(levels());
        if (now == null || LightTable.within(now, top)) return now != null;
        int[] to = lower(now, top);
        return go(table.nearest(to), now, to);
    }

    private boolean go(int level, int[] now, int[] to) {
        int steps = steps(now, to);
        for (int i = 1; i <= steps; i++) {
            if (i > 1) pause.ms(STEP_MS);
            if (!put(between(now, to, i, steps))) return false;
        }
        boolean there = Arrays.equals(currents(), to);
        log.accept("light level " + level + ": " + text(to) + (there ? "" : " not read back"));
        return there;
    }

    /** The most that the light may have now; null while it is none that Lumen knows. */
    private int[] limit(int[] now) {
        int[] start = start(now);
        if (start == null) return null;
        int[] most = open > START && LightTable.within(start, table.at(open)) ? table.at(open) : start;
        return lower(most, table.at(held));
    }

    /** The currents of the first look of this boot. */
    private int[] start(int[] now) {
        if (now == null || !table.holds(now)) return null;
        int[] first = parse(boot.first());
        if (first != null) return table.holds(first) ? first : null;
        if (looked == null) looked = now;
        boot.keep(text(looked));
        return looked;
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
