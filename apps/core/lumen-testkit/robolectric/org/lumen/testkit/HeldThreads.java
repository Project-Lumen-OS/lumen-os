// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.testkit;

import static org.robolectric.Shadows.shadowOf;

import android.os.HandlerThread;
import android.os.Looper;
import android.os.Message;
import android.os.MessageQueue;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowPausedMessageQueue;

/**
 * The threads of the app with a looper (each HandlerThread) wait for the test, as Robolectric's main thread does: what is posted to one runs
 * when the test lets it, with {@link AppProcess#settle}, {@link AppProcess#run} or {@code shadowOf(looper).idle()}, or when the main thread
 * waits for it ({@link Turns}). Robolectric itself holds the main thread only. Another one would work beside the test, and how far it is at an
 * assertion would depend on the computer.
 *
 * <p>Every Robolectric test has this shadow (robolectric.properties). It holds a thread at the first message that somebody sends it in a test,
 * so also one that a test before has left.
 */
@Implements(value = MessageQueue.class, isInAndroidSdk = false)
public final class HeldThreads extends ShadowPausedMessageQueue {
    /** Android's own, for the preferences: {@code commit()} waits for it. */
    private static final String PREFERENCES = "queued-work-looper";
    /** This test lets them all run ({@link AppProcess#threadsRun}). */
    static volatile boolean run;

    /** Robolectric does it between two tests. */
    @Override public void reset() {
        super.reset();
        run = false;
        Turns.forget();
    }

    @Implementation @Override protected boolean enqueueMessage(Message msg, long when) {
        // Robolectric steers a looper with messages too
        if (msg.getCallback() == null || !msg.getCallback().getClass().getName().startsWith("org.robolectric.")) hold(msg.getTarget().getLooper());
        return super.enqueueMessage(msg, when);
    }

    private static void hold(Looper l) {
        if (run || !ofTheApp(l) || l.getThread() == Thread.currentThread()) return;
        ShadowLooper thread = shadowOf(l);
        synchronized (thread) {
            if (thread.isPaused() || !ShadowLooper.getAllLoopers().contains(l)) return;      // one that has ended is in no list
            thread.pause();
            Turns.whileWaits(Looper.getMainLooper().getThread());
        }
    }

    private static boolean ofTheApp(Looper l) { return l.getThread() instanceof HandlerThread && !PREFERENCES.equals(l.getThread().getName()); }

    /** The app's threads with a looper but for the main thread, in the order in which they were made. */
    static List<Looper> all() {
        List<Looper> out = new ArrayList<>();
        for (Looper l : ShadowLooper.getAllLoopers()) if (ofTheApp(l) && l.getThread().isAlive()) out.add(l);
        out.sort(Comparator.comparingLong(l -> l.getThread().getId()));
        return out;
    }

    /** It is held and has something to do now. */
    static boolean due(Looper l) { return shadowOf(l).isPaused() && !shadowOf(l).isIdle(); }
}
