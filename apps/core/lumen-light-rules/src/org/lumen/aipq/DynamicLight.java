// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import java.util.ArrayList;
import java.util.List;

/**
 * The user's option "Dynamic laser (beta)": a software dynamic black. From the frame the projector shows now
 * ({@link FrameStats}, the same capture as Full frame to black) it picks how much of the user's own light a scene needs
 * and moves the laser there, smoothly, so a dark scene gets a deeper black and a bright one keeps the full light. One
 * rule for every family with a frame source and a light ({@link DynamicLightRun}); off (the default) = stock.
 *
 * <p>Levels here are per mille of the user's own light (1000 = the light he set). The family turns them into its light
 * scale and never goes under its floor ({@link Tuning#floor}, data; the stock dynamic black of the
 * MT9681 lines itself drives the lasers to 5 % of the light, so the floor is the unit's calibrated lowest step).
 *
 * <p>The steps: (1) the curve of the chosen {@link Preset} maps the scene to a level (the mean luma against the knee,
 * the bright end against the highlight guard, so a small bright object keeps light); (2) the scene lock: within one shot
 * the level is the median of the last frames and moves only when it leaves a band around the locked level (no pumping
 * with every flicker); a cut (a far histogram) starts a new shot at once, a dissolve (a run of medium changes) is
 * followed as it goes; (3) the transition: the light moves toward the locked level on a log scale (as the eye sees it),
 * faster up than down ({@link Tuning#upMs}, {@link Tuning#downMs}), quick at a cut ({@link Tuning#cutMs}). Plain Java,
 * any thread.
 */
public final class DynamicLight {
    /** The user's own light, per mille. */
    public static final int FULL = 1000;
    /** Log offset: a level of 0 stays on the log scale. */
    static final double EPS = 10;

    /** One curve (data: a {@code preset} row of dynamic_light.tsv). */
    public static final class Preset {
        public final String name;
        /** The lowest level a scene gets, per mille of the user's light. */
        public final int floor;
        /** The mean luma, per mille of 255, at and above which a scene gets the full light. */
        public final int knee;
        /** The curve's exponent x100: above 100 darker scenes go down faster. */
        public final int gamma;
        /** How much the bright end counts, per mille: 1000 = a frame with a white highlight keeps the full light. */
        public final int guard;

        public Preset(String name, int floor, int knee, int gamma, int guard) {
            this.name = name;
            this.floor = Math.max(0, Math.min(FULL, floor));
            this.knee = Math.max(50, Math.min(FULL, knee));
            this.gamma = Math.max(20, Math.min(400, gamma));
            this.guard = Math.max(0, Math.min(FULL, guard));
        }

        public static final Preset SUBTLE = new Preset("subtle", 450, 450, 80, 800);
        public static final Preset BALANCED = new Preset("balanced", 200, 450, 100, 600);
        public static final Preset AGGRESSIVE = new Preset("aggressive", 80, 400, 120, 450);
        public static final Preset DEEP = new Preset("deep", 0, 350, 140, 350);
    }

    /**
     * The tuning, data (apps/core/lumen-light-rules/assets/lumen_aipq/dynamic_light.tsv): "key value" rows and
     * "preset name floor knee gamma guard" rows (their order = the menu's order), # starts a comment. A missing,
     * unknown or out of range value keeps its default.
     */
    public static final class Tuning {
        public final List<Preset> presets;
        /** Shortest time between two captures, ms. */
        public final int frameMs;
        /** Transition time constants, ms: brighter, darker, at a cut. */
        public final int upMs, downMs, cutMs;
        /** Histogram distance (0..1000) of a cut, and of a step of a dissolve; dissolve steps in a row. */
        public final int cutDelta, dissolveDelta, dissolveFrames;
        /** Frames of the median within a shot; the lock's band, per mille of the locked level. */
        public final int median, lockBand;
        /** A write only for a change of at least this many per mille of the light scale, at most one per writeMs. */
        public final int minStep, writeMs;
        /** No frame for this long while dimmed: the light back at once (watchdog). */
        public final int staleMs;
        /** Failed captures in a row that end a session (the light back), then retryMs before the next. */
        public final int errors, retryMs;
        /** A row with no luma above this is a black bar; the bottom band of the picture left out (subtitles), per mille. */
        public final int barLuma, subtitle;
        /** The capture point and size of the frame source. */
        public final int point, width, height;
        /** The lowest light ever written, per mille of the family's light scale (the safety floor). */
        public final int floor;

        public static final Tuning DEFAULT = new Tuning(List.of(Preset.SUBTLE, Preset.BALANCED, Preset.AGGRESSIVE,
                Preset.DEEP), new int[]{100, 450, 850, 150, 350, 60, 4, 5, 200, 4, 100, 1500, 5, 2000, 24, 120, 9, 320,
                180, 0});

        static final List<TuningRows.Key> KEYS = List.of(new TuningRows.Key("frame_ms", 16, 1000), new TuningRows.Key("up_ms", 50, 10000),
                new TuningRows.Key("down_ms", 50, 10000), new TuningRows.Key("cut_ms", 0, 2000), new TuningRows.Key("cut_delta", 50, 1000),
                new TuningRows.Key("dissolve_delta", 1, 1000), new TuningRows.Key("dissolve_frames", 1, 60), new TuningRows.Key("median", 1, 31),
                new TuningRows.Key("lock_band", 0, 1000), new TuningRows.Key("min_step", 1, 200), new TuningRows.Key("write_ms", 16, 5000),
                new TuningRows.Key("stale_ms", 200, 10000), new TuningRows.Key("errors", 1, 100), new TuningRows.Key("retry_ms", 100, 60000),
                new TuningRows.Key("bar_luma", 0, 128), new TuningRows.Key("subtitle", 0, 500), new TuningRows.Key("point", 0, 9),
                new TuningRows.Key("width", 32, 3840), new TuningRows.Key("height", 18, 2160), new TuningRows.Key("floor", 0, 1000));

        Tuning(List<Preset> presets, int[] v) {
            this.presets = List.copyOf(presets);
            frameMs = v[0];
            upMs = v[1];
            downMs = v[2];
            cutMs = v[3];
            cutDelta = v[4];
            dissolveDelta = Math.min(v[5], v[4]);
            dissolveFrames = v[6];
            median = v[7];
            lockBand = v[8];
            minStep = v[9];
            writeMs = v[10];
            staleMs = v[11];
            errors = v[12];
            retryMs = v[13];
            barLuma = v[14];
            subtitle = v[15];
            point = v[16];
            width = v[17];
            height = v[18];
            floor = v[19];
        }

        int[] values() {
            return new int[]{frameMs, upMs, downMs, cutMs, cutDelta, dissolveDelta, dissolveFrames, median, lockBand,
                    minStep, writeMs, staleMs, errors, retryMs, barLuma, subtitle, point, width, height, floor};
        }

        /** The preset of an option value (1..), null for off or an unknown number. */
        public Preset preset(int option) {
            return option >= 1 && option <= presets.size() ? presets.get(option - 1) : null;
        }

        /** The tuning of a data file's rows; problems go to {@code problems} when given. */
        public static Tuning parse(Iterable<String> rows, List<String> problems) {
            TuningRows file = new TuningRows("dynamic_light.tsv", problems == null ? new ArrayList<>() : problems);
            List<Preset> presets = new ArrayList<>();
            int[] v = file.read(rows, KEYS, DEFAULT.values(), kv -> {
                if (!kv[0].equals("preset")) return false;
                Preset p = preset(kv, file);
                if (p != null) {
                    presets.removeIf(x -> x.name.equals(p.name));
                    presets.add(p);
                }
                return true;
            });
            return new Tuning(presets.isEmpty() ? DEFAULT.presets : presets, v);
        }

        /** One "preset name floor knee gamma guard" row, null when it is wrong. */
        private static Preset preset(String[] kv, TuningRows file) {
            int[] n = file.numbers(kv, 4);
            if (n == null) return null;
            if (n[0] < 0 || n[0] > FULL || n[1] < 50 || n[1] > FULL || n[2] < 20 || n[2] > 400 || n[3] < 0 || n[3] > FULL) {
                file.bad("preset out of range: " + String.join(" ", kv));
                return null;
            }
            return new Preset(kv[1], n[0], n[1], n[2], n[3]);
        }
    }

    /** The curve: the level a scene gets under a preset, per mille of the user's light. */
    public static int target(Preset p, FrameStats s) {
        double byMean = s.mean / (255.0 * p.knee / FULL);
        double byHigh = s.high / 255.0 * p.guard / FULL;
        double x = Math.max(0, Math.min(1, Math.max(byMean, byHigh)));
        return (int) Math.round(p.floor + (FULL - p.floor) * Math.pow(x, p.gamma / 100.0));
    }

    private final Tuning t;
    private volatile Preset preset;
    private FrameStats prev;
    private final int[] window;
    private int filled, next, locked = -1, dissolveRun;
    private double level = FULL;
    private long lastAt = -1;

    public DynamicLight(Tuning t, Preset preset) {
        this.t = t == null ? Tuning.DEFAULT : t;
        this.preset = preset == null ? this.t.presets.get(0) : preset;
        this.window = new int[this.t.median];
    }

    public Tuning tuning() { return t; }

    public Preset preset() { return preset; }

    /** Another preset (the user chose one while it runs): the light moves to its curve from where it is. */
    public void preset(Preset p) {
        if (p != null) preset = p;
    }

    /** One captured frame at {@code now} (ms): the level to drive, per mille of the user's light. */
    public synchronized int frame(FrameStats s, long now) {
        int want = target(preset, s);
        int d = s.distance(prev);
        boolean first = prev == null;
        prev = s;
        boolean cut = !first && d >= t.cutDelta;
        if (cut) {
            filled = 0;
            next = 0;
            dissolveRun = 0;
        } else if (!first && d >= t.dissolveDelta) {
            dissolveRun++;
        } else {
            dissolveRun = 0;
        }
        window[next] = want;
        next = (next + 1) % window.length;
        if (filled < window.length) filled++;
        int med = median();
        boolean dissolve = dissolveRun >= t.dissolveFrames;
        if (locked < 0 || cut) locked = want;
        else if (dissolve || outside(med, locked)) locked = med;
        double tau = cut ? t.cutMs : (locked > level ? t.upMs : t.downMs);
        long dt = lastAt < 0 ? 0 : Math.max(0, now - lastAt);
        lastAt = now;
        double a = tau <= 0 ? 1 : 1 - Math.exp(-dt / tau);
        double lg = Math.log(level + EPS), lt = Math.log(locked + EPS);
        level = Math.max(0, Math.min(FULL, Math.exp(lg + (lt - lg) * a) - EPS));
        return (int) Math.round(level);
    }

    /** The level the light is at now, per mille of the user's light. */
    public synchronized int level() { return (int) Math.round(level); }

    /** The level the scene lock holds (-1 before the first frame). */
    synchronized int locked() { return locked; }

    /** Starts over at the user's full light (a pause, a new session, a source change). */
    public synchronized void reset() {
        prev = null;
        filled = 0;
        next = 0;
        locked = -1;
        dissolveRun = 0;
        level = FULL;
        lastAt = -1;
    }

    private boolean outside(int med, int lock) {
        return Math.abs(Math.log(med + EPS) - Math.log(lock + EPS)) > Math.log(1 + t.lockBand / 1000.0);
    }

    private int median() {
        int[] w = new int[filled];
        for (int i = 0; i < filled; i++) w[i] = window[i];
        java.util.Arrays.sort(w);
        return w[filled / 2];
    }
}
