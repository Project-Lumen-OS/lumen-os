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
 *     java -jar signer.jar watch [HOST:]HANDOVER --keys DIR --work DIR                 one look for a timer: answers what the owner has approved on GitHub ([Watch], [Proof]) and nothing else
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

    /** True if nothing was refused. */
    fun run(args: List<String>): Boolean {
        val (given, words) = mutableMapOf<String, String>() to mutableListOf<String>()
        val rest = args.iterator()
        for (word in rest) if (word == "--check") given[word] = "" else if (word in setOf("--keys", "--work", "--certs") && rest.hasNext()) given[word] = rest.next() else { need(!word.startsWith("-")) { USAGE }; words += word }
        fun folder(name: String) = Path.of((given[name] ?: throw Refused("$name is missing. $USAGE")).replaceFirst(Regex("^~(?=/|$)"), "$user")).toAbsolutePath().normalize()
        need(words.isNotEmpty()) { USAGE }
        if (words.first() == "new-keys") {
            need(words.size > 1) { USAGE }
            val (new, certificates) = NewKeys(folder("--keys")) to folder("--certs")
            (if (words.size == 2) new.model(words[1], certificates) else new.modules(words[1], words.drop(2), certificates)).forEach(::println)
            return true
        }
        val watch = words.first() == "watch"
        if (watch) words.removeFirst()
        need(words.isNotEmpty() && (!watch || words.size == 1 && "--check" !in given)) { USAGE }
        val keys = folder("--keys")
        val orders by lazy {
            val tools = Tools(System.getenv("BUILD_TOOLS")?.let(Path::of) ?: user.resolve("tools/build-tools-36.0.0"), home.resolve("apex-tools"))
            OrderSigner(keys, tools, home.resolve("module-keys"), Finished(Files.createDirectories(user.resolve(".cache/lumen/signer"))).also { it.tidy() })
        }
        val sign = { folder: Path, model: String, check: Boolean -> orders.sign(folder, model, check) }
        val work = if (watch || ':' in words.first()) Files.createDirectories(folder("--work"), PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------"))) else null
        return alone(work, watch) {
            val far = if (':' in words.first()) FarPlace(words.first(), work!!) else null
            val root = far?.here ?: Path.of(words.first()).toAbsolutePath().normalize()
            need(Files.isDirectory(root)) { "there is no folder $root" }
            val place = Handover(root)
            if (!watch) return@alone Answers(place, root, keys, sign).answer(words.drop(1), "--check" in given, far)
            val pages = HashMap<String, JsonElement?>()
            quiet(work!!.resolve("line-broken")) {
                Watch(place, Proof({ path -> pages.getOrPut(path) { publicPage(path) } }), work.resolve("notes")).look(far) { names, approved, refused -> Answers(place, root, keys, sign, System.out, approved, refused).answer(names, false, far) }
            }
        }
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
