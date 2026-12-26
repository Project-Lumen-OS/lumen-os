// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.suite

import java.io.File
import org.gradle.api.Project

/**
 * The libraries of the running Gradle that the programs of image-plan are compiled and run with, by their names without a version. The wrapper has the digest of the whole distribution, so each name has one file there,
 * and with another Gradle only [PINS] have to be read anew. packaging-tasks/build.gradle.kts, which makes this class, names the compiler once more.
 */
class Distribution(home: File) {
    val lib: File = home.resolve("lib")

    /** The library [name], whatever its version is. */
    fun jar(name: String): File = listOf(lib, lib.resolve("plugins")).flatMap { place -> place.list().orEmpty().filter { it.matches(Regex("${Regex.escape(name)}-[0-9][^/]*\\.jar")) }.map(place::resolve) }
        .singleOrNull() ?: error("BLOCKED: the Gradle distribution has not one library $name")

    /** The Kotlin compiler with everything that it loads. */
    val compiler: List<File> get() = listOf("kotlin-compiler-embeddable", "kotlin-stdlib", "kotlin-reflect", "kotlin-script-runtime", "kotlinx-coroutines-core-jvm", "annotations").map(::jar)

    /** The only digests that are accepted for these libraries, by the names of their files. They write and read what goes into an image, so their bytes are compared again wherever they are used. */
    fun pins(vararg names: String): Map<String, String> = names.associate { jar(it).name to PINS.getValue(it) }

    private companion object {
        val PINS = mapOf(
            "kotlin-stdlib" to "4ec0293bc3751423b203f1d8493251c57c42e73eb6377a6b8560d0974ff0a6df",
            "commons-codec" to "ba005f304cef92a3dede24a38ad5ac9b8afccf0d8f75839d6c1338634cf7f6e4",
            "commons-compress" to "e1522945218456f3649a39bc4afd70ce4bd466221519dba7d378f2141a4642ca",
            "commons-io" to "df90bba0fe3cb586b7f164e78fe8f8f4da3f2dd5c27fa645f888100ccc25dd72",
            "commons-lang3" to "69e5c9fa35da7a51a5fd2099dfe56a2d8d32cf233e2f6d770e796146440263f4",
        )
    }
}

val Project.distribution: Distribution get() = Distribution(requireNotNull(gradle.gradleHomeDir))
