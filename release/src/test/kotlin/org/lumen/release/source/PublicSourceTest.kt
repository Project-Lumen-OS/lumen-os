// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.source

import com.google.common.truth.Truth.assertThat
import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyPairGenerator
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.release.Checkout
import org.lumen.release.hex
import org.lumen.release.refusal
import org.lumen.release.sha256

/** Words that nobody may publish are put together here, so that this file has none of them. */
class PublicSourceTest {
    @TempDir lateinit var dir: Path
    private val name = "Some" + "body Else"
    private val text = PublicText.read(listOf("# a remark", "", "secret-place", "!commit-identity\tA Person <person@somewhere" + ".org>", "!token-sha256\t${sha256("hiddenname".toByteArray()).hex()}\ta name that not even the list says"))
    private val source = PublicSource(Checkout.root, text)
    private fun wrong(file: String, bytes: ByteArray) = source.wrong(file, bytes)
    private fun wrong(file: String, text: String) = wrong(file, text.toByteArray())

    @Test fun `what belongs to a person is named by its kind`() {
        assertThat(wrong("docs/x.md", "a word for everybody\n")).isEmpty()
        for ((words, kind) in listOf("see 192.168" + ".1.7" to "a private address", "in /Users" + "/me/x" to "a home directory", "at /private" + "/tmp/a/b" to "a home directory", "ask someone@somewhere" + ".org" to "an e-mail address",
            "the secret-place" to "a pattern of the list", "my_hiddenname" to "a name that not even the list says", "-----BEGIN RSA " + "PRIVATE KEY-----" to "a private key")) {
            val said = wrong("docs/x.md", "one\n$words\n")
            assertThat(said.single()).contains(kind)
            assertThat(said.single()).doesNotContain(words)
        }
        for (words in listOf("person@somewhere" + ".org", "x@users.noreply.github.com", "you@example.com", "super@Name.close()")) assertThat(wrong("docs/x.md", words)).isEmpty()
        // A computer whose name nobody writes by chance, also inside of a packed file.
        val host = PublicSource(Checkout.root, PublicText.read(emptyList(), host = "builder-7\n"))
        val packed = java.io.ByteArrayOutputStream().also { to -> java.util.zip.GZIPOutputStream(to).use { it.write("made on builder-7.".toByteArray()) } }.toByteArray()
        for (bytes in listOf("made on builder-7.".toByteArray(), packed)) assertThat(host.wrong(if (bytes === packed) "docs/x.dat.gz" else "docs/x.dat", bytes)).containsExactly("the name of this computer")
        assertThat(host.wrong("docs/x.dat", "builder-70 my-builder-7".toByteArray())).isEmpty()
        // The licences of others keep the addresses of their authors.
        assertThat(wrong("lineage/licences/some.txt", "someone@somewhere" + ".org")).isEmpty()
    }

    @Test fun `a list with a damaged line is refused`() {
        for (line in listOf("!commit-identity", "!token-sha256\tnothing")) assertThat(refusal { PublicText.read(listOf(line)) }).contains("personal_patterns")
    }

    @Test fun `no key goes out but the one that Android publishes`() {
        val test = Files.readAllBytes(Checkout.root.resolve("apps/sdk/testkeys/platform.pk8"))
        assertThat(wrong("apps/sdk/testkeys/platform.pk8", test)).isEmpty()
        val pairs = listOf("RSA" to 2048, "EC" to 256).map { (kind, size) -> KeyPairGenerator.getInstance(kind).apply { initialize(size) }.generateKeyPair().private.encoded }
        for (key in pairs) assertThat(wrong("docs/harmless.dat", key)).containsExactly("a private key, whatever its name")
        // PKCS #1, which is what stands inside of the other form
        assertThat(wrong("docs/harmless.dat", pairs[0].copyOfRange(26, pairs[0].size))).containsExactly("a private key, whatever its name")
        for (name in listOf("x/ota.key", "x/.netrc", "id_ed25519", "x/.env")) assertThat(wrong(name, "neutral")).containsExactly("a key file, and not the test key of Android")
        assertThat(wrong("x/keys/ota.pem", "neutral")).containsExactly("a place of which nothing is published")
        for (good in listOf("keys/public/x.pem", "apps/x/src/org/lumen/keys/names.txt")) assertThat(wrong(good, "neutral")).isEmpty()
    }

    @Test fun `no program, image or file of a manufacturer goes out`() {
        fun begins(at: Int, hex: String) = ByteArray(2048).also { java.util.HexFormat.of().parseHex(hex).copyInto(it, at) }
        for ((bytes, kind) in listOf(begins(0, "7f454c46") to "a program", begins(0, "3aff26ed") to "an image of a file system", begins(1024, "e2e1f5e0") to "an image of a file system", begins(1080, "53ef") to "an image of a file system")) assertThat(wrong("docs/x.dat", bytes)).containsExactly(kind)
        for (file in listOf("x/y.apk", "x/y.IMG", "x/y.so")) assertThat(wrong(file, "neutral").single()).contains("a program, an image or an archive")
        assertThat(wrong("gradle/wrapper/gradle-wrapper.jar", "neutral")).isEmpty()
        assertThat(wrong("x/big.txt", ByteArray((5 shl 20) + 1) { 'x'.code.toByte() }).single()).contains("more than 5 MiB")
        for (file in listOf("logs/x.txt", "a/vendor_dump/x.txt", "backup/x")) assertThat(wrong(file, "neutral")).containsExactly("a place of which nothing is published")
    }

    @Test fun `a push is asked for every file that it brings, and for whose commits they are`() {
        val licences = Checkout.root.resolve("LICENSES/parts.toml")
        val repo = Files.createDirectories(dir.resolve("repo"))
        fun git(vararg words: String): String {
            val process = ProcessBuilder(listOf("git", "-C", "$repo", "-c", "user.name=A Person", "-c", "user.email=${mail}") + words).redirectErrorStream(true).start()
            return process.inputStream.readAllBytes().decodeToString().trim().also { check(process.waitFor() == 0) { it } }
        }
        git("init", "-q")
        for (name in listOf("image-plan/ci/private-words.tsv", "image-plan/policy/rules.tsv", "image-plan/policy/exceptions.tsv", "image-plan/policy/packages.tsv", "image-plan/policy/device_files.tsv", "devices/_image/bare_apps.tsv") + lists)
            Files.copy(Checkout.root.resolve(name), repo.resolve(name).also { Files.createDirectories(it.parent) })
        Files.copy(licences, repo.resolve("LICENSES/parts.toml").also { Files.createDirectories(it.parent) })
        Files.writeString(repo.resolve("NOTICE"), "Required Notice: Copyright (c) 2026 $name (https://example.com)\n")
        fun commit(message: String, file: String, text: String?): String {
            repo.resolve(file).let { if (text == null) Files.delete(it) else Files.writeString(it, text) }
            git("add", "-A"); git("commit", "-q", "-m", message)
            return git("rev-parse", "HEAD")
        }
        val first = commit("One", "a.txt", "neutral\n")
        val push = PublicSource(repo, text)
        val none = "0".repeat(40)
        fun ask(ours: String, theirs: String) = push.push(listOf("refs/heads/x $ours refs/heads/x $theirs"))
        assertThat(ask(first, none)).isEmpty()
        val second = commit("Two", "b.txt", "the secret-place\n")
        val third = commit("Three", "b.txt", null) // it is gone from the files, and would still go out
        assertThat(ask(third, first).single()).startsWith("b.txt (")
        assertThat(ask(third, second)).isEmpty()
        assertThat(ask(none, second)).isEmpty() // a branch is deleted
        assertThat(ask(commit("About the secret-place", "c.txt", "x\n"), third).single()).contains("its message: a pattern of the list")
        // A made-up address with its row in the table, and then both of them go.
        val table = repo.resolve("image-plan/ci/private-words.tsv")
        val rows = Files.readString(table)
        val before = git("rev-parse", "HEAD")
        Files.writeString(table, "${rows}e.txt\ta private address\t192.168" + ".1.7\ta made-up address\n")
        commit("With a row", "e.txt", "see 192.168" + ".1.7\n")
        Files.writeString(table, rows)
        assertThat(ask(commit("Without it", "e.txt", null), before)).isEmpty()
        mail = "stranger@somewhere" + ".org"
        val fifth = commit("Five", "d.txt", "x\n")
        val said = ask(fifth, git("rev-parse", "HEAD~1"))
        assertThat(said).hasSize(2)
        assertThat(said[0]).contains("its author is neither")
        assertThat(said.toString()).doesNotContain("stranger")
        assertThat(refusal { push.push(listOf("no line")) }).contains("no line of a push")

        // Without a list of this person: an address that nobody has seen there is refused, and one that has a commit there goes on, whoever sends it.
        val bare = PublicSource(repo, PublicText.read(emptyList()))
        fun send(ours: String, theirs: String, to: String = "") = bare.push(listOf("refs/heads/x $ours refs/heads/x $theirs"), to)
        mail = "person@somewhere" + ".org"
        val sixth = commit("Six", "f.txt", "x\n")
        assertThat(send(first, none).filter { "its author is neither" in it }).hasSize(1)
        assertThat(send(sixth, fifth)).isEmpty()
        assertThat(send(sixth, none, "fork").toString()).contains("its author is neither")
        // A new branch: what the remote has is known by its branches here.
        git("update-ref", "refs/remotes/fork/main", first)
        assertThat(send(sixth, none, "fork").single { "its author" in it }).contains(fifth.take(12))
        assertThat(send(sixth, none, "other").count { "its author" in it }).isGreaterThan(1)
    }
    private var mail = "person@somewhere" + ".org"
    private val lists = Files.readAllLines(Checkout.root.resolve("image-plan/policy/device_files.tsv")).filter { it.startsWith("list\t") }.map { it.split('\t')[1] }
}

class LicencesTest {
    @TempDir lateinit var dir: Path
    private val own = "SPDX-License-" + "Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0"
    private val apache = "SPDX-License-" + "Identifier: Apache-2.0"
    private val android = "/*\n * Copyright (C) 2019 The Android Open " + "Source Project\n */\npackage a;\n"
    private val licences = Licences(Checkout.root)
    private fun wrong(name: String, text: String) = licences.wrong(name, text.toByteArray()).joinToString("\n")

    @Test fun `our own files say so, and those of others do not`() {
        assertThat(wrong("apps/x/src/A.java", "// $own\npackage a;\n")).isEmpty()
        assertThat(wrong("apps/x/src/A.java", "package a;\n")).contains("without the line SPDX")
        assertThat(wrong("apps/x/x.json", "{}")).isEmpty() // only a source needs it
        assertThat(wrong("apps/x/x.json", "{\"_comment\": \"$own. Lumen\"}")).isEmpty() // the full stop is none of it
        assertThat(wrong("tools/x.py", "# $apache\nx=1\n")).contains("a file of ours that names Apache-2.0")
        assertThat(wrong("apps/x/src/A.java", "// $own\n// Licensed under the " + "Apache License, Version 2.0.\n")).contains("still speaks of the Apache License")
        // Whoever wrote it, said it or lies where upstream lies.
        for ((name, text) in listOf("apps/x/src/B.java" to android, "apps/keyboard/src/com/android/inputmethod/leanback/K.java" to "package a;\n", "apps/core/lumen-icons/res/drawable/lumen_ic_wifi.xml" to "<vector/>", "apps/airplay/src/org/lumen/airplay/A.java" to "package a;\n")) {
            assertThat(wrong(name, text)).isEmpty()
            assertThat(wrong(name, "// $own\n$text")).contains("and carries ours")
        }
        assertThat(wrong("apps/keyboard/src/org/lumen/keyboard/K.java", "package a;\n")).contains("without the line SPDX")
    }

    @Test fun `the names of the holder stand only where they have to`() {
        val holder = Regex("Copyright \\(c\\) \\d{4} (.+) \\(https").find(Checkout.text("NOTICE"))!!.groupValues[1]
        fun left(name: String, text: String) = licences.withoutNames(name, text.toByteArray()).decodeToString()
        assertThat(left("NOTICE", "by $holder.")).isEqualTo("by .")
        assertThat(left("docs/x.md", "by $holder.")).isEqualTo("by $holder.")
        assertThat(left("README.md", "$holder\n<!-- licence:begin -->\n$holder\n<!-- licence:end -->\n")).isEqualTo("$holder\n<!-- licence:begin -->\n\n<!-- licence:end -->\n")
    }

    @Test fun `the notices of others are made of the files that are there`() {
        for (name in listOf("LICENSE", "NOTICE", "TRADEMARKS.md", "LICENSES/parts.toml", "LICENSES/Apache-2.0.txt", "LICENSES/ISC-Lucide.txt")) Files.copy(Checkout.root.resolve(name), dir.resolve(name).also { Files.createDirectories(it.parent) })
        check(ProcessBuilder("git", "init", "-q", "$dir").start().waitFor() == 0)
        val small = Licences(dir)
        assertThat(small.missing().single()).contains("THIRD_PARTY_NOTICES.md")
        small.write()
        assertThat(small.missing()).isEmpty()
        Files.writeString(dir.resolve("apps/x/B.java").also { Files.createDirectories(it.parent) }, android)
        assertThat(small.missing().single()).contains("./gradlew notices")
        small.write()
        assertThat(Files.readString(dir.resolve("THIRD_PARTY_NOTICES.md"))).contains("  - `apps/x/`")
        Files.delete(dir.resolve("TRADEMARKS.md"))
        Files.writeString(dir.resolve("LICENSE"), "Another one\n")
        assertThat(small.missing()).hasSize(2)
        Files.writeString(dir.resolve("NOTICE"), "nothing\n")
        assertThat(Licences(dir).missing().joinToString()).contains("no line \"Required Notice")
    }
}
