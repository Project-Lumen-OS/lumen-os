// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.inputs

import java.io.File
import org.gradle.api.GradleException

/**
 * A program or library of the host, a row of `tools/container/programs.tsv`. One with a [sha256] decides bytes of an image,
 * and the pinned file is the one in [version] of the Ubuntu package [pkg]. [use] has one or more of `image`, `inputs`, `sdk`,
 * `check`, `airplay`, `tests`, `release` and `base`.
 */
class HostProgram(val path: String, val pkg: String, val version: String, val sha256: String?, val use: Set<String>, val purpose: String) {
    companion object {
        const val FILE = "tools/container/programs.tsv"
        private val COLUMNS = listOf("path", "package", "version", "sha256", "use", "purpose")

        fun read(file: File): List<HostProgram> {
            val lines = file.readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }
            if (lines.firstOrNull() != COLUMNS || lines.any { it.size != COLUMNS.size }) throw GradleException("${file.name} is not a table of ${COLUMNS.joinToString(" ")}")
            return lines.drop(1).map { (path, pkg, version, sha256, use, purpose) -> HostProgram(path, pkg, version, sha256.takeIf { it != "-" }, use.split(',').toSet(), purpose) }
        }

        private operator fun List<String>.component6() = this[5]
    }
}

/** What [Doctor] found out about one thing. [WARN] stops a release and nothing else. */
enum class Health { OK, WARN, MISS }

class Finding(val health: Health, val what: String, val help: String? = null) {
    override fun toString() = "${health.name.lowercase().padEnd(5)} $what" + help?.let { "\n        $it" }.orEmpty()
}

/** One look at this computer, without a change. */
object Doctor {
    /** Free space for one image beside its packages, and for a base from the Android sources. */
    const val IMAGE_GIB = 14L
    const val BASE_GIB = 250L
    private const val MEMORY_GIB = 8L

    fun system(os: String, arch: String): Finding =
        if (os == "Linux" && arch == "amd64") Finding(Health.OK, "Linux amd64")
        else Finding(Health.MISS, "$os $arch, the build runs on Linux amd64", "use the container of tools/container on a computer with Linux amd64")

    /** [pinned] is the JDK of the container, with which the packages of a release are made. */
    fun jdk(version: Runtime.Version, home: File, pinned: Runtime.Version): Finding = when {
        version.feature() != 21 -> Finding(Health.MISS, "JDK ${version.feature()} in $home, 21 is wanted", "sudo apt install openjdk-21-jdk-headless, Gradle finds it by itself")
        !File(home, "bin/javac").canExecute() -> Finding(Health.MISS, "$home is only a runtime, a complete JDK 21 is wanted", "sudo apt install openjdk-21-jdk-headless")
        older(version, pinned) -> Finding(Health.WARN, "JDK $version in $home, older than the $pinned of the container", "good enough for a change. Bring it up to date: a release is not made with it")
        else -> Finding(Health.OK, "JDK $version in $home")
    }

    private fun older(one: Runtime.Version, other: Runtime.Version): Boolean = (0 until maxOf(one.version().size, other.version().size))
        .map { at -> (one.version().getOrNull(at) ?: 0).compareTo(other.version().getOrNull(at) ?: 0) }.firstOrNull { it != 0 }.let { it != null && it < 0 }

    /** The JDK that the container has, out of the text of its [dockerfile]. */
    fun pinnedJdk(dockerfile: String): Runtime.Version = Runtime.Version.parse(Regex("openjdk-21-jdk-headless=([0-9.]+)").find(dockerfile)?.groupValues?.get(1) ?: throw GradleException("the container has no JDK 21"))

    /**
     * What a push needs, see .githooks/pre-push. [hooks] is core.hooksPath of git and [address] the one of the next commit, null if git has none. [known] are those that have a commit in this repository, which
     * everybody can read. The address itself is not said: whoever has a question shows this list to others.
     */
    fun push(hooks: String?, address: String?, known: Set<String>): List<Finding> = listOf(
        if (hooks == HOOKS) Finding(Health.OK, "git asks $HOOKS/pre-push before a push")
        else Finding(Health.WARN, "nothing looks at a push for keys, firmware and private data", "git config core.hooksPath $HOOKS"),
        if (address != null && (address.endsWith("@users.noreply.github.com") || address in known)) Finding(Health.OK, "the address of your commits may be public")
        else Finding(Health.WARN, if (address == null) "git has no address for your commits" else "the address of your commits is in no commit here yet, and the push would be refused", "git config user.email <name>@users.noreply.github.com"))

    private const val HOOKS = ".githooks"

    fun memory(bytes: Long): Finding = (bytes + (1L shl 29) shr 30).let { gib ->
        if (gib >= MEMORY_GIB) Finding(Health.OK, "$gib GiB memory")
        else Finding(Health.WARN, "$gib GiB memory, $MEMORY_GIB are recommended", "give Gradle fewer tasks at a time: --max-workers=2")
    }

    fun disk(what: String, dir: File, wantedGib: Long): Finding {
        val there = generateSequence(dir.absoluteFile) { it.parentFile }.first { it.exists() }
        val gib = there.usableSpace shr 30
        return if (gib >= wantedGib) Finding(Health.OK, "$gib GiB free for $what in $dir")
        else Finding(Health.MISS, "$gib GiB free for $what in $dir, $wantedGib are wanted", "make room there or give another directory (docs/ENVIRONMENT.md)")
    }

    /** [installed] says the version of an Ubuntu package on this computer, null if it does not know it. */
    fun program(wanted: HostProgram, path: List<File>, installed: (String) -> String?): Finding {
        val name = wanted.path.removeSuffix("/__init__.py").substringAfterLast('/')
        val file = File(wanted.path).takeIf { it.isFile } ?: path.map { File(it, name) }.firstOrNull { wanted.sha256 == null && it.canExecute() }
        val version = "${wanted.pkg} ${wanted.version}"
        val help = "sudo apt install ${wanted.pkg}, Ubuntu 26.04 has $version"
        return when {
            file == null -> Finding(Health.MISS, "$name (${wanted.purpose})", help)
            wanted.sha256 == null -> Finding(Health.OK, listOfNotNull(name, installed(wanted.pkg)).joinToString(" "))
            InputStore.sha256(file.canonicalFile) == wanted.sha256 -> Finding(Health.OK, "$name of $version")
            else -> Finding(Health.WARN, "$name is another one than in $version" + installed(wanted.pkg)?.let { ", here it is $it" }.orEmpty(),
                "an image can have other bytes with it, and no release is made with it. The container of tools/container has the right one")
        }
    }

    fun sdk(sdk: AndroidSdk, dir: File): List<Finding> = sdk.lacks(dir).let { lacks ->
        if (lacks.isEmpty()) listOf(Finding(Health.OK, "Android SDK in $dir"))
        else listOf(Finding(Health.MISS, "Android SDK in $dir: ${lacks.joinToString(", ")}", "./gradlew sdk, after you have read ${AndroidSdk.LICENCE_PAGE}"))
    }

    /**
     * The [ndk] of `android-sdk.lock` in [place], which -P[property] can name. The first build that compiles with it brings it by itself if the licence of Google is [agreed]. So one that is not here yet is an
     * error only where that cannot work.
     */
    fun ndk(ndk: SdkArchive, place: File, agreed: Boolean, property: String): Finding {
        val (wanted, found) = ndk.version to AndroidSdk.ndkVersion(place)
        val size = InputStore.mib(ndk.fingerprint.size)
        return when {
            found == wanted -> Finding(Health.OK, "Android NDK $wanted in $place")
            found != null -> Finding(Health.MISS, "Android NDK $wanted, the one in $place is $found", "name another place with -P$property=<directory>, or none")
            agreed -> Finding(Health.OK, "Android NDK $wanted comes with the first build, $size to download")
            else -> Finding(Health.MISS, "Android NDK $wanted, there is none in $place", "./gradlew sdk -PwithNdk=true, $size to download, after you have read ${AndroidSdk.LICENCE_PAGE}")
        }
    }

    /** The sources of others that only LumenAirPlay of the Store needs. Its build brings them by itself. */
    fun airPlay(lock: InputLock, store: InputStore): Finding = lock.files.filter { it.forAirPlay && store.state(it, quick = true) != InputState.THERE }.let { lacks ->
        Finding(Health.OK, if (lacks.isEmpty()) "the sources of others in ${store.dir}" else "the sources of others come with the first build, ${InputStore.mib(lacks.sumOf { it.packed.size })} to download")
    }

    /** A file that the project does not give out is missing on most computers, and no fault of theirs: it is a warning, and an error only for a release. */
    fun inputs(lock: InputLock, store: InputStore): List<Finding> {
        val (offered, own) = lock.files.filterNot { it.forRelease || it.forAirPlay }.partition { it.address != null }
        val lacks = own.filter { store.state(it, quick = true) != InputState.THERE }
        return listOf(offered(offered, store)) + if (own.isEmpty()) emptyList() else listOf(
            if (lacks.isEmpty()) Finding(Health.OK, "${own.size} files of the recorded bases in ${store.dir}")
            else Finding(Health.WARN, "the project does not give out ${lacks.joinToString(", ") { it.name }}", InputStore.OWN))
    }

    /** What the update packages of a release are made with, beside the programs of the computer. */
    fun otaTools(lock: InputLock, store: InputStore): Finding = lock.select(listOf(InputFile.RELEASE)).single().let {
        if (store.state(it, quick = true) == InputState.THERE) Finding(Health.OK, "${it.name} in ${store.dir}")
        else Finding(Health.MISS, "${it.name}: ${it.purpose}", "the project does not give it out, docs/RELEASE.md says where it is and how it is made")
    }

    private fun offered(files: List<InputFile>, store: InputStore): Finding {
        val lacks = files.filter { store.state(it, quick = true) != InputState.THERE }
        return if (lacks.isEmpty()) Finding(Health.OK, "${files.size} inputs in ${store.dir}")
        else Finding(Health.MISS, "${lacks.size} of ${files.size} inputs are not in ${store.dir}: ${lacks.joinToString(", ") { it.name }}",
            "./gradlew fetchInputs, ${InputStore.mib(lacks.sumOf { it.packed.size })} to download")
    }
}
