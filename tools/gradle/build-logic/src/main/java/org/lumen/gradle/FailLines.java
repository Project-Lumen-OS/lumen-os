// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle;

import java.io.Serializable;

import org.gradle.api.tasks.testing.TestDescriptor;
import org.gradle.api.tasks.testing.TestListener;
import org.gradle.api.tasks.testing.TestResult;

/**
 * The old harnesses' report lines for the kits that read them (tools/arch/suites.sh takes a suite's last line, the
 * mutators the FAIL lines): {@code FAIL Class.method: message} per failed test, then one line per test task,
 * {@code ok   :module:test 52 tests} or {@code FAIL :module:test 1 of 52 tests failed}.
 */
final class FailLines implements TestListener, Serializable {
    private static final long serialVersionUID = 1L;
    private final String task;

    FailLines(String task) {
        this.task = task;
    }

    @Override public void beforeSuite(TestDescriptor suite) {}

    @Override public void afterSuite(TestDescriptor suite, TestResult r) {
        if (suite.getParent() != null) return;
        long n = r.getTestCount(), bad = r.getFailedTestCount();
        System.out.println(bad == 0 ? "ok   " + task + " " + n + " tests" : "FAIL " + task + " " + bad + " of " + n + " tests failed");
    }

    @Override public void beforeTest(TestDescriptor test) {}

    @Override public void afterTest(TestDescriptor test, TestResult r) {
        if (r.getResultType() != TestResult.ResultType.FAILURE) return;
        Throwable e = r.getException();
        String why = e == null ? "" : String.valueOf(e.getMessage()).split("\n", 2)[0];
        String cls = test.getClassName() == null ? "" : test.getClassName().replaceFirst("^.*\\.", "") + ".";
        System.out.println("FAIL " + cls + test.getName() + ": " + why);
    }
}
