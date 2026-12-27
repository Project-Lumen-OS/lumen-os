// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import java.io.File
import org.gradle.api.Project
import org.gradle.api.file.Directory
import org.gradle.api.file.SourceDirectorySet
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.SourceSet
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.api.tasks.testing.Test

/**
 * The `lumen` block of a module's test/build.gradle.kts: what the tests are compiled with, and the files that they read.
 *
 * Source set `main` has the whole module, or the whole app, with everything that its module.conf or its recipe names. A module that is only a part of a bigger app says which one with [app]. What the tests take
 * beside that is said with [with] and [file].
 */
open class LumenExtension(private val project: Project) {
    private val book = Recipebook.of(project)
    private val sets = project.extensions.getByType(SourceSetContainer::class.java)
    private val main: SourceSet = sets.getByName(SourceSet.MAIN_SOURCE_SET_NAME)
    private val names = project.tasks.named(ResourceNames.TASK, ResourceNames::class.java)
    private val single = mutableMapOf<String, SourceDirectorySet>()
    private val taken = linkedSetOf<String>()

    /** What the module is made of and what its tests open, by names of the checkout. A change of anything else is no question to it, see [Affected]. */
    internal val reads = sortedSetOf<String>()

    /** Whether a test asks something of what the packages of all models are made of. */
    internal var asksModels = false
        private set

    /** The checkout. */
    val root: File get() = project.rootDir

    /** The module folder: the parent of the test/ project folder (apps/core/lumen-signal). */
    val moduleDir: File get() = project.projectDir.parentFile

    /** The folder of another module by its name, for the shared files that a test reads. */
    fun core(name: String): File = root.resolve(book.folder(name))

    /** The app [name] as [model] gets it in the place of the module alone, by its recipe. The only word that may stand before [with]. */
    fun app(name: String, model: String? = null) {
        check(taken.isEmpty()) { "${project.path}: lumen.app stands before everything else" }
        val all = book.app(name, model)
        // A source that a generator writes is only in the finished tree of the app, so the app comes from there.
        if (all.made) {
            val (src, res) = assembled(name, requireNotNull(model) { "$name is made for a model" }).let { tree ->
                // Gradle looks into the folders of the sources before the task has run, so they are named without asking it.
                listOf("src", "res").map { project.files(project.layout.buildDirectory.dir("tree/$name-$model/$it")).builtBy(tree) }
            }
            taken += all.folders
            all.folders.forEach(::read)
            main.java.srcDir(src)
            names.configure { folders.from(res); sources.from(src) }
            all.libraries.forEach(::library)
        } else take(all)
        all.said.forEach(reads::add)
    }

    /** More modules with what they depend on, or a folder of the checkout such as an optional part. */
    fun with(vararg modules: String) {
        own()
        for (module in modules) book.folder(module).let { folder -> take(book.beside(folder) ?: Ingredients(listOf(folder), emptyList(), emptyList(), emptyList())) }
    }

    /** Single sources of another folder for the source set [set], as the word `file` of a recipe takes them. */
    fun file(vararg paths: String, set: String = SourceSet.MAIN_SOURCE_SET_NAME) {
        if (set == SourceSet.MAIN_SOURCE_SET_NAME) own()
        for (path in paths) {
            val place = path.substringBefore("/org/lumen/")
            require(place != path && root.resolve(path).isFile) { "${project.path}: no source $path" }
            single.getOrPut(set) { project.objects.sourceDirectorySet("${set}Single", "single sources").also { sets.getByName(set).java.source(it) } }.run {
                srcDir(root.resolve(place))
                include(path.removePrefix("$place/"))
            }
            if (set == SourceSet.MAIN_SOURCE_SET_NAME) names.configure { sources.from(root.resolve(path)) }
            reads += path
        }
    }

    /** What lies beside the tests, if nothing was said before. */
    internal fun own() {
        if (taken.isEmpty()) book.beside(moduleDir.relativeTo(root).invariantSeparatorsPath)?.let(::take)
    }

    private fun take(all: Ingredients) {
        for (folder in all.folders) if (taken.add(folder)) {
            val (src, res) = listOf("src", "res").map { root.resolve(folder).resolve(it) }
            if (src.isDirectory) main.java.srcDir(src)
            names.configure { if (src.isDirectory) sources.from(src); if (res.isDirectory) folders.from(res) }
            read(folder)
        }
        all.libraries.forEach(::library)
        all.said.forEach(reads::add)
        // a file of a folder that is there as a whole is there already
        all.files.filter { path -> taken.none { path.startsWith("$it/") } }.takeIf { it.isNotEmpty() }?.let { file(*it.toTypedArray()) }
    }

    /** A library of others, by its name in gradle/libs.versions.toml, as the packages get it. */
    private fun library(name: String) { project.dependencies.add("implementation", HostTestPlugin.coords(HostTestPlugin.catalog(project), name)) }

    private fun read(folder: String) { reads += "$folder/src"; reads += "$folder/res" }

    /** The finished sources of [app] for [model], as the program that assembles the packages puts them together. */
    fun assembled(app: String, model: String): Provider<Directory> {
        val name = "tree$app-$model"
        val task = if (name in project.tasks.names) project.tasks.named(name, AppSources::class.java) else project.tasks.register(name, AppSources::class.java) {
            description = "the sources of $app of $model, with those that a generator writes"
            this.model.set(model)
            this.app.set(app)
            tree.set(project.layout.buildDirectory.dir("tree/$app-$model"))
        }
        return task.flatMap { it.tree }
    }

    /**
     * `-Dkey=<file>` for a test JVM, the file an input of the test task by its content and relative path (the test
     * result stays cacheable across checkouts and scratch trees).
     */
    fun fileProperty(test: Test, key: String, file: Any) {
        val arg = project.objects.newInstance(FileArg::class.java)
        arg.key.set(key)
        arg.files.from(file)
        test.jvmArgumentProviders.add(arg)
        if (file is File) file.normalize().takeIf { it.startsWith(root) }?.let { reads += it.relativeTo(root).invariantSeparatorsPath }
    }

    /** The same for several JVM keys at once. */
    fun fileProperties(test: Test, files: Map<String, Any>) = files.forEach { (k, f) -> fileProperty(test, k, f) }

    /**
     * `-Dlumen.root=<the checkout>` for tests that read files of the tree;
     * `reads`: the files and folders it reads, relative to the tree, so a change of them reruns the test and an
     * unchanged tree may come from the build cache. Name every path the test opens.
     */
    fun readsTree(test: Test, vararg reads: String) {
        val arg = project.objects.newInstance(TreeArg::class.java)
        arg.key.set("lumen.root")
        arg.tree.set(root.absolutePath)
        for (r in reads) arg.reads.from(File(root, r))
        test.jvmArgumentProviders.add(arg)
        this.reads += reads
    }

    /** What the packages of the models are made of, see [AppReports.models]. A test gets the folder with [fileProperty]. */
    fun models(): Provider<Directory> = reports().flatMap { it.models }

    /** The finished manifests of the apps, see [AppReports.manifests]. A test gets the folder with [fileProperty]. */
    fun manifests(): Provider<Directory> = reports().flatMap { it.manifests }

    private fun reports() = project.rootProject.tasks.named(AppReports.TASK, AppReports::class.java).also { asksModels = true }

    /** Android 14 for the plain tests too, behind everything else: for a module whose rules read org.json, which is a part of Android. */
    fun androidAtRuntime() {
        project.dependencies.add("testRuntimeOnly", project.files(project.configurations.named(HostTestPlugin.ANDROID)))
    }

    /** The folders of the sources of [app] for [model], for [stubs] over an app that is not the one of the module. */
    fun sourcesOf(app: String, model: String): List<File> = book.app(app, model).run {
        folders.forEach(::read)
        reads += said + files
        (folders.map { root.resolve("$it/src") } + files.map { root.resolve(it.substringBefore("/org/lumen/")) }).filter { it.isDirectory }.distinct()
    }

    /**
     * Tests with stand-ins of their own for classes of Android, for a module that has other tests too: [folder]/stubs are the stand-ins, [folder]/java the
     * JUnit 5 tests. Source set [name] has the stand-ins and the classes under test by their [files], but for those that a stand-in replaces. The task is [name]Test, a part of check.
     *
     * Here the classes are named, because most of an app could not be compiled over so small an Android. javac takes what they need out of [sources], or out of those of the module.
     */
    fun stubs(name: String, folder: String, vararg files: String, sources: List<File>? = null): TaskProvider<Test> {
        val stubs = project.fileTree("$folder/stubs")
        val own = sets.create(name) {
            java.setSrcDirs(emptyList<Any>())
            resources.setSrcDirs(emptyList<Any>())
        }
        // the libraries that the module names, for its classes here too
        project.configurations.named(own.implementationConfigurationName) { extendsFrom(project.configurations.getByName(main.implementationConfigurationName)) }
        project.tasks.named(own.compileJavaTaskName, JavaCompile::class.java).configure {
            val places = sources ?: main.java.srcDirs.toList().also { dependsOn(names) }
            val replaced = stubs.files.map { it.relativeTo(stubs.dir).invariantSeparatorsPath }
            source(stubs)
            for (place in places) source(project.fileTree(place) { include(*files); exclude(replaced) })
            options.sourcepath = project.files(stubs.dir, places, names)      // names: a list of the menu says its words by their R
            // Gradle does not know the classes that javac has taken by itself: after a change it would throw them away and have only the named ones compiled again.
            options.isIncremental = false
        }
        val tests = sets.create("${name}Test") {
            java.setSrcDirs(listOf("$folder/java"))
            resources.setSrcDirs(emptyList<Any>())
            compileClasspath = project.files(own.output, project.configurations.getByName("testCompileClasspath"))
            runtimeClasspath = project.files(output, own.output, project.configurations.getByName("testRuntimeClasspath"))
        }
        val task = project.tasks.register("${name}Test", Test::class.java) {
            group = "verification"
            description = "the tests of $folder over their own stand-ins for Android"
            testClassesDirs = tests.output.classesDirs
            classpath = tests.runtimeClasspath
        }
        project.tasks.named("check").configure { dependsOn(task) }
        return task
    }
}
