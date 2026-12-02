// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.parity;

import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;

import org.junit.platform.engine.discovery.ClassSelector;
import org.junit.platform.launcher.Launcher;
import org.junit.platform.launcher.LauncherDiscoveryRequest;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;
import org.junit.platform.launcher.listeners.TestExecutionSummary;

/** Runs the JUnit test classes named in the arguments (assert_parity.py --run); exit 1 when one failed. */
public final class ParityLauncher {
    private ParityLauncher() {}

    public static void main(String[] args) {
        List<ClassSelector> sel = new ArrayList<>();
        for (String c : args) sel.add(selectClass(c));
        LauncherDiscoveryRequest req = LauncherDiscoveryRequestBuilder.request().selectors(sel).build();
        Launcher launcher = LauncherFactory.create();
        SummaryGeneratingListener s = new SummaryGeneratingListener();
        launcher.execute(req, s);
        TestExecutionSummary r = s.getSummary();
        r.printFailuresTo(new PrintWriter(System.out), 5);
        System.out.println("junit: " + r.getTestsSucceededCount() + " passed, " + r.getTestsFailedCount() + " failed");
        System.exit(r.getTotalFailureCount() == 0 ? 0 : 1);
    }
}
