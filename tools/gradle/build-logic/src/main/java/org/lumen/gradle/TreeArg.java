// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle;

import java.util.Collections;

import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.process.CommandLineArgumentProvider;

/**
 * {@code -Dkey=<the gsi tree>} for a test that reads files of the tree (an old harness's args[0] = "$G"): the tree's
 * path is not an input (the result stays cacheable across checkouts), the files the module names are, by content.
 */
public abstract class TreeArg implements CommandLineArgumentProvider {
    @Input
    public abstract Property<String> getKey();

    @Internal
    public abstract Property<String> getTree();

    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract ConfigurableFileCollection getReads();

    @Override
    public Iterable<String> asArguments() {
        return Collections.singletonList("-D" + getKey().get() + "=" + getTree().get());
    }
}
