// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.testkit;

import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;
import org.junit.platform.launcher.TestPlan;

/**
 * A Robolectric test that hangs ends its JVM with its name and the place where each thread waits. The task fails, the rest of the build goes on.
 * A limit inside of the test would not do: Robolectric keeps on waiting for a looper when it is interrupted.
 *
 * <p>Every JVM with Robolectric tests has it (META-INF/services). For the other tests JUnit has a limit of its own (HostTests.kt).
 */
public final class Hangs implements TestExecutionListener {
    /** Real time in which no test and no class begins or ends. Only a hang takes so long. */
    static final String LIMIT_S = "lumen.hangsAfter";
    private static final int EXIT = 86;

    private volatile long last;
    private volatile String at = "the first test";
    private volatile Thread watch;

    @Override public void testPlanExecutionStarted(TestPlan plan) {
        long limit = Long.getLong(LIMIT_S, 300);
        last = System.nanoTime();
        watch = new Thread(() -> {
            while (watch == Thread.currentThread()) {
                try {
                    Thread.sleep(1_000);
                } catch (InterruptedException e) {
                    return;
                }
                if (System.nanoTime() - last > TimeUnit.SECONDS.toNanos(limit)) end(limit);
            }
        }, "looks for a test that hangs");
        watch.setDaemon(true);
        watch.start();
    }

    @Override public void testPlanExecutionFinished(TestPlan plan) { watch = null; }

    @Override public void executionStarted(TestIdentifier test) { went("", test); }

    @Override public void executionFinished(TestIdentifier test, TestExecutionResult result) { went("after ", test); }

    private void went(String when, TestIdentifier test) {
        at = when + test.getLegacyReportingName() + " " + test.getUniqueId();
        last = System.nanoTime();
    }

    private void end(long limit) {
        // past the stream that Gradle puts in the report of a test: this one gets none
        PrintStream out = new PrintStream(new FileOutputStream(FileDescriptor.err), true);
        out.println("FAIL a test hangs, nothing has moved for " + limit + " s: " + at);
        for (Map.Entry<Thread, StackTraceElement[]> t : Thread.getAllStackTraces().entrySet()) {
            if (!tells(t.getValue())) continue;
            out.println("  \"" + t.getKey().getName() + "\" " + t.getKey().getState());
            for (StackTraceElement e : t.getValue()) {
                if (e.getClassName().startsWith("java.lang.invoke.")) continue;
                out.println("    at " + e.getClassName() + "." + e.getMethodName() + "(" + e.getFileName() + ":" + e.getLineNumber() + ")");
            }
        }
        Runtime.getRuntime().halt(EXIT);
    }

    /** Neither a thread of Java or Gradle nor one of the app that has nothing to do. */
    private static boolean tells(StackTraceElement[] stack) {
        for (StackTraceElement e : stack) {
            String c = e.getClassName();
            if (c.equals(HeldThreads.class.getName()) && e.getMethodName().equals("gate") || c.equals(Hangs.class.getName())) return false;
            if (c.startsWith("org.lumen.") || c.startsWith("org.robolectric.shadows.")) return true;
        }
        return false;
    }
}
