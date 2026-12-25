// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertWithMessage;

import java.io.File;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

/**
 * A folder of its own for each test. After the test every projector that it made is asked whether the person in front of it would have
 * understood the installer: each line of the last report and each failure has words of the app.
 */
final class FreshFolder implements BeforeEachCallback, AfterEachCallback {
    @Override public void beforeEach(ExtensionContext c) throws Exception { Installs.folder = Files.createTempDirectory("installer").toFile(); }

    @Override public void afterEach(ExtensionContext c) throws Exception {
        try {
            if (c.getExecutionException().isEmpty()) for (Scenario s : Installs.made) words(s);
        } finally {
            Installs.made.clear();
            Installs.forgetTheStep();
            Engine.wipeTree(Installs.folder);
        }
    }

    private static final Set<String> TEXTS = new HashSet<>();

    /** the names of the texts of the app */
    static Set<String> texts() throws Exception {
        if (TEXTS.isEmpty())
            for (File f : new File(System.getProperty("installer.res"), "values").listFiles())
                for (Matcher m = Pattern.compile("<string name=\"([a-z0-9_]+)\"").matcher(new String(Files.readAllBytes(f.toPath()), "UTF-8")); m.find(); ) TEXTS.add(m.group(1));
        return TEXTS;
    }

    private static void words(Scenario s) throws Exception {
        String fail = s.d.prop("sys.lumen.dsu.fail");
        // space in super that keeps other bytes than it was given has no number of its own yet, the app shows 00 for it
        if (!fail.isEmpty() && !fail.startsWith("lumen_dsu_")) assertWithMessage("the help number of the failure " + fail).that(CheckText.FAILS).contains(fail);
        File report = new File(s.d.workDir(), "report.txt");
        if (!report.isFile()) return;
        for (String l : Installs.report(s).split("\n")) {
            String[] f = CheckText.parse(l);
            if (f == null) continue;
            String key = CheckText.key(f[0], f[1], f[2]);
            assertWithMessage("the text of " + l).that(texts()).contains(key);
            assertWithMessage("a text of its own for " + l).that(key).isNoneOf(CheckText.OTHER, CheckText.OTHER_WARN, CheckText.FAIL_OTHER);
        }
    }
}
