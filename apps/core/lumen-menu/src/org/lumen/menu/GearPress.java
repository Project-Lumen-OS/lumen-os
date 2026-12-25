// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

/**
 * One press of the remote's gear key, the one rule of every projector: KeyReceiver (quick menu on a short press, the
 * profile's long action on a held gear) and the eye protection while it covers the picture (a short press gives the picture
 * back or opens its card, a held gear also turns the protection off).
 *
 * <p>Android delivers a held key as a DOWN with repeat count 0, repeated DOWNs from about 400 ms and one UP, which may
 * be canceled. The DOWN with repeat 0 arms a press, and every UP ends it. A press is held as soon as it repeats, or, where the
 * stock of a family tells it so, when it goes up after {@code holdMs}. A canceled UP is no press. A repeat or an UP of a press
 * that began elsewhere (another downTime, e.g. one that started before the eye protection covered the picture) is nothing.
 *
 * <p>Some remotes find a held gear by themselves and send a key of their own for it (the stock MENU scancode,
 * KEYCODE_TV_MEDIA_CONTEXT_MENU): {@link #hold}. Where the hold is told when the key goes up, a remote may report the same
 * hold both ways, and it counts once ({@link #ONCE_MS}).
 *
 * <p>Plain Java, no Android types: one instance per owner, main thread only.
 */
public final class GearPress {
    /** What an event of the key makes of the press. */
    public enum Press { NONE, SHORT, LONG }

    /** KeyEvent.KEYCODE_SETTINGS: Lumen's gear (the projector remotes' gear in the Lumen key layouts). */
    public static final int SETTINGS = 176;
    /**
     * KeyEvent.KEYCODE_MOVE_HOME: the stock gear. The stock key layouts give the projector remotes' gear this code, and
     * the stock firmware's vendor key table (keycode 122, short press: the settings menu) acts on it from ANY input
     * device, so a third-party Bluetooth remote whose menu key sends the HID keyboard Home (0x4A, Linux KEY_HOME 102,
     * Generic.kl MOVE_HOME) opens the settings menu on stock (AVS 2026-12-07, Sofabaton U3). Lumen routes it as a
     * global key and takes it as the gear.
     */
    public static final int STOCK_GEAR = 122;

    /** The gear's code for a global key: the stock gear from any device becomes Lumen's gear, every other code stays. */
    public static int code(int keyCode) {
        return keyCode == STOCK_GEAR ? SETTINGS : keyCode;
    }

    /** Two reports of one hold come this close to each other. */
    public static final long ONCE_MS = 1_200;
    private static final long NEVER = -ONCE_MS;

    /** 0: held as soon as the key repeats; else when it goes up after this long. */
    private final long holdMs;
    /** downTime of the armed press, -1 when none. */
    private long downTime = -1;
    /** The armed press was held already. */
    private boolean told;
    /** Event time of the last hold that was told at its end. */
    private long lastHold = NEVER;

    /** Held as soon as the key repeats. */
    public GearPress() { this(0); }

    public GearPress(long holdMs) { this.holdMs = holdMs; }

    /** A DOWN of the gear key: LONG at the first repeat of the armed press, where a repeat tells the hold. */
    public Press down(int repeatCount, long eventDownTime) {
        if (repeatCount == 0) {
            told = false;
            downTime = eventDownTime;
            return Press.NONE;
        }
        if (holdMs > 0 || told || eventDownTime != downTime) return Press.NONE;
        told = true;
        return Press.LONG;
    }

    /** The UP of the gear key: what the armed press was, NONE when that was told already. Disarms in every case. */
    public Press up(long eventDownTime, long eventTime, boolean canceled) {
        boolean ends = !told && !canceled && eventDownTime == downTime;
        reset();
        if (!ends) return Press.NONE;
        return holdMs > 0 && eventTime - eventDownTime >= holdMs ? once(eventTime) : Press.SHORT;
    }

    /**
     * The remote's own key for a held gear: {@code first} its first DOWN, {@code pressed} its UP, not canceled. It comes where
     * the hold of the gear key itself would come: at once, or at the end.
     */
    public Press hold(boolean first, boolean pressed, long eventTime) {
        if (holdMs == 0) return first ? Press.LONG : Press.NONE;
        return pressed ? once(eventTime) : Press.NONE;
    }

    private Press once(long at) {
        if (at - lastHold < ONCE_MS) return Press.NONE;
        lastHold = at;
        return Press.LONG;
    }

    /** Forget the armed press (the eye protection covers the picture: a press that began before is only eaten). */
    public void reset() {
        downTime = -1;
        told = false;
    }
}
