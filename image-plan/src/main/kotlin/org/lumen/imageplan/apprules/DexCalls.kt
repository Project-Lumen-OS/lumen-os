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
        val faults = faults(HalCalls.of(tree), program.inputStream)
        return if (program.waitFor() == 0) faults.map { "${tree.key}: $it" } else throw RuleRefused("$apk: dexdump cannot read it")
    }

    companion object {
        /** [transports] are the classes that may send, with slashes, each with its kind, none if the app has none. */
        fun faults(transports: Map<String, HalCalls.Kind>, classes: InputStream): List<String> {
            val strict = HalCalls.Kind.AIDL in transports.values
            val problems = mutableListOf<String>()
            var here = ""
            val sent = transports.keys.associateWithTo(linkedMapOf()) { 0 }
            var seen = false
            // A text of an app may hold bytes that are no UTF-8, and Java replaces them.
            classes.bufferedReader().forEachLine { line ->
                method.find(line)?.let { here = it.groupValues[1]; seen = true; return@forEachLine }
                val inside = here.replace('.', '/').let { name -> transports.keys.firstOrNull { name == it || name.startsWith("$it\$") } }
                val relay = here.replace('.', '/').let { name -> HalCalls.relays.entries.firstOrNull { name == it.key || name.startsWith("${it.key}\$") }?.value }
                invoked.find(line)?.destructured?.let { (type, name) ->
                    if (name == "transact") { if (inside != null && type in binders) sent[inside] = sent.getValue(inside) + 1 else if (type !in transports && relay == null) problems += "$here sends a transaction with $type" }
                    if (transports.isNotEmpty() && inside == null && (strict && relay == null && type == "android/os/ServiceManager" || type == "android/os/HwBinder" && name == "getService")) problems += "$here looks for a service itself, with $type.$name"
                    if (strict && type == "java/lang/reflect/Method" && name == "invoke" && library.none { here == it || here.startsWith("$it\$") }) problems += "$here calls something by its name"
                    return@forEachLine
                }
                if (relay != null) constant.find(line)?.let { found -> if (HalCalls.strange(found.groupValues[1], relay)) problems += "$here has the name \"${found.groupValues[1]}\", and it stands before $relay* alone" }
                if (strict && inside == null) constant.find(line)?.let { found -> if (listOf("transact", "ServiceManager").any { it in found.groupValues[1] }) problems += "$here has the text \"${found.groupValues[1]}\"" }
            }
            if (!seen) problems += "no classes to look at"
            for ((own, times) in sent) if (times != 1) problems += "$own sends at $times places, and it has to be one"
            return problems
        }

        /**
         * The classes of Gson that call by name, each one read: they ask the class that a text is written into for its fields, its constructor and whether it is a record, and none looks for a service. One more of
         * them in another version is refused until somebody has read it. Every other question is put to them too, and a source of ours with such a name is refused by [Bypass].
         */
        private val library = listOf("ReflectionAccessFilterHelper", "UnsafeAllocator", "bind.ReflectiveTypeAdapterFactory", "reflect.ReflectionHelper").map { "com.google.gson.internal.$it" }
        private val binders = setOf("android/os/IBinder", "android/os/IHwBinder")
        private val method = Regex("\\|\\[[0-9a-f]+] ([\\w.$]+)\\.[\\w$<>]+:\\(")
        private val invoked = Regex("\\|[0-9a-f]+: invoke-[\\w/-]+ \\{[^}]*}, L([\\w/$]+);\\.([\\w$<>]+):")
        private val constant = Regex("\\|[0-9a-f]+: const-string(?:/jumbo)? v\\d+, \"(.*)\" // string@")
    }
}
