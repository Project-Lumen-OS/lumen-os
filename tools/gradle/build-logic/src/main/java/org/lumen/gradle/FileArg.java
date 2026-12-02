// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle;

import java.util.Collections;

import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.process.CommandLineArgumentProvider;

/** {@code -Dkey=<absolute path>}: the file's content and relative path are the test's input, never its absolute path. */
public abstract class FileArg implements CommandLineArgumentProvider {
    @Input
    public abstract Property<String> getKey();

    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract ConfigurableFileCollection getFiles();

    @Override
    public Iterable<String> asArguments() {
        return Collections.singletonList("-D" + getKey().get() + "=" + getFiles().getSingleFile().getAbsolutePath());
    }
}
