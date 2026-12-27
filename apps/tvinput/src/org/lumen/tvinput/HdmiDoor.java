// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tvinput;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.lumen.parental.Door;
import org.lumen.parental.ParentalClient;
import org.lumen.parental.ParentalRules;
import org.lumen.system.FirstSetup;
import org.lumen.ui.Newest;

import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * The child lock at the last place that every way to an HDMI input passes: the viewer asks here before it tunes ({@link PassthroughActivity}), and a
 * session that another app has opened asks before it takes the hardware ({@link HdmiSession}). So a way that nobody thought of is closed too.
 *
 * <p>With nothing against the input the answer is there at once, from {@link ParentalClient#open}, also in the first seconds of a start. Else Lumen
 * Home is asked on another thread: it lets the input in, puts its password screen up, which opens the viewer again after the right password, or does
 * not answer, and then nothing opens.
 *
 * <p>One object for one viewer, main thread. What Home has let in stays let in while the projector sleeps; back from under another screen the viewer
 * asks again, and Home still knows it unless its own screen was in front meanwhile.
 */
final class HdmiDoor {
    private static final String TAG = "LumenHdmiDoor", REASON = "child_lock";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** Home may have to start first, or hang: no thread of ours waits for it that has something else to do. */
    static Executor worker = Executors.newCachedThreadPool(r -> new Thread(r, "lumen-hdmi-door"));
    /** The viewer on screen: the session of its input has no question of its own. */
    private static volatile HdmiDoor front;

    private final Context c;
    private final Newest asks = new Newest();
    /** What Home has let in for this viewer, and whether it needs no second look at it. */
    private String let;
    private boolean sure;
    /** The key of what the viewer shows. */
    private volatile String showing;
    /** How often something else came in front of the viewer. */
    private int covered;

    HdmiDoor(Context c) { this.c = c.getApplicationContext(); }

    /** The key of an input at the door, the same that Lumen Home has for it: that of its HDMI port, also for a device on the port. */
    static String key(Context c, String input) { return ParentalRules.INPUT_PREFIX + HdmiInputs.stateInputId(c, input); }

    /** Nothing is against {@code input}, known at once. */
    boolean open(String input) {
        forget();
        String key = key(c, input);
        if (sure && key.equals(let) && !ParentalClient.limited(c)) return true;
        if (!open(c, key)) return false;
        if (!key.equals(let)) gone();                          // the one that the password let in is over
        return true;
    }

    /** Before the first setup is over there is no lock that Home could have told of, and Home does not run yet. */
    private static boolean open(Context c, String key) {
        return ParentalClient.open(c, key) || !ParentalClient.signed(c) && !FirstSetup.done(c);
    }

    /** Asks Home. Another question, or {@link #open}, and the answer is not heard any more. */
    void ask(String input, Consumer<Door> to) {
        String key = key(c, input);
        int before = covered;
        ask(c, key, input, true, asks.only(answer -> {
            if (answer == Door.OPEN) {
                let = key;
                sure = covered == before;
            }
            to.accept(answer);
        }));
    }

    /** The answer to the last question is not heard any more. */
    void forget() { asks.drop(); }

    /**
     * The viewer is off the screen. Asleep nobody opens anything else, so it goes on after that. A question that is out stays: its answer comes when
     * the password screen is in front already.
     */
    void stopped() {
        showing = null;
        if (front == this) front = null;
        if (!HdmiInputs.isInteractive(c)) return;
        sure = false;
        covered++;
    }

    /** The viewer ends, or shows something else that the lock has nothing against. */
    void gone() {
        if (let != null) ParentalClient.left(c, let);
        let = null;
        sure = false;
    }

    /** The viewer is about to tune {@code input}. */
    void shows(String input) {
        showing = key(c, input);
        front = this;
    }

    // ------------------------------------------------------------------ sessions

    /** A session may take the hardware of {@code input} at once: it is that of the viewer, or nothing is against the input. */
    static boolean session(Context c, String input) {
        String key = key(c, input);
        HdmiDoor viewer = front;
        return viewer != null && key.equals(viewer.showing) || open(c, key);
    }

    /** The same after a question to Home, whose password screen opens the viewer. */
    static void askSession(Context c, String input, Consumer<Door> to) { ask(c, key(c, input), input, false, to); }

    private static void ask(Context c, String key, String input, boolean viewer, Consumer<Door> to) {
        // an intent of our own: Home starts it, so nothing of what somebody sent us is in it
        Intent then = HdmiInputs.viewerIntent(c, input, REASON);
        worker.execute(() -> {
            Door answer = Door.UNKNOWN;
            try {
                answer = viewer ? ParentalClient.enter(c, key, then) : ParentalClient.door(c, key, then);
            } catch (RuntimeException e) {
                Log.w(TAG, "the child lock: " + e);
            }
            Log.i(TAG, "the child lock says " + answer + " to " + input);
            Door said = answer;
            MAIN.post(Safe.wrap(TAG, "answer", () -> to.accept(said)));
        });
    }
}
