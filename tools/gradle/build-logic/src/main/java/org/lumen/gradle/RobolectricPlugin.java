// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle;

import java.io.File;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.artifacts.VersionCatalog;
import org.gradle.api.attributes.Attribute;
import org.gradle.api.artifacts.dsl.DependencyHandler;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.SourceSetContainer;
import org.gradle.api.tasks.TaskProvider;
import org.gradle.api.tasks.testing.Test;
import org.gradle.process.CommandLineArgumentProvider;

/**
 * lumen.robolectric: Android classes of a module tested on the host, no device or emulator.
 * <ul>
 * <li>source set {@code android}: the module's classes that need the Android SDK, picked by the module's build script
 *     ({@code sourceSets.android { java { srcDir(...); include(...) } } }), compiled with the plain {@code main}
 *     classes against Robolectric's android-all jar of Android 14 (SDK 34, not instrumented): one Maven Central
 *     artifact checked by gradle/verification-metadata.xml stands for the SDK's android.jar, so no host needs an
 *     Android SDK or a header jar of a framework build (GitHub-hosted runners of the public repository included);</li>
 * <li>source set {@code robolectricTest} in test/robolectric: JUnit 4 tests run by Robolectric's runner on the JUnit
 *     Platform (vintage engine), Truth for the checks, Android 14 from the same android-all jar, which Robolectric
 *     takes from Gradle's cache (robolectric.offline: it never downloads by itself);</li>
 * <li>task {@code robolectricTest}, part of check. PIT never runs these (PIT mutates the plain classes only).</li>
 * </ul>
 */
public class RobolectricPlugin implements Plugin<Project> {
    @Override
    public void apply(Project p) {
        p.getPluginManager().apply(HostTestPlugin.class);
        LumenExtension lumen = p.getExtensions().getByType(LumenExtension.class);
        VersionCatalog libs = HostTestPlugin.catalog(p);
        SourceSetContainer ss = p.getExtensions().getByType(SourceSetContainer.class);
        SourceSet main = ss.getByName(SourceSet.MAIN_SOURCE_SET_NAME);

        SourceSet android = ss.create("android", s -> {
            s.getJava().setSrcDirs(Collections.emptyList());
            s.getResources().setSrcDirs(Collections.emptyList());
        });
        SourceSet rt = ss.create("robolectricTest", s -> {
            s.getJava().setSrcDirs(Collections.singletonList("robolectric"));
            s.getResources().setSrcDirs(Collections.emptyList());
        });
        DependencyHandler d = p.getDependencies();
        Configuration androidAll = p.getConfigurations().create("robolectricAndroidAll", c -> {
            c.setCanBeConsumed(false);
            c.setTransitive(false);
        });
        d.add(androidAll.getName(), HostTestPlugin.coords(libs, "robolectric-android-34"));
        // the classes compile against the plain android-all jar of the same Android build (the instrumented one
        // implements Robolectric's own interfaces in every class, so a subclass of a framework class would not compile)
        Configuration androidCompile = p.getConfigurations().create("androidAllCompile", c -> {
            c.setCanBeConsumed(false);
            c.setTransitive(false);
        });
        d.add(androidCompile.getName(), HostTestPlugin.coords(libs, "android-all-34"));
        d.add(android.getCompileOnlyConfigurationName(), p.files(androidCompile));
        d.add(android.getImplementationConfigurationName(), main.getOutput());
        // the classes and the android-all jar go straight onto the classpaths: the configurations below only take
        // jars (AARs unpacked), a folder dependency there would be dropped
        rt.setCompileClasspath(p.files(android.getOutput(), main.getOutput(), androidCompile, rt.getCompileClasspath()));
        // JUnit's discovery loads the test classes outside Robolectric's sandbox: the plain jar at the end of the
        // classpath lets them load (the sandbox takes every android.* class from the instrumented jar)
        rt.setRuntimeClasspath(p.files(rt.getOutput(), android.getOutput(), main.getOutput(), rt.getRuntimeClasspath(),
                androidCompile));
        d.add(rt.getImplementationConfigurationName(), d.platform(HostTestPlugin.coords(libs, "junit-bom")));
        d.add(rt.getImplementationConfigurationName(), HostTestPlugin.coords(libs, "junit4"));
        d.add(rt.getImplementationConfigurationName(), HostTestPlugin.coords(libs, "robolectric"));
        d.add(rt.getImplementationConfigurationName(), HostTestPlugin.coords(libs, "truth"));
        d.add(rt.getRuntimeOnlyConfigurationName(), "org.junit.vintage:junit-vintage-engine");
        d.add(rt.getRuntimeOnlyConfigurationName(), "org.junit.platform:junit-platform-launcher");

        // androidx.test comes as .aar: its classes.jar on the classpaths
        Attribute<String> type = Attribute.of("artifactType", String.class);
        d.registerTransform(AarClasses.class, spec -> {
            spec.getFrom().attribute(type, "aar");
            spec.getTo().attribute(type, "jar");
        });
        for (String c : new String[] {rt.getCompileClasspathConfigurationName(), rt.getRuntimeClasspathConfigurationName()}) {
            p.getConfigurations().named(c).configure(x -> x.getAttributes().attribute(type, "jar"));
        }

        TaskProvider<Test> task = p.getTasks().register("robolectricTest", Test.class, t -> {
            t.setGroup("verification");
            t.setDescription("Robolectric tests of the module's Android classes (test/robolectric)");
            t.setTestClassesDirs(rt.getOutput().getClassesDirs());
            t.setClasspath(rt.getRuntimeClasspath());
            t.systemProperty("robolectric.offline", "true");
            t.systemProperty("robolectric.enabledSdks", "34");
            AndroidAllDir dir = p.getObjects().newInstance(AndroidAllDir.class);
            dir.getJars().from(androidAll);
            t.getJvmArgumentProviders().add(dir);
            t.shouldRunAfter(p.getTasks().named("test"));
        });
        p.getTasks().named("check").configure(c -> c.dependsOn(task));
    }

    /** robolectric.dependency.dir: the folder of the resolved android-all jar (input: the jar, by content). */
    public abstract static class AndroidAllDir implements CommandLineArgumentProvider {
        @Classpath
        public abstract ConfigurableFileCollection getJars();

        @Override
        public Iterable<String> asArguments() {
            File jar = getJars().getSingleFile();
            List<String> a = Arrays.asList("-Drobolectric.dependency.dir=" + jar.getParentFile().getAbsolutePath());
            return a;
        }
    }
}
