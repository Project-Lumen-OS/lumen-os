// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.stats;

import android.content.Context;
import android.os.Process;
import android.util.Log;

import org.lumen.privacy.NoContact;
import org.lumen.privacy.StatisticsConsent;
import org.lumen.system.FirstSetup;
import org.lumen.system.UnitModel;

import java.nio.charset.StandardCharsets;

/**
 * The send of the statistics ping (docs/privacy, apps/core/lumen-stats/README.md): at most once per start, once a
 * day and right after an update, when the switch is on, the first-run setup is finished, the host holds nothing back,
 * the system is no Lumen OS Live trial and "No contact with Lumen servers" is off; plus the event ping of Lumen OS
 * Live (sendEvent). One HTTPS POST off the main thread; never throws, failures are only logged (tag LumenStats). The
 * serial never goes out: only Device.unit() (lumen-privacy UnitId).
 */
public final class StatsClient {
    private StatsClient() {}

    public static final String TAG = "LumenStats";
    private static final int TIMEOUT_MS = 10000;

    /** hold: the host's own rule against a send now (the updater: the one-time notice after an update is due). */
    public static void maybeSend(Context c, StatsState st, Release rel, boolean hold) {
        try {
            if (!Ping.allowed(Ping.configured(), StatisticsConsent.on(c), FirstSetup.done(c), hold, Device.trial(), NoContact.on(c))) return;
            long now = System.currentTimeMillis();
            String today = Ping.day(now);
            int vc = rel.versionCode, boot = Device.bootCount(c), lastVc = st.sentVc();
            if (!Ping.due(lastVc != 0 && lastVc != vc, boot != st.sentBoot(), !today.equals(st.sentDay()),
                    Math.abs(now - st.lastTry()))) return;
            st.setTry(now);
            String[] u = Ping.update(lastVc, st.sentVersion(), vc, rel.build, st.methodBuild(), st.method());
            String id = st.id();
            Thread t = new Thread(() -> {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
                // the unit costs one scrypt run (about a second), so the body is made here, off the caller's thread
                byte[] body = Ping.body(id, Device.unit(), Device.model(), UnitModel.code(), rel.version, vc,
                        rel.build, false, u[0], Integer.parseInt(u[1]), u[2], "").getBytes(StandardCharsets.UTF_8);
                if (send(c, body, () -> StatisticsConsent.on(c))) st.setSent(today, vc, rel.version, boot);
            }, "lumen-stats");
            t.setDaemon(true);
            t.start();
        } catch (Throwable t) {
            Log.i(TAG, "stats: " + t);
        }
    }

    /**
     * An event ping of the Live way (Ping.EVENT_LIVE_INSTALL from Lumen OS Live), sent on the caller's thread: the
     * caller runs it off the main thread and waits for it before the restart. on = the statistics switch of the
     * screen the user pressed. A fresh random id, nothing kept. True when a server took it.
     */
    public static boolean sendEvent(Context c, String event, Release rel, boolean on) {
        try {
            if (!Ping.eventAllowed(Ping.configured(), on, NoContact.on(c), event)) return false;
            byte[] body = Ping.body(Ping.newId(), Device.unit(), Device.model(), UnitModel.code(), rel.version,
                    rel.versionCode, rel.build, Device.trial(), "", 0, "", event).getBytes(StandardCharsets.UTF_8);
            return send(c, body, () -> on);
        } catch (Throwable t) {
            Log.i(TAG, "stats event: " + t);
            return false;
        }
    }

    /** One body to the first server that takes it (Post.first); every address passes the no-contact switch first. */
    private static boolean send(Context c, byte[] body, java.util.function.BooleanSupplier enabled) {
        boolean sent = Post.first(Ping.URLS, body, TIMEOUT_MS, false, url -> enabled.getAsBoolean() && NoContact.allows(c, url));
        Log.i(TAG, sent ? "stats sent" : "stats not sent");
        return sent;
    }
}
