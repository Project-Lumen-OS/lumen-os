// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The user's option "Full frame to black (beta)" (FFTB, the community name): when the whole frame is black the light
 * goes off, the first frame with a picture gives it back. One rule for every projector family with a frame source
 * ({@link BlackFrameRun.Frames}) and a light ({@link BlackFrameRun.Light}); off (the default) = stock, nothing is read.
 *
 * <p>The rule (the way the Tesseract VP processor does it): the light goes off at the
 * {@link Tuning#frames}th black frame in a row (3: two frames are black and the third is black too) and comes back at
 * the very first frame that is not black, with no count and no delay. What "black" means is a {@link Level} (data, one
 * of them chosen by name): a pixel is lit when the largest of its R, G and B is above {@link Level#black}; a frame is
 * black when at most {@link Level#noisePx} pixels are lit (the dither and compression noise of a video's black, counted
 * at 1920x1080 and scaled to the capture size) and none of them is above {@link Level#noiseMax}. So a subtitle, a menu
 * or a logo (bright pixels, however few) is always a picture, and a letterboxed frame is black only when the picture
 * between its bars is black too. A session first has to see one frame with a picture before it may switch anything
 * off: a capture buffer the hardware never wrote reads black, and that must never put the light out. Plain Java, any
 * thread.
 */
public final class BlackFrame {
    /** {@link #frame}'s value for a frame with a picture pixel (above {@link Level#noiseMax}). */
    public static final int PICTURE = Integer.MAX_VALUE;

    /** What the light has to do after a frame. */
    public enum Act { NONE, OFF, ON }

    /**
     * What counts as a black frame (a sensitivity preset, data: a {@code level} row of black_frame.tsv). The menu has
     * one switch; the preset is chosen in the data file ({@code preset} row).
     */
    public static final class Level {
        /** The size {@link #noisePx} is counted at. */
        public static final int REF_PIXELS = 1920 * 1080;

        public final String name;
        /** The highest max(R, G, B) code of a black pixel (8-bit): above it a pixel is lit. */
        public final int black;
        /** The highest code a lit pixel may have and still be noise: above it the frame has a picture. */
        public final int noiseMax;
        /** Lit (noise) pixels a black frame may have, counted at 1920x1080. */
        public final int noisePx;

        public Level(String name, int black, int noiseMax, int noisePx) {
            this.name = name;
            this.black = black;
            this.noiseMax = Math.max(black, noiseMax);
            this.noisePx = noisePx;
        }

        /** The noise pixels a black frame may have at a capture of {@code w} x {@code h}. */
        public int allowance(int w, int h) { return (int) ((long) noisePx * w * h / REF_PIXELS); }

        /** The built-in levels, the same as the data file's rows. */
        public static final Level VIDEO_BLACK = new Level("video_black", 16, 64, 2000);
        public static final Level BALANCED = new Level("balanced", 8, 32, 500);
        public static final Level STRICT = new Level("strict", 3, 3, 0);
    }

    /**
     * The tuning, data (apps/core/lumen-light-rules/assets/lumen_aipq/black_frame.tsv): one "key value" row each,
     * "level name black noise_max noise_px" rows for the presets and one "preset name" row, # starts a comment. A
     * missing, unknown or out of range value keeps its default.
     */
    public static final class Tuning {
        /** The chosen preset: what counts as a black frame. */
        public final Level level;
        /** Black frames in a row: the light goes off at this one. */
        public final int frames;
        /** Shortest time between two captures, ms (the capture itself may take longer). */
        public final int frameMs;
        /** Failed captures in a row that end a session (the light comes back), then {@link #retryMs} before the next. */
        public final int errors;
        public final int retryMs;
        /** No frame for this long while the light is off: the watchdog gives the light back at once. */
        public final int staleMs;
        /** The frame source's capture point and the size it scales the frame to. */
        public final int point, width, height;
        /**
         * The fade, for a hard cut to black and back is too abrupt: {@link #fadeOutMs} of
         * dimming before the light goes off (each step halves the light), {@link #fadeInMs} of rising after it comes
         * back at the first picture (on at once at the dimmed level, then up to the user's light), one step every
         * {@link #fadeStepMs} (Lumen Core lets a module dim at most once per 80 ms). 0 = the hard switch of before.
         */
        public final int fadeOutMs, fadeInMs, fadeStepMs;

        public static final Tuning DEFAULT = new Tuning(Level.VIDEO_BLACK, 3, 16, 5, 2000, 1500, 9, 640, 360,
                300, 200, 100);

        /** A tuning without a fade (the hard switch). */
        public Tuning(Level level, int frames, int frameMs, int errors, int retryMs, int staleMs, int point, int width,
                int height) {
            this(level, frames, frameMs, errors, retryMs, staleMs, point, width, height, 0, 0, 100);
        }

        public Tuning(Level level, int frames, int frameMs, int errors, int retryMs, int staleMs, int point, int width,
                int height, int fadeOutMs, int fadeInMs, int fadeStepMs) {
            this.level = level;
            this.frames = frames;
            this.frameMs = frameMs;
            this.errors = errors;
            this.retryMs = retryMs;
            this.staleMs = staleMs;
            this.point = point;
            this.width = width;
            this.height = height;
            this.fadeOutMs = Math.max(0, fadeOutMs);
            this.fadeInMs = Math.max(0, fadeInMs);
            this.fadeStepMs = Math.max(1, fadeStepMs);
        }

        /** Fade steps of {@code ms} (0 = no fade). */
        public int steps(int ms) { return ms <= 0 ? 0 : Math.max(1, ms / fadeStepMs); }

        /** The noise pixels a black frame may have at this capture size. */
        public int allowance() { return level.allowance(width, height); }

        private static final List<TuningRows.Key> KEYS = List.of(new TuningRows.Key("frames", 1, 30), new TuningRows.Key("frame_ms", 0, 1000),
                new TuningRows.Key("errors", 1, 100), new TuningRows.Key("retry_ms", 100, 60000), new TuningRows.Key("stale_ms", 200, 10000),
                new TuningRows.Key("point", 0, 9), new TuningRows.Key("width", 64, 3840), new TuningRows.Key("height", 36, 2160),
                new TuningRows.Key("fade_out_ms", 0, 1000), new TuningRows.Key("fade_in_ms", 0, 1000), new TuningRows.Key("fade_step_ms", 80, 500));

        /** The tuning of a data file's rows; problems (unknown keys, bad values) go to {@code problems} when given. */
        public static Tuning parse(Iterable<String> rows, List<String> problems) {
            Tuning d = DEFAULT;
            TuningRows file = new TuningRows("black_frame.tsv", problems == null ? new ArrayList<>() : problems);
            Map<String, Level> levels = new HashMap<>();             // of two with one name the last one counts
            for (Level l : List.of(Level.VIDEO_BLACK, Level.BALANCED, Level.STRICT)) levels.put(l.name, l);
            String[] preset = {d.level.name};
            int[] v = file.read(rows, KEYS, new int[] {d.frames, d.frameMs, d.errors, d.retryMs, d.staleMs, d.point, d.width, d.height,
                    d.fadeOutMs, d.fadeInMs, d.fadeStepMs}, kv -> {
                if (kv[0].equals("preset") && kv.length == 2) preset[0] = kv[1];
                else if (kv[0].equals("level")) level(kv, file, levels);
                else return false;
                return true;
            });
            Level chosen = levels.get(preset[0]);
            if (chosen == null) file.bad("no level named " + preset[0]);
            return new Tuning(chosen == null ? d.level : chosen, v[0], v[1], v[2], v[3], v[4], v[5], v[6], v[7], v[8], v[9], v[10]);
        }

        /** One "level name black noise_max noise_px" row. */
        private static void level(String[] kv, TuningRows file, Map<String, Level> into) {
            int[] n = file.numbers(kv, 3);
            if (n == null) return;
            if (n[0] < 0 || n[0] > 64 || n[1] < n[0] || n[1] > 254 || n[2] < 0 || n[2] > 20000) file.bad("level " + kv[1] + " out of range");
            else into.put(kv[1], new Level(kv[1], n[0], n[1], n[2]));
        }
    }

    private final Tuning t;
    private final int allowance;
    private int black;
    private boolean armed, off;

    public BlackFrame(Tuning t) {
        this.t = t == null ? Tuning.DEFAULT : t;
        this.allowance = this.t.allowance();
    }

    public Tuning tuning() { return t; }

    /** Whether a frame of {@code lit} lit pixels ({@link VssWire#lit}, {@link #PICTURE}) is black under the preset. */
    public boolean black(int lit) { return lit >= 0 && lit <= allowance; }

    /**
     * One captured frame: {@code lit} = its lit pixels ({@link VssWire#lit}: the count may stop just past the
     * allowance, {@link #PICTURE} for a picture pixel), negative = this capture failed (the session ends: {@link #stop}).
     */
    public synchronized Act frame(int lit) {
        if (lit < 0) return stop();
        if (!black(lit)) {
            black = 0;
            armed = true;
            if (!off) return Act.NONE;
            off = false;
            return Act.ON;
        }
        if (!armed) return Act.NONE;
        if (off || ++black < t.frames) return Act.NONE;
        off = true;
        return Act.OFF;
    }

    /**
     * The rule's state for the picture HUD: "DARK" (it holds the light off), "ARM" (a picture was seen: a run of black
     * frames turns the light off), "IDLE" (no picture yet in this session).
     */
    public synchronized String hudState() { return off ? "DARK" : armed ? "ARM" : "IDLE"; }

    /** The session ends (the option off, a sleep, a failure, a source change): the light back when this rule had it off. */
    public synchronized Act stop() {
        black = 0;
        armed = false;
        if (!off) return Act.NONE;
        off = false;
        return Act.ON;
    }

    /** Whether this rule has the light off now. */
    public synchronized boolean off() { return off; }
}
