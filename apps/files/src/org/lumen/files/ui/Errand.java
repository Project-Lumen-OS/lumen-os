// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.ui;

import android.os.Handler;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Work that may wait long for a server or count for minutes, on a thread of its own, so that nothing else of Files waits behind it. One at a
 * time: the next one, or {@link #drop}, leaves the one before alone. That one is told to stop, and nobody hears its answer. Main thread.
 */
final class Errand {
    /** The work, on its thread. {@code stop} says that nobody wants the answer any more. */
    interface Work<T> {
        T run(BooleanSupplier stop);
    }

    private final Handler mMain;
    /** Null while nothing is under way. */
    private ExecutorService mThread;
    private volatile int mTurn;

    Errand(Handler main) {
        mMain = main;
    }

    <T> void run(Work<T> work, Consumer<T> then) {
        drop();
        final int turn = mTurn;
        mThread = Executors.newSingleThreadExecutor();
        mThread.execute(() -> {
            T answer = work.run(() -> turn != mTurn);
            mMain.post(() -> {
                if (turn != mTurn) return;
                drop();
                then.accept(answer);
            });
        });
    }

    boolean busy() {
        return mThread != null;
    }

    void drop() {
        mTurn++;
        if (mThread != null) mThread.shutdownNow();
        mThread = null;
    }
}
