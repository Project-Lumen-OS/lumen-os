// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.SharedPreferences;
import android.os.RemoteException;
import android.util.Log;

import org.lumen.projector.Marks;

/**
 * The light level that a page of the Play 6 borrows from the user while it shows (the ambient light, the lens mode).
 * The user's level goes back at the end, but only while the projector still reads the level the page set: a level
 * that somebody changed meanwhile stays.
 *
 * The mark {the user's level * 100 + ours} is on the disk before the level is written, in the page's own preference file, so
 * a level left by a dead process is given back too, and a page that opens over such a mark still knows the user's level.
 * Without the mark the level stays as it is: the page is as bright as the picture before it, and the keys of the lens mode do nothing.
 * All calls with a {@link LampLevel} run on the family's HAL thread (IGmpf 177 reads, 176 writes).
 */
public final class LevelLoan {
    public static final int MIN = 1, MAX = 10;
    /** The key of the mark in the page's file (stored since Lumen OS 1.0.6, never renamed). */
    private static final String KEY = "restore";

    private final String tag;
    /** The level as the last {@link #step} left it, below MIN: not read in this session. HAL thread. */
    private int level;

    public LevelLoan(String tag) { this.tag = tag; }

    /** A level of the user is still to be given back. Any thread. */
    public static boolean owed(SharedPreferences page) { return page.getInt(KEY, 0) != 0; }

    /** The page opened: its first step reads the projector's level. */
    public void begin() { level = 0; }

    /** The level down to {@code want}; never brighter than the projector is now. */
    public void dim(SharedPreferences page, LampLevel g, int want) {
        try {
            int cur = g.get();                                  // 177
            if (!valid(cur) || want >= cur) {
                Log.i(tag, "brightness: 177 reads " + cur + ", wanted " + want + ": left as it is");
                return;
            }
            if (!mark(page, users(page, cur), want)) {
                Log.w(tag, "brightness: the mark is not on the disk, left as it is");
                return;
            }
            g.set(want);                                        // 176
            Log.i(tag, "brightness: 176(" + want + ") (was " + cur + "), 177 now " + g.get());
        } catch (Throwable t) {
            Log.w(tag, "brightness: " + t);
        }
    }

    /** One key press up or down. The level to show, or 0 when the projector's level cannot be read. */
    public int step(SharedPreferences page, LampLevel g, int delta) throws RemoteException {
        if (!valid(level)) {
            int cur = g.get();                                  // 177
            if (!valid(cur)) {
                Log.w(tag, "brightness: 177 reads " + cur + ": keys ignored");
                return 0;
            }
            level = cur;
        }
        int next = Math.max(MIN, Math.min(MAX, level + delta));
        if (next == level) return level;
        int user = users(page, level);
        if (!mark(page, user, next)) {
            Log.w(tag, "brightness: the mark is not on the disk, key ignored");
            return level;
        }
        g.set(next);                                            // 176
        int now = g.get();                                      // 177 (the vendor may cap it on battery)
        Log.i(tag, "brightness: 176(" + next + "), 177 now " + now + " (the user's " + user + ")");
        level = valid(now) ? now : next;
        if (level != next && !mark(page, user, level)) {        // nobody would know this level as ours: the user's again
            g.set(user);
            paid(page);
            level = user;
        }
        return level;
    }

    /** The user's level back while the projector still reads ours; the mark goes once that was read. */
    public void giveBack(SharedPreferences page, LampLevel g, String why) {
        level = 0;
        int m = page.getInt(KEY, 0);
        if (m == 0) return;
        int user = m / 100, ours = m % 100;
        try {
            int cur = g.get();                                  // 177
            if (cur == ours && valid(user) && user != ours) {
                g.set(user);                                    // 176
                Log.i(tag, why + ": brightness back to " + user + " (177 now " + g.get() + ")");
            } else {
                Log.i(tag, why + ": 177 reads " + cur + ", ours " + ours + ", the user's " + user + ": left as it is");
            }
            paid(page);
        } catch (Throwable t) {
            Log.w(tag, why + ": brightness restore: " + t + " (mark kept)");
        }
    }

    /** The user's level: the one of the open mark while the projector still reads ours, else the one it reads now. */
    private static int users(SharedPreferences page, int cur) {
        int m = page.getInt(KEY, 0), user = m / 100;
        return m % 100 == cur && valid(user) ? user : cur;
    }

    /** On the disk when it returns true. False: the mark is as it was. */
    private static boolean mark(SharedPreferences page, int user, int ours) {
        return Marks.keep(page, e -> e.putInt(KEY, user * 100 + ours), KEY);
    }

    private static void paid(SharedPreferences page) { Marks.paid(page, e -> e.putInt(KEY, 0)); }

    private static boolean valid(int level) { return level >= MIN && level <= MAX; }
}
