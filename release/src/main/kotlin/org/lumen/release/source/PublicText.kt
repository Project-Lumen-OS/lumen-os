// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.source

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.ci.PrivateNames
import org.lumen.ci.privateWords
import org.lumen.release.Refused
import org.lumen.release.hex
import org.lumen.release.need
import org.lumen.release.sha256

/**
 * What says something about a person or a computer of the project, in a text that everybody will read: private addresses, home directories, keys and secrets by their shape (PrivateWords.kt of image-plan), addresses of
 * people, and what the list of one person has. That list lies outside of the repository, because it would tell what it protects, and short names could be guessed even out of their digests.
 */
class PublicText private constructor(private val own: List<Pair<Regex, String>>, private val tokens: Map<String, String>, /** `Name <address>`, whose commits may go out. */ val identities: Set<String>, private val names: PrivateNames?) {
    /** What is wrong with a text, by its kind and never by its words, for the answer may be read by others too. [allowed] knows a place that only looks like a private one, by its kind and its text. */
    fun personal(bytes: ByteArray, addresses: Boolean = true, allowed: (String, String) -> Boolean = { _, _ -> false }): List<String> {
        val text = bytes.toString(Charsets.ISO_8859_1)
        return privateWords(text, allowed) + listOfNotNull(
            "an e-mail address".takeIf { addresses && address.findAll(text).any { !nobody.matches(it.value) && identities.none { own -> own.endsWith("<${it.value}>") } } },
            "a name of ${PrivateNames.NAMES}".takeIf { names?.firstIn(text) != null }) + named(text)
    }

    /** What the list of this person knows in [text], a file of an image as well as a source. */
    fun named(text: String): List<String> {
        val words = if (tokens.isEmpty()) emptySet() else token.findAll(text).map { it.value }.flatMapTo(HashSet()) { word -> listOf(word) + word.split('_').filter { it.length >= 6 } }
        return own.filter { (shape, _) -> shape.containsMatchIn(text) }.map { it.second } + words.mapNotNull { tokens[sha256(it.toByteArray(Charsets.ISO_8859_1)).hex()] }.distinct().sorted()
    }

    companion object {
        /** No text that goes out is longer. */
        const val MOST = 5L shl 20
        private val token = Regex("[A-Za-z0-9_]{6,}")
        /** It begins only where a word begins and gives none of it back, so that a file with one line of millions of letters takes no hours. */
        private val address = Regex("(?<![A-Za-z0-9._%+-])[A-Za-z0-9._%+-]++@[A-Za-z][A-Za-z0-9-]*(?:\\.[A-Za-z0-9-]+)*\\.[A-Za-z]{2,}\\b")
        /** Those that belong to nobody, and what only looks like one: a compiled file as Android calls it, a label of Kotlin, a made-up name of a test. */
        private val nobody = Regex("apex@com\\.android\\.[a-z.]+|javalib@[a-z0-9-]+\\.jar|libaudiohal@aidl\\.so|android@android\\.com|android-wifi-team@google\\.com|[^@]+@users\\.noreply\\.github\\.com|[^@]+@example\\.(?:com|org)|" +
            "[^@]+@evil\\.example|\\w+@stats\\.lumen-os\\.net|d@e\\.ttf|(?:this|super|return|break|continue)@[\\w.]+")
        private const val LIST = ".config/lumen/personal_patterns"

        fun of(root: Path, home: Path = Path.of(System.getProperty("user.home"))): PublicText {
            val names = root.resolve("image-plan/${PrivateNames.NAMES}").takeIf(Files::isRegularFile)?.let { PrivateNames(Files.readAllLines(it)) }
            return home.resolve(LIST).takeIf(Files::isRegularFile).let { file -> read(file?.let(Files::readAllLines).orEmpty(), names, Path.of("/proc/sys/kernel/hostname").takeIf(Files::isReadable)?.let(Files::readString).orEmpty()) }
        }

        /** The name of this computer, if nobody would write it by chance. Whoever builds here would otherwise find it in no pattern. */
        private fun named(host: String): Pair<Regex, String>? = host.trim().takeIf { it.length > 7 && '-' in it && it.any(Char::isDigit) }?.let { Regex("(?<![\\w-])${Regex.escape(it)}(?![\\w-])") to "the name of this computer" }

        /**
         * The list of one person: a pattern in a line, `!commit-identity<TAB>Name <address>`, or `!token-sha256<TAB>digest<TAB>what it is` for a name that not even this list says. Bytes are compared, so a name
         * in another alphabet is written as it is.
         */
        internal fun read(lines: List<String>, names: PrivateNames? = null, host: String = ""): PublicText {
            val said = lines.withIndex().filter { (_, line) -> line.isNotBlank() && !line.trimStart().startsWith("#") }.map { (index, line) -> index + 1 to line.split('\t') }
            fun of(word: String) = said.filter { it.second[0] == word }.map { (number, cells) -> cells.getOrNull(1)?.trim()?.ifEmpty { null } ?: throw Refused("~/$LIST:$number has nothing behind $word") }
            val tokens = said.filter { it.second[0] == TOKEN }.associate { (_, cells) -> cells.getOrElse(1) { "" }.trim().lowercase() to cells.getOrElse(2) { "" }.trim().ifEmpty { "a name of the list ~/$LIST" } }
            need(tokens.keys.all { Regex("[0-9a-f]{64}").matches(it) }) { "~/$LIST has a $TOKEN without a digest" }
            val own = said.filter { !it.second[0].startsWith("!") }.map { (number, cells) -> Regex(cells[0].trim().toByteArray().toString(Charsets.ISO_8859_1)) to "a pattern of the list ~/$LIST, line $number" }
            return PublicText(own + listOfNotNull(named(host)), tokens, of(IDENTITY).toSet(), names)
        }

        private const val IDENTITY = "!commit-identity"
        private const val TOKEN = "!token-sha256"
    }
}
