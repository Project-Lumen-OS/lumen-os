// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import android.os.SystemProperties;

import org.lumen.stats.Ping;

import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;

/**
 * The two statistics messages of an installation for good (the unit, never the serial): that it has begun, and that it is done. The screen
 * before says that they are sent, and only "No contact with Lumen servers" stops them. The installation waits for neither.
 *
 * <p>Two screens tell them, and each may come again. So what the server has taken stands in a property: it is told once in this start of
 * Lumen OS Live, also when a failed installation is tried once more.
 */
final class InstallNews {
    static final String BEGUN = Ping.EVENT_LIVE_INSTALL, DONE = Ping.EVENT_LIVE_DONE;
    private static final String TOLD = InstallActivity.P + "told";

    /** Sends an event, true when a server took it. */
    private final Predicate<String> server;

    InstallNews(Predicate<String> server) { this.server = server; }

    private static List<String> told() { return Arrays.asList(SystemProperties.get(TOLD, "").split(",")); }

    /** Nothing is left to tell. */
    boolean heard() { return told().containsAll(Arrays.asList(BEGUN, DONE)); }

    /** Those of {@code events} that the server has not taken yet, on a thread of their own. */
    Thread tell(String... events) {
        Thread t = new Thread(() -> {
            synchronized (InstallNews.class) {           // the other screen may still be at it: its answer counts first
                for (String e : events) {
                    if (told().contains(e) || !server.test(e)) continue;
                    String before = SystemProperties.get(TOLD, "");
                    SystemProperties.set(TOLD, before.isEmpty() ? e : before + "," + e);
                }
            }
        }, "lumen-live-ping");
        t.setDaemon(true);
        t.start();
        return t;
    }
}
