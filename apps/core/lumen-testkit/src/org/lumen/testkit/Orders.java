// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.testkit;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

/**
 * Plays a scene with several threads once for every order in which they can go on. What the scene gives to a {@link Lane} waits there. A lane does
 * its jobs one after the other, and which lane is next differs from one play to the next. So a test of late answers does not look for the one bad
 * order: it says what has to hold, and {@link #every} finds the order in which it does not.
 *
 * <pre>
 * Orders.every(o -&gt; {
 *     Orders.Lane vendor = o.lane("vendor"), main = o.lane("main");
 *     Shown shown = new Shown(answer -&gt; vendor.execute(() -&gt; { int v = truth[0]; main.execute(() -&gt; answer.accept(v)); }));
 *     o.lane("user").execute(shown::read);
 *     o.end(() -&gt; assertThat(shown.value()).isEqualTo(truth[0]));
 * });
 * </pre>
 *
 * A job is one step: nothing comes between its lines, as nothing comes between those of a message of a looper. Every play makes its world anew, so
 * a scene keeps nothing outside of itself. Three lanes with four jobs each have 34650 orders: keep a scene small, and write several.
 */
public final class Orders {
    /** A scene with more orders than this says so instead of running for minutes. */
    static final int MOST = 200_000;

    /** Makes the world, gives the lanes their first jobs and says what has to hold. */
    public interface Scene { void play(Orders o); }

    /** A thread of the scene: first in, first out. */
    public final class Lane implements Executor {
        private final String name;
        private final List<Runnable> waits = new ArrayList<>();

        private Lane(String name) { this.name = name; }

        @Override public void execute(Runnable job) { waits.add(job); }
    }

    private final List<Lane> lanes = new ArrayList<>();
    private final List<Runnable> always = new ArrayList<>(), end = new ArrayList<>();
    /** Which of the lanes that could go on did, step by step, and how many there were. */
    private final List<Integer> path, open = new ArrayList<>();
    private final List<String> told = new ArrayList<>();

    private Orders(List<Integer> path) { this.path = path; }

    public Lane lane(String name) {
        Lane l = new Lane(name);
        lanes.add(l);
        return l;
    }

    /** Holds after every step. */
    public void always(Runnable check) { always.add(check); }

    /** Holds when no lane has anything to do any more. */
    public void end(Runnable check) { end.add(check); }

    /** Every order of {@code scene}. The answer: how many there are. */
    public static int every(Scene scene) {
        List<Integer> path = new ArrayList<>();
        for (int plays = 1; ; plays++) {
            Orders o = new Orders(path);
            try {
                scene.play(o);
                o.run();
            } catch (RuntimeException | AssertionError e) {
                throw new AssertionError("in the order " + o.told + ": " + e.getMessage(), e);
            }
            if (!o.next()) return plays;
            if (plays == MOST) throw new AssertionError("more than " + MOST + " orders, make the scene smaller");
        }
    }

    private void run() {
        for (int step = 0; ; step++) {
            List<Lane> can = new ArrayList<>();
            for (Lane l : lanes) if (!l.waits.isEmpty()) can.add(l);
            if (can.isEmpty()) break;
            if (step == path.size()) path.add(0);
            open.add(can.size());
            Lane l = can.get(path.get(step));
            told.add(l.name);
            l.waits.remove(0).run();
            for (Runnable r : always) r.run();
        }
        for (Runnable r : end) r.run();
    }

    /** The path of the next play: another lane at the last step where one is left. */
    private boolean next() {
        for (int last = path.size() - 1; last >= 0; last--) {
            int lane = path.remove(last) + 1;
            if (lane < open.get(last)) {
                path.add(lane);
                return true;
            }
        }
        return false;
    }
}
