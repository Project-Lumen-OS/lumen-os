// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

private const val MANY = Int.MAX_VALUE

private fun word(name: String) = name.lowercase().replace('_', '-')
/** Whether one of the arguments behind the first one gives [key] a value. */
private fun List<String>.gives(key: String) = drop(1).any { '=' in it && it.substringBefore('=') == key }

/** An operation of a text among the inputs. What it takes is known without running it, and [LayerTexts] asks both kinds of texts the same way. */
internal sealed interface LayerAsk {
    val word: String
    /** How many it can have. */ val arguments: IntRange
    /** The word that it takes without braces. */ val takes: LayerTerm? get() = null
    /** The input that it reads. */ fun file(arguments: List<String>): String? = null
    /** The property file in which it wants to find [key] or into which it writes it, null if it does neither. */ fun place(arguments: List<String>, key: String): String? = null
}

/**
 * Every question of an image check, see layer/FORMAT.md. [LayerEditImage] has an answer for each of them, and the compiler sees to it. A path is the one below the system directory. What a property
 * file says is what init takes out of it: blanks do not count, and the last line of a key wins.
 */
internal enum class LayerQuestion(override val arguments: IntRange, /** The argument that names an input. */ private val list: Int? = null, override val takes: LayerTerm? = null) : LayerAsk {
    /** FILE KEY=VALUE... */ PROP_IS(2..MANY) { override fun place(arguments: List<String>, key: String) = arguments.first().takeIf { arguments.gives(key) } },
    /** FILE KEY=PATTERN..., each for the whole value. */ PROP_LIKE(2..MANY) { override fun place(arguments: List<String>, key: String) = arguments.first().takeIf { arguments.gives(key) } },
    /** FILE KEY...: it has none of them. */ PROP_NONE(2..MANY),
    /** FILE BEGINNING [KEY=VALUE...]: it has these keys with this beginning and no other one. */ PROP_ONLY(2..MANY),
    /** FILE LIST: every row of the input is in force. */ PROP_LIST(2..2, list = 1),
    /** FILE [LIST]: it begins with what the base has there, but for the lines of the keys that the input sets anew. */ APPEND(1..2, list = 1),
    /** PATH...: nothing is there, no package either. */ ABSENT(1..MANY),
    /** DIRECTORY TEXT [FILE...]: no file below it has the text, but for these. */ NO_TEXT(2..MANY),
    /** PATTERN FILE...: the properties with such keys are those of the base. */ ART(2..MANY),
    /** FILE...: compiled for the garbage collector that the properties switch on. */ OAT_GC(1..MANY),
    /** FILE NAMES: the entries of an archive with commas between them, "-" for none. */ ZIP_NAMES(2..2),
    /** FILE: every entry is a certificate, and none is the one of the platform. */ ZIP_PEMS(1..1, takes = LayerTerm.PCERT),
    /** PATTERN LIST: every package with such a name is one of this build, but for those that the input keeps. */ OWN_APKS(2..2, list = 1, takes = LayerTerm.CODENAME),
    /** Every new or changed file with permissions is about packages that are there. */ GRANTS(0..0),
    /** NAME LIST: the app with this name in the input is there, and it may name the interface of the vendor. */ HAL_APP(2..2, list = 1),
    /** NAME PATTERN...: nothing else that is new or changed names the interface. */ HAL_SCAN(2..MANY);

    override val word = word(name)
    override fun file(arguments: List<String>): String? = list?.let(arguments::getOrNull)

    companion object {
        private val all = entries.associateBy { it.word }
        fun of(word: String): LayerQuestion? = all[word]
    }
}

/** What a row can put into a block of properties, see [LayerEditBlock]. The block goes into the file of the row that names the recipe, which is [LayerUses.OWN]. */
internal enum class LayerBlockStep(override val arguments: IntRange, /** Its first argument names an input. */ private val lists: Boolean = false) : LayerAsk {
    /** [TEXT] */ LINE(0..1) { override fun place(arguments: List<String>, key: String) = LayerUses.OWN.takeIf { arguments.firstOrNull()?.substringBefore('=') == key } },
    /** VERSION: the row of the settings app that shows it. */ ABOUT(1..1),
    /** FILE: its lines without the comments. */ ROWS(1..1, lists = true),
    /** FILE CHANNEL: the properties of the updates. */ OTA(2..2, lists = true);

    override val word = word(name)
    override fun file(arguments: List<String>): String? = if (lists) arguments.first() else null

    companion object {
        private val all = entries.associateBy { it.word }
        fun of(word: String): LayerBlockStep? = all[word]
    }
}
