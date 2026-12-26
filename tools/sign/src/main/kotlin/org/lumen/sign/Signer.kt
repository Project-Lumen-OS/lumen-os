// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sign

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.system.exitProcess

/**
 * The program of the computer that has the keys. Only a person starts it there. It is one jar, and the task signerArchive packs it with what lies beside it: apex-tools/ with the programs of AOSP for a
 * module, and module-keys/ with the public AOSP keys of the modules.
 *
 *     java -jar signer.jar HOST:HANDOVER --keys DIR --work DIR [--check] [NAME ...]    answers what a build computer asks ([Handover]), all of it or the questions with a NAME
 *     java -jar signer.jar HANDOVER --keys DIR [--check] [NAME ...]                    the same in a folder of this computer
 *     java -jar signer.jar new-keys MODEL --keys DIR --certs DIR                       makes the keys of a new model, once, and lays the certificates into --certs
 *     java -jar signer.jar new-keys MODEL --keys DIR --certs DIR MODULE ...            makes the keys of these modules of it, where they lack them
 *
 * With --check it stops before the first signature. BUILD_TOOLS names the build-tools 36.0.0 of Android, without it they are in ~/tools/build-tools-36.0.0.
 */
internal object Signer {
    /** The folder of the jar. */
    val home: Path = Path.of(Signer::class.java.protectionDomain.codeSource.location.toURI()).toAbsolutePath().parent
    private val user = Path.of(System.getProperty("user.home"))
    private const val USAGE = "usage: signer.jar ([HOST:]HANDOVER --keys DIR [--work DIR] [--check] [NAME ...] | new-keys MODEL --keys DIR --certs DIR [MODULE ...])"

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
        val far = if (':' in words.first()) folder("--work").let { work -> FarPlace(words.first(), Files.createDirectories(work, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")))) } else null
        val root = far?.here ?: Path.of(words.first()).toAbsolutePath().normalize()
        need(Files.isDirectory(root)) { "there is no folder $root" }
        val keys = folder("--keys")
        val orders by lazy {
            val tools = Tools(System.getenv("BUILD_TOOLS")?.let(Path::of) ?: user.resolve("tools/build-tools-36.0.0"), home.resolve("apex-tools"))
            OrderSigner(keys, tools, home.resolve("module-keys"), Finished(Files.createDirectories(user.resolve(".cache/lumen/signer"))))
        }
        return Answers(Handover(root), root, keys, { folder, model, check -> orders.sign(folder, model, check) }).answer(words.drop(1), "--check" in given, far)
    }
}

fun main(args: Array<String>) {
    val good = try { Signer.run(args.toList()) } catch (failure: Exception) { System.err.println("signer: ${failure.message ?: failure}"); false }
    exitProcess(if (good) 0 else 1)
}
