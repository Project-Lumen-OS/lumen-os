// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;

/**
 * The closing calls that geometry screens and motors owe the vendor, written down before the call that opens them. A
 * process that dies with such a screen open or a motor running (crash, kill, app update) never sends its close and the
 * vendor stays as the screen put it: the next process sends what is still owed. A key is owed before its opening call
 * goes out and paid after its closing call returned; a closing call that throws stays owed. A key that does not reach the
 * disk is not owed, and its opening call may not go out ({@link NotKept}).
 */
public final class OwedCalls {
    /** Where the keys live. */
    public interface Store {
        boolean get(String key);

        /** {@code on}: on disk when it returns true; false: the key is as it was. Off: gone for this process at once. */
        boolean put(String key, boolean on);
    }

    /** The key did not reach the disk, so no later process would send the close: nothing was opened. */
    public static final class NotKept extends Exception {
        public NotKept(String key) { super(key + " is not on disk, so it is not opened"); }
    }

    public interface Call {
        void run() throws Exception;
    }

    /** One closing call and the key it pays. */
    public static final class Close {
        final String key;
        final Call call;

        public Close(String key, Call call) {
            this.key = key;
            this.call = call;
        }
    }

    private final Store store;
    private final BiConsumer<String, Exception> lost;
    /** The keys that this process opened itself. */
    private final Set<String> mine = ConcurrentHashMap.newKeySet();

    /** {@code lost} hears of every closing call that threw, with its key. */
    public OwedCalls(Store store, BiConsumer<String, Exception> lost) {
        this.store = store;
        this.lost = lost;
    }

    /** Before the opening call. False: it is not on disk, a restarted process would not know of it, and nothing may be opened. */
    public boolean owe(String key) {
        boolean fresh = mine.add(key);
        if (store.put(key, true)) return true;
        if (fresh) mine.remove(key);
        return false;
    }

    /** As {@link #owe}, for an opening that has no other way to say no. */
    public void mustOwe(String key) throws NotKept { if (!owe(key)) throw new NotKept(key); }

    /** A key that a dead process owed under another name. False as {@link #owe}. */
    boolean inherit(String key) { return store.put(key, true); }

    /** After the closing call returned, whatever it answered. */
    public void paid(String key) { store.put(key, false); }

    public boolean owed(String key) { return store.get(key); }

    /** Sends what is owed of {@code closes}, in the order given, and returns how many threw (they stay owed). */
    public int pay(List<Close> closes) {
        int failed = 0;
        for (Close c : closes) if (owed(c.key) && !sent(c)) failed++;
        return failed;
    }

    /**
     * As {@link #pay}, but only what a dead process left: what was opened in this process has its own close, and closing it
     * from here would take the picture from under a screen.
     */
    public int settle(List<Close> closes) {
        int failed = 0;
        for (Close c : closes) if (owed(c.key) && !mine.contains(c.key) && !sent(c)) failed++;
        return failed;
    }

    private boolean sent(Close c) {
        boolean dead = !mine.contains(c.key);
        try {
            c.call.run();
        } catch (Exception e) {
            lost.accept(c.key, e);
            return false;
        }
        if (!dead || !mine.contains(c.key)) paid(c.key);          // opened anew while this call was on its way: still owed
        return true;
    }

    /** The mark of a held motor: while it may run its stop is owed. */
    public HeldMotor.Mark mark(String key) {
        return new HeldMotor.Mark() {
            @Override public boolean owed() { return OwedCalls.this.owed(key); }

            @Override public boolean owe() { return OwedCalls.this.owe(key); }

            @Override public void paid() { OwedCalls.this.paid(key); }
        };
    }

    /** Keys that live as long as the process. */
    public static final class Memory implements Store {
        private final Map<String, Boolean> map = new ConcurrentHashMap<>();

        @Override public boolean get(String key) { return Boolean.TRUE.equals(map.get(key)); }

        @Override public boolean put(String key, boolean on) {
            map.put(key, on);
            return true;
        }
    }
}
