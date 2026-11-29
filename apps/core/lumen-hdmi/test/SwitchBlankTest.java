// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmi;

import java.util.ArrayList;
import java.util.List;

/**
 * SwitchBlank in virtual time against the stock HDMI player (xhplayer 1.3.38 InputActivity): the screen goes off at a
 * switch to an HDMI port, comes on 500 ms after the stable signal or 3 s after the switch / a lost signal, at once when
 * the player leaves; nothing at all without the model's feature; and the feature.xml parse of the stock files.
 */
public final class SwitchBlankTest {
    private static int fails, checks;

    private static void eq(String what, Object want, Object got) {
        checks++;
        if (!String.valueOf(want).equals(String.valueOf(got))) {
            fails++;
            System.out.println("FAIL " + what + ": want " + want + ", got " + got);
        }
    }

    /** Virtual clock: timers in order of their due time, HAL calls logged with the time. */
    static final class Clock implements SwitchBlank.Out {
        long now;
        final List<long[]> due = new ArrayList<>();
        final List<Runnable> jobs = new ArrayList<>();
        final List<String> log = new ArrayList<>();

        @Override public void screen(boolean on) { log.add(now + (on ? " on" : " off")); }

        @Override public void later(long delayMs, Runnable r) {
            due.add(new long[] {now + delayMs, jobs.size()});
            jobs.add(r);
        }

        void run(long until) {
            while (true) {
                long[] next = null;
                for (long[] d : due) if (d[0] <= until && (next == null || d[0] < next[0])) next = d;
                if (next == null) break;
                due.remove(next);
                now = next[0];
                jobs.get((int) next[1]).run();
            }
            now = until;
        }

        String take() {
            String s = String.join(", ", log);
            log.clear();
            return s;
        }
    }

    public static void main(String[] a) {
        eq("stock action of the source switch", 4, SwitchBlank.ACTION_SWITCH_SOURCE);
        eq("stock SIGNAL_DIALOG_SHOW_TIME", 3000, SwitchBlank.NO_SIGNAL_ON_MS);
        eq("stock signalIn delay", 500, SwitchBlank.SIGNAL_ON_MS);
        eq("feature key", "support_screen_on_off_when_switchsource", SwitchBlank.FEATURE);

        // 1. switch to HDMI 1, a stable signal 1.2 s later: off at 0, on at 1.7 s, the 3 s screen-on is cancelled
        SwitchBlank b = new SwitchBlank(true);
        Clock c = new Clock();
        b.onSwitch(1, c);
        c.run(1200);
        b.onTvEvent(0, "status:3", c);
        c.run(10_000);
        eq("switch, signal at 1.2 s", "0 off, 1700 on", c.take());

        // 2. no signal at all: the screen comes back after 3 s (stock \"3s no signal, screen on\")
        b = new SwitchBlank(true);
        c = new Clock();
        b.onSwitch(2, c);
        c.run(10_000);
        eq("switch, no signal", "0 off, 3000 on", c.take());

        // 3. signal lost while watching: off at once, on 3 s later; an unstable status does nothing
        b = new SwitchBlank(true);
        c = new Clock();
        b.onSwitch(1, c);
        b.onTvEvent(0, "status:3", c);
        c.run(5_000);
        c.take();
        b.onTvEvent(0, "status:2", c);
        b.onTvEvent(0, "status:1", c);
        c.run(20_000);
        eq("signal out while watching", "5000 off, 8000 on", c.take());

        // 4. signal back 1 s after the loss: the 3 s screen-on is cancelled, on 500 ms after the signal
        b = new SwitchBlank(true);
        c = new Clock();
        b.onSwitch(1, c);
        b.onTvEvent(0, "status:3", c);
        c.run(5_000);
        c.take();
        b.onTvEvent(0, "status:1", c);
        c.run(6_000);
        b.onTvEvent(0, "status:3", c);
        c.run(20_000);
        eq("signal back after 1 s", "5000 off, 6500 on", c.take());

        // 5. leaving the input: on at once (exitSignal), the pending 3 s screen-on of the switch is dropped
        b = new SwitchBlank(true);
        c = new Clock();
        b.onSwitch(1, c);
        c.run(1_000);
        b.onSwitch(0, c);
        c.run(20_000);
        eq("leave before the signal", "0 off, 1000 on", c.take());

        // 6. HDMI 1 to HDMI 2: a new blank, the first switch's timer is stale
        b = new SwitchBlank(true);
        c = new Clock();
        b.onSwitch(1, c);
        c.run(2_000);
        b.onSwitch(2, c);
        c.run(20_000);
        eq("HDMI 1 then HDMI 2", "0 off, 2000 off, 5000 on", c.take());

        // 7. home to home and signal events off HDMI: nothing (no player runs)
        b = new SwitchBlank(true);
        c = new Clock();
        b.onSwitch(0, c);
        b.onTvEvent(0, "status:1", c);
        b.onTvEvent(0, "status:3", c);
        c.run(20_000);
        eq("off HDMI nothing", "", c.take());

        // 8. other event types never touch the screen
        b = new SwitchBlank(true);
        c = new Clock();
        b.onSwitch(1, c);
        c.take();
        b.onTvEvent(11, "eARCstate:1", c);
        b.onTvEvent(5, "picturemode:3", c);
        c.run(1_000);
        eq("eARC / picture events while blank", "", c.take());

        // 9. the model without the feature: never a call
        b = new SwitchBlank(false);
        c = new Clock();
        b.onSwitch(1, c);
        b.onTvEvent(0, "status:1", c);
        b.onTvEvent(0, "status:3", c);
        b.onSwitch(0, c);
        c.run(20_000);
        eq("feature off", "", c.take());

        // feature.xml as the stock files write it (G0100 line 193, G0155 has no key)
        String x50 = "<root>\n    <feature key=\"support_spdif\" value=\"false\"/>\n"
                + "    <feature key=\"support_screen_on_off_when_switchsource\" value=\"true\"/>\n</root>\n";
        String rs30 = "<root>\n    <feature key=\"support_hfr\" value=\"true\"/>\n</root>\n";
        String comment = "<root>\n    <!-- <feature key=\"support_screen_on_off_when_switchsource\" value=\"true\"/> -->\n</root>\n";
        eq("X50 feature.xml", true, SwitchBlank.featureOn(x50, SwitchBlank.FEATURE, false));
        eq("RS30 feature.xml (no key)", false, SwitchBlank.featureOn(rs30, SwitchBlank.FEATURE, false));
        eq("a commented-out key", false, SwitchBlank.featureOn(comment, SwitchBlank.FEATURE, false));
        eq("no file", false, SwitchBlank.featureOn(null, SwitchBlank.FEATURE, false));
        eq("value False", false, SwitchBlank.featureOn(x50.replace("\"true\"", "\"False\""), SwitchBlank.FEATURE, true));
        eq("value TRUE (stock isTrue is exact)", false, SwitchBlank.featureOn(x50.replace("\"true\"", "\"TRUE\""), SwitchBlank.FEATURE, false));
        eq("value 1 (stock isTrue is exact)", false, SwitchBlank.featureOn(x50.replace("\"true\"", "\"1\""), SwitchBlank.FEATURE, false));

        System.out.println("SwitchBlankTest: " + (checks - fails) + " passed, " + fails + " failed");
        if (fails > 0) System.exit(1);
    }
}
