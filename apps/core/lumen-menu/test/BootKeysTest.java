// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * Host test of BootKeys, run by test/run.sh: a power press during the start does nothing (stock drops every key while
 * the boot animation runs; Lumen waits for the start to complete: sys.boot_completed AND the user unlocked), any press
 * after it acts. Then the replays: LR-P2ZK15 (test/boot_press_lr_p2zk15.txt) and the two starts of LR-91FGEB
 * (test/boot_press_lr_91fgeb.txt), where the press that opened the power menu came after sys.boot_completed was set and
 * before Android posted BOOT_COMPLETED: it is refused now, a press one second after BOOT_COMPLETED is not.
 * Arg: the test directory.
 */
public final class BootKeysTest {
    private static int pass, fail;

    private static void check(boolean ok, String what) {
        if (ok) pass++;
        else { fail++; System.out.println("FAIL " + what); }
    }

    /** Milliseconds of the day of a log line ("MM-DD HH:MM:SS.mmm ..."). */
    private static long ms(String line) {
        String[] t = line.substring(6, 18).split("[:.]");
        return ((Long.parseLong(t[0]) * 60 + Long.parseLong(t[1])) * 60 + Long.parseLong(t[2])) * 1000 + Long.parseLong(t[3]);
    }

    private static long at(List<String> log, String marker) {
        for (String l : log) if (!l.startsWith("#") && l.contains(marker)) return ms(l);
        throw new IllegalStateException("no " + marker);
    }

    /** The start's state at {@code t}: animation end, sys.boot_completed and the user unlock as they happened. */
    private static String refuseAt(long t, long animEnd, long bootProp, long unlocked) {
        return BootKeys.refuse(t >= bootProp ? "1" : "", t >= animEnd ? "stopped" : "running", t >= unlocked);
    }

    /** The starts of one fixture, split at lines "@". */
    private static List<List<String>> starts(String dir, String file) throws Exception {
        List<List<String>> all = new ArrayList<>();
        List<String> cur = new ArrayList<>();
        for (String l : Files.readAllLines(Paths.get(dir, file), StandardCharsets.UTF_8)) {
            if (l.equals("@")) { all.add(cur); cur = new ArrayList<>(); }
            else cur.add(l);
        }
        all.add(cur);
        return all;
    }

    public static void main(String[] a) throws Exception {
        check("boot animation running".equals(BootKeys.refuse("", "running", false)), "animation running, start not complete");
        check("boot animation running".equals(BootKeys.refuse("1", "running", true)), "animation running after the start (stock)");
        check("start not complete".equals(BootKeys.refuse("", "stopped", false)), "animation over, start not complete");
        check("start not complete".equals(BootKeys.refuse(null, null, false)), "properties unreadable: still the start");
        check("start not complete".equals(BootKeys.refuse("0", "", true)), "start complete 0");
        check("start not complete (user not unlocked)".equals(BootKeys.refuse("1", "stopped", false)),
                "sys.boot_completed set, user not unlocked yet: still the start");
        check(BootKeys.refuse("1", "stopped", true) == null, "started, unlocked, animation over: the press acts");
        check(BootKeys.refuse("1", "", true) == null, "started, unlocked, no animation service: the press acts");
        check("sys.boot_completed".equals(BootKeys.BOOT_COMPLETED) && "init.svc.bootanim".equals(BootKeys.BOOTANIM),
                "the two Android properties");

        List<String> log = starts(a[0], "boot_press_lr_p2zk15.txt").get(0);
        long animEnd = at(log, "sf_stop_bootanim"), menu = at(log, "Z9xPowerMenu"), posted = at(log, "Posting BOOT_COMPLETED");
        check(animEnd < menu && menu < posted, "LR-P2ZK15: the menu opened after the animation and before the start completed");
        // that log has no boot phase lines: the worst case is sys.boot_completed already set at the animation end
        check(refuseAt(menu, animEnd, animEnd, posted) != null, "LR-P2ZK15: the press that opened the power menu does nothing");
        check(refuseAt(menu - 400, animEnd, animEnd, posted) != null, "LR-P2ZK15: that press going down up to 0.4 s earlier too");
        check(refuseAt(posted + 1000, animEnd, animEnd, posted) == null, "LR-P2ZK15: a press 1 s after BOOT_COMPLETED acts");

        int n = 0;
        for (List<String> s : starts(a[0], "boot_press_lr_91fgeb.txt")) {
            n++;
            String w = "LR-91FGEB start " + n + ": ";
            long end = at(s, "sf_stop_bootanim"), prop = at(s, "OnBootPhase_1000"), m = at(s, "Z9xPowerMenu"),
                    post = at(s, "Posting BOOT_COMPLETED");
            check(end < prop && prop < m && m < post, w + "the menu opened after sys.boot_completed and before BOOT_COMPLETED");
            check(refuseAt(m, end, prop, m) == null,
                    w + "the two properties alone (the beta35 rule) let the press through");
            check(refuseAt(m, end, prop, post) != null, w + "the press that opened the power menu does nothing");
            check(refuseAt(m - 400, end, prop, post) != null, w + "that press going down up to 0.4 s earlier too");
            check(refuseAt(post + 1000, end, prop, post) == null, w + "a press 1 s after BOOT_COMPLETED acts");
        }
        check(n == 2, "LR-91FGEB: both starts replayed");

        System.out.println("BootKeysTest: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
