// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.artifacts.VersionCatalog;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.testing.Test;
import org.gradle.process.CommandLineArgumentProvider;

import info.solidsoft.gradle.pitest.PitestPluginExtension;
import info.solidsoft.gradle.pitest.PitestTask;

/**
 * lumen.pitest: mutation testing of a module's main classes by its JUnit 5 tests (PIT). The
 * module names its target classes ({@code pitest { targetClasses = setOf("org.lumen.signal.*") }}); everything else
 * is the same for every module: PIT's default mutators, XML + HTML reports in build/.../reports/pitest, line coverage,
 * no timestamped folders, and the test JVM's -D files (lumen.fileProperty, lumen.readsTree) given to PIT's test JVMs
 * too. Run: ./gradlew :module:pitest (not part of check: a mutation run takes minutes).
 */
public class PitestPlugin implements Plugin<Project> {
    @Override
    public void apply(Project p) {
        p.getPluginManager().apply(HostTestPlugin.class);
        p.getPluginManager().apply("info.solidsoft.pitest");
        VersionCatalog libs = HostTestPlugin.catalog(p);
        PitestPluginExtension pit = p.getExtensions().getByType(PitestPluginExtension.class);
        pit.getPitestVersion().set(HostTestPlugin.version(libs, "pitest"));
        pit.getJunit5PluginVersion().set(HostTestPlugin.version(libs, "pitest-junit5"));
        pit.getOutputFormats().set(new HashSet<>(Arrays.asList("XML", "HTML")));
        pit.getTimestampedReports().set(false);
        pit.getExportLineCoverage().set(true);
        pit.getThreads().set(Math.max(1, Runtime.getRuntime().availableProcessors() / 2));
        pit.getVerbose().set(false);
        // the -D files of the test task (lumen.fileProperty, lumen.readsTree) for PIT's test JVMs too, through the
        // extension (the plugin sets the task's own child JVM arguments from it), and what makes them as inputs
        pit.getJvmArgs().addAll(p.provider(() -> {
            List<String> args = new ArrayList<>();
            for (CommandLineArgumentProvider c : test(p).getJvmArgumentProviders()) {
                if (c instanceof FileArg || c instanceof TreeArg) for (String a : c.asArguments()) args.add(a);
            }
            return args;
        }));
        p.getTasks().withType(PitestTask.class).configureEach(pt -> {
            for (CommandLineArgumentProvider c : test(p).getJvmArgumentProviders()) {
                if (c instanceof FileArg) {
                    pt.getInputs().files(((FileArg) c).getFiles()).withPathSensitivity(PathSensitivity.RELATIVE);
                } else if (c instanceof TreeArg) {
                    pt.getInputs().files(((TreeArg) c).getReads()).withPathSensitivity(PathSensitivity.RELATIVE);
                }
            }
        });
    }

    private static Test test(Project p) {
        return p.getTasks().named("test", Test.class).get();
    }
}
