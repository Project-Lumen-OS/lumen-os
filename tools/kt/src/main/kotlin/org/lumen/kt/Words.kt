// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt

import java.io.File

/** What stands behind the name of a command: `--name value` for each option in [options], of which those in [often] may come more than once, and the other words, [rest]. Anything else is a [UsageError]. */
class Words(private val usage: String, args: List<String>, options: Set<String> = setOf("--root"), often: Set<String> = emptySet()) {
    private val given = mutableMapOf<String, List<String>>()
    val rest: List<String>

    init {
        val words = args.iterator()
        rest = buildList {
            for (word in words) when {
                word in options -> {
                    if (word in given && word !in often) wrong("$word twice")
                    given[word] = all(word) + if (words.hasNext()) words.next() else wrong("$word needs a value")
                }
                word.startsWith("--") -> wrong("unknown option $word")
                else -> add(word)
            }
        }
    }

    fun wrong(why: String): Nothing = throw UsageError(usage, why)
    fun all(option: String): List<String> = given[option].orEmpty()
    fun one(option: String): String? = all(option).firstOrNull()
    fun need(option: String): String = one(option) ?: wrong("$option is missing")
    fun file(option: String): File? = one(option)?.let(::File)

    /** The tree of --root, else that of the launcher. */
    val root: File get() = (file("--root") ?: Kt.defaultRoot()).canonicalFile
    /** The one word that is there beside the options, one of [commands]. */
    fun command(vararg commands: String): String = rest.singleOrNull()?.takeIf { it in commands } ?: wrong("one command is needed: ${commands.joinToString(" or ")}")
}
