// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.host;

import android.os.Handler;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * The start of the family's parts ({@link ProjectorModules#steps}). In the middle of a boot it takes some seconds, for every part asks a system
 * that is busy, and Android stops an app whose window waits 5 s for its thread, or whose process does not come up in 10 s. So each part is a
 * message of its own: between two of them the thread takes what comes from outside of its queue, the focus and the keys of a window, and the
 * process counts as started. What the parts themselves put into the queue still runs after the last one, as it always did, for the part
 * that it needs may come later.
 *
 * <p>Whoever needs the parts asks {@link #then}: a key, the end of the boot. Main thread, but for {@link #run}, which takes the thread that the
 * family starts its parts on.
 */
public final class PartsStart {
    /** Who waits for the parts; null where nobody has to, before a process says that it will start some and after they run. */
    private static List<Runnable> sWaiting;
    private static long sOver;

    private PartsStart() {}

    /** This process will start its parts on the main thread, maybe much later: at the unlock of the user. */
    public static void expected() { if (sWaiting == null) sWaiting = new ArrayList<>(); }

    /** The parts are still to come, or in the middle of their start. */
    public static boolean expects() { return sWaiting != null; }

    /** A key that went down at {@code downTime} (uptime) came while the parts were starting. It may be heard later than they are through. */
    public static boolean during(long downTime) { return sWaiting != null || downTime < sOver; }

    /** {@code r} as soon as the parts run. */
    public static void then(Runnable r) {
        if (sWaiting == null) r.run();
        else sWaiting.add(r);
    }

    /** Each of {@code steps} as a message of the thread of {@code on}, before everything else that waits there. */
    public static void run(Handler on, List<ModuleStep> steps) { next(on, steps.iterator()); }

    private static void next(Handler on, Iterator<ModuleStep> steps) {
        if (!steps.hasNext()) return;
        on.postAtFrontOfQueue(() -> {
            steps.next().run();
            next(on, steps);
        });
    }

    /** The parts run. */
    public static void over() {
        List<Runnable> go = sWaiting;
        if (go == null) return;
        sWaiting = null;
        sOver = SystemClock.uptimeMillis();
        for (Runnable r : go) r.run();
    }
}
