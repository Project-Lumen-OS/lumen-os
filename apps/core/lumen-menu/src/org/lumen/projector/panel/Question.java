// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.util.Log;

import org.lumen.projector.Ui;
import org.lumen.ui.Newest;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * A question to somebody who must not be asked on the main thread: the HDMI app, Android's list of the apps. It is asked on {@code thread}, and
 * {@code heard} gets the answer on the main thread, only that to the newest one. Main thread.
 */
final class Question<T> {
    private final Executor thread;
    private final Consumer<T> heard;
    private final Newest newest = new Newest();
    private final List<Runnable> waiting = new ArrayList<>();
    /** It was asked, and the answer has not come. */
    private boolean open;

    Question(Executor thread, Consumer<T> heard) {
        this.thread = thread;
        this.heard = heard;
    }

    /** Asks (again). Null, or a failure, is no answer, and nobody hears of it. */
    void ask(Supplier<T> what) {
        open = true;
        Consumer<T> answer = newest.only(this::answered);
        thread.execute(() -> {
            T said = null;
            try {
                said = what.get();
            } catch (RuntimeException e) {
                Log.w(MenuController.TAG, "no answer: " + e);
            }
            final T now = said;
            Ui.main().post(() -> answer.accept(now));
        });
    }

    /** Nobody wants the answer any more. */
    void drop() {
        newest.drop();
        open = false;
        tell();
    }

    /** Runs {@code then} once no answer is on its way: now, when that is so already. */
    void settled(Runnable then) {
        waiting.add(then);
        if (!open) tell();
    }

    private void answered(T now) {
        open = false;
        if (now != null) heard.accept(now);
        if (!open) tell();                                     // who heard it may have asked again
    }

    private void tell() {
        List<Runnable> all = new ArrayList<>(waiting);
        waiting.clear();
        for (Runnable r : all) r.run();
    }
}
