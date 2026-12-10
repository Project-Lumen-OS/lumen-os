// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.aipq.BlackFrame;
import org.lumen.aipq.BlackFrameRun;
import org.lumen.aipq.PictureHold;

import java.util.concurrent.Executor;

/**
 * The X50 family side of the option "Full frame to black (beta)" (org.lumen.aipq.BlackFrame, one engine): the option in
 * the picture store, its session while Android is awake, and the light through the stock calls of picture mute
 * (DisplayManager 27 setScreenOnOff(false) / (true), the calls TITAN 1.3.38 newsettings PJLinkServer sends for AVMT 11 /
 * 10), one call each way and no read first, so the light comes back as fast as the vendor takes it. The eye-protection
 * blank (66) is never touched, so it still holds the light off where it does. Never while the user's own Turn off
 * screen holds the light off. The light always comes back: the option off (at once, on the caller's thread), a source
 * switch, an app crash (the process's crash handler), the next app start and the first start of a boot with the option
 * on, the wake after a sleep. Plain Java: App hands over the session (frame source, mark, clock) and the HAL thread.
 */
final class X50BlackFrame {
    private X50BlackFrame() {}

    private static volatile BlackFrame.Option sOption = new BlackFrame.Option(null);
    private static volatile BlackFrameRun sRun;
    private static volatile Executor sHal;
    private static volatile boolean sAwake = true;

    /**
     * App start: the option's store and session, the crash handler; a light this option left off in this boot comes
     * back first ({@code bootStart}: the first start of this boot, where the light comes on once when the option is on).
     */
    static void install(PictureHold.Store store, BlackFrameRun run, Executor hal, boolean bootStart) {
        use(store);                             // as stored: the user's own choice, nothing stored = off (BlackFrame.Option)
        sRun = run;
        sHal = hal;
        Thread.setDefaultUncaughtExceptionHandler(run.onCrash(Thread.getDefaultUncaughtExceptionHandler()));
        boolean boot = bootStart && sOption.on();
        hal.execute(() -> run.restore(boot));
        if (sOption.on() && sAwake) run.start();
    }

    /** The option's store alone, no session (an app start; host tests; null = reads off, takes nothing). */
    static void use(PictureHold.Store store) { sOption = new BlackFrame.Option(store); }

    /** The row: on or off. */
    static boolean on() { return sOption.on(); }

    /** The row: stored and read back; on starts the session, off ends it and gives the light back at once. */
    static boolean option(boolean on) {
        boolean done = sOption.set(on);
        BlackFrameRun r = sRun;
        if (done && r != null) {
            if (!on) r.stop(true);
            else if (sAwake) r.start();
        }
        return done;
    }

    /** HdmiSource, right before every source switch (HAL thread): the light back, a picture again before any off. */
    static void onSourceChange() {
        BlackFrameRun r = sRun;
        if (r != null) r.release("source change");
    }

    /** Android sleeps: the session ends, a light it left off stays marked for the wake (the standby owns the light). */
    static void onScreenOff() {
        sAwake = false;
        BlackFrameRun r = sRun;
        if (r != null) r.stop(false);
    }

    /** Android woke: the marked light back, then the session again when the option is on. */
    static void onScreenOn() {
        sAwake = true;
        BlackFrameRun r = sRun;
        Executor hal = sHal;
        if (r == null || hal == null) return;
        hal.execute(r::restore);
        if (sOption.on()) r.start();
    }
}
