// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.privacy

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.kt.Tree

/** A domain that Lumen gave up comes back by accident: in a text, a path, a link, a binary file or an archive. No file of the tree spells the name, so it is put together here. */
class RetiredNamesTest {
    @TempDir lateinit var tmp: Path
    private val name = RetiredNames.NAMES.single()
    private val first = name.substringBefore('.')
    private val last = name.substringAfter('.')
    private val word = "see https://$name/x\n".toByteArray()
    private val clean = "nothing here\n".toByteArray()

    private fun git(vararg words: String) = Tree.exec(listOf("git", "-C", "$tmp") + words, null).let { assertWithMessage(String(it.err)).that(it.rc).isEqualTo(0) }
    private fun put(path: String, bytes: ByteArray) = File("$tmp", path).run { parentFile.mkdirs(); writeBytes(bytes) }
    private fun link(path: String, to: String) { File("$tmp", path).parentFile.mkdirs(); Files.createSymbolicLink(tmp.resolve(path), Path.of(to)) }
    private fun track(vararg files: Pair<String, ByteArray>) { for ((path, bytes) in files) put(path, bytes); git("init", "-q"); git("add", "-A") }
    private fun red() = RetiredNames.inTree(tmp.toFile()).map { it.substringBefore(": names") }

    /** With a fixed time: one of its bytes can be a line break, and then the lines of the archive are other ones. */
    private fun zip(vararg members: Pair<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { for ((path, bytes) in members) { it.putNextEntry(ZipEntry(path).apply { time = 0 }); it.write(bytes); it.closeEntry() } }
    }.toByteArray()
    private fun gzip(bytes: ByteArray): ByteArray = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(bytes) } }.toByteArray()

    @Test fun itIsRedInEveryFileAndTheMessageDoesNotSpellIt() {
        assertThat(name).isNotEqualTo("cebzcg.nm")
        track("CHANGELOG-next.md" to "- moved off $name".toByteArray(), "apps/a/test/T.java" to word, "docs/privacy/x.md" to "the old address\nsee ${name.uppercase()} for it\n".toByteArray(),
            "tools/r.txt" to "https://a.$name/lumen/v1/report\n".toByteArray(), "apps/d/lib.so" to byteArrayOf(0, 1) + name.toByteArray() + byteArrayOf(0),
            "docs/переезд two.md" to word, "docs/big.txt" to ("x".repeat(99) + "\n").repeat(50_000).toByteArray() + word,
            "apps/c/C.java" to "\"https://${name}ure.example\" + \"x$name\" + \"$first-$last\" + \"$first$last\" ${last}.${first}er https://lumen-os.net".toByteArray())
        assertThat(red()).containsExactly("CHANGELOG-next.md:1", "apps/a/test/T.java:1", "apps/d/lib.so:1", "docs/big.txt:50001", "docs/privacy/x.md:2", "docs/переезд two.md:1", "tools/r.txt:1")
        val said = RetiredNames.inTree(tmp.toFile()).first()
        assertThat(said).contains("names a retired domain: every Lumen server is a name under lumen-os.net")
        assertThat(said.lowercase()).doesNotContain(name)
    }

    @Test fun onlyWhatGitTracksIsTheTree() {
        git("init", "-q")
        put("docs/a.md", word)
        assertThat(red()).isEmpty()
        git("add", "-A")
        assertThat(red()).containsExactly("docs/a.md:1")
        File("$tmp", "docs/a.md").delete()
        assertThat(red()).isEmpty()
    }

    @Test fun itIsFoundInTheFormsThatFilesWriteItIn() {
        val forms = mapOf("utf16le" to "\uFEFFsee $name\n".toByteArray(Charsets.UTF_16LE), "utf16be" to word.decodeToString().toByteArray(Charsets.UTF_16BE)) + mapOf(
            "regex" to "Regex(\"https://$first\\\\.$last/\")", "bracket" to "$first[.]$last", "spelled" to "$first [dot] $last", "percent" to "https%3A%2F%2F$first%2E$last%2F",
            "escaped" to "\"https:\\u002f\\u002f$name\"", "entity" to "$first&#46;$last", "unicode" to "\"$first\\u002e$last\"", "package" to "package $last.$first.stats").mapValues { it.value.toByteArray() }
        track(*forms.mapKeys { "docs/${it.key}" }.toList().toTypedArray(), "docs/clean" to "$first-$last https://lumen-os.net\n".toByteArray(Charsets.UTF_16LE))
        assertThat(red()).containsExactlyElementsIn(forms.keys.map { "docs/$it:1" + if (it.startsWith("utf16")) " (NUL bytes dropped)" else "" })
    }

    @Test fun aPathOrALinkNamesItInsideOfALongerWordToo() {
        track("docs/$name" to clean, "docs/$first/$last.txt" to clean, "docs/backup-$name-copy" to clean, "docs/old_$first/${last}_notes.txt" to clean, "docs/$first-$last.md" to clean)
        link("docs/link", "../backup-$name-copy")
        link("docs/other", "../$first-$last.md")
        git("add", "-A")
        assertThat(red()).containsExactly("docs/$name (path)", "docs/$first/$last.txt (path)", "docs/backup-$name-copy (path)", "docs/old_$first/${last}_notes.txt (path)", "docs/link (link target)")
    }

    @Test fun whatIsPackedIsOpened() {
        track("a/in.zip" to zip("lib/readme.txt" to word, "ok.txt" to clean), "a/name.zip" to zip("$name/readme.txt" to clean), "a/nested.zip" to zip("inner.jar" to zip("x/y.txt" to word)),
            "a/text.gz" to gzip(word), "a/tar.tgz" to gzip(ByteArray(512) + word + ByteArray(512)), "a/clean.zip" to zip("ok.txt" to clean), "a/clean.gz" to gzip(clean))
        assertThat(red()).containsExactly("a/in.zip!lib/readme.txt:1", "a/name.zip:1", "a/name.zip!$name/readme.txt (member name)", "a/nested.zip!inner.jar!x/y.txt:1", "a/text.gz!gunzip:1", "a/tar.tgz!gunzip:1")
    }

    @Test fun whatCannotBeSearchedIsRed() {
        track("a/x.xz" to byteArrayOf(0xfd.toByte(), 0x37, 0x7a, 0x58, 0x5a, 0, 1, 2), "a/x.zst" to byteArrayOf(0x28, 0xb5.toByte(), 0x2f, 0xfd.toByte(), 1), "a/broken.gz" to byteArrayOf(0x1f, 0x8b.toByte(), 8, 0, 1, 2, 3),
            "a/half.zip" to zip("ok.txt" to clean).copyOf(35), "a/deep.zip" to (1..5).fold(word) { inner, _ -> zip("d.zip" to inner) }, "a/ok.txt" to clean)
        val said = RetiredNames.inTree(tmp.toFile())
        assertThat(said.map { it.substringBefore(':') }).containsExactly("a/broken.gz", "a/deep.zip", "a/half.zip", "a/x.xz", "a/x.zst")
        assertThat(said.all { "its content cannot be searched, so it is not proven clean" in it }).isTrue()
    }

    @Test fun aFileThatCannotBeOpenedIsRed() {
        track("docs/a.md" to clean)
        val file = tmp.resolve("docs/a.md")
        Files.setPosixFilePermissions(file, emptySet())
        try {
            assumeFalse(Files.isReadable(file), "mode 000 does not stop this user, so the test would prove nothing")
            assertThat(RetiredNames.inTree(tmp.toFile()).single()).startsWith("docs/a.md: its content cannot be searched")
        } finally { Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-r--r--")) }
    }
}
