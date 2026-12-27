// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.parental;

/**
 * What the password of the parent has let in, in the memory of Lumen Home and nowhere else. An input asks twice on its way to the screen: whoever
 * starts it, and the HDMI viewer that has the last word. So the password gives one entry ({@link #give}), which the viewer takes within
 * {@link #TAKE_MS} and only once ({@link #take}). From then on the opening lasts: the viewer comes back from under another screen without a second
 * question. It ends with the home screen, with another app or input, and with the viewer ({@link #end}), and all of it with a change of the lock
 * ({@link #close}).
 *
 * <p>Times are those of a clock that nobody sets (elapsedRealtime). Any thread.
 */
public final class Opening {
    /** The viewer starts right behind the password, also on a slow projector. */
    public static final long TAKE_MS = 30_000;

    private String given, lasting;
    private long until;

    /** The right password was typed for {@code key}. */
    public synchronized void give(String key, long now) {
        given = key;
        until = now + TAKE_MS;
        if (!lasts(key)) lasting = null;
    }

    /** The viewer is about to show {@code key}: true when the password has let it in, and it lasts from now on. */
    public synchronized boolean take(String key, long now) {
        if (key == null) return false;
        if (key.equals(given)) {
            if (now < until) lasting = key;
            given = null;
        }
        return lasts(key);
    }

    public synchronized boolean lasts(String key) { return key != null && key.equals(lasting); }

    /** The home screen is in front, or something else was opened. An entry that was just given is not over: its viewer is on the way. */
    public synchronized void end() { lasting = null; }

    /** The parent has changed the lock, or nothing came of the password: also an entry that nobody has taken yet is over. */
    public synchronized void close() { given = lasting = null; }

    /** The viewer of {@code key} is gone. */
    public synchronized void end(String key) { if (lasts(key)) lasting = null; }
}
