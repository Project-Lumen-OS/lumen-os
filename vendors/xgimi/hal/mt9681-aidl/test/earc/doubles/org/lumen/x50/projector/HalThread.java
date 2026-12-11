// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.testkit.HalTrace;

import java.util.List;

/**
 * Double of the adapter's "lumen-hal" thread: the vendor of the scenario. TV 79 getEARCStatus answers {@link #status};
 * every call is in the wire log (HalTrace). AudioPath's path jobs get no vendor here (the scenario sends no path).
 */
public final class HalThread {
    static final List<String> LOG = HalTrace.list();
    static int status;

    interface Job { void run(HdmiHal g) throws Exception; }

    private HalThread() {}

    public static void earcStatus(java.util.function.IntConsumer s) {
        LOG.add("79");
        s.accept(status);
    }

    static void post(String what, Job j) {
        throw new AssertionError("no path job in the eARC scenario: " + what);
    }
}
