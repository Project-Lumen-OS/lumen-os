// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.host;

import android.content.Context;
import android.provider.Settings;
import android.view.KeyEvent;

import org.lumen.menu.LampOff;

/**
 * What the keys of the remote do on a family of projectors (Family.keys()). Which key it is, and when a key does nothing at
 * all, is the same everywhere: KeyReceiver. The answers here are those of a family without that part. Main thread, cheap: a
 * call to the vendor goes to a thread of its own.
 */
public interface KeyActions {
    /** Stops a focus move that a held key began; nothing when nothing moves. */
    default void motorStop(Context c) {}

    /** The stock "Turn off screen", null where the family has none. */
    default LampOff lampOff(Context c) { return null; }

    /**
     * The power key of the remote, and what any key means to a standby, a sleep timer that ends and a curtain. True: the key
     * does no more. {@code beganAsleep}: the press went down while the projector was asleep.
     */
    default boolean power(Context c, KeyEvent ev, boolean beganAsleep) { return false; }

    /** The eye protection covers the picture: the key is its own then, and true. */
    default boolean eyeKey(Context c, KeyEvent ev) { return false; }

    /** The microphone key, down and up. No DOWN comes while the first setup runs. */
    void mic(Context c, KeyEvent ev, boolean beganAsleep);

    /** The focus key, pressed shortly. */
    default void focusKey(Context c) { autofocus(c); }

    /** An autofocus now: the focus key, Lumen Home's tile, the voice. */
    default void autofocus(Context c) {}

    /** An auto keystone now: the voice. */
    default void keystone(Context c) {}

    /** The focus key, held: the screen of the manual focus. */
    default void manualFocus(Context c) {}

    /** A focus step key moves the motor only when it comes from this device. */
    default boolean motorKey(KeyEvent ev) { return true; }

    /** The focus motor cannot run now; {@code say}: the user is told why. Any thread without {@code say}. */
    default boolean focusStepRefused(Context c, boolean say) { return true; }

    /**
     * A focus step key is down, {@code way} as the stock counts it: 1 nearer (LEFT), 0 farther (RIGHT). The first press starts
     * the motor, a repeat keeps it running.
     */
    default void focusStep(Context c, int way, boolean first) {}

    /** The remote's shortcut key arrives as the screensaver key, with a use of its own ({@link #shortcut}). */
    default boolean isShortcut(KeyEvent ev) { return false; }

    default void shortcut(Context c) {}

    /** The user has the screensaver on: its key may start it (Android's own switch, on by default as in the framework). */
    default boolean screensaver(Context c) {
        return Settings.Secure.getInt(c.getContentResolver(), Settings.Secure.SCREENSAVER_ENABLED, 1) == 1;
    }

    /** The keys of the stock's own apps, 1 to 5. */
    void appSlot(Context c, int slot);

    /** The key of the stock's Bluetooth speaker mode. */
    default void speaker(Context c) {}

    /**
     * How a held gear key is told. 0: as soon as Android repeats the key. Else when the key goes up after this long, and the
     * remote's own report of the same hold counts once with it (lumen-menu GearPress).
     */
    default long gearHoldMs() { return 0; }
}
