// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.sys;

import java.util.HashMap;
import java.util.Map;

/**
 * InstallGuard: KeyReceiver ignores every global key exactly while the Lumen OS installer writes its final install (a
 * trial, state "installing"), and gives them back in every other state (the end, an error, a check, nothing). Plain
 * JDK (only the pure overloads run). sh test/install/run.sh
 */
public final class InstallGuardTest {
    static int fail, pass;

    static void check(boolean ok, String what) {
        if (ok) pass++;
        else { fail++; System.out.println("FAIL " + what); }
    }

    public static void main(String[] a) {
        check(InstallGuard.writing("1", "installing"), "a trial in the writing state: keys ignored");
        for (String st : new String[] {"", "checking", "ready", "blocked", "done", "dry_done", "failed", "failed_stock_safe",
                "Installing", "installing ", null})
            check(!InstallGuard.writing("1", st), "state '" + st + "': keys back");
        for (String run : new String[] {"", "0", "true", "11", null})
            check(!InstallGuard.writing(run, "installing"), "ro.gsid.image_running '" + run + "': keys back (installed system, stock)");

        Map<String, String> p = new HashMap<>();
        p.put("ro.gsid.image_running", "1");
        p.put("sys.lumen.dsu.state", "installing");
        check(InstallGuard.writing(k -> p.getOrDefault(k, "")), "reads ro.gsid.image_running and sys.lumen.dsu.state");
        p.put("sys.lumen.dsu.state", "done");
        check(!InstallGuard.writing(k -> p.getOrDefault(k, "")), "the end read from sys.lumen.dsu.state");
        p.put("sys.lumen.dsu.state", "installing");
        p.put("ro.gsid.image_running", "0");
        check(!InstallGuard.writing(k -> p.getOrDefault(k, "")), "the trial read from ro.gsid.image_running");
        p.clear();
        check(!InstallGuard.writing(k -> p.getOrDefault(k, "")), "no properties: keys back");
        check(!InstallGuard.writing(k -> null), "unreadable properties: keys back");

        System.out.println("install guard: " + pass + " passed, " + fail + " failed");
        System.exit(fail == 0 ? 0 : 1);
    }
}
