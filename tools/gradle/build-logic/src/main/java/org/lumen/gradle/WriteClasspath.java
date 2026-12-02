// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.gradle.api.DefaultTask;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.TaskAction;

/**
 * testClasspath: the test runtime classpath of a module, one path per line (main and test classes compiled), for the
 * tools that run tests outside Gradle (tools/gradle/assert_parity.py --run).
 */
public abstract class WriteClasspath extends DefaultTask {
    @Classpath
    public abstract ConfigurableFileCollection getClasspath();

    @OutputFile
    public abstract RegularFileProperty getOutput();

    @TaskAction
    public void write() throws IOException {
        StringBuilder b = new StringBuilder();
        for (File f : getClasspath().getFiles()) b.append(f.getAbsolutePath()).append('\n');
        Files.write(getOutput().get().getAsFile().toPath(), b.toString().getBytes(StandardCharsets.UTF_8));
    }
}
