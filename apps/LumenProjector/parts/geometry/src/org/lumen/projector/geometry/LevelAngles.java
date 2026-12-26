// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import java.util.Locale;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;

/**
 * The level angles on the keystone page, as the angle dialog of the stock (AngleMonitorDialog): its calls begin and end with the page,
 * the angles are read twice in a second, and every five seconds the vendor hears that somebody still looks. A read that got lost is made
 * up for by the next one, so a vendor that starts again is followed too. Main thread, the calls are on the vendor's.
 */
public final class LevelAngles {
    public static final long READ_MS = 500, BEAT_MS = 5_000;

    /** The calls of one adapter, on the vendor's thread. */
    public interface Vendor {
        void start() throws Exception;

        void beat() throws Exception;

        /** {roll, pitch} in degrees as the vendor has them, null when it has no reading. */
        float[] read() throws Exception;

        /** Undoes what {@link #start} did. */
        void stop() throws Exception;
    }

    public interface Job {
        void run(Vendor v) throws Exception;
    }

    /** The one thread that talks to the vendor. A job that throws is logged there, and one that waits while the vendor is away never runs. */
    public interface Line {
        void run(Job job);
    }

    public interface Later {
        void run(Runnable r, long ms);
    }

    private final Line line;
    private final Executor main;
    private final Later later;
    /** The page of now: the reads of an earlier one end by it. */
    private int page;
    private Consumer<MenuState> live;
    /** A read is on its way: the next one waits for it, at the longest until the next beat. */
    private boolean asked;

    public LevelAngles(Line line, Executor main, Later later) {
        this.line = line;
        this.main = main;
        this.later = later;
    }

    /** The keystone page is on screen and takes the angles, null: it is not. */
    public void onScreen(Consumer<MenuState> to) {
        final int now = ++page;
        boolean was = live != null;
        live = to;
        if (to == null) {
            if (was) line.run(Vendor::stop);
            return;
        }
        if (!was) line.run(Vendor::start);
        asked = false;
        read(now);
        later.run(() -> beat(now), BEAT_MS);
    }

    private void read(int now) {
        if (now != page || live == null) return;
        if (!asked) {
            asked = true;
            line.run(v -> {
                float[] got = null;
                try {
                    got = v.read();
                } finally {
                    final MenuState s = state(got);
                    main.execute(() -> answered(now, s));
                }
            });
        }
        later.run(() -> read(now), READ_MS);
    }

    private void answered(int then, MenuState s) {
        if (then != page || live == null) return;
        asked = false;
        if (s != null) live.accept(s);
    }

    private void beat(int now) {
        if (now != page || live == null) return;
        asked = false;
        line.run(Vendor::beat);
        later.run(() -> beat(now), BEAT_MS);
    }

    /** The two rows, or null without a reading: the horizontal angle is the roll, the vertical one the pitch. */
    public static MenuState state(float[] angles) {
        if (angles == null || angles.length < 2) return null;
        return MenuState.builder().put(FeatureId.KEYSTONE_ANGLE_H, text(angles[0])).put(FeatureId.KEYSTONE_ANGLE_V, text(angles[1])).build();
    }

    /** One decimal and a degree sign; the vendor counts to 360, the stock to both sides of level. */
    private static String text(float deg) { return String.format(Locale.ROOT, "%.1f°", deg > 180f ? deg - 360f : deg); }
}
