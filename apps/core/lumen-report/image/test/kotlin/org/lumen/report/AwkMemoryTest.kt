// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.InputStream
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat
import kotlin.io.path.copyTo
import kotlin.io.path.createDirectories
import kotlin.io.path.createParentDirectories
import kotlin.io.path.exists
import kotlin.io.path.forEachLine
import kotlin.io.path.moveTo
import kotlin.io.path.readBytes
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.random.Random
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.shell.Projector
import org.lumen.shell.Tree

/**
 * The awk of Android (one-true-awk 20231124) grows with every line that it compares with a regular expression. One writer of the kept log had 566 MB after a night. So a relay hands the
 * lines to a new writer again and again, and here that awk itself shows that all of them stay small and no line is lost.
 */
class AwkMemoryTest {
    @TempDir lateinit var place: Path
    private val script = Tree.file("apps/core/lumen-report/image/lumen_logkeep.sh")
    private fun number(name: String) = Regex("(?m)^$name=(?:\\$\\{[A-Z_]*:-)?(\\d+)}?$").find(script.readText())!!.groupValues[1].toInt()
    private val limit = number("RSS_K_LOWRAM")
    private val rotate = number("ROTATE_LINES")

    private class Run(val relay: Int, val writer: Int, val writers: Int, val log: List<Path>)

    /** The relay of the script with [count] lines, and a new writer each [rotate] of them: the most memory of the relay and of a writer in kB, and what they wrote. */
    private fun run(awk: Path, count: Int, rotate: Int): Run {
        val home = place.resolve("$rotate")
        val chunks = home.resolve("root/data/misc/lumen_logs/b000001").createDirectories()
        Tree.file("apps/core/lumen-report/image/lumen_scrub.sh").copyTo(home.resolve("root/system/etc/lumen/lumen_scrub.sh").createParentDirectories())
        val writers = home.resolve("writers").also { it.writeText("") }
        val bin = home.resolve("bin").createDirectories()
        bin.resolve("awk").let { it.writeText("#!/bin/sh\necho \$\$ >> '$writers'\nexec '$awk' \"\$@\"\n"); it.toFile().setExecutable(true) }
        val relay = script.readText().substringAfter("\nRELAY_AWK='").substringBefore("'\n")
        val given = listOf("self=$script", "stream=log", "rot=$rotate", "n0=0", "i0=0", "open=3", "after=0", "dir=$chunks").flatMap { listOf("-v", it) }
        val process = ProcessBuilder(listOf("$awk") + given + relay).redirectErrorStream(true).redirectOutput(home.resolve("said").toFile())
            .apply { environment() += mapOf("PATH" to "$bin:" + environment()["PATH"], "LUMEN_REPORT_ROOT" to "$home/root", "LUMEN_LOGKEEP_TAG_CAP" to "1000000000", "LANG" to "C.UTF-8") }.start()
        val feeding = Thread { process.outputStream.bufferedWriter().use { out -> lines(count) { out.write(it) } } }.apply { start() }
        var most = 0 to 0
        while (process.isAlive) {
            val writer = writers.readText().trim().substringAfterLast('\n').toLongOrNull()
            most = maxOf(most.first, peak(process.pid())) to maxOf(most.second, writer?.let(::peak) ?: 0)
            Thread.sleep(5)
        }
        feeding.join()
        assertThat(home.resolve("said").readText()).isEmpty()
        return Run(most.first, most.second, writers.readText().lines().count { it.isNotEmpty() }, chunks.toFile().listFiles()!!.filter { it.name.startsWith("log.") }.sorted().map { it.toPath() })
    }

    /** The most memory that a process ever had, in kB. */
    private fun peak(process: Long): Int = runCatching { Files.readAllLines(Path.of("/proc/$process/status")).first { it.startsWith("VmHWM:") }.filter(Char::isDigit).toInt() }.getOrDefault(0)

    /** Lines as logcat writes them, with fifty thousand tags. A third has something that the scrub takes out, and each one ends with its number (behind a key: a password goes up to the next one). */
    private fun lines(count: Int, take: (String) -> Unit) {
        val dice = Random(7)
        val words = "frame state ssid token key password auth session cookie account id_str= mac psk level value update Motion GM_DISP été 中文 \uD83D\uDE00".split(' ')
        for (at in 0 until count) {
            val minute = at / 12_000
            val personal = when (dice.nextInt(18)) {
                0 -> " mail user${dice.nextInt(1000)}@" + "example${dice.nextInt(50)}.org"
                1 -> " bssid " + List(6) { "%02x".format(dice.nextInt(256)) }.joinToString(":")
                2 -> " SSID \"Home${dice.nextInt(100)}\" password=pw${dice.nextInt(100_000)}"
                3 -> " url https://x.example/a?token=${dice.nextLong().toULong().toString(16)}&b=1"
                4 -> " \"net${dice.nextInt(1000)}\"-WPA_PSK"
                5 -> " Account {name=a${dice.nextInt(1000)}, type=g}"
                else -> ""
            }
            val process = dice.nextInt(100, 32_000)
            take("11-28 %02d:%02d:%02d.%03d %5d %5d %5d %c Tag%05d: ".format(10 + minute / 60 % 14, minute % 60, at / 200 % 60, at % 1000, dice.nextInt(1000, 11_000), process, process + 1, "VDIWEF"[dice.nextInt(6)], dice.nextInt(50_000)) +
                List(dice.nextInt(2, 9)) { words[dice.nextInt(words.size)] }.joinToString(" ") + "$personal n=$at\n")
        }
    }

    @Test fun theWritersStaySmallAndNoLineIsLost() {
        val awk = awkOfAndroid()
        val alone = run(awk, 120_000, 1_000_000_000).writer
        println("one writer for 120000 lines: $alone kB")
        assertWithMessage("one writer for all lines grows").that(alone).isGreaterThan(limit)

        val count = 300_000
        val run = run(awk, count, rotate)
        println("relay ${run.relay} kB, writer ${run.writer} kB, ${run.writers} writers for $count lines")
        assertThat(run.relay).isIn(1 until limit)
        assertThat(run.writer).isIn(1 until limit)
        assertThat(run.writers).isEqualTo((count + rotate - 1) / rotate)
        var at = 0
        val personal = Regex("password=pw|@example|token=[0-9a-f]|\"net\\d+\"")
        var cleaned = 0
        for (chunk in run.log) chunk.forEachLine { line ->
            assertThat(line).endsWith(" n=${at++}")
            assertWithMessage(line).that(personal.containsMatchIn(line)).isFalse()
            if ("password=<secret>" in line) cleaned++
        }
        assertThat(at).isEqualTo(count)
        assertThat(cleaned).isGreaterThan(0)
    }

    /** Built once from its source of that commit, the one of external/one-true-awk of Android 14. It needs a compiler, bison and the network. */
    private fun awkOfAndroid(): Path {
        val cache = Path.of(System.getenv("XDG_CACHE_HOME") ?: "${System.getProperty("user.home")}/.cache", "lumen", "one-true-awk-${COMMIT.take(7)}", "a.out")
        if (!cache.exists()) {
            Projector.needs("bison", "cc")
            val source = place.resolve("awk").createDirectories()
            val packed = runCatching { URI("https://github.com/onetrueawk/awk/archive/$COMMIT.tar.gz").toURL().openStream().use(InputStream::readBytes) }.getOrNull()
            assumeTrue(packed != null, "no network, and the awk of Android is not built yet")
            Files.write(source.resolve("source.tgz"), packed!!)
            fun does(vararg command: String) = ProcessBuilder(*command).directory(source.toFile()).redirectErrorStream(true).start().let { process ->
                val said = process.inputStream.readBytes().decodeToString()
                assertWithMessage("${command.toList()}: $said").that(process.waitFor()).isEqualTo(0)
            }
            does("tar", "-xzf", "source.tgz", "--strip-components=1")
            for ((name, sum) in SOURCE) assertWithMessage(name).that(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(source.resolve(name).readBytes()))).isEqualTo(sum)
            does("bison", "-d", "-b", "awkgram", "awkgram.y")
            does("cc", "-O2", "-o", "maketab", "maketab.c")
            does("sh", "-c", "./maketab awkgram.tab.h > proctab.c")
            does("cc", "-O2", "-w", "-o", "a.out", "awkgram.tab.c", "b.c", "main.c", "parse.c", "proctab.c", "tran.c", "lib.c", "run.c", "lex.c", "-lm")
            source.resolve("a.out").moveTo(cache.createParentDirectories(), overwrite = true)
        }
        return cache
    }

    private companion object {
        const val COMMIT = "fbd1d5b712e27a9bb527e39ed6e9bf3b9afbb1df"
        val SOURCE = """
            6b6babb3961f655c314e074e88a350f0a698ac88262481168481386fac6cacc2  awk.h
            452c57bb2c797ab4acb6972048e883db47e9c52268dc17c984374823ed73e079  awkgram.y
            90c2cfee1fab3c8ebd50721d045599e0ff52e87957e2605f7285bac86a5de848  b.c
            67136cd694cc3ad95c0128cc75cc14d9d6b1e1e16d1e02fc75d9a384692308e1  lex.c
            9da9f8a4f11df372cf640cd56575ca658e20eb7b09c2bc1b45ff1ae0abbf9abf  lib.c
            4c0033c0d7d06dc94702ae254955be375109830201b5af91ad5bd98f6935145f  main.c
            f74dada43c14a559ade42374438fc4512f831d23266c4da01ac2a78fc18748e9  maketab.c
            7fc9b7167d908bdd52bdb3dae87e734047abce639e44c91a8c80776b00c79ce8  parse.c
            421eee9988679155f58c6d6c8ae2c78a61b083d3b1dfed09bf5a7f3143bcfd05  proto.h
            836e8dda1643d7e35a8c0909d100708d428dcbeda0dea78168fc0c054fcc183c  run.c
            1ec47d18fc9da63f19e8d2416884b7ec61e512fc310e5ef1bd4e0c10356e5f41  tran.c
            """.trimIndent().lines().associate { it.substringAfter("  ") to it.substringBefore("  ") }
    }
}
