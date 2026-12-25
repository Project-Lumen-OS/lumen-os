// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The closing calls that geometry screens owe the vendor, written down before the call that opens them. A process that
 * dies with such a screen open (crash, kill, app update) never sends its close and the vendor stays as the screen put
 * it: the next process sends what is still owed. A key is owed before its opening call goes out and paid after its
 * closing call returned; a closing call that throws stays owed.
 */
public final class OwedCalls {
    /** Where the keys live. */
    public interface Store {
        boolean get(String key);

        /** On disk when it returns true. */
        boolean put(String key, boolean on);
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
    private volatile int opened;

    public OwedCalls(Store store) { this.store = store; }

    /** Before the opening call. False: it is not on disk, a restarted process would not know of it. */
    public boolean owe(String key) {
        opened++;
        return store.put(key, true);
    }

    /** After the closing call returned, whatever it answered. */
    public void paid(String key) { store.put(key, false); }

    public boolean owed(String key) { return store.get(key); }

    /** How many opening calls this process wrote down: read it when a {@link #settle} is queued. */
    public int opened() { return opened; }

    /**
     * Sends the closes that a dead process left, in the order given, and returns how many threw (they stay owed).
     * Nothing is sent when a screen opened after {@code since} was read: its own close settles the vendor.
     */
    public int settle(int since, List<Close> closes) {
        if (opened != since) return 0;
        int failed = 0;
        for (Close c : closes) {
            if (!owed(c.key)) continue;
            try {
                c.call.run();
                paid(c.key);
            } catch (Exception e) {
                failed++;
            }
        }
        return failed;
    }

    /** Keys that live as long as the process. */
    public static final class Memory implements Store {
        private final Map<String, Boolean> map = new HashMap<>();

        @Override public synchronized boolean get(String key) { return Boolean.TRUE.equals(map.get(key)); }

        @Override public synchronized boolean put(String key, boolean on) {
            map.put(key, on);
            return true;
        }
    }
}
