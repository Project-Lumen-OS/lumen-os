// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.Context;
import android.util.Log;

import org.lumen.menu.LampOff;
import org.lumen.projector.hal.HalThread;
import org.lumen.projector.hal.PowerGmpf;
import org.lumen.projector.model.Unit;
import org.lumen.projector.modules.CoreLight;
import org.lumen.projector.panel.BootMark;
import org.lumen.projector.panel.LampOffHost;
import org.lumen.projector.panel.MenuHost;

import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * The family's light of the shared "Turn off screen" ({@link LampOff}): the stock sequences of {@link LightSequences}
 * on the menu's HAL thread, the off result on the main thread. The one LampOff of the app: the menu row
 * (Mt9681Features), the power key (KeyReceiver, PowerPress) and the sleep path (SCREEN_OFF) all use
 * {@link #get}.
 */
public final class Mt9681LampOff implements LampOff.Light {
    private static Mt9681LampOff sLight;

    private final PowerGmpf hal;
    private final Executor halThread, main;

    /** The light has to come back: a vendor that does not answer is asked again for this long. */
    private static final long LIGHT_MAX_MS = 60_000;
    /** The last word about the light: a later off or a sleep ends the tries of the on before it. */
    private final AtomicInteger word = new AtomicInteger();

    Mt9681LampOff(PowerGmpf hal, Executor halThread, Executor main) {
        this.hal = hal;
        this.halThread = halThread;
        this.main = main;
    }

    /** The app's LampOff; the first call restores the state of this boot (App start). */
    public static synchronized LampOff get(Context c) {
        if (sLight == null) sLight = new Mt9681LampOff(new PowerGmpf(), MenuHost.halThread(), MenuHost.mainThread());
        return LampOffHost.get(c, sLight);
    }

    private static final String SLEEP_PREFS = "lumen_lamp_off_sleep";
    private static LampOff.Marker sSleepMark;
    /** The same for this process, which needs no disk to remember it. Main thread and the thread of the vendor. */
    private static volatile boolean sOffAtSleep;

    /** "The light was off by Turn off screen when Android went to sleep", kept over a restart of the app in the sleep. */
    private static synchronized LampOff.Marker sleepMark(Context c) {
        if (sSleepMark == null) sSleepMark = new BootMark(c.getApplicationContext(), SLEEP_PREFS);
        return sSleepMark;
    }

    /**
     * Android goes to sleep (SCREEN_OFF): the standby owns the light from here (LampOff.onSleep), so the power key
     * is the system's again; the wake gives a light that is still off back ({@link #onScreenOn}). The light is off already, so nothing waits
     * for the mark here. Without it an app that starts again in the sleep leaves the light to the vendor's own wake.
     */
    public static void onScreenOff(Context c) {
        LampOff l = get(c);
        if (l.isOff()) {
            sOffAtSleep = true;
            LampOff.Marker m = sleepMark(c);
            m.keep(kept -> { if (kept && !sOffAtSleep) m.clear(); });          // awake and lit before the disk has answered
        }
        sLight.word.incrementAndGet();
        l.onSleep();
    }

    /**
     * Android woke (SCREEN_ON): after a sleep with the light off, the stock relight (read first, nothing if on). The
     * mark clears only once the relight ran, a failed one is tried again at the next wake.
     */
    public static void onScreenOn(Context c) {
        LampOff.Marker m = sleepMark(c);
        if (!sOffAtSleep && !m.thisBoot()) return;
        get(c);
        sLight.relight(() -> ScreenState.now(c).isOn(), () -> {
            sOffAtSleep = false;
            m.clear();
        });
    }

    /**
     * The light as the stock wake check reads it (DisplayManager 28 getScreenOnOff, XgimiSmsController.getScreenOnOff)
     * on the HAL thread, the answer on the main thread; a failed read counts as not on.
     */
    static void readLight(Context c, Consumer<Boolean> done) {
        get(c);
        Mt9681LampOff l = sLight;
        l.halThread.execute(() -> {
            boolean on = false;
            try {
                on = l.hal.screenOn();
            } catch (Exception e) {
                Log.w(Unit.TAG, "wake light check: " + e);
            }
            final boolean result = on;
            l.main.execute(() -> done.accept(result));
        });
    }

    /**
     * The light of Full frame to black (beta) (the Store module through Lumen Core): DisplayManager 27 setScreenOnOff(false) / (true), the
     * stock picture mute of TITAN 1.3.38 PJLinkServer (AVMT 11 / 10), one call each way on the session's own thread; the
     * user's Turn off screen ({@link LampOff#isOff}) holds it off.
     *
     * <p>The vendor keeps one bit per holder of the light (libxgimi ScreenSwitchModule::setScreenOnOff, the same in
     * Msrv_Display_Control::_setScreenOnOff, TITAN 1.3.44 and X50, RS30, G0171): DM 27 is the holder bit 4, a real
     * close; an open clears its own bit and opens only when no bit is left. The vendor's own picture sessions
     * (DispSession::SubmitVar) close with the virtual bit 0x200000 ("virtual Flag == 0x200000, can't close led!": a
     * mark, the light stays) and open with it at their end. So an on during such a session is refused by the vendor
     * and its own end opens the light: nothing to send again, never a fight with it; the read back only says so in
     * the log.
     */
    public static CoreLight.Off blackFrameLight(Context c) {
        LampOff user = get(c);
        PowerGmpf hal = sLight.hal;
        return new CoreLight.Off() {
            @Override public void off() throws Exception { hal.setScreen(false); }

            @Override public void on() throws Exception {
                hal.setScreen(true);
                if (!hal.screenOn()) {
                    Log.i("LumenBlackFrame", "light on: still closed by another stock holder (a vendor picture session "
                            + "marks 0x200000); the vendor opens it at that holder's end");
                }
            }

            @Override public boolean userOff() { return user.isOff(); }
        };
    }

    @Override public void off(Consumer<Boolean> done) {
        word.incrementAndGet();
        halThread.execute(() -> {
            boolean off = false;
            try {
                synchronized (hal) { off = LightSequences.off(hal); }
                Log.i(Unit.TAG, "turn off screen: reads off " + off);
            } catch (Exception e) {
                Log.w(Unit.TAG, "turn off screen: " + e);
            }
            final boolean result = off;
            main.execute(() -> done.accept(result));
        });
    }

    @Override public void on(Runnable lit) {
        relight(() -> true, lit);
    }

    /** On the HAL thread, and again behind the other calls to the vendor while it does not answer. */
    private void relight(BooleanSupplier may, Runnable ran) {
        int mine = word.incrementAndGet();
        halThread.execute(() -> {
            try {
                light(mine, may, ran);
            } catch (Exception e) {
                Log.w(Unit.TAG, "turn off screen ends: waits for the vendor: " + e);
                HalThread.until("turn off screen ends", LIGHT_MAX_MS, g -> light(mine, may, ran));
            }
        });
    }

    /** LightSequences.on, if the light {@code may} still come and nobody has said another word about it; {@code ran} (if any) when it did not fail. */
    private void light(int mine, BooleanSupplier may, Runnable ran) throws Exception {
        synchronized (hal) {                                          // an off of now comes behind it, and ends the tries
            if (mine != word.get()) return;
            if (!may.getAsBoolean()) {
                Log.i(Unit.TAG, "relight dropped: the display is not on any more");
                return;
            }
            LightSequences.on(hal);
        }
        Log.i(Unit.TAG, "turn off screen ends: light on");
        if (ran != null) ran.run();
    }
}
