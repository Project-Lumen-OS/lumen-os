// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.inputs

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import org.gradle.api.GradleException
import org.lumen.gradle.erase

/** One archive of `android-sdk.lock`, [top] is the directory in it and [home] where an installed SDK has its content. */
class SdkArchive(val file: String, val version: String, val licence: String, val fingerprint: Fingerprint, val top: String, val home: String) {
    val address get() = "https://dl.google.com/android/repository/$file"
}

/** One file of `android-tools.lock` that belongs to the SDK: [path] is its place in an installed one. */
class SdkFile(val name: String, val path: String, val fingerprint: Fingerprint)

/**
 * The parts of the Android SDK that the packages are built with: the archives in `android-sdk.lock` and, for an SDK that is
 * there already, the files in `android-tools.lock` that decide the bytes of a package. An installed SDK of sdkmanager has the
 * same places. The two NDKs, the r27c for the sign-in helper of the images (lineage/gmsprops) and the r29 for LumenAirPlay of the Store, are 1.4 GB more. What is compiled with
 * them is kept in the build cache, so they take part only [withNdk], and the task that needs one [bring]s it by itself.
 */
class AndroidSdk(root: File, withNdk: Boolean = false) {
    private val all: List<SdkArchive> = rows(File(root, "android-sdk.lock"), 6).map { row ->
        val (top, home) = when {
            row[0].startsWith("platform-34") -> "android-34" to "platforms/android-34"
            row[0].startsWith("build-tools_") -> "android-16" to "build-tools/${row[1]}"
            row[0].startsWith("android-ndk-") -> row[0].removeSuffix("-linux.zip") to "ndk/${row[1]}"
            else -> throw GradleException("android-sdk.lock: nobody knows where ${row[0]} belongs")
        }
        SdkArchive(row[0], row[1], row[2], Fingerprint(row[3].toLong(), row[5]), top, home)
    }

    /** The NDK [release], `r27c`, also where none takes part. */
    fun ndk(release: String): SdkArchive = all.single { it.file.startsWith("android-ndk-$release-") }
    val archives: List<SdkArchive> = all.filter { withNdk || !it.home.startsWith("ndk/") }

    private val tools = rows(File(root, "android-tools.lock"), 7)
    val files: List<SdkFile> = tools.mapNotNull { row ->
        val archive = archives.firstOrNull { row[1].startsWith("${it.top}/") } ?: return@mapNotNull null
        SdkFile(row[0], archive.home + row[1].removePrefix(archive.top), Fingerprint(row[4].toLong(), row[5]))
    }

    /** The files that an SDK in [dir] lacks or has in another version, each with a word about it. */
    fun lacks(dir: File): List<String> = lacks(dir, files)

    /** The same for this [ndk] in [dir], wherever that is: its compiler. The version is only what the NDK says of itself. */
    fun ndkLacks(ndk: SdkArchive, dir: File): List<String> =
        lacks(dir, tools.filter { it[1].startsWith("${ndk.top}/") }.map { SdkFile(it[0], it[1].removePrefix("${ndk.top}/"), Fingerprint(it[4].toLong(), it[5])) })

    private fun lacks(dir: File, all: List<SdkFile>): List<String> = all.mapNotNull { wanted ->
        val file = File(dir, wanted.path)
        when {
            !file.isFile -> "${wanted.path} is missing"
            file.length() != wanted.fingerprint.size || InputStore.sha256(file) != wanted.fingerprint.sha256 -> "${wanted.path} is another version"
            else -> null
        }
    }

    /** Unpacks the archive in [zip], which has been verified, to its place in [dir]. A place that is there is not touched. */
    fun install(archive: SdkArchive, zip: File, dir: File) {
        val home = File(dir, archive.home)
        if (home.exists()) return
        val scratch = File(dir, ".unpack-${archive.top}")
        scratch.erase()
        scratch.mkdirs()
        try {
            // the program and not java.util.zip, which loses the permissions and the links of the NDK
            val process = ProcessBuilder("unzip", "-q", zip.path, "-d", scratch.path).inheritIO().start()
            if (process.waitFor() != 0) throw GradleException("unzip ended with ${process.exitValue()} on $zip")
            home.parentFile.mkdirs()
            Files.move(File(scratch, archive.top).toPath(), home.toPath(), ATOMIC_MOVE)
        } finally {
            scratch.erase()
        }
    }

    /**
     * Brings [wanted], as far as [dir] lacks them, from Google. [accepted] is the licence that the person has accepted for this build. Where somebody has accepted it
     * before, one of the [sdks] of this computer says so itself, as sdkmanager of Google writes it down, and what is accepted here is written into [dir] in the same way.
     */
    fun bring(wanted: List<SdkArchive>, dir: File, accepted: String?, store: InputStore, command: String, sdks: List<File> = listOf(dir), say: (String) -> Unit) {
        val asked = wanted.filter { !File(dir, it.home).exists() }
        val open = asked.map { it.licence }.distinct().filter { licence -> licence != accepted && sdks.none { agreed(licence, it) } }
        if (open.isNotEmpty()) {
            throw GradleException("Google gives out the Android SDK only to somebody who has accepted its licence. Read\n  $LICENCE_PAGE\n" +
                "and if you accept it, start again with\n  ./gradlew $command -P$PROPERTY=${open.joinToString(",")}\n" +
                "That downloads ${asked.joinToString(", ") { it.file }} from Google, ${InputStore.mib(asked.sumOf { it.fingerprint.size })}, and unpacks them in $dir.")
        }
        if (asked.isEmpty()) return
        InputStore.alone(dir) {
            for (archive in asked.filter { !File(dir, it.home).exists() }) { // another build may have brought it while this one waited
                val file = InputFile(archive.file, archive.file, archive.fingerprint, null, archive.licence, archive.address, "Android SDK ${archive.version}")
                store.fetch(listOf(file))
                install(archive, store.place(file), dir)
                store.place(file).delete() // unpacked, and nothing else reads it
                say("installed   ${File(dir, archive.home)}")
            }
            if (accepted in LICENCES && !agreed(accepted!!, dir)) File(dir, "licenses/$accepted").apply { parentFile.mkdirs() }.appendText("\n${LICENCES[accepted]}")
        }
    }

    companion object {
        const val PROPERTY = "acceptAndroidSdkLicence"
        /** The licences by their names, each with the SHA-1 of its text, by which the programs of Google remember who has accepted it. */
        private val LICENCES = mapOf("android-sdk-license" to "24333f8a63b6825ea9c5514f83c2829b004d1fee")

        /** Whether [licence] has been accepted for the SDK in [dir]. */
        fun agreed(licence: String, dir: File): Boolean = LICENCES[licence].let { sum -> sum != null && File(dir, "licenses/$licence").takeIf { it.isFile }?.readLines().orEmpty().any { it.trim() == sum } }

        const val LICENCE_PAGE = "https://developer.android.com/studio/terms"

        /** The SDK of this computer: -PandroidSdk, the variables that Android's own tools read, or the one that ./gradlew sdk makes. */
        fun place(property: String?, environment: (String) -> String?, cache: File): File =
            listOf(property, environment("ANDROID_HOME"), environment("ANDROID_SDK_ROOT")).firstOrNull { !it.isNullOrBlank() }
                ?.let(::File) ?: own(cache)

        /**
         * An NDK on this computer: the one that somebody has [given] with a property, whatever it is, or the right [version] in the SDK, in what the build keeps in [cache], or where the
         * variables point. These often name another version, and then they do not count. Where there is none, this is the place in [cache] that the build puts it into: the SDK of a
         * computer can be read only, and nobody has asked for a change of it.
         */
        fun ndkPlace(version: String, given: File?, sdk: File, cache: File, environment: (String) -> String?): File = own(cache).resolve("ndk/$version").let { place ->
            given ?: (listOf(File(sdk, "ndk/$version"), place) + listOf("ANDROID_NDK_HOME", "ANDROID_NDK_ROOT").mapNotNull(environment).filter { it.isNotBlank() }.map(::File))
                .firstOrNull { ndkVersion(it) == version } ?: place
        }

        /** The SDK that the build brings, in what it keeps in [cache]. */
        fun own(cache: File) = File(cache, "android-sdk")

        /** The version that the NDK in [dir] says of itself, null if there is none. */
        fun ndkVersion(dir: File): String? = File(dir, "source.properties").takeIf { it.isFile }?.readLines()
            ?.firstOrNull { it.startsWith("Pkg.Revision") }?.substringAfter('=')?.trim()

        private fun rows(file: File, columns: Int): List<List<String>> = file.readLines().filter { it.isNotBlank() }.map { line ->
            line.split('\t').also { if (it.size != columns) throw GradleException("${file.name}: '${it[0]}' has ${it.size} columns, $columns are wanted") }
        }
    }
}
