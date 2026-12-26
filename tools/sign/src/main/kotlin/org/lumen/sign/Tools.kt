// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sign

import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat
import org.lumen.imageplan.largeio.LargeFile
import org.lumen.imageplan.packsign.SignFile
import org.lumen.imageplan.packsign.SignZip
import org.lumen.imageplan.paxreader.PaxReaderSource

/** Runs a program and gives its exit code and what it has said. */
internal fun run(words: List<String>, environment: Map<String, String> = emptyMap(), input: String? = null): Pair<Int, String> {
    val process = ProcessBuilder(words).redirectErrorStream(true).apply { environment().putAll(environment) }.start()
    process.outputStream.use { if (input != null) it.write(input.encodeToByteArray()) }
    val said = process.inputStream.readBytes().decodeToString()
    return process.waitFor() to said
}

private fun done(words: List<String>, environment: Map<String, String> = emptyMap()) = run(words, environment).let { (code, said) -> need(code == 0) { "${words.first { !it.startsWith("-") }.substringAfterLast('/')} ended with $code: ${said.trim().takeLast(3000)}" } }

/**
 * The programs of Android that this one starts. [build] are the build-tools 36.0.0 with zipalign and apksigner. [apex] has apexer and what it calls, out of the build of a base. Only an order with a
 * package in a module needs these, so they may be missing.
 */
internal class Tools(private val build: Path, private val apex: Path) {
    private val signer = build.resolve("lib/apksigner.jar")
    private val align = build.resolve("zipalign")

    init { need(Files.isRegularFile(signer) && Files.isExecutable(align)) { "there is no zipalign and lib/apksigner.jar in $build, BUILD_TOOLS names the place" } }

    /** The digest of all of them: another version of one makes its files anew. */
    val version: String by lazy {
        val all = listOf(signer, align) + APEX.map { apex.resolve("bin").resolve(it) }.filter { Files.isRegularFile(it) }
        HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(all.joinToString("") { FileFact.of(it.toRealPath()).sha256 }.encodeToByteArray()))
    }

    fun requireApex() { for (name in APEX) need(Files.isExecutable(apex.resolve("bin").resolve(name))) { "$apex/bin has no $name, the task signerArchive packs it" } }

    /** Whether every stored file of a package begins at a multiple of four, without which Android refuses it. */
    fun aligned(file: Path) = run(listOf("$align", "-c", "4", "$file")).first == 0
    /** The same package with its libraries on pages of 16 KB and everything else at a multiple of four. */
    fun align(file: Path, to: Path) = to.also { done(listOf("$align", "-P", "16", "-f", "4", "$file", "$it")) }

    /** Signs [file] by the second and the third scheme, and by the [first] one too if that is asked for. The bytes in front of the signature stay. [least] is the oldest Android that it is for, if the package is not asked itself. */
    fun sign(file: Path, to: Path, key: Key, first: Boolean, least: Int? = null, vararg more: String) = to.also {
        done(listOf(JAVA, "-XX:TieredStopAtLevel=1", "-XX:+UseSerialGC", "-jar", "$signer", "sign", "--key", "${key.pk8}", "--cert", "${key.pem}", "--alignment-preserved", "true", "--v1-signing-enabled", "$first",
            "--v2-signing-enabled", "true", "--v3-signing-enabled", "true", "--v4-signing-enabled", "false") + (if (least == null) emptyList() else listOf("--min-sdk-version", "$least")) + more + listOf("--out", "$it", "$file"))
    }

    /** The container of a module, with everything that is stored in it on a page, and the file itself of whole pages, as AOSP makes them. */
    fun signContainer(file: Path, to: Path, key: Key): Path {
        val pages = to.resolveSibling("${to.fileName}.pages")
        done(listOf("$align", "-f", "4096", "$file", "$pages"))
        return sign(pages, to, key, first = true, null, "--align-file-size")
    }

    /** The file system of a module from the files in [tree]: the way of AOSP, with the owners, labels and times that [info] has. */
    fun payload(tree: Path, manifest: Path, json: Path?, info: Path, to: Path, scratch: Path) = to.also {
        val bin = apex.resolve("bin")
        done(listOf("$bin/apexer", "--force", "--unsigned_payload_only", "--do_not_check_keyname", "--apexer_tool_path", "$bin", "--manifest", "$manifest", "--build_info", "$info") +
            (if (json == null) emptyList() else listOf("--manifest_json", "$json")) + listOf("$tree", "$it"), mapOf("TMPDIR" to "$scratch", "PATH" to "$bin:${System.getenv("PATH")}"))
    }

    companion object {
        /** apexer and the programs that it starts for a payload without a signature. */
        val APEX = listOf("apexer", "mke2fs", "e2fsdroid", "resize2fs", "sefcontext_compile")
        private val JAVA = "${System.getProperty("java.home")}/bin/java"
    }
}

/** Reads a file as the formats of the build want it. */
internal inline fun <T> Path.source(use: (PaxReaderSource) -> T): T = LargeFile.open(toRealPath()).use { use(SignFile(it)) }
internal inline fun <T> Path.zip(use: (SignZip) -> T): T = source { use(SignZip(it)) }
