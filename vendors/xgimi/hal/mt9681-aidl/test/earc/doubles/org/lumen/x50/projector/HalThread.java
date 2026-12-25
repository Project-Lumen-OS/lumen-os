// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.testkit.HalTrace;

import java.util.List;

/**
 * Double of the adapter's "lumen-hal" thread: the vendor of the scenario. TV 79 getEARCStatus answers {@link #status};
 * every call is in the wire log (HalTrace).
 */
public final class HalThread {
    static final List<String> LOG = HalTrace.list();
    static int status;

    private HalThread() {}

    public static void earcStatus(java.util.function.IntConsumer s) {
        LOG.add("79");
        s.accept(status);
    }
}
