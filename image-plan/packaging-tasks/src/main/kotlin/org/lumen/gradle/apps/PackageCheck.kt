// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.apps

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/** What the manifest of a finished package says. */
data class PackageFacts(val owner: String, val code: Int, val version: String)

/** The questions to every finished package. Nobody has to say beforehand what is in it: its sources say that. */
internal object PackageCheck {
    const val TMDB = "tmdb_key"
    private const val DEX = "classes.dex"
    private val identity = Regex("package: name='([^']+)' versionCode='([0-9]+)' versionName='([^']*)'.*")

    /**
     * What is wrong with the entries of [apk]: a file that nobody has asked for, one that is missing, an asset with other bytes. [assets] are those of the
     * sources, [own] those that the build adds, [code] says whether there are classes, and [libraries] are those of NativeLibraries by their entries.
     * A signature is no entry and is refused by ApkArchive.
     */
    fun entries(apk: File, assets: List<Pair<String, File>>, own: Set<String>, code: Boolean, libraries: Map<String, File> = emptyMap()): List<String> {
        val places = ApkArchive(apk.readBytes()).places
        return ZipFile(apk).use { zip ->
            val there = zip.entries().toList().associateBy { it.name }
            val wanted = setOf(AppTree.MANIFEST, "resources.arsc") + (if (code) setOf(DEX) else emptySet()) + own.map { "${AppTree.ASSETS}/$it" }
            val given = assets.associate { (name, file) -> "${AppTree.ASSETS}/$name" to file } + libraries
            val other = given.filter { (name, file) -> there[name]?.let { entry -> !zip.getInputStream(entry).use { it.readAllBytes() }.contentEquals(file.readBytes()) } == true }.keys
            listOf("lacks" to wanted + given.keys - there.keys, "has the foreign" to there.keys.filterNot { it in wanted || it in given || it.startsWith("res/") }, "has other bytes in" to other,
                "has compressed" to there.values.filter { (it.name == DEX || it.name in libraries || font.containsMatchIn(it.name)) && it.method != ZipEntry.STORED }.map { it.name },
                "has not at an address of 16 KB" to libraries.keys.filter { places[it]?.rem(NativeLibrary.PAGE) != 0 && it in there })
                .filter { it.second.isNotEmpty() }.map { (what, names) -> "it $what ${names.sorted().joinToString(", ")}" }
        }
    }

    /** [badging] and [manifest] are what aapt2 says about the package. An overlay replaces resources of another app. With code of its own Android would not take it. */
    fun manifest(badging: String, manifest: String, code: Boolean, libraries: Boolean = false): Pair<PackageFacts?, List<String>> {
        val lines = badging.lines()
        val facts = identity.matchEntire(lines.first())?.destructured?.let { (owner, number, version) -> number.toIntOrNull()?.let { PackageFacts(owner, it, version) } }
        val faults = mutableListOf<String>()
        if (facts == null) faults += "no package name with a version: ${lines.first()}"
        for (word in listOf("minSdkVersion", "targetSdkVersion")) if (lines.none { it == "$word:'34'" || word == "minSdkVersion" && it == "sdkVersion:'34'" }) faults += "$word is not 34"
        fun says(attribute: String, value: String) = manifest.lines().any { ":$attribute(" in it && it.trimEnd().endsWith("=$value") }
        val overlay = manifest.lines().any { it.trim().startsWith("E: overlay ") }
        if (overlay) {
            if (code) faults += "an overlay with classes"
            if (!says("isStatic", "true")) faults += "an overlay that is not static, which Android would leave switched off"
        }
        if (libraries && !says("extractNativeLibs", "false")) faults += "libraries, and the manifest does not say extractNativeLibs=false, so Android would keep a second copy of each"
        if (!code && !says("hasCode", "false")) faults += "no Java sources, and the manifest does not say hasCode=false"
        return facts to faults
    }

    /** aapt2 leaves a version that stands in the manifest as it is, so the [stated] one of the recipe would count for nothing, and nobody would see it. */
    fun version(made: PackageFacts, stated: Pair<String, String>?): List<String> = if (stated == null || stated == "${made.code}" to made.version) emptyList()
        else listOf("its recipe says version ${stated.first} ${stated.second}, and its manifest ${made.code} ${made.version}. Only one of them may name it")

    /** Where two packages that share their classes are not the same, by the lists of AppTree.code. */
    fun shared(mine: Map<String, String>, theirs: Map<String, String>): List<String> = (mine.keys + theirs.keys).filter { mine[it] != theirs[it] }.sorted()

    private val font = Regex("[.](ttf|otf|ttc)$")
}
