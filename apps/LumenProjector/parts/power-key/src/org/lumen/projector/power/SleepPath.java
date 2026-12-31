// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.Context;

import org.lumen.menu.LampOff;
import org.lumen.projector.ui.PanelHost;

import java.util.function.Consumer;

/**
 * How a family sleeps: all that differs behind the one power key ({@link PowerKey}), the one set of power actions
 * ({@link PowerActions}) and the one sleep timer ({@link SleepTimer}). A family with a wake curtain begins
 * with {@link CurtainSleep}; one that sleeps by the stock power key has no curtain, which the answers here stand for. Main thread, but where it says so.
 */
public interface SleepPath {
    /**
     * The sleep. The picture is black already where {@link #darken} covers it. The action ends with SCREEN_OFF; a path
     * that brings none, or refuses, ends it itself ({@link PowerActions#finished}).
     */
    void sleep(Context app, String why);

    /** The app's one light of the stock "Turn off screen". */
    LampOff lampOff(Context app);

    /** The windows of the power menu, of the timer and of its notices. */
    PanelHost host(Context app);

    /** What this family's sleep timer says and does at its end. */
    TimerStyle timer();

    /** Right before Android's shutdown or restart (worker thread): the family's own marks. */
    default void beforeHalt(boolean reboot, String why) { }

    /** That call failed (worker thread): the marks back. */
    default void haltFailed() { }

    /** A curtain covers the picture before a power action and after a wake, until the light is on. */
    default boolean curtain() { return false; }

    /**
     * Closes the panels and fades the picture to black, for a power off or restart ({@code halt}) with the word mark, then
     * runs {@code then}; false when nothing covers it: the caller goes on at once.
     */
    default boolean darken(Context app, boolean halt, Runnable then) { return false; }

    /** The picture back: the power action did not happen. */
    default void lighten() { }

    /** A press of the power key while a curtain is still up after a wake: it is lifted, and the press does no more. The reason, null without one. */
    default String uncover() { return null; }

    /**
     * Lumen has the light off while Android is awake: the standby, "Turn off screen", a page that needs none. Nobody reads a window then, and one that opens or closes there may
     * light the lamp.
     */
    default boolean dark(Context app) { return StandbyState.isActive() || lampOff(app).isOff(); }

    /** A curtain is over the picture now. */
    default boolean covered() { return false; }

    /** Why no power menu may show or act now (a curtain is up), null when it may. */
    default String blocked() { return null; }

    /** The power key asks for the power menu: clears its way (a timer that fades out, a screensaver), or says why it may not open. */
    default String menuRefused(Context app) { return null; }

    /** The updater or the Store spoke ({@link OtaStateReceiver}): an update begins or ends ({@link UpdateBusy}), or {@link #restartWhenOff} was asked for. */
    default void updateState(Context app) { }

    /**
     * An update waits for a restart, and the next sleep of this boot is to become one ({@code ask}), or no longer. False where turning the
     * projector off is only a sleep, as on every family without a boot that stays dark: nothing is kept, and the update waits until its user restarts.
     */
    default boolean restartWhenOff(Context app, boolean ask) { return false; }

    /** One read of the light for the end of a wake (stock checkWakeUpStatus), the answer on the main thread; never asked with a curtain. */
    default void readLight(Context app, Consumer<Boolean> answer) { answer.accept(true); }
}
