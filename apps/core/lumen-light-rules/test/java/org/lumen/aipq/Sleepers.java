// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/** The sleeps of the threads that an option starts, by the name of the thread: each lasts until the test wakes it, or somebody interrupts it. */
final class Sleepers {
    private final Map<String, BlockingQueue<Long>> asked = new ConcurrentHashMap<>();
    /** The sleeps that go on, each with its own end, so that none of two threads takes the end of the other. */
    private final Map<String, BlockingQueue<CountDownLatch>> sleeps = new ConcurrentHashMap<>();
    private final Map<String, Thread> threads = new ConcurrentHashMap<>();

    private BlockingQueue<Long> asked(String name) { return asked.computeIfAbsent(name, n -> new LinkedBlockingQueue<>()); }

    private BlockingQueue<CountDownLatch> sleeps(String name) { return sleeps.computeIfAbsent(name, n -> new LinkedBlockingQueue<>()); }

    /** What the clock of the option does on its thread. */
    void sleep(long ms) throws InterruptedException {
        String name = Thread.currentThread().getName();
        threads.put(name, Thread.currentThread());
        CountDownLatch end = new CountDownLatch(1);
        sleeps(name).add(end);
        asked(name).add(ms);
        try {
            end.await();
        } catch (InterruptedException e) {
            sleeps(name).remove(end);
            throw e;
        }
    }

    /** Waits until this thread sleeps, so that all before it is done: for how long it wants to. */
    long sleepOf(String name) throws InterruptedException {
        Long ms = asked(name).poll(60, TimeUnit.SECONDS);
        assertWithMessage(name + " sleeps").that(ms).isNotNull();
        return ms;
    }

    /** Ends that sleep, of two threads with this name the one that began first. */
    void wake(String name) throws InterruptedException {
        CountDownLatch end = sleeps(name).poll(60, TimeUnit.SECONDS);
        assertWithMessage(name + " sleeps").that(end).isNotNull();
        end.countDown();
    }

    /** Ends that sleep and waits for the next one. */
    long next(String name) throws InterruptedException {
        wake(name);
        return sleepOf(name);
    }

    /** The thread that slept last under this name. */
    Thread thread(String name) { return threads.get(name); }

    static void ended(Thread t) throws InterruptedException {
        t.join(60_000);
        assertWithMessage(t.getName() + " has ended").that(t.isAlive()).isFalse();
    }

    /** Runs it on another thread, to its end. */
    static void elsewhere(Runnable r) throws InterruptedException {
        Throwable[] failed = new Throwable[1];
        Thread t = new Thread(r, "elsewhere");
        t.setUncaughtExceptionHandler((x, e) -> failed[0] = e);
        t.start();
        ended(t);
        assertWithMessage("on another thread").that(failed[0]).isNull();
    }

    /** Waits until this thread waits for something with an end, or is over. */
    static boolean waits(Thread t) throws InterruptedException {
        while (t.getState() != Thread.State.TIMED_WAITING && t.getState() != Thread.State.TERMINATED) Thread.sleep(1);
        return t.getState() == Thread.State.TIMED_WAITING;
    }
}
