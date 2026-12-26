// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci

import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream

/**
 * What has no place in a file of a public repository, by its shape: a list of the real names would tell what it protects. A version of a stock has four
 * numbers too, so a public address is found only behind "://". No pattern may match its own text, because this file is read like every other one.
 */
private val shapes = linkedMapOf(
    "a private address" to Regex("""(?<![\w.])(?:10\.\d{1,3}|192\.168|172\.(?:1[6-9]|2\d|3[01])|169\.254|100\.(?:6[4-9]|[7-9]\d|1[01]\d|12[0-7]))(?:\.\d{1,3}){2}(?!\w|\.\d)|(?<![\w:])f[cd][0-9a-f]{2}:[0-9a-f:]*:[0-9a-f]+"""),
    "a private host" to Regex("""(?<![\w.-])[A-Za-z0-9-]+\.(?:lan|localdomain|home\.arpa|[a-z0-9-]+\.ts\.net)(?![\w-])|\b(?:ssh|scp|sftp|rsync)\s[^\n]*?[\w.-]+@[\w.-]+"""),
    "an address of a host" to Regex("""://(?!127\.0\.0\.1\b|0\.0\.0\.0\b)(?:\d{1,3}(?:\.\d{1,3}){3}\b|(?!localhost\b)[a-z0-9-]+(?:\.local|\.internal)?(?=[:/]))"""),
    "a home directory" to Regex("""(?<![\w.])/(?:(?:home|Users)/\w|private/tmp/[\w-]+/)"""),
    "a computer that only one person has" to Regex("""\b[Tt]he Mac\b"""),
    "a private key" to Regex("""-----BEGIN (?:[A-Z0-9]+ )*PRIVATE KEY|MC4CAQ[A]wBQYDK2Vw|BADANBgkqhkiG9w0BAQEFAAS[A-Za-z0-9+/]{16}"""),
    "a secret" to Regex("""\bgh[opsru]_[A-Za-z0-9]{30}|\bgithub_pat_\w{40}|\bglpat-[\w-]{20}|\bAKIA[0-9A-Z]{16}\b|\bAIza[\w-]{35}|\bxox[abprs]-[\w-]{20}|\btskey-[a-z]+-\w{10}|\b\d{8,10}:AA[\w-]{33}""" +
        """|(?i:password|passwd|passphrase|secret|api_?key|auth_?key|access_?token)["']?\s*[:=]\s*["'][^"'\s$<{]{8,}["']"""))

/** Addresses that belong to nobody: those of examples in documents (RFC 5737), and the one by which an Android emulator reaches its own computer. */
private val nobody = Regex("""(?:192\.0\.2|198\.51\.100|203\.0\.113)\.\d{1,3}|10\.0\.2\.2""")
private val keyFile = Regex("""(?:.*\.(?:pk8|jks|keystore|bks|p12|pfx|pem|key|kdbx|ovpn|env)|\.env|\.netrc|id_(?:rsa|ecdsa|ed25519))""")

/** A certificate or the public half of a key, whatever the name of its file. */
private val publicBlock = Regex("""-----BEGIN (?:CERTIFICATE|PUBLIC KEY)-----""")

private const val TABLE = "ci/private-words.tsv"

/**
 * Names that a maintainer does not want in here. No list in a public repository may tell them, not even as digests, because short names can be guessed. So Git ignores
 * the file, and without it nobody is asked. It has a salt in its first line and then the SHA-256 of salt and name, in small letters. A name with a hyphen is read
 * whole and in its parts.
 */
internal class PrivateNames(lines: List<String>) {
    private val salt = lines.first()
    private val digests = lines.drop(1).toSet()
    private val answers = ConcurrentHashMap<String, Boolean>()

    init { require(salt.length == 32 && digests.isNotEmpty() && digests.all { it.matches(Regex("[0-9a-f]{64}")) }) { "BLOCKED: $NAMES wants a salt and digests" } }

    /** The place of the first one in [text]. */
    fun firstIn(text: String): Int? = word.findAll(text).firstOrNull { match -> (listOf(match.value) + match.value.split('-', '_')).any { it.length in lengths && known(it.lowercase()) } }?.range?.first

    private fun known(name: String) = answers.computeIfAbsent(name) { HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest((salt + it).toByteArray())) in digests }

    companion object {
        const val NAMES = "ci/private-names.txt"
        private val lengths = 5..16
        private val word = Regex("[A-Za-z][A-Za-z0-9]*(?:[-_][A-Za-z0-9]+)*")
    }
}

/** A place that looks like a private one and is none: `file kind text reason` in [TABLE]. A row allows this text in this file and nothing else, and it goes when nothing needs it. */
internal data class Known(val file: String, val what: String, val text: String)

internal fun knownWords(table: Path): Set<Known> = knownWords(Files.readAllLines(table))
internal fun knownWords(lines: List<String>): Set<Known> = lines.filter { it.isNotBlank() && !it.startsWith("#") }.map { line ->
    val cells = line.split("\t")
    require(cells.size == 4 && cells.none(String::isBlank)) { "BLOCKED: $TABLE wants file, kind, text and reason: $line" }
    Known(cells[0], cells[1], cells[2])
}.toSet()

/** The first thing of every kind in [text], with its line. The words themselves are not repeated: the log of a run is public too. */
internal fun privateWords(text: String, allowed: (String, String) -> Boolean = { _, _ -> false }): List<String> =
    shapes.mapNotNull { (what, shape) ->
        shape.findAll(text).firstOrNull { !nobody.matches(it.value.removePrefix("://")) && !allowed(what, it.value) }
            ?.let { "$what in line ${text.take(it.range.first).count { c -> c == '\n' } + 1}" }
    }

/** The name of this computer, if nobody would write it by chance. Whoever builds here would otherwise find it in no pattern. */
private fun ownName(name: String): Regex? = name.trim().takeIf { it.length > 7 && '-' in it && it.any(Char::isDigit) }?.let { Regex("(?<![\\w-])${Regex.escape(it)}(?![\\w-])") }

/** [root] is the whole repository. The sources of other projects below `apps/third_party` are not ours to judge. */
internal fun privateFiles(root: Path, host: String, known: Set<Known>, guarded: PrivateNames?): List<String> {
    val own = ownName(host)
    val used = ConcurrentHashMap.newKeySet<Known>()
    val names = sourcesOf(root).filter { it != ".git" && !it.startsWith("apps/third_party/") } // .git: a file in a second work tree, with the place of the first one
    val found = names.parallelStream().flatMap { name ->
        val raw = Files.readAllBytes(root.resolve(name))
        val text = (if (name.endsWith(".gz")) GZIPInputStream(ByteArrayInputStream(raw)).use { it.readBytes() } else raw).toString(Charsets.ISO_8859_1)
        // The table itself has the text of each of its rows, and no other one.
        fun allowed(what: String, word: String) = if (name == "image-plan/$TABLE") known.any { it.what == what && it.text == word }
            else Known(name, what, word).let { it in known && (used.add(it) || it in used) }
        val key = keyFile.matches(name.substringAfterLast('/')) && !publicBlock.containsMatchIn(text) && !allowed("a key file", name.substringAfterLast('/'))
        val line = guarded?.firstIn(text)?.let { at -> text.take(at).count { it == '\n' } + 1 }
        (privateWords(text, ::allowed) + listOfNotNull(line?.let { "a name of ${PrivateNames.NAMES} in line $it" }, "the name of this computer".takeIf { own?.containsMatchIn(text) == true }, "a key file".takeIf { key }))
            .map { "$name: $it" }.stream()
    }.toList()
    return found.sorted() + (known - used).map { "$TABLE: nothing in ${it.file} needs its row for ${it.what} any more" }.sorted()
}

internal fun privateWordCases(root: Path) {
    // Each one is put together here, so the text of this file has none of them.
    val key = "-----BEGIN "
    val wrong = mapOf(
        "a private address" to listOf("10.1" + ".2.3", "see 192.168" + ".8.1.", "(172.20" + ".0.5)", "100.64" + ".0.4:22", "fd7a:" + "115c:a1e0::1"),
        "a private host" to listOf("builder" + ".lan", "nas.home" + ".arpa", "a.tail1234" + ".ts.net", "ssh" + " -p 22 me@somewhere"),
        "an address of a host" to listOf("http://8.8" + ".4.4/x", "https:/" + "/builder:8080", "http:/" + "/tv.local/"),
        "a home directory" to listOf("cd /home" + "/me/x", "\"/Users" + "/me\"", "at /private" + "/tmp/a-1/x"),
        "a computer that only one person has" to listOf("signed on the " + "Mac.", "The " + "Mac signs"),
        "a private key" to listOf(key + "PRIVATE KEY-----", key + "OPENSSH PRIVATE KEY-----", key + "PGP PRIVATE KEY BLOCK-----", "MC4CAQ" + "AwBQYDK2VwBCIE"),
        "a secret" to listOf("ghp" + "_" + "a1".repeat(18), "AKIA" + "ABCDEFGH01234567", "12345678:" + "AA" + "b".repeat(33), "password" + " = \"correct-horse\"", "'api_key'" + ": 'abcdefgh12'"))
    check(wrong.keys == shapes.keys)
    for ((what, texts) in wrong) for (text in texts) check(privateWords("one\n$text\n") == listOf("$what in line 2")) { "$what is not found, or as something else: case ${texts.indexOf(text)}" }
    val good = listOf("kd11cn 1.1.52.6", "org.gradle.api.internal.tasks", "https://docs.github.com/en/actions", "http://127.0.0.1:8765/", "http://localhost:80/", "actions/checkout@11bd71901bbe5b1630ceea73d27597364c9af683",
        "org/lumen/home/Manifest.java", key + "CERTIFICATE-----", "https://dl.google.com/android/repository/", "secret = secrets", "v6.10.0.1", "https://\$host/x")
    for (text in good) check(privateWords(text).isEmpty()) { "refused without a reason: $text" }
    for (text in listOf("http://192.0" + ".2.7:80/x", "at 198.51" + ".100.20", "-H 10.0" + ".2.2:8099")) check(privateWords(text).isEmpty()) { "refused without a reason: $text" }
    check(privateWords("see 10.0" + ".2.3").size == 1)
    val name = "nas" + ".lan"
    check(privateWords("a $name") { what, word -> what == "a private host" && word == name }.isEmpty() && privateWords("a $name b x$name") { _, word -> word == name }.size == 1)
    check(listOf("release.pk8", "id_ed25519", ".env").all(keyFile::matches) && listOf("order-key.gradle.kts", "KeyPaths.kt", "linux-amd64.lock").none(keyFile::matches))
    check(ownName("builder-7\n")?.containsMatchIn("on builder-7.") == true && ownName("builder-7")?.containsMatchIn("builder-70 my-builder-7") == false && listOf("localhost", "ubuntu-x", "").all { ownName(it) == null })

    val digest = { text: String -> HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.toByteArray())) }
    val made = PrivateNames(listOf("0".repeat(32), digest("0".repeat(32) + "some-name"), digest("0".repeat(32) + "writer")))
    check(made.firstIn("a me@some-name:~/x") == 5 && made.firstIn("by Writer-3") == 3 && made.firstIn("some name, awriter, some-names") == null)

    val found = privateFiles(root, Files.readString(Path.of("/proc/sys/kernel/hostname")), knownWords(Path.of(TABLE)),
        Path.of(PrivateNames.NAMES).takeIf(Files::exists)?.let { PrivateNames(Files.readAllLines(it)) })
    check(found.isEmpty()) { "BLOCKED: this has no place in a public repository, see CONTRIBUTING.md\n${found.joinToString("\n")}" }
}
