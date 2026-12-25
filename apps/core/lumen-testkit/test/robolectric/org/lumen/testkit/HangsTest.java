// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.testkit;

import static com.google.common.truth.Truth.assertThat;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ServiceLoader;
import java.util.concurrent.CountDownLatch;

import org.junit.Test;
import org.junit.platform.launcher.TestExecutionListener;

/** A test that hangs ends its JVM and says where. */
public final class HangsTest {
    /** Its JVM: nothing begins or ends in it after the start. */
    public static final class Hanging {
        public static void main(String[] args) throws Exception {
            new Hangs().testPlanExecutionStarted(null);
            new CountDownLatch(1).await();
        }
    }

    @Test public void aJvmThatHangsEndsAndSaysWhere() throws Exception {
        Process p = new ProcessBuilder(new File(System.getProperty("java.home"), "bin/java").getPath(), "-D" + Hangs.LIMIT_S + "=1", "-cp",
                System.getProperty("java.class.path"), Hanging.class.getName()).redirectErrorStream(true).start();
        String said = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertThat(p.waitFor()).isEqualTo(86);
        assertThat(said).contains("FAIL a test hangs, nothing has moved for 1 s: the first test");
        assertThat(said).contains("at " + Hanging.class.getName() + ".main(");
    }

    @Test public void everyRunHasIt() {
        assertThat(ServiceLoader.load(TestExecutionListener.class).stream().map(ServiceLoader.Provider::type).toList()).contains(Hangs.class);
    }
}
