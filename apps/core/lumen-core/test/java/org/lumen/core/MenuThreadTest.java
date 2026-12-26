// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.control.Projector;

/**
 * MenuThread: Core's binder threads get the menu engine on the menu's thread (a user report: a module's first call built the
 * menu on a binder thread and the build died in ModuleMenu.Rows.onPageShown with a ConcurrentModificationException).
 * The race is replayed deterministically: the test thread is the main thread (a queue of tasks it runs one at a time),
 * modules call Core on threads of their own, and a hook between two steps of the build's loop over the module rows'
 * reads lets another thread's work in exactly there. The engine read on the caller's thread (CoreHolder before the fix)
 * fails the same way the unit did every time; read through MenuThread the menu is built once, on the main thread.
 */
public final class MenuThreadTest {
    private static final CoreCalls.Caller MODULE = new CoreCalls.Caller(true, false, "uid:10077");
    private static final long WAIT_S = 60;

    /** The test thread as Android's main thread: the tasks posted to it, run in order by {@link #loop}. */
    static final class Main implements Executor {
        final Thread thread = Thread.currentThread();
        final BlockingQueue<Runnable> tasks = new LinkedBlockingQueue<>();
        final AtomicInteger callers = new AtomicInteger();
        final AtomicInteger posted = new AtomicInteger();
        private volatile CountDownLatch watch;
        private int done;

        @Override public void execute(Runnable r) {
            posted.incrementAndGet();
            tasks.add(r);
            CountDownLatch w = watch;
            if (w != null) w.countDown();
        }

        boolean on() {
            return Thread.currentThread() == thread;
        }

        /** Runs the posted tasks until every caller started said it is done. */
        void loop() throws InterruptedException {
            while (done < callers.get()) {
                Runnable r = tasks.poll(WAIT_S, TimeUnit.SECONDS);
                if (r == null) throw new AssertionError("the main thread got no task in " + WAIT_S + " s");
                r.run();
            }
        }

        /** A module's call on a binder thread of its own; when it ends, the main thread hears it. */
        void call(String module, CoreCalls core, Map<String, Map<String, Object>> answers) {
            callers.incrementAndGet();
            Thread t = new Thread(() -> {
                try {
                    answers.put(module, core.call(MODULE, CoreProtocol.OP_INFO, new HashMap<>()));
                } finally {
                    execute(() -> done++);
                }
            }, "binder " + module);
            t.setDaemon(true);
            t.start();
        }

        /** Another thread's work let in now: {@code start} starts it, then the caller waits until it posted here. */
        void letIn(Runnable start) {
            CountDownLatch moved = new CountDownLatch(1);
            watch = moved;
            start.run();
            await(moved);
            watch = null;
        }

        /** A task posted here now (ModuleMenu.scan's post); a caller on another thread waits until it ran. */
        void postAndWait(Runnable task) {
            CountDownLatch ran = new CountDownLatch(1);
            execute(() -> {
                task.run();
                ran.countDown();
            });
            if (!on()) await(ran);
        }

        private static void await(CountDownLatch l) {
            try {
                if (!l.await(WAIT_S, TimeUnit.SECONDS)) throw new AssertionError("waited " + WAIT_S + " s");
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
        }
    }

    /** ModuleMenu.Rows: one object for every menu built; each build registers the reads of its rows, then shows them. */
    static final class Rows {
        final Map<Object, Runnable> reads = new HashMap<>();
        final List<Object> pages = new CopyOnWriteArrayList<>();
        /** The hook between the first two steps of the loop over the reads; it runs once. */
        volatile Runnable between = () -> { };

        void addRows(Object page) {
            pages.add(page);
            reads.put(new Object(), () -> { });              // read(...) of a switch row
            reads.put(new Object(), () -> { });              // read(...) of its live line
            onPageShown();
        }

        void onPageShown() {
            for (Runnable r : reads.values()) {              // ModuleMenu.java:299, WORK.execute(r) for each
                Runnable hook = between;
                between = () -> { };
                hook.run();
            }
        }
    }

    /** The menu and its extension point as the projector app has them (ProjectorMenu.get, lumen-menu MenuController). */
    static final class Menus {
        final List<Rows> extensions = new ArrayList<>();      // MenuController.EXTENSIONS of the section
        final List<Thread> builtOn = new CopyOnWriteArrayList<>();
        final List<Throwable> failures = new CopyOnWriteArrayList<>();
        final Projector engine = new CoreCallsTest.FakeProjector();
        volatile Object menu;                                 // ProjectorMenu's menu, set once its build ended

        /** ProjectorMenu.get: the menu, built on first use; its build adds the rows of every extension. */
        Projector get() {
            if (menu == null) {
                Object page = new Object();
                builtOn.add(Thread.currentThread());
                try {
                    for (Rows x : extensions) {                // the constructor's loop: no catch around it
                        try {
                            x.addRows(page);
                        } catch (RuntimeException e) {        // MenuController.addRows logs it, the build goes on
                            failures.add(e);
                        }
                    }
                } catch (RuntimeException e) {                // out of the constructor: no menu
                    failures.add(e);
                    throw e;
                }
                menu = page;
            }
            return engine;
        }

        /** MenuController.addExtension: rows in every menu built from now on and in the built one. */
        void addExtension(Rows x) {
            extensions.add(x);
            Object m = menu;
            if (m != null) x.addRows(m);
        }
    }

    /** The engine as CoreHolder handed it to CoreCalls before a user report: read on the caller's thread. */
    private static Supplier<Projector> callersThread(Menus menus) {
        return menus::get;
    }

    /** The engine as CoreHolder hands it now: read on the menu's thread. */
    private static Supplier<Projector> menusThread(Menus menus, Main main) {
        MenuThread t = new MenuThread(main, main::on, MenuThread.WAIT_MS);
        return () -> t.get(menus::get);
    }

    private static CoreCalls core(Supplier<Projector> engine) {
        return new CoreCalls(engine, () -> "", () -> 0L, new HashMap<>());
    }

    /** Two modules start together and ask Core (info) at once: the second asks while the first one's build shows rows. */
    private static Map<String, Map<String, Object>> twoModulesAsk(Menus menus, Main main, CoreCalls core, Rows rows)
            throws InterruptedException {
        Map<String, Map<String, Object>> answers = new ConcurrentHashMap<>();
        menus.extensions.add(rows);                           // the module rows the first scan registered
        rows.between = () -> main.letIn(() -> main.call("second", core, answers));
        main.call("first", core, answers);
        main.loop();
        return answers;
    }

    @Test
    public void theCallersThreadReplaysTheFieldFailure() throws Exception {
        Main main = new Main();
        Menus menus = new Menus();
        Rows rows = new Rows();
        Map<String, Map<String, Object>> answers = twoModulesAsk(menus, main, core(callersThread(menus)), rows);
        assertThat(menus.failures).hasSize(1);
        assertThat(menus.failures.get(0)).isInstanceOf(ConcurrentModificationException.class);
        assertThat(menus.builtOn).hasSize(2);                 // each binder thread built a menu
        assertThat(menus.builtOn).doesNotContain(main.thread);
        assertThat(rows.pages).hasSize(2);
        assertThat(answers).hasSize(2);
    }

    @Test
    public void twoModulesAskingAtTheirStartGetOneMenuBuiltOnTheMainThread() throws Exception {
        Main main = new Main();
        Menus menus = new Menus();
        Rows rows = new Rows();
        Map<String, Map<String, Object>> answers = twoModulesAsk(menus, main, core(menusThread(menus, main)), rows);
        assertThat(menus.failures).isEmpty();
        assertThat(menus.builtOn).containsExactly(main.thread);
        assertThat(rows.pages).containsExactly(menus.menu);
        assertThat(rows.reads).hasSize(2);
        Object model = menus.engine.info().get("model");
        for (String m : new String[] {"first", "second"}) {
            assertThat(answers.get(m).get(CoreProtocol.KEY_OK)).isEqualTo(true);
            assertThat(answers.get(m).get(CoreProtocol.KEY_MODEL)).isEqualTo(model);
        }
        assertThat(main.posted.get()).isEqualTo(4);           // two engine reads, two ends
    }

    /** A binder thread asks while the main thread adds a module's rows (ModuleMenu.scan posts addExtension). */
    private static Map<String, Map<String, Object>> rowsAddedDuringTheBuild(Menus menus, Main main, CoreCalls core,
            Rows first, Rows later) throws InterruptedException {
        Map<String, Map<String, Object>> answers = new ConcurrentHashMap<>();
        menus.extensions.add(first);
        first.between = () -> main.postAndWait(() -> menus.addExtension(later));
        main.call("module", core, answers);
        main.loop();
        return answers;
    }

    @Test
    public void theCallersThreadLosesTheMenuWhenTheMainThreadAddsRows() throws Exception {
        Main main = new Main();
        Menus menus = new Menus();
        Rows first = new Rows(), later = new Rows();
        Map<String, Map<String, Object>> answers = rowsAddedDuringTheBuild(menus, main, core(callersThread(menus)), first,
                later);
        assertThat(menus.failures).hasSize(1);
        assertThat(menus.failures.get(0)).isInstanceOf(ConcurrentModificationException.class);
        assertThat(menus.menu).isNull();
        assertThat(answers.get("module").get(CoreProtocol.KEY_MODEL)).isEqualTo("");   // engine not ready
    }

    @Test
    public void rowsTheMainThreadAddsDuringTheBuildJoinTheBuiltMenu() throws Exception {
        Main main = new Main();
        Menus menus = new Menus();
        Rows first = new Rows(), later = new Rows();
        Map<String, Map<String, Object>> answers = rowsAddedDuringTheBuild(menus, main, core(menusThread(menus, main)),
                first, later);
        assertThat(menus.failures).isEmpty();
        assertThat(menus.builtOn).containsExactly(main.thread);
        assertThat(first.pages).containsExactly(menus.menu);
        assertThat(later.pages).containsExactly(menus.menu);  // added after the build, into the built menu
        assertThat(answers.get("module").get(CoreProtocol.KEY_MODEL)).isEqualTo(menus.engine.info().get("model"));
    }

    @Test
    public void onTheMenusThreadItReadsInPlace() {
        MenuThread t = new MenuThread(r -> { throw new AssertionError("posted to itself"); }, () -> true, 1);
        assertThat(t.get(() -> "engine")).isEqualTo("engine");
        assertThat(t.get(Thread::currentThread)).isSameInstanceAs(Thread.currentThread());
    }

    @Test
    public void elsewhereTheMenusThreadReadsItAndTheCallerWaits() throws Exception {
        Main main = new Main();
        MenuThread t = new MenuThread(main, main::on, MenuThread.WAIT_MS);
        AtomicReference<Thread> readOn = new AtomicReference<>();
        main.callers.incrementAndGet();
        Thread binder = new Thread(() -> {
            try {
                readOn.set(t.get(Thread::currentThread));
            } finally {
                main.execute(() -> main.done++);
            }
        });
        binder.start();
        main.loop();
        binder.join();
        assertThat(readOn.get()).isSameInstanceAs(main.thread);
        assertThat(main.posted.get()).isEqualTo(2);
    }

    @Test
    public void noAnswerInTimeIsNull() {
        List<Runnable> never = new ArrayList<>();
        MenuThread t = new MenuThread(never::add, () -> false, 20);
        assertThat(t.get(() -> "engine")).isNull();
        assertThat(never).hasSize(1);
    }

    @Test
    public void aFailureOnTheMenusThreadReachesTheCallerAsNotReady() {
        IllegalStateException boom = new IllegalStateException("no profile");
        MenuThread t = new MenuThread(Runnable::run, () -> false, MenuThread.WAIT_MS);
        Supplier<Projector> engine = () -> t.get(() -> { throw boom; });
        assertThat(assertThrows(IllegalStateException.class, engine::get)).isSameInstanceAs(boom);
        Map<String, Object> r = core(engine).call(MODULE, CoreProtocol.OP_FEATURES, new HashMap<>());
        assertThat(r.get(CoreProtocol.KEY_ERROR)).isEqualTo(CoreProtocol.ERR_NOT_READY);
    }

    @Test
    public void anInterruptedCallerGetsNullAndStaysInterrupted() {
        MenuThread t = new MenuThread(r -> { }, () -> false, MenuThread.WAIT_MS);
        Thread.currentThread().interrupt();
        assertThat(t.get(() -> "engine")).isNull();
        assertThat(Thread.interrupted()).isTrue();
    }
}
