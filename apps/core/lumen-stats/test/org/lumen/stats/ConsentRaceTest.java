// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.stats;

import android.content.Context;
import android.os.SystemProperties;
import android.provider.Settings;
import org.lumen.privacy.StatisticsConsent;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Two apps finish the statistics migration at the same time while the user chooses (test/run.sh). The interleaving
 * is fixed with latches, not with timing: app A decides to store the default and is parked right before that write;
 * app B finishes the same migration; the user turns statistics off (or on); A resumes and writes. The user's choice
 * must stand in every app afterwards.
 */
public final class ConsentRaceTest {
    private static final String UPDATER = "org.lumen.updater", CORE = "org.lumen.projector";
    private static int fails, checks;

    private static void eq(String what, Object want, Object got) {
        checks++;
        if (!String.valueOf(want).equals(String.valueOf(got))) {
            fails++;
            System.out.println("FAIL " + what + ": want " + want + ", got " + got);
        }
    }

    public static void main(String[] a) throws Exception {
        // the reviewer's sequence: the default is on, the user turns statistics off
        race("explicit off", "", false);
        // the mirror image: the default carried in from Lumen OS Live is off, the user turns statistics on
        race("explicit on", "0", true);
        System.out.println(fails == 0 ? "ConsentRaceTest: " + checks + " passed"
                : "ConsentRaceTest: " + fails + " of " + checks + " failed");
        if (fails != 0) System.exit(1);
    }

    private static void race(String what, String carried, boolean choice) throws Exception {
        Settings.Global.VALUES.clear();
        SystemProperties.VALUES.clear();
        SystemProperties.VALUES.put(StatisticsConsent.APPS_PROP, UPDATER + "," + CORE);
        SystemProperties.VALUES.put("persist.lumen.choice.stats", carried);
        Context.INSTALLED.clear();
        Context.INSTALLED.add(UPDATER);
        Context.INSTALLED.add(CORE);
        Context upd = app(UPDATER), core = app(CORE);
        // the projector app has imported its old stores; the updater is the last app to check
        eq(what + ": waiting for the updater", false, StatisticsConsent.on(core));

        String defaultValue = carried.isEmpty() ? "1" : "0";
        CountDownLatch parked = new CountDownLatch(1), resume = new CountDownLatch(1);
        AtomicBoolean fired = new AtomicBoolean();
        Thread[] finaliserA = new Thread[1];
        Settings.Global.beforePut = (key, value) -> {
            // A's write of the migrated default (not its marker): park it there until B and the user are done
            if (Thread.currentThread() != finaliserA[0] || key.contains("_checked_") || key.contains("_since")
                    || !value.startsWith(defaultValue) || !fired.compareAndSet(false, true)) return;
            parked.countDown();
            try {
                resume.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        };
        boolean[] answerA = new boolean[1];
        finaliserA[0] = new Thread(() -> answerA[0] = StatisticsConsent.on(upd), "finaliser A");
        try {
            finaliserA[0].start();
            eq(what + ": A is parked right before it stores the default", true, parked.await(30, TimeUnit.SECONDS));
            eq(what + ": B finishes the migration (the default)", !carried.equals("0"), StatisticsConsent.on(core));
            eq(what + ": the user's choice is written", true, StatisticsConsent.set(core, choice));
            eq(what + ": the user's choice before A resumes", choice, StatisticsConsent.on(core));
        } finally {
            resume.countDown();
            finaliserA[0].join(30_000);
            Settings.Global.beforePut = null;
        }
        eq(what + ": A wrote after the user", true, fired.get() && !finaliserA[0].isAlive());
        eq(what + ": A itself answers with the user's choice", choice, answerA[0]);
        eq(what + ": the user's choice survives the late default (projector app)", choice, StatisticsConsent.on(core));
        eq(what + ": the user's choice survives the late default (updater)", choice, StatisticsConsent.on(upd));
        // the next boot: both apps ask again
        eq(what + ": next boot, projector app", choice, StatisticsConsent.on(app(CORE)));
        eq(what + ": next boot, updater", choice, StatisticsConsent.on(app(UPDATER)));
        // the real senders of both apps (StatsClient's ping, ReportSender's automatic reports) follow the choice
        String want = choice ? "ping=1 crash=1 anr=1 boot=1" : "ping=0 crash=0 anr=0 boot=0";
        try (RealSenders s = new RealSenders()) {
            eq(what + ": the updater's senders", want, s.send(app(UPDATER)));
            eq(what + ": the projector app's senders", want, s.send(app(CORE)));
        }
        Settings.Secure.VALUES.clear();
    }

    private static Context app(String pkg) {
        Context c = new Context();
        c.packageName = pkg;
        return c;
    }
}
