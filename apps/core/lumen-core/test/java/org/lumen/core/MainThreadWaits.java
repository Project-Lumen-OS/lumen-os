// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.lang.management.ThreadMXBean;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * StrictMode for Core's monitors on the host: while one thread sits inside a slow unit call (a bridge's sleep-poll, a
 * capture, a HAL call that hangs), every action the main thread or a HAL thread may take must return at once and never
 * wait for a lock that thread holds. a user report: the main thread waited in HdmiAudioCap.clientGone for the capability's
 * monitor while a binder thread held it across 16 s of EDID bridge waits; Android killed the projector app (ANR) and
 * every module with it.
 *
 * <p>{@link #check}: the slow side runs on a thread of its own until it is inside the slow call ({@code inside} counted
 * down), then each main-side action runs on a thread named like the main thread, sampled every 0.2 ms: an action that
 * waits (BLOCKED, WAITING) on a lock the slow thread owns, or that has not returned after {@link #RETURN_MS}, is a
 * finding with the lock and the stack. Then {@code release} lets the slow call end. Each action runs once before (so
 * class loading never counts) unless {@code warm} is false.
 */
final class MainThreadWaits {
    /** An action of the main side must return within this (it waits for nothing slow): far more than a busy computer needs, and less than the slow call waits. */
    static final long RETURN_MS = 30_000;
    private static final long INSIDE_MS = 60_000;

    private MainThreadWaits() {}

    /** The findings; empty = the main side never waited for the slow call. */
    static List<String> check(Runnable slow, CountDownLatch inside, CountDownLatch release, Map<String, Runnable> mainSide)
            throws InterruptedException {
        List<String> found = new ArrayList<>();
        Thread s = new Thread(slow, "slow-call");
        s.setDaemon(true);
        s.start();
        if (!inside.await(INSIDE_MS, TimeUnit.MILLISECONDS)) {
            release.countDown();
            found.add("the slow side never reached its slow call");
            return found;
        }
        ThreadMXBean mx = ManagementFactory.getThreadMXBean();
        List<Thread> stuck = new ArrayList<>();
        for (Map.Entry<String, Runnable> a : mainSide.entrySet()) {
            Thread m = new Thread(() -> {
                try {
                    a.getValue().run();
                } catch (RuntimeException e) {
                    // a refusal is an answer: only waiting counts here
                }
            }, "main");
            m.setDaemon(true);
            long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(RETURN_MS);
            m.start();
            String waited = null;
            while (m.isAlive() && System.nanoTime() < end) {
                Thread.State st = m.getState();
                if (st == Thread.State.BLOCKED || st == Thread.State.WAITING || st == Thread.State.TIMED_WAITING) {
                    ThreadInfo ti = mx.getThreadInfo(m.getId(), 8);
                    if (ti != null && ti.getLockOwnerId() == s.getId()) {
                        waited = a.getKey() + " waits for " + ti.getLockName() + " held by the slow call: " + top(ti);
                        break;
                    }
                }
                java.util.concurrent.locks.LockSupport.parkNanos(200_000);
            }
            if (waited != null) {
                found.add(waited);
                stuck.add(m);
            } else if (m.isAlive()) {
                ThreadInfo ti = mx.getThreadInfo(m.getId(), 8);
                found.add(a.getKey() + " did not return in " + RETURN_MS + " ms: " + (ti == null ? "?" : ti.getThreadState() + " " + top(ti)));
                stuck.add(m);
            }
        }
        release.countDown();
        s.join(INSIDE_MS);
        for (Thread m : stuck) m.join(INSIDE_MS);
        return found;
    }

    /** {@link #check} with each action run once before on this thread (classes loaded, caches warm). */
    static List<String> checkWarm(Runnable warmUp, Runnable slow, CountDownLatch inside, CountDownLatch release,
            Map<String, Runnable> mainSide) throws InterruptedException {
        warmUp.run();
        for (Runnable r : mainSide.values()) {
            try {
                r.run();
            } catch (RuntimeException ignored) {
                // warming only
            }
        }
        return check(slow, inside, release, mainSide);
    }

    /** A named list of actions in order. */
    static Map<String, Runnable> actions() {
        return new LinkedHashMap<>();
    }

    private static String top(ThreadInfo ti) {
        StringBuilder sb = new StringBuilder();
        for (StackTraceElement e : ti.getStackTrace()) {
            if (sb.length() > 0) sb.append(" < ");
            sb.append(e.getClassName().replace("org.lumen.core.", "")).append('.').append(e.getMethodName()).append(':')
                    .append(e.getLineNumber());
        }
        return sb.toString();
    }
}
