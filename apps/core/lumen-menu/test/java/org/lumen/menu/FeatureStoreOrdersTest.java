// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.lumen.menu.FeatureStore.Origin;
import org.lumen.testkit.Orders;

/**
 * The store over a projector that reads and writes on a thread of its own, in every order in which the answers, the worker of the store, the
 * user and the vendor can come: a late answer never stands over a newer one, over a write or over a projector that has gone.
 */
class FeatureStoreOrdersTest {
    private static final MenuProfile PROFILE = MenuProfile.parse("{\"schema\": 1, \"device\": \"t\", \"model\": \"T\", \"features\": {"
            + "\"picture.mode\": {\"options\": [\"standard\", \"movie\"]}, \"picture.pq\": {\"items\": [\"contrast\"], \"min\": 0, \"max\": 100}, \"voice.speak\": {}},"
            + "\"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": false}}");

    /** A projector and what it really holds. Its answers come in the order in which they were read, as those of every adapter do. */
    private static final class World implements ProjectorFeatures, FeatureStore.Threads, ValueSource {
        final Orders.Lane hal, main, worker, clock;
        final FeatureStore store;
        final List<MenuState> shown = new ArrayList<>();
        /** False: the vendor's service has died. */
        boolean up = true;
        String mode = "standard", speak = "off";
        /** Goes up with every change of the vendor's own. */
        int contrast;
        private boolean atOnce = true;

        /** The first values are there. */
        World(Orders o) {
            hal = o.lane("vendor");
            main = o.lane("main");
            worker = o.lane("worker");
            clock = o.lane("clock");
            store = new FeatureStore(this, PROFILE, List.of(this), this, (f, v) -> { });
            store.refresh();
            atOnce = false;
        }

        private void on(Executor lane, Runnable r) {
            if (atOnce) r.run();
            else lane.execute(r);
        }

        MenuState state() { return MenuState.builder().put(FeatureId.PICTURE_MODE, mode).number(FeatureId.PQ_CONTRAST, contrast).build(); }

        // the threads of the store
        @Override public void main(Runnable r) { on(main, r); }
        @Override public void work(Runnable r) { on(worker, r); }
        @Override public void later(Runnable r, long ms) { on(clock, r); }
        @Override public long now() { return 1_000; }
        @Override public boolean setupDone() { return true; }

        // the projector
        @Override public Set<FeatureId> implemented() { return EnumSet.of(FeatureId.PICTURE_MODE, FeatureId.PICTURE_PQ); }
        @Override public boolean ready() { return up; }
        @Override public void read(Consumer<MenuState> cb) {
            on(hal, () -> {
                MenuState st = up ? state() : null;
                on(main, () -> cb.accept(st));
            });
        }
        @Override public void set(FeatureId f, String value, Consumer<Result> cb) {
            on(hal, () -> {
                Result r = Result.notReady();
                if (up) {
                    mode = value;
                    r = Result.done(state());
                }
                Result out = r;
                on(main, () -> cb.accept(out));
            });
        }
        @Override public void run(FeatureId action, Consumer<Result> cb) { throw new AssertionError(); }
        @Override public boolean open(FeatureId screen, Runnable back) { throw new AssertionError(); }

        // what the app keeps itself
        @Override public Set<FeatureId> features() { return EnumSet.of(FeatureId.VOICE_SPEAK); }
        @Override public void read(MenuState now, MenuState.Builder b) { b.put(FeatureId.VOICE_SPEAK, speak); }
        @Override public Note blocked(FeatureId f, String value, MenuState now) { return null; }
        @Override public Confirm confirm(FeatureId f, String value, MenuState now) { return null; }
        @Override public boolean available(FeatureId f) { return true; }

        void speak(String value) {
            speak = value;
            store.wrote(FeatureId.VOICE_SPEAK, value, Origin.MENU);
        }

        /** The vendor's process ends, and its next one has values of its own. The hook of the connection tells the store. */
        void dies() { up = false; }

        void isBack() {
            up = true;
            mode = "movie";
            main.execute(store::stale);
        }
    }

    /** {@code scene} in every order; {@code user} are his steps, one after the other. */
    private static int every(BiConsumer<Orders, World> scene) {
        return Orders.every(o -> scene.accept(o, new World(o)));
    }

    private static void steps(Orders o, String who, Runnable... steps) {
        Orders.Lane l = o.lane(who);
        for (Runnable s : steps) l.execute(s);
    }

    /** What the vendor changes by itself and tells is on the menu in the end, whatever was being read meanwhile. */
    @Test void theLastChangeIsShown() {
        assertThat(every((o, w) -> {
            w.store.listen(w.shown::add);
            steps(o, "user", w.store::refresh);
            steps(o, "event", () -> {
                w.mode = "movie";
                w.main.execute(w.store::stale);
            });
            o.end(() -> {
                assertThat(w.store.now().get(FeatureId.PICTURE_MODE)).isEqualTo("movie");
                assertThat(w.store.now().get(FeatureId.VOICE_SPEAK)).isEqualTo("off");
            });
        })).isGreaterThan(10);
    }

    /** Somebody has asked and was told that the projector is not there: nothing that it said before comes after that. */
    @Test void aProjectorThatHasGoneHasNoValues() {
        assertThat(every((o, w) -> {
            boolean[] told = {false};
            Runnable ask = () -> {
                w.store.refresh();
                told[0] |= !w.up;
            };
            steps(o, "user", ask, ask);
            steps(o, "death", w::dies);
            o.always(() -> { if (told[0]) assertThat(w.store.now()).isNull(); });
        })).isGreaterThan(10);
    }

    /** The answer to a write that was under way when it went does not bring them back either. */
    @Test void theAnswerToAWriteBringsNoValuesOfAProjectorThatHasGone() {
        every((o, w) -> {
            boolean[] told = {false};
            steps(o, "user", () -> w.store.set(FeatureId.PICTURE_MODE, "movie", Origin.API, a -> { }), () -> {
                w.store.refresh();
                told[0] |= !w.up;
            });
            steps(o, "death", w::dies);
            o.always(() -> { if (told[0]) assertThat(w.store.now()).isNull(); });
        });
    }

    /** The vendor starts again: the values are those of its new process, and they are there. */
    @Test void aProjectorThatIsBackHasItsNewValues() {
        assertThat(every((o, w) -> {
            w.store.listen(w.shown::add);
            steps(o, "user", w.store::refresh, w.store::refresh);
            steps(o, "restart", w::dies, w::isBack);
            o.end(() -> {
                assertWithMessage("values").that(w.store.now()).isNotNull();
                assertThat(w.store.now().get(FeatureId.PICTURE_MODE)).isEqualTo("movie");
            });
        })).isGreaterThan(100);
    }

    /** Who needs the true values hears once, and yes only when they are there and not older than the question. */
    @Test void yesMeansThatTheValuesAreThereAndNew() {
        assertThat(every((o, w) -> {
            List<Boolean> heard = new ArrayList<>();
            steps(o, "user", w.store::refresh, () -> {
                w.store.stale();                               // or the values of the start would do
                int asked = w.contrast;
                w.store.fresh(0, 1_000, read -> {
                    heard.add(read);
                    if (!read) return;
                    assertWithMessage("values").that(w.store.now()).isNotNull();
                    assertThat(w.store.now().number(FeatureId.PQ_CONTRAST)).isAtLeast(asked);
                });
            });
            steps(o, "vendor alone", () -> w.contrast++, w::dies);
            o.end(() -> assertThat(heard).hasSize(1));
        })).isGreaterThan(100);
    }

    /** The vendor told of another input: what was read before it does not do any more, however new it is. */
    @Test void whatWasReadBeforeAnotherInputIsAskedForAgain() {
        every((o, w) -> {
            w.store.refresh();
            boolean[] told = {false};
            steps(o, "event", () -> {
                w.mode = "movie";
                w.main.execute(() -> {
                    w.store.outdated();
                    told[0] = true;
                });
            });
            steps(o, "user", () -> {
                boolean after = told[0];
                w.store.fresh(60_000, 1_000, read -> {
                    if (after && read) assertThat(w.store.now().get(FeatureId.PICTURE_MODE)).isEqualTo("movie");
                });
            });
        });
    }

    /** The user takes his choice back before the projector has answered to it: the last one counts. */
    @Test void theLastChoiceOfTheUserCounts() {
        every((o, w) -> {
            w.store.refresh();
            steps(o, "user", () -> w.store.set(FeatureId.PICTURE_MODE, "movie", Origin.MENU, a -> { }),
                    () -> w.store.set(FeatureId.PICTURE_MODE, "standard", Origin.MENU, a -> { }));
            o.end(() -> {
                assertThat(w.mode).isEqualTo("standard");
                assertThat(w.store.now().get(FeatureId.PICTURE_MODE)).isEqualTo("standard");
            });
        });
    }

    /** Whoever wrote finds the value read back when he hears that it is done, and a read from before the write does not undo it. */
    @Test void aWriteThatIsDoneIsShown() {
        every((o, w) -> {
            w.store.refresh();
            boolean[] done = {false};
            steps(o, "user", () -> w.store.set(FeatureId.PICTURE_MODE, "movie", Origin.API, a -> done[0] = a.done()), w.store::refresh);
            o.always(() -> { if (done[0]) assertThat(w.store.now().get(FeatureId.PICTURE_MODE)).isEqualTo("movie"); });
            o.end(() -> assertThat(done[0]).isTrue());
        });
    }

    /** The same for a value that the app keeps itself. */
    @Test void aValueOfTheAppIsShownToo() {
        every((o, w) -> {
            w.store.listen(w.shown::add);
            w.store.refresh();
            steps(o, "user", () -> w.speak("on"));
            o.end(() -> assertThat(w.store.now().get(FeatureId.VOICE_SPEAK)).isEqualTo("on"));
        });
    }
}
