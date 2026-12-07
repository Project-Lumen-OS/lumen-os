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
 * scale and never goes under its floor ({@link Tuning#floor}, data; ebl-1207 EVIDENCE_RU: the stock dynamic black of the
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
    /** The option's key in the store: 0 (or none) off, 1.. the preset's number in {@link Tuning#presets}. */
    public static final String OPTION = "dynamic_light";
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

        public static final Preset SUBTLE = new Preset("subtle", 550, 450, 60, 950);
        public static final Preset BALANCED = new Preset("balanced", 300, 400, 80, 850);
        public static final Preset AGGRESSIVE = new Preset("aggressive", 120, 350, 100, 750);
        public static final Preset DEEP = new Preset("deep", 0, 300, 120, 650);
    }

    /**
     * The tuning, data (vendors/xgimi/modules/lumen-aipq/assets/lumen_aipq/dynamic_light.tsv): "key value" rows and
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

        static final String[] KEYS = {"frame_ms", "up_ms", "down_ms", "cut_ms", "cut_delta", "dissolve_delta",
                "dissolve_frames", "median", "lock_band", "min_step", "write_ms", "stale_ms", "errors", "retry_ms",
                "bar_luma", "subtitle", "point", "width", "height", "floor"};
        static final int[][] RANGE = {{16, 1000}, {50, 10000}, {50, 10000}, {0, 2000}, {50, 1000}, {1, 1000}, {1, 60},
                {1, 31}, {0, 1000}, {1, 200}, {16, 5000}, {200, 10000}, {1, 100}, {100, 60000}, {0, 128}, {0, 500},
                {0, 9}, {32, 3840}, {18, 2160}, {0, 1000}};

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
            int[] v = DEFAULT.values();
            List<String> bad = problems == null ? new ArrayList<>() : problems;
            List<Preset> presets = new ArrayList<>();
            for (String raw : rows) {
                String row = raw.replaceAll("#.*", "").trim();
                if (row.isEmpty()) continue;
                String[] kv = row.split("\\s+");
                if (kv[0].equals("preset")) {
                    Preset p = preset(kv, bad);
                    if (p != null) {
                        presets.removeIf(x -> x.name.equals(p.name));
                        presets.add(p);
                    }
                    continue;
                }
                int i = -1;
                for (int k = 0; k < KEYS.length; k++) if (KEYS[k].equals(kv[0])) i = k;
                if (i < 0 || kv.length != 2) {
                    bad.add("dynamic_light.tsv: " + row);
                    continue;
                }
                try {
                    int n = Integer.parseInt(kv[1]);
                    if (n < RANGE[i][0] || n > RANGE[i][1]) bad.add("dynamic_light.tsv: " + kv[0] + " out of range: " + n);
                    else v[i] = n;
                } catch (NumberFormatException e) {
                    bad.add("dynamic_light.tsv: " + row);
                }
            }
            return new Tuning(presets.isEmpty() ? DEFAULT.presets : presets, v);
        }

        private static Preset preset(String[] kv, List<String> bad) {
            if (kv.length != 6 || !kv[1].matches("[a-z_]+")) {
                bad.add("dynamic_light.tsv: " + String.join(" ", kv));
                return null;
            }
            try {
                int floor = Integer.parseInt(kv[2]), knee = Integer.parseInt(kv[3]), gamma = Integer.parseInt(kv[4]),
                        guard = Integer.parseInt(kv[5]);
                if (floor < 0 || floor > FULL || knee < 50 || knee > FULL || gamma < 20 || gamma > 400 || guard < 0
                        || guard > FULL) {
                    bad.add("dynamic_light.tsv: preset out of range: " + String.join(" ", kv));
                    return null;
                }
                return new Preset(kv[1], floor, knee, gamma, guard);
            } catch (NumberFormatException e) {
                bad.add("dynamic_light.tsv: " + String.join(" ", kv));
                return null;
            }
        }
    }

    /** The option as the family's store keeps it (null: reads off, takes nothing). */
    public static final class Option {
        private final PictureHold.Store store;

        public Option(PictureHold.Store store) { this.store = store; }

        /** The stored value: 0 off, 1.. a preset. */
        public int get() {
            try {
                return store == null ? 0 : Math.max(0, store.get(OPTION, 0));
            } catch (RuntimeException e) {
                return 0;
            }
        }

        /** Stored and read back (false when the store did not take it). */
        public boolean set(int v) {
            try {
                return store != null && v >= 0 && store.put(OPTION, v) && store.get(OPTION, -1) == v;
            } catch (RuntimeException e) {
                return false;
            }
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
