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
 * same places. The NDK r27c compiles the sign-in helper of the images (lineage/gmsprops). The r29 is
 * 750 MB more and only LumenAirPlay of the Store needs it, so it takes part only [withNdk].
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

    /** The NDK of LumenAirPlay, also where it takes no part. */
    val ndk: SdkArchive = all.single { it.file.startsWith("android-ndk-r29-") }
    val archives: List<SdkArchive> = all.filter { withNdk || it !== ndk }

    val files: List<SdkFile> = rows(File(root, "android-tools.lock"), 7).mapNotNull { row ->
        val archive = archives.firstOrNull { row[1].startsWith("${it.top}/") } ?: return@mapNotNull null
        SdkFile(row[0], archive.home + row[1].removePrefix(archive.top), Fingerprint(row[4].toLong(), row[5]))
    }

    /** The files that an SDK in [dir] lacks or has in another version, each with a word about it. */
    fun lacks(dir: File): List<String> = files.mapNotNull { wanted ->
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

    companion object {
        const val PROPERTY = "acceptAndroidSdkLicence"
        const val LICENCE_PAGE = "https://developer.android.com/studio/terms"

        /** The SDK of this computer: -PandroidSdk, the variables that Android's own tools read, or the one that ./gradlew sdk makes. */
        fun place(property: String?, environment: (String) -> String?, cache: File): File =
            listOf(property, environment("ANDROID_HOME"), environment("ANDROID_SDK_ROOT")).firstOrNull { !it.isNullOrBlank() }
                ?.let(::File) ?: File(cache, "android-sdk")

        /**
         * The NDK of this computer, by the rule of image-plan/gradle/apps.gradle.kts: -PandroidNdk, the one in the SDK at [own], the variables.
         * The variables come last, because they often name another version than android-sdk.lock and ./gradlew sdk cannot change them.
         */
        fun ndkPlace(given: File?, environment: (String) -> String?, own: File): File =
            given ?: own.takeIf { it.isDirectory }
                ?: listOf(environment("ANDROID_NDK_HOME"), environment("ANDROID_NDK_ROOT")).firstOrNull { !it.isNullOrBlank() }?.let(::File) ?: own

        /** The version that the NDK in [dir] says of itself, null if there is none. */
        fun ndkVersion(dir: File): String? = File(dir, "source.properties").takeIf { it.isFile }?.readLines()
            ?.firstOrNull { it.startsWith("Pkg.Revision") }?.substringAfter('=')?.trim()

        private fun rows(file: File, columns: Int): List<List<String>> = file.readLines().filter { it.isNotBlank() }.map { line ->
            line.split('\t').also { if (it.size != columns) throw GradleException("${file.name}: '${it[0]}' has ${it.size} columns, $columns are wanted") }
        }
    }
}
