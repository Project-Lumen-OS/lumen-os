// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.apps

import java.io.File
import org.gradle.api.GradleException

/** The assembled sources of one package, see assembleApps. Notes, tests and what is for the image lie there too and are not read. Anything else would be missing in the package without a word, so it is refused. */
internal class AppTree(private val key: String, val root: File) {
    val manifest: File = root.resolve(MANIFEST)
    val sources = root.resolve("src").sorted { it.endsWith(".java") }.map { it.second }
    val assets: List<Pair<String, File>> = root.resolve(ASSETS).sorted()

    /** A small library with the names and numbers of the resources of another app, which an overlay refers to. */
    val stub: File? = root.resolve("stub").takeIf { it.isDirectory }

    /** The packages whose class R the shared modules of an app use, beside its own. */
    val resourcePackages: List<String> = names(PACKAGES)

    /** The libraries of others whose classes the package gets, by their names in gradle/libs.versions.toml. */
    val libraries: List<String> = names(LIBRARIES)

    /** The version line of its recipe, null without one. */
    val stated: Pair<String, String>? = root.resolve(VERSION).let { file ->
        if (!file.isFile) return@let null
        val words = file.readText().trim().split(' ')
        if (words.size != 2 || words[0].toIntOrNull()?.let { it > 0 } != true) throw GradleException("$key: BUILD_VERSION is a number and a name")
        words[0] to words[1]
    }

    /** The version for a manifest that has none. */
    val version: Pair<String, String> = stated ?: ("1" to "1.0")

    init {
        if (!manifest.isFile) throw GradleException("$key: no sources in $root, where assembleApps puts them. With -Papp only the named ones are there")
        val foreign = root.list().orEmpty().filterNot { it in parts || it in beside || note.containsMatchIn(it) }.sorted() +
            root.resolve("src").sorted { !it.endsWith(".java") }.map { "src/${it.first}" }
        if (foreign.isNotEmpty()) throw GradleException("$key: ${foreign.take(5).joinToString(", ")} would not get into the package. It is made of ${parts.joinToString(", ")}, and in src are only Java sources")
    }

    private fun names(list: String) = root.resolve(list).let { file -> if (file.isFile) file.readLines().map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() } else emptyList() }

    /** What decides the resources and the classes R, with its digests. Two packages with the same answer can share both. */
    fun resources(): Map<String, String> = (listOf(MANIFEST to manifest, PACKAGES to root.resolve(PACKAGES)).filter { it.second.isFile } + root.resolve("res").sorted().map { "res/${it.first}" to it.second })
        .associate { (name, file) -> name to sha256(file) }

    /** The same for the classes, beside R. */
    fun code(): Map<String, String> = (listOf(LIBRARIES to root.resolve(LIBRARIES)).filter { it.second.isFile } + root.resolve("src").sorted { it.endsWith(".java") }.map { "src/${it.first}" to it.second })
        .associate { (name, file) -> name to sha256(file) }

    companion object {
        const val MANIFEST = "AndroidManifest.xml"
        const val PACKAGES = "R_EXTRA_PACKAGES"
        const val LIBRARIES = "LIBRARIES"
        const val VERSION = "BUILD_VERSION"
        const val ASSETS = "assets"

        private val parts = listOf(MANIFEST, PACKAGES, LIBRARIES, VERSION, "res", ASSETS, "src", "stub")
        private val beside = setOf("test", "tools", "image", "share")
        private val note = Regex("^(LICENSE|NOTICE)|[.](md|tsv|layers|conf)$")

        /** The files of [resources] and of [code], for the inputs of a task. */
        val resourceFiles = listOf(MANIFEST, PACKAGES, "res/**")
        val codeFiles = listOf("src/**/*.java", LIBRARIES)
        val packageFiles = listOf(VERSION, "assets/**", "stub/**")
    }
}

/** What aapt2 does for a package. The paths in its command lines are relative, so what it leaves is the same in every directory. */
internal class Resources(private val sdk: SdkFiles, private val programs: Programs, private val tree: AppTree) {
    fun compile(to: File, from: File = tree.root) { programs.run(sdk.aapt2, "compile", "--dir", "res", "-o", to, directory = from) }

    /** [java] gets the classes R and Manifest. [assets] are directories. */
    fun link(compiled: File, to: File, java: File? = null, assets: List<File> = emptyList(), library: File? = null) {
        val (code, name) = tree.version
        val words = mutableListOf<Any>("link", "-o", to, "-I", sdk.android, "--manifest", AppTree.MANIFEST, "--min-sdk-version", "34", "--target-sdk-version", "34",
            "--version-code", code, "--version-name", name)
        fun add(vararg more: Any) { words.addAll(more) }
        // Android maps a font out of the package, and that needs one that is not compressed.
        for (font in listOf(".ttf", ".otf", ".ttc")) add("-0", font)
        if (library != null) add("-I", library)
        for (directory in assets) add("-A", directory)
        if (java != null) add("--java", java)
        if (java != null && tree.resourcePackages.isNotEmpty()) add("--extra-packages", tree.resourcePackages.joinToString(":"))
        programs.run(sdk.aapt2, *(words + compiled).toTypedArray(), directory = tree.root)
    }

    /** The library of [AppTree.stub]. */
    fun library(stub: File, scratch: File): File = scratch.resolve("library.apk").also { library ->
        val values = scratch.resolve("library.zip").also { compile(it, stub) }
        programs.run(sdk.aapt2, "link", "--shared-lib", "-o", library, "-I", sdk.android, "--manifest", AppTree.MANIFEST, "--stable-ids", "ids.txt", values, directory = stub)
    }
}
