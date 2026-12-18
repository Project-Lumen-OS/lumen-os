// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * The thread the projector app's menu lives on (Android's main thread), for Core's callers on other threads. The menu
 * (lumen-menu MenuController with the rows modules add through its extension point) is built on first use by its
 * in the projector app (ProjectorMenu and each family's own) and changed on that thread only, while Core's provider
 * answers on binder threads.
 * a user report: two modules asked Core at their start, their binder threads found no menu yet and built it themselves next
 * to the main thread's own menu work, the builds added the same module rows object (ModuleMenu.Rows) to their pages and
 * one died with a ConcurrentModificationException, so the module's rows were missing until the next start. Core gets
 * the menu engine here: on the menu's thread at once, from any other thread through a task there, waited for at most
 * the wait given ({@link #WAIT_MS}); no answer in time is null (the operation is not ready, the module asks again).
 * Plain Java.
 */
public final class MenuThread {
    /** How long a caller waits for the menu's thread (MenuRemote waits as long for each device call). */
    public static final long WAIT_MS = 5_000;

    private final Executor thread;
    private final BooleanSupplier onIt;
    private final long waitMs;

    /**
     * @param thread runs a task on the menu's thread (a main thread Handler's post)
     * @param onIt   true on the menu's thread itself, which reads in place (a task there would wait for itself)
     * @param waitMs how long a caller on another thread waits
     */
    public MenuThread(Executor thread, BooleanSupplier onIt, long waitMs) {
        this.thread = thread;
        this.onIt = onIt;
        this.waitMs = waitMs;
    }

    /** What {@code s} gives on the menu's thread: null when it gave nothing in time; its failure is thrown here. */
    public <T> T get(Supplier<T> s) {
        if (onIt.getAsBoolean()) return s.get();
        AtomicReference<T> value = new AtomicReference<>();
        AtomicReference<RuntimeException> failed = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        thread.execute(() -> {
            try {
                value.set(s.get());
            } catch (RuntimeException e) {
                failed.set(e);                                   // the caller learns it, the menu's thread goes on
            } finally {
                done.countDown();
            }
        });
        try {
            if (!done.await(waitMs, TimeUnit.MILLISECONDS)) return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
        RuntimeException e = failed.get();
        if (e != null) throw e;
        return value.get();
    }
}
