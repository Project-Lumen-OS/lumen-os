// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.apprules

import java.io.InputStream
import java.nio.file.Path
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors

/** The rule of [Bypass] once more for the finished classes, as the program [dexdump] of the Android SDK shows them: whatever the compiler made of the sources, one method sends. */
internal class DexCalls(private val dexdump: Path) {
    fun faults(trees: List<AppTree>, packages: Path): List<String> {
        val pool = Executors.newFixedThreadPool(minOf(Runtime.getRuntime().availableProcessors(), 8))
        try {
            return trees.filter { it.java.isNotEmpty() }.map { tree -> pool.submit(Callable { ask(tree, packages.resolve("${tree.key}.apk")) }) }.flatMap { asked -> try { asked.get() } catch (wrong: ExecutionException) { throw wrong.cause ?: wrong } }
        } finally { pool.shutdownNow() }
    }

    private fun ask(tree: AppTree, apk: Path): List<String> {
        val program = ProcessBuilder("$dexdump", "-d", "$apk").redirectErrorStream(true).start()
        val faults = faults(HalCalls.transports.entries.firstOrNull { tree.has("src/${it.key}.java") }, program.inputStream)
        return if (program.waitFor() == 0) faults.map { "${tree.key}: $it" } else throw RuleRefused("$apk: dexdump cannot read it")
    }

    companion object {
        /** [transport] is the class that may send, with slashes, and its kind, null if the app has none. */
        fun faults(transport: Map.Entry<String, HalCalls.Kind>?, classes: InputStream): List<String> {
            val own = transport?.key
            val strict = transport?.value == HalCalls.Kind.AIDL
            val problems = mutableListOf<String>()
            var here = ""
            var sent = 0
            var seen = false
            // A text of an app may hold bytes that are no UTF-8, and Java replaces them.
            classes.bufferedReader().forEachLine { line ->
                method.find(line)?.let { here = it.groupValues[1]; seen = true; return@forEachLine }
                val inside = own != null && here.replace('.', '/').let { it == own || it.startsWith("$own\$") }
                invoked.find(line)?.destructured?.let { (type, name) ->
                    if (name == "transact") { if (inside && type in binders) sent++ else if (type != own) problems += "$here sends a transaction with $type" }
                    if (own != null && !inside && (strict && type == "android/os/ServiceManager" || type == "android/os/HwBinder" && name == "getService")) problems += "$here looks for a service itself, with $type.$name"
                    if (strict && type == "java/lang/reflect/Method" && name == "invoke") problems += "$here calls something by its name"
                    return@forEachLine
                }
                if (strict && !inside) constant.find(line)?.let { found -> if (listOf("transact", "ServiceManager").any { it in found.groupValues[1] }) problems += "$here has the text \"${found.groupValues[1]}\"" }
            }
            if (!seen) problems += "no classes to look at"
            if (own != null && sent != 1) problems += "$own sends at $sent places, and it has to be one"
            return problems
        }

        private val binders = setOf("android/os/IBinder", "android/os/IHwBinder")
        private val method = Regex("\\|\\[[0-9a-f]+] ([\\w.$]+)\\.[\\w$<>]+:\\(")
        private val invoked = Regex("\\|[0-9a-f]+: invoke-[\\w/-]+ \\{[^}]*}, L([\\w/$]+);\\.([\\w$<>]+):")
        private val constant = Regex("\\|[0-9a-f]+: const-string(?:/jumbo)? v\\d+, \"(.*)\" // string@")
    }
}
