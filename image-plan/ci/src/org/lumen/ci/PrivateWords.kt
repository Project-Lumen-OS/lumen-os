// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci

import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat
import java.util.concurrent.ConcurrentHashMap

/**
 * What has no place in a file of a public repository, by its shape: a list of the real names would tell what it protects. A version of a stock has four
 * numbers too, so a public address is found only behind "://". No pattern may match its own text, because this file is read like every other one.
 */
internal val shapes = linkedMapOf(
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

/** A place that looks like a private one and is none: `file kind text reason` in private-words.tsv. A row allows this text in this file and nothing else, and it goes when nothing needs it. */
internal data class Known(val file: String, val what: String, val text: String)

internal fun knownWords(table: Path): Set<Known> = knownWords(Files.readAllLines(table))
internal fun knownWords(lines: List<String>): Set<Known> = lines.filter { it.isNotBlank() && !it.startsWith("#") }.map { line ->
    val cells = line.split("\t")
    require(cells.size == 4 && cells.none(String::isBlank)) { "BLOCKED: private-words.tsv wants file, kind, text and reason: $line" }
    Known(cells[0], cells[1], cells[2])
}.toSet()

/** The first thing of every kind in [text], with its line. The words themselves are not repeated: the log of a run is public too. */
internal fun privateWords(text: String, allowed: (String, String) -> Boolean = { _, _ -> false }): List<String> =
    shapes.mapNotNull { (what, shape) ->
        shape.findAll(text).firstOrNull { !nobody.matches(it.value.removePrefix("://")) && !allowed(what, it.value) }
            ?.let { "$what in line ${text.take(it.range.first).count { c -> c == '\n' } + 1}" }
    }
