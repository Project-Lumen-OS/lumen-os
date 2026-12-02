// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle;

import java.io.File;
import java.util.Arrays;
import java.util.Collections;

import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.artifacts.VersionCatalog;
import org.gradle.api.artifacts.VersionCatalogsExtension;
import org.gradle.api.artifacts.dsl.DependencyHandler;
import org.gradle.api.plugins.JavaPlugin;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.SourceSetContainer;
import org.gradle.api.tasks.compile.JavaCompile;
import org.gradle.api.tasks.testing.Test;
import org.gradle.api.tasks.testing.logging.TestExceptionFormat;
import org.gradle.api.tasks.testing.logging.TestLogEvent;

/**
 * lumen.host-test: one module's host tests.
 * <ul>
 * <li>the project folder is the module's test/ folder; JUnit 5 tests live in test/java (package folders), the
 *     classes under test are picked from the module's src/ (and the shared modules it compiles with) by the module's
 *     build script, the same files and classpath its old run.sh compiled;</li>
 * <li>JUnit 5 (Jupiter) + Truth, no other assertion library;</li>
 * <li>outputs in build/gradle/&lt;module&gt; of the tree, or -Plumen.out=DIR (a scratch tree's run.sh), never in a
 *     source folder: the release gates hash apps/ and must never see a Gradle file;</li>
 * <li>a failed test prints one {@code FAIL Class.method: message} line, as the old harnesses did.</li>
 * </ul>
 */
public class HostTestPlugin implements Plugin<Project> {
    @Override
    public void apply(Project p) {
        p.getPluginManager().apply(JavaPlugin.class);
        p.getExtensions().create("lumen", LumenExtension.class, p);

        String out = p.getProviders().gradleProperty("lumen.out").getOrNull();
        File base = out != null ? new File(out) : new File(p.getRootDir(), "build/gradle");
        p.getLayout().getBuildDirectory().set(new File(base, p.getName()));

        SourceSetContainer ss = p.getExtensions().getByType(SourceSetContainer.class);
        SourceSet main = ss.getByName(SourceSet.MAIN_SOURCE_SET_NAME);
        main.getJava().setSrcDirs(Collections.emptyList());
        main.getResources().setSrcDirs(Collections.emptyList());
        SourceSet test = ss.getByName(SourceSet.TEST_SOURCE_SET_NAME);
        test.getJava().setSrcDirs(Collections.singletonList("java"));
        test.getResources().setSrcDirs(Collections.emptyList());

        VersionCatalog libs = catalog(p);
        DependencyHandler d = p.getDependencies();
        d.add("testImplementation", d.platform(coords(libs, "junit-bom")));
        d.add("testImplementation", "org.junit.jupiter:junit-jupiter");
        d.add("testImplementation", coords(libs, "truth"));
        d.add("testRuntimeOnly", "org.junit.platform:junit-platform-launcher");

        p.getTasks().withType(JavaCompile.class).configureEach(c -> {
            c.getOptions().setEncoding("UTF-8");
            c.getOptions().setWarnings(false);
            c.getOptions().getCompilerArgs().addAll(Arrays.asList("-proc:none", "-nowarn"));
        });
        p.getTasks().withType(Test.class).configureEach(HostTestPlugin::junit);
        p.getTasks().register("testClasspath", WriteClasspath.class, t -> {
            t.setDescription("writes the test runtime classpath (tools/gradle/assert_parity.py --run)");
            t.getClasspath().from(test.getRuntimeClasspath());
            t.getOutput().set(p.getLayout().getBuildDirectory().file("test-classpath.txt"));
        });
    }

    /** JUnit Platform, one FAIL line per failed test, a summary line per test task. */
    static void junit(Test t) {
        t.useJUnitPlatform();
        t.getTestLogging().setEvents(Collections.singleton(TestLogEvent.FAILED));
        t.getTestLogging().setExceptionFormat(TestExceptionFormat.SHORT);
        t.getTestLogging().setShowStackTraces(false);
        t.addTestListener(new FailLines(t.getPath()));
    }

    static VersionCatalog catalog(Project p) {
        return p.getExtensions().getByType(VersionCatalogsExtension.class).named("libs");
    }

    /** group:name:version of a catalog library. */
    static String coords(VersionCatalog libs, String alias) {
        org.gradle.api.artifacts.MinimalExternalModuleDependency m = libs.findLibrary(alias)
                .orElseThrow(() -> new IllegalStateException("gradle/libs.versions.toml has no library " + alias)).get();
        String v = m.getVersionConstraint().getRequiredVersion();
        return m.getModule().getGroup() + ":" + m.getModule().getName() + (v.isEmpty() ? "" : ":" + v);
    }

    /** The version of a catalog entry. */
    static String version(VersionCatalog libs, String alias) {
        return libs.findVersion(alias)
                .orElseThrow(() -> new IllegalStateException("gradle/libs.versions.toml has no version " + alias))
                .getRequiredVersion();
    }
}
