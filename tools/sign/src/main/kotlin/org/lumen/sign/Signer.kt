// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sign

import com.google.gson.JsonElement
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.PosixFilePermissions
import kotlin.system.exitProcess

/**
 * The program of the computer that has the keys. A person starts it there, or a timer of that computer with the word watch. It is one jar, and the task signerArchive packs it with what lies beside it: apex-tools/ with the programs of AOSP for a
 * module, and module-keys/ with the public AOSP keys of the modules.
 *
 *     java -jar signer.jar HOST:HANDOVER --keys DIR --work DIR [--check] [NAME ...]    answers what a build computer asks ([Handover]), all of it or the questions with a NAME
 *     java -jar signer.jar HANDOVER --keys DIR [--check] [NAME ...]                    the same in a folder of this computer
 *     java -jar signer.jar watch [HOST:]HANDOVER --keys DIR --work DIR                 one look for a timer: answers what the owner has pressed the button for on GitHub ([Watch], [Proof]) and nothing else
 *     java -jar signer.jar new-keys MODEL --keys DIR --certs DIR                       makes the keys of a new model, once, and lays the certificates into --certs
 *     java -jar signer.jar new-keys MODEL --keys DIR --certs DIR MODULE ...            makes the keys of these modules of it, where they lack them
 *
 * With --check it stops before the first signature. BUILD_TOOLS names the build-tools 36.0.0 of Android, without it they are in ~/tools/build-tools-36.0.0.
 */
internal object Signer {
    /** The folder of the jar. */
    val home: Path = Path.of(Signer::class.java.protectionDomain.codeSource.location.toURI()).toAbsolutePath().parent
    private val user = Path.of(System.getProperty("user.home"))
    private const val USAGE = "usage: signer.jar ([HOST:]HANDOVER --keys DIR [--work DIR] [--check] [NAME ...] | watch [HOST:]HANDOVER --keys DIR --work DIR | new-keys MODEL --keys DIR --certs DIR [MODULE ...])"

    /** What stands behind the name of the program: folders by their options, --check, and the other words. */
    private class Call(args: List<String>) {
        private val folders = mutableMapOf<String, String>()
        val check = "--check" in args
        val words: List<String>

        init {
            val rest = (args - "--check").iterator()
            words = buildList { for (word in rest) if (word in setOf("--keys", "--work", "--certs") && rest.hasNext()) folders[word] = rest.next() else add(word) }
            need(words.isNotEmpty() && words.none { it.startsWith("-") }) { USAGE }
        }

        fun folder(option: String): Path = Path.of((folders[option] ?: throw Refused("$option is missing. $USAGE")).replaceFirst(Regex("^~(?=/|$)"), "$user")).toAbsolutePath().normalize()
    }

    /** True if nothing was refused. */
    fun run(args: List<String>): Boolean = Call(args).let { call -> when (call.words.first()) { "new-keys" -> newKeys(call, call.words.drop(1)); "watch" -> watch(call, call.words.drop(1)); else -> answer(call, call.words) } }

    private fun newKeys(call: Call, words: List<String>): Boolean {
        need(words.isNotEmpty()) { USAGE }
        val (new, certificates) = NewKeys(call.folder("--keys")) to call.folder("--certs")
        (if (words.size == 1) new.model(words[0], certificates) else new.modules(words[0], words.drop(1), certificates)).forEach(::println)
        return true
    }

    /** A person answers all questions of the folder, or those with the names behind it. */
    private fun answer(call: Call, words: List<String>): Boolean {
        val work = if (isFar(words.first())) work(call) else null
        return alone(work, watch = false) { Desk(call, words.first(), work).run { answers().answer(words.drop(1), call.check, far) } }
    }

    /** A timer lets the program look once, see [Watch]. */
    private fun watch(call: Call, words: List<String>): Boolean {
        need(words.size == 1 && !call.check) { USAGE }
        val work = work(call)
        return alone(work, watch = true) {
            val desk = Desk(call, words.single(), work)
            val pages = HashMap<String, JsonElement?>()
            quiet(work.resolve("line-broken")) {
                Watch(desk.place, Proof({ path -> pages.getOrPut(path) { publicPage(path) } }, bytes = ::publicBytes, platform = desk::platform), work.resolve("notes")).look(desk.far) { names, approved, refused -> desk.answers(approved, refused).answer(names, false, desk.far) }
            }
        }
    }

    private fun isFar(handover: String) = ':' in handover
    /** Nobody else may look into this folder. */
    private fun work(call: Call): Path = Files.createDirectories(call.folder("--work"), PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")))

    /** The questions in [handover], here or on another computer, with the keys and the programs that answer them. */
    private class Desk(call: Call, handover: String, work: Path?) {
        private val keys = call.folder("--keys")
        val far = if (isFar(handover)) FarPlace(handover, work!!) else null
        private val root = far?.here ?: Path.of(handover).toAbsolutePath().normalize()
        val place: Handover
        private val tools by lazy { Tools(System.getenv("BUILD_TOOLS")?.let(Path::of) ?: user.resolve("tools/build-tools-36.0.0"), home.resolve("apex-tools")) }
        private val finished by lazy { Finished(Files.createDirectories(user.resolve(".cache/lumen/signer"))).also { it.tidy() } }
        private val orders by lazy { OrderSigner(keys, tools, home.resolve("module-keys"), finished) }
        private val packages by lazy { PackageSigner(tools, finished) }

        init {
            need(Files.isDirectory(root)) { "there is no folder $root" }
            place = Handover(root)
        }

        fun answers(approved: (Question, Path) -> Unit = { _, _ -> }, refused: (String, String) -> Unit = { _, _ -> }) =
            Answers(place, root, keys, { folder, model, check -> orders.sign(folder, model, check) }, System.out, approved, refused, { file, key, check -> packages.fresh(file, key, check) })

        /** The certificate that signs the packages of a model, null for one that this computer has no key for. */
        fun platform(model: String): String? = StoreKeys.packed.places(model).single().let { keys.resolve("$it${Key.CERTIFICATE}") }.takeIf { Files.isRegularFile(it) }?.let { certificate(it).sha256 }
    }

    /** One of these programs works in the folder [work] at a time. A look that comes meanwhile is left out, the next one is a minute away. */
    private fun alone(work: Path?, watch: Boolean, action: () -> Boolean): Boolean {
        if (work == null) return action()
        return FileChannel.open(work.resolve("lock"), CREATE, WRITE).use { file ->
            val lock = file.tryLock()
            if (lock == null) need(watch) { "the watch or another signer.jar is at work in $work, start this again in a minute" }
            lock == null || action()
        }
    }

    /** A computer over there that is off is said once and not every minute, and so is that it is back. */
    private fun quiet(mark: Path, action: () -> Boolean): Boolean = try {
        action().also { if (Files.deleteIfExists(mark)) println("the other computer answers again") }
    } catch (broken: LineBroken) {
        if (Files.notExists(mark)) { println("LINE     ${broken.message}"); Files.createFile(mark) }
        true
    }
}

fun main(args: Array<String>) {
    val good = try { Signer.run(args.toList()) } catch (failure: Exception) { System.err.println("signer: ${failure.message ?: failure}"); false }
    exitProcess(if (good) 0 else 1)
}
