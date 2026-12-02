// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle;

import java.io.File;
import java.util.Arrays;

import org.gradle.api.Project;
import org.gradle.api.tasks.Exec;
import org.gradle.api.tasks.TaskProvider;
import org.gradle.api.tasks.testing.Test;

/**
 * The {@code lumen} block of a module's test/build.gradle.kts: where the module and the tree are, the file checks
 * (python, shell) that stay scripts, the files a test JVM reads.
 */
public class LumenExtension {
    private final Project project;

    public LumenExtension(Project project) {
        this.project = project;
    }

    /** The gsi tree (the root of the test build). */
    public File getGsi() { return project.getRootDir(); }

    /** The module folder: the parent of the test/ project folder (apps/core/lumen-signal). */
    public File getModuleDir() { return project.getProjectDir().getParentFile(); }

    /** Another module of apps/core by name (lumen-ui), for the shared files a module's tests compile with. */
    public File core(String name) { return new File(getGsi(), "apps/core/" + name); }

    /**
     * A check that stays a script (a python file check, a shell test): runs from the gsi tree with every line of its
     * output shown, part of {@code check}; red when it exits non-zero.
     */
    public TaskProvider<Exec> script(String name, Object... commandLine) {
        TaskProvider<Exec> t = project.getTasks().register(name, Exec.class, e -> {
            e.setGroup("verification");
            e.setDescription("script check: " + Arrays.toString(commandLine));
            e.setWorkingDir(getGsi());
            e.commandLine(commandLine);
        });
        project.getTasks().named("check").configure(c -> c.dependsOn(t));
        return t;
    }

    /**
     * {@code -Dkey=<file>} for a test JVM, the file an input of the test task by its content and relative path (the
     * test result stays cacheable across checkouts and scratch trees).
     */
    public void fileProperty(Test test, String key, Object file) {
        FileArg arg = project.getObjects().newInstance(FileArg.class);
        arg.getKey().set(key);
        arg.getFiles().from(file);
        test.getJvmArgumentProviders().add(arg);
    }

    /** The same for several JVM keys at once. */
    public void fileProperties(Test test, java.util.Map<String, Object> files) {
        files.forEach((k, f) -> fileProperty(test, k, f));
    }

    /**
     * {@code -Dlumen.gsi=<tree>} for tests that read files of the tree (where an old harness took "$G" as args[0]);
     * {@code reads}: the files and folders it reads, relative to the tree, so a change of them reruns the test and an
     * unchanged tree may come from the build cache. Name every path the test opens.
     */
    public void readsTree(Test test, String... reads) {
        TreeArg arg = project.getObjects().newInstance(TreeArg.class);
        arg.getKey().set("lumen.gsi");
        arg.getTree().set(getGsi().getAbsolutePath());
        for (String r : reads) arg.getReads().from(new File(getGsi(), r));
        test.getJvmArgumentProviders().add(arg);
    }
}
