// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.compiled

import org.lumen.gradle.erofs.Scratch
import org.lumen.gradle.erofs.hash
import org.lumen.gradle.erofs.launch
import org.lumen.gradle.erofs.regular
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.time.Duration

/**
 * What the kept build tree of one base has for its compiler: dex2oatd64, the list with the SHA-256 of every file of its boot classes, and
 * the script by which that build compiled its own web view, which has the names and places of the boot classes. The defaults are the base of the Play 6.
 */
internal class CompilerPins(
    val base: String = "arm32-legacy", val compiler: String = "6abc10fdfb9ba805dbddeb3046cd3a3117744128451cce116e9723ce319eee1f",
    val bootList: String = "9818733686a6657f797a7d1593a0b6553904a761fc8d9b06df196627528f6c55", val script: String = "54ee7c6b080d93fbc919cc2db7550ba8fdae2a30794af85dbfa208c29badbf49",
    val limit: Duration = Duration.ofMinutes(5),
)

/** One package: [place] is its path on the device, [file] the package itself. */
internal class CompileJob(val name: String, val place: String, val file: Path, val sha256: String) {
    companion object {
        /** The table that PackCompileJobs writes. */
        fun read(table: Path): List<CompileJob> {
            val rows = Files.readAllLines(table).map { it.split('\t') }
            require(rows.firstOrNull() == listOf("place", "file", "sha256") && rows.size > 1 && rows.all { it.size == 3 }) { "No list of packages to compile" }
            return rows.drop(1).map { (place, file, sha256) ->
                val name = requireNotNull(Regex("/system/(?:priv-)?app/([A-Za-z0-9]+)/\\1\\.apk").matchEntire(place)) { "Not the place of a package: $place" }.groupValues[1]
                CompileJob(name, place, Path.of(file), sha256)
            }.also { all -> require(all.distinctBy { it.name }.size == all.size) { "A package is listed twice" } }
        }
    }
}

/** Starts the compiler of the Android build as its script does, for one package at a time, with the filter speed. It needs no root and no network. */
internal class PackageCompiler(private val pins: CompilerPins, private val compiler: Path, private val boot: Path, private val bootList: Path, private val script: Path) {
    private val words: List<String>

    init {
        for ((file, sha256) in listOf(compiler to pins.compiler, bootList to pins.bootList, script to pins.script)) pinned(file, sha256)
        requireBoot()
        words = Files.readString(script).split(' ', '\n')
    }

    private fun pinned(file: Path, sha256: String) {
        require(file.toRealPath() == file) { "Linked: ${file.fileName}" }
        regular(file, singleLink = false)
        require(hash(file) == sha256) { "SHA-256 mismatch for ${file.fileName}" }
    }

    /** Every file of the boot classes is the one of the list, and there is no other one. */
    private fun requireBoot() {
        require(Files.isDirectory(boot, NOFOLLOW_LINKS) && boot.toRealPath() == boot) { "Linked or missing: ${boot.fileName}" }
        val wanted = Files.readAllLines(bootList).associate { line -> line.substringAfter("  ./") to line.substringBefore("  ") }
        val found = Files.walk(boot).use { all -> all.filter { !Files.isDirectory(it, NOFOLLOW_LINKS) }.map { "${boot.relativize(it)}" }.toList() }
        require(found.toSet() == wanted.keys) { "Other boot classes than listed: ${((found - wanted.keys) + (wanted.keys - found.toSet())).min()}" }
        for ((name, sha256) in wanted) pinned(boot.resolve(name), sha256)
    }

    private fun word(start: String): String = words.filter { it.startsWith(start) }.toSet().singleOrNull()?.removePrefix(start) ?: throw IllegalArgumentException("${script.fileName} has not one $start")

    /**
     * The command of the old dexpreopt.sh, with [out] for the .odex. The .vdex appears beside it. No garbage collector is named, because the
     * packages of this base were made without one too, and the row of the layer that places the file compares it.
     */
    fun arguments(job: CompileJob, out: Path, empty: Path): List<String> {
        val images = listOf("dex_bootjars/android/system/framework/boot.art", "dex_mainlinejars/android/system/framework/boot-framework-adservices.art").joinToString(":") { "$boot/$it" }
        fun runtime(option: String) = listOf("--runtime-arg", option)
        return runtime("-Xms64m") + runtime("-Xmx512m") + runtime("-Xbootclasspath:" + word("-Xbootclasspath:").split(':').joinToString(":") { file ->
            require(file.startsWith(KEPT)) { "Boot classes in another place: $file" }
            "$boot/${file.removePrefix(KEPT)}"
        }) + runtime("-Xbootclasspath-locations:" + word("-Xbootclasspath-locations:")) + listOf(
            "--class-loader-context=PCL[]", "--stored-class-loader-context=PCL[]", "--boot-image=$images", "--dex-file=${job.file}", "--dex-location=${job.place}", "--oat-file=$out", "--android-root=$empty",
        ) + listOf("--instruction-set=", "--instruction-set-variant=", "--instruction-set-features=").map { it + word(it) } + listOf(
            "--no-generate-debug-info", "--generate-build-id", "--abort-on-hard-verifier-error", "--force-determinism", "--no-inline-from=core-oj.jar", "--copy-dex-files=false", "--compiler-filter=speed",
            "--generate-mini-debug-info", "--avoid-storing-invocation", "--compilation-reason=prebuilt", "-j2",
        )
    }

    /** Both files of one package, made twice. */
    fun compile(scratch: Scratch, job: CompileJob): List<Path> {
        pinned(job.file, job.sha256)
        val (first, second) = listOf("a", "b").map { run ->
            val own = scratch.nested("${job.name}-$run")
            pinned(compiler, pins.compiler)
            launch(own, "dex2oatd64", listOf("$compiler") + arguments(job, own.dir.resolve("${job.name}.odex"), own.dir.resolve("empty")), pins.limit, variables = mapOf("ANDROID_LOG_TAGS" to "*:e"))
            listOf("odex", "vdex").map { kind ->
                own.dir.resolve("${job.name}.$kind").also { check(Files.isRegularFile(it, NOFOLLOW_LINKS) && Files.size(it) > 0) { "The compiler wrote no ${it.fileName}" } }
            }
        }
        for ((one, two) in first.zip(second)) check(Files.mismatch(one, two) == -1L) { "Two runs wrote a different ${one.fileName}" }
        // A path of the stage is another one in each run. These are the same ones in both.
        for (file in first) Files.readAllBytes(file).toString(Charsets.ISO_8859_1).let { text -> check(listOf("$compiler", "$boot/", "${job.file}").none { it in text }) { "${file.fileName} has a path of this host" } }
        check(hash(job.file) == job.sha256) { "The package ${job.name} was changed while it was compiled" }
        return first
    }

    private companion object {
        /** Where the container of the Android build had the boot classes. */
        const val KEPT = "/out/soong/dexpreopt_arm/"
    }
}
