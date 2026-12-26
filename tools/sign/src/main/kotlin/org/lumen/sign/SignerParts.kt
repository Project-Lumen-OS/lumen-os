// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sign

import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.function.BiFunction

/**
 * A step of the task signerArchive: what lies beside the jar on the computer with the keys. Takes out/host/linux-x86 of the build of a base, the folder with the public AOSP keys of the modules and a
 * folder to write into. Own keys never go into an archive, so a module key whose certificate is not of AOSP ends it.
 */
class SignerParts : BiFunction<File, List<String>, List<String>> {
    override fun apply(root: File, words: List<String>): List<String> {
        need(words.none { it.isEmpty() }) { "signerArchive needs -PbaseTools=<out/host/linux-x86 of the build of a base> and -PmoduleKeys=<the public AOSP keys of the modules>" }
        val (base, keys, to) = words.map(Path::of)
        to.wipe()
        val tools = to.resolve("apex-tools")
        for (folder in listOf("bin", "lib64")) Files.createDirectories(tools.resolve(folder))
        for (name in Tools.APEX) {
            val copy = Files.copy(base.resolve("bin").resolve(name), tools.resolve("bin").resolve(name))
            for (library in linked(base.resolve("bin").resolve(name))) tools.resolve("lib64").resolve(library.fileName).let { if (Files.notExists(it)) Files.copy(library, it) }
            val said = run(listOf("ldd", "$copy")).second
            need("not found" !in said && "$base/" !in said) { "$name would not run on another computer" }
        }
        val names = keys.entries().filter { it.endsWith(Key.CERTIFICATE) }.map { it.removeSuffix(Key.CERTIFICATE) }
        need(names.isNotEmpty()) { "there is no key of a module in $keys" }
        Files.createDirectories(to.resolve("module-keys"))
        for (name in names) {
            need(Regex("(^|,)O=Android(,|$)").containsMatchIn(certificate(keys.resolve(name + Key.CERTIFICATE)).x509.subjectX500Principal.name)) { "$name is no AOSP key, and own keys do not go into an archive" }
            ModuleKey(keys, name, secret = false)
            for (end in listOf(".pk8", Key.CERTIFICATE, ModuleKey.PAYLOAD, ModuleKey.PUBLIC)) Files.copy(keys.resolve(name + end), to.resolve("module-keys").resolve(name + end))
        }
        return emptyList()
    }

    /** The libraries of the same build that a program needs. */
    private fun linked(program: Path) = run(listOf("ldd", "$program")).second.lines().mapNotNull { Regex("=> (\\S+/lib64/lib\\S+) \\(").find(it) }.map { Path.of(it.groupValues[1]).normalize() }.filter { it.startsWith(program.parent.parent) }
}
