// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home;

import java.util.HashMap;
import java.util.Map;

/**
 * InstallGuard (Lumen Home): while the Lumen OS installer writes its final install (a trial, state "installing"), Home
 * takes no key and hands the screen back to the installer, at most once per BACK_GAP_MS; every other state leaves
 * Home alone. Plain JDK (only the pure methods run). sh test/install/run.sh
 */
public final class InstallGuardTest {
    static int fail, pass;

    static void check(boolean ok, String what) {
        if (ok) pass++;
        else { fail++; System.out.println("FAIL " + what); }
    }

    public static void main(String[] a) {
        check(InstallGuard.writing("1", "installing"), "a trial in the writing state");
        for (String st : new String[] {"", "checking", "ready", "blocked", "done", "dry_done", "failed", "failed_stock_safe",
                "Installing", "installing ", null})
            check(!InstallGuard.writing("1", st), "state '" + st + "': Home as usual");
        for (String run : new String[] {"", "0", "true", "11", null})
            check(!InstallGuard.writing(run, "installing"), "ro.gsid.image_running '" + run + "': Home as usual");
        Map<String, String> p = new HashMap<>();
        p.put("ro.gsid.image_running", "1");
        p.put("sys.lumen.dsu.state", "installing");
        check(InstallGuard.writing(k -> p.getOrDefault(k, "")), "reads ro.gsid.image_running and sys.lumen.dsu.state");
        p.put("sys.lumen.dsu.state", "done");
        check(!InstallGuard.writing(k -> p.getOrDefault(k, "")), "the end read from sys.lumen.dsu.state");
        p.put("sys.lumen.dsu.state", "installing");
        p.put("ro.gsid.image_running", "0");
        check(!InstallGuard.writing(k -> p.getOrDefault(k, "")), "the trial read from ro.gsid.image_running");
        check(!InstallGuard.writing(k -> null), "unreadable properties: Home as usual");

        long g = InstallGuard.BACK_GAP_MS;
        check(g >= 300 && g <= 3000, "hand-back gap " + g + " ms");
        check(InstallGuard.mayHandBack(0, -1), "the first hand-back goes at once (also at uptime 0)");
        check(InstallGuard.mayHandBack(123_456, -1), "the first hand-back goes at once");
        check(!InstallGuard.mayHandBack(10_000, 10_000), "never twice at once (a key's DOWN and UP, onResume)");
        check(!InstallGuard.mayHandBack(10_000 + g - 1, 10_000), "never twice within the gap");
        check(InstallGuard.mayHandBack(10_000 + g, 10_000), "again after the gap (Home came back again)");

        check("org.lumen.dsuinstall".equals(InstallGuard.INSTALLER), "the installer's package");
        check("org.lumen.dsuinstall.action.INSTALL".equals(InstallGuard.ACTION_INSTALL), "the installer's own entry");
        System.out.println("home install guard: " + pass + " passed, " + fail + " failed");
        System.exit(fail == 0 ? 0 : 1);
    }
}
