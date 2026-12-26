// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.source

import java.io.DataInputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.interfaces.RSAPrivateCrtKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.RSAPublicKeySpec
import java.util.function.BiFunction
import java.util.zip.GZIPInputStream
import kotlin.concurrent.thread
import org.lumen.ci.Known
import org.lumen.ci.knownWords
import org.lumen.imageplan.imagepolicy.ImagePolicy
import org.lumen.release.Refused
import org.lumen.release.hex
import org.lumen.release.need
import org.lumen.release.sha256

/** What may lie in the public repository. The guard `guardSource` asks it of the checkout, and `prePush` of everything that a push would bring there, also of a file that a later commit takes away again. */
class PublicSource(private val root: Path, private val text: PublicText = PublicText.of(root), private val licences: Licences = Licences(root)) {
    private val policy = ImagePolicy.load { Files.readAllBytes(root.resolve(it)) }
    private val known: Set<Known> = knownWords(root.resolve(TABLE))
    /** The SHA-256 of the private keys of the project and of their public halves. A list of this computer, like the one of [PublicText]. */
    private val keys: Set<String> = Path.of(System.getProperty("user.home"), ".config/lumen/key_hashes").takeIf(Files::isRegularFile)?.let(Files::readAllLines).orEmpty().map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }.toSet()

    /** Everything that is wrong with the file [name] of the repository. */
    fun wrong(name: String, bytes: ByteArray): List<String> = wrong(name, bytes, known)

    private fun wrong(name: String, bytes: ByteArray, known: Set<Known>): List<String> = buildList {
        val key = privateKey(bytes)
        val test = key == TEST_KEY
        if (never.containsMatchIn(name) || keyFolder(name)) add("a place of which nothing is published")
        if (keyFile.containsMatchIn(name) && !test && Known(name, "a key file", name.substringAfterLast('/')) !in known) add("a key file, and not the test key of Android")
        if (key != null && !test) add("a private key, whatever its name")
        if (sha256(bytes).hex() in keys || key in keys) add("a key of the project")
        if (binary.containsMatchIn(name) && !allowed.containsMatchIn(name)) add("a program, an image or an archive. What the build needs from outside stands in inputs.lock")
        if (bytes.size > PublicText.MOST) add("${bytes.size} bytes, more than 5 MiB")
        if (bytes.begins(0, "7f454c46")) add("a program")
        if (!madeUp.matches(name) && (bytes.begins(0, "3aff26ed") || bytes.begins(1024, "e2e1f5e0") || bytes.begins(1080, "53ef"))) add("an image of a file system")
        policy.device(sha256(bytes).hex())?.let { add("a file of a manufacturer: $it") }
        addAll(text.personal(licences.withoutNames(name, if (name.endsWith(".gz")) GZIPInputStream(bytes.inputStream()).use { it.readAllBytes() } else bytes), addresses = !licenceText.matches(name)) { what, word -> if (name == TABLE) known.any { it.what == what && it.text == word } else Known(name, what, word) in known })
        addAll(licences.wrong(name, bytes).map { "licence: $it" })
    }

    /** What is wrong with a commit or a tag as git keeps it: whose it is, and what its message says. The identity itself is not repeated. [known] are those that the other side has already. */
    fun wrongCommit(raw: ByteArray, known: Set<String> = emptySet()): List<String> {
        val all = raw.decodeToString()
        val people = all.substringBefore("\n\n").lines().map { it.substringBefore(' ') to it.substringAfter(' ').replace(Regex(" \\d+ [+-]\\d{4}$"), "") }.filter { it.first in setOf("author", "committer", "tagger") }
        return people.filter { (_, who) -> !Regex("[^<>]*<[^<>@\\s]+@users\\.noreply\\.github\\.com>").matches(who) && who !in text.identities && who !in known }.map { "its ${it.first} is neither an address of GitHub that nobody reads (x@users.noreply.github.com) nor one that has a commit there already: git config user.email, then git commit --amend --reset-author" } +
            text.personal(all.substringAfter("\n\n", "").toByteArray()).map { "its message: $it" }
    }

    /** The files of the checkout that git knows or would take. */
    fun checkout(): List<String> = Git(root).run("ls-files", "-z", "--cached", "--others", "--exclude-standard").decodeToString().split('\u0000').filter { it.isNotEmpty() && Files.isRegularFile(root.resolve(it)) && !Files.isSymbolicLink(root.resolve(it)) }.distinct().sorted()
        .also { names -> need(names.isNotEmpty()) { "$root has no files" } }.parallelStream().flatMap { name -> wrong(name, Files.readAllBytes(root.resolve(name))).map { "$name: $it" }.stream() }.toList() + licences.missing() +
        known.filterNot { row -> root.resolve(row.file).let { it.fileName.toString() == row.text && Files.exists(it) || Files.exists(it) && row.text in Files.readString(it, Charsets.ISO_8859_1) } }.map { "$TABLE: nothing in ${it.file} needs its row for ${it.what} any more" }

    /**
     * What [refs] would bring, the lines that git gives a hook before a push: `<local ref> <local commit> <remote ref> <remote commit>`. [to] is the name of the remote. Whoever has a commit there has shown
     * his address already and can go on with it: a maintainer on any computer, and the commits of others that somebody brings into his fork.
     */
    fun push(refs: List<String>, to: String = ""): List<String> {
        val git = Git(root)
        val none = "0".repeat(40)
        /** The name of a file, nothing for a commit or a tag. */
        val names = linkedMapOf<String, String>()
        val met = HashSet<String>()
        fun people(vararg there: String) { met += git.run("log", "--format=%an <%ae>%n%cn <%ce>", *there).decodeToString().lines() }
        if (to.isNotEmpty() && git.run("for-each-ref", "--count=1", "refs/remotes/$to").isNotEmpty()) people("--remotes=$to")
        for ((_, ours, _, theirs) in refs.filter { it.isNotBlank() }.map { line -> line.trim().split(' ').also { need(it.size == 4) { "no line of a push: $line" } } }) {
            if (ours == none) continue
            names[ours] = "" // a tag with a message is an object of its own, which rev-list does not name
            if (theirs != none) people(theirs)
            val range = if (theirs == none) listOf(ours, "--not", "--remotes") else listOf(ours, "--not", theirs)
            for (line in git.run("rev-list", "--objects", *range.toTypedArray()).decodeToString().lines().filter { it.isNotEmpty() }) names.putIfAbsent(line.substringBefore(' '), line.substringAfter(' ', ""))
        }
        // A file of an earlier commit is held to the table of its time, whose row may have gone with it.
        val then = known.toMutableSet()
        git.objects(names.filterValues { it == TABLE }.keys) { _, _, bytes -> then += knownWords(bytes.decodeToString().lines()) }
        return buildList {
            git.objects(names.keys) { id, kind, bytes ->
                when (kind) {
                    "blob" -> addAll(wrong(names.getValue(id), bytes, then).map { "${names[id]} (${id.take(12)}): $it" })
                    "commit", "tag" -> addAll(wrongCommit(bytes, met).map { "$kind ${id.take(12)}: $it" })
                }
            }
        }
    }

    private fun ByteArray.begins(at: Int, hex: String) = size >= at + hex.length / 2 && copyOfRange(at, at + hex.length / 2).hex() == hex

    private companion object {
        const val TABLE = "image-plan/ci/private-words.tsv"
        val never = Regex("^(?:backup|logs|research|build|out)/|(?:^|/)c2store/|(?:^|/)vendor_dump/|(?:^|/)\\.lumen-keys(?:/|$)|(?:^|/)blobs[^/]*\\.img$")
        val keyFile = Regex("\\.(?:pk8|p12|pfx|jks|bks|keystore|key|kdbx|ovpn|env)$|(?:^|/)(?:\\.netrc|id_(?:rsa|ecdsa|ed25519))$", RegexOption.IGNORE_CASE)
        val binary = Regex("\\.(?:img|img\\.xz|tar|tgz|zip|apk|apex|capex|so|odex|vdex|oat|art|jar|bin)$", RegexOption.IGNORE_CASE)
        /** The wrapper of Gradle, and the start animation, which is our own work. */
        val allowed = Regex("(?:^|/)gradle-wrapper\\.jar$|^platform/image/bootanimation\\.zip$")
        /** Images of a few made-up files, which a test reads. */
        val madeUp = Regex("release/src/test/resources/images/[a-z]+\\.erofs")
        /** A licence of somebody else stays as it is, with the addresses of its authors. */
        val licenceText = Regex("lineage/licences/[a-z0-9-]+\\.txt")
        /** The SHA-256 of the public half of the one private key that may lie here: the platform key of AOSP, which Android publishes itself. */
        const val TEST_KEY = "3d3df7dc9bf26e02d4cd76256d41d45e41a4dedebe7feb95c40e3697681be8a7"

        /** A folder named keys holds keys, but for the published certificates, and unless it is a package of a program. */
        fun keyFolder(name: String): Boolean = Regex("(?:^|/)keys/(?!public/|README)").find(name)?.let { !Regex("(?:^|/)(?:src|test|stubs)/").containsMatchIn(name.substring(0, it.range.first + 1)) } == true

        /** The SHA-256 of the public half if [bytes] are a private key in DER, any text for one whose public half cannot be worked out here, null for everything else. */
        fun privateKey(bytes: ByteArray): String? {
            if (bytes.size !in 32..KEY || bytes[0].toInt() != 0x30) return null
            val (from, length) = length(bytes, 1) ?: return null
            if (from + length != bytes.size || bytes.size < from + 3) return null
            try {
                val key = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(bytes)) as? RSAPrivateCrtKey
                if (key != null) return sha256(KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(key.modulus, key.publicExponent)).encoded).hex()
            } catch (_: GeneralSecurityException) { }
            // The older forms, those of another kind of key and an encrypted one: a small number first and then a number, a key or its kind, or the way in which it is encrypted.
            val first = bytes[from].toInt()
            val (inside, count) = length(bytes, from + 1) ?: return null
            val next = bytes.getOrNull(inside + count)?.toInt() ?: return null
            val form = first == 0x02 && count == 1 && bytes[inside].toInt() in 0..1 && next in setOf(0x02, 0x04, 0x30)
            val encrypted = first == 0x30 && next == 0x04 && bytes.copyOfRange(inside, minOf(inside + 12, bytes.size)).hex().contains("2a864886f70d01")
            return if (form || encrypted) "a key of another kind" else null
        }

        /** Where the content of a value of DER begins and how long it is. */
        private fun length(bytes: ByteArray, at: Int): Pair<Int, Int>? {
            val first = (bytes.getOrNull(at) ?: return null).toInt() and 0xff
            if (first < 128) return at + 1 to first
            val more = first and 0x7f
            if (more !in 1..3 || at + more >= bytes.size) return null
            return at + 1 + more to (1..more).fold(0) { all, i -> (all shl 8) or (bytes[at + i].toInt() and 0xff) }
        }
        private const val KEY = 16 shl 10
    }
}

/** git in one checkout. */
internal class Git(private val root: Path) {
    fun run(vararg words: String): ByteArray {
        val process = ProcessBuilder(listOf("git", "-C", "$root") + words).redirectError(ProcessBuilder.Redirect.INHERIT).start()
        process.outputStream.close()
        val said = process.inputStream.use { it.readAllBytes() }
        need(process.waitFor() == 0) { "git ${words.take(2).joinToString(" ")} ended with ${process.exitValue()}" }
        return said
    }

    /** Gives each of [ids] with its kind and its content to [use], all of them out of one process. */
    fun objects(ids: Collection<String>, use: (id: String, kind: String, bytes: ByteArray) -> Unit) {
        val process = ProcessBuilder("git", "-C", "$root", "cat-file", "--batch").redirectError(ProcessBuilder.Redirect.INHERIT).start()
        val ask = thread { process.outputStream.bufferedWriter().use { out -> ids.forEach { out.write("$it\n") } } }
        DataInputStream(process.inputStream.buffered()).use { all ->
            for (id in ids) {
                val head = generateSequence { all.readByte().toInt().takeIf { it != '\n'.code } }.map(Int::toChar).joinToString("").split(' ')
                need(head.size == 3 && head[0] == id) { "git knows no object $id" }
                use(id, head[1], ByteArray(head[2].toInt()).also(all::readFully))
                all.readByte()
            }
        }
        ask.join()
        need(process.waitFor() == 0) { "git cat-file ended with ${process.exitValue()}" }
    }
}

/** The tasks about the sources: `checkout` asks every file, `push` the name of the remote and the lines of a hook, and `notices` writes the files about the licences. */
class SourceSteps : BiFunction<File, List<String>, List<String>> {
    override fun apply(root: File, words: List<String>): List<String> = try {
        when (words.first()) {
            "checkout" -> PublicSource(root.toPath()).checkout()
            "push" -> PublicSource(root.toPath()).run { push(words.drop(2).flatMap { it.lines() }, words[1]) + checkout() }
            "notices" -> emptyList<String>().also { Licences(root.toPath()).write() }
            else -> throw Refused("there is no step ${words.first()}")
        }.map { "BLOCKED $it" }
    } catch (refused: Refused) { listOf("${refused.message}") }
}
