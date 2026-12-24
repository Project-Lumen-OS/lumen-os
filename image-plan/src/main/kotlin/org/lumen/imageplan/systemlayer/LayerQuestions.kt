// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

private const val MANY = Int.MAX_VALUE
private typealias Taken = (List<String>) -> List<String?>

private fun word(name: String) = name.lowercase().replace('_', '-')

/** What the first argument of an operation is the name of. */
internal enum class LayerMakes { NOTHING, WORD, FLAG }

/** An operation of a text among the inputs. What it takes and what it makes is known without running it, and [LayerTexts] asks all kinds of texts the same way. */
internal sealed interface LayerAsk {
    val word: String
    /** How many it can have, null if nobody looks at them. */ val arguments: IntRange?
    val makes: LayerMakes get() = LayerMakes.NOTHING
    /** It takes the words in its arguments. */ val fills: Boolean get() = true
    /** The words that it takes without braces. */ fun names(arguments: List<String>): List<String> = emptyList()
    /** The inputs that it reads. */ fun files(arguments: List<String>): List<String> = emptyList()
    /** The property file in which it wants to find [key] or into which it writes it, null if it does neither. */ fun place(arguments: List<String>, key: String): String? = null
    /** The flags that it asks for beside its condition, with the same signs. */ fun flags(arguments: List<String>): List<String> = emptyList()
    /** Why nobody can answer a row with these [arguments], null if somebody can. */ fun wrong(arguments: List<String>): String? = null
}

/** The argument [at] this place has to fit. [wrong] is said about any other one. */
private class Choice(val at: Int, val fits: (String) -> Boolean, val wrong: (String) -> String) {
    /** It is one of a few words. */
    constructor(at: Int, vararg words: String, wrong: (String) -> String) : this(at, words.toSet()::contains, wrong)
}
/** The key in front of [sign] in each argument from the third one on. */
private fun keys(sign: Char): Taken = { all -> all.drop(2).map { it.substringBefore(sign) } }
private fun key(at: Int): Taken = { listOf(it.getOrNull(at)) }
/** init takes the last line of a key that can change and the first one of the others. */
private fun way(at: Int) = Choice(at, "last", "first") { "no way $it to read a property" }
/** They make an edit once more from its inputs. Here it comes from the one edit that also refuses, and a reader compares the file. */
private val programs = arrayOf("props.py", "x50_power_keys.py", "x50_diag")
private val sha256 = Regex("[0-9a-f]{64}")
/** The one program that asks something of its own: who has permissions. */
internal const val LAYER_GRANTS = "x50_perm_pkgs"

/**
 * Every operation of an image check that asks something or prepares it, with the number of its arguments. [LayerEditImage] has an answer for each of them, and
 * the compiler sees to it. [taken] are the arguments that are the name of a word, and the words that the operation takes by itself.
 */
internal enum class LayerQuestion(override val arguments: IntRange, override val makes: LayerMakes = LayerMakes.NOTHING, /** The arguments that name an input. */ private val lists: Taken = { emptyList() }, private val taken: Taken = { emptyList() }, private val choice: Choice? = null, /** The arguments that are flags. */ private val asked: (List<String>) -> List<String> = { emptyList() }, /** The properties that have to be in the file that its first argument names. */ private val found: Taken = { emptyList() }) : LayerAsk {
    NEED(1..MANY, taken = { it }), FLAG(3..3, LayerMakes.FLAG, taken = { listOf(it.getOrNull(1)) }), FLAG_LINE(3..3, LayerMakes.FLAG, lists = { listOf(it.getOrNull(1)) }), FLAG_FILE(2..2, LayerMakes.FLAG),
    FLAG_PROP(4..4, LayerMakes.FLAG), FLAG_ALL(2..MANY, LayerMakes.FLAG, asked = { it.drop(1) }), LET(2..2, LayerMakes.WORD), LET_RE(3..3, LayerMakes.WORD, taken = { listOf(it.getOrNull(1)) }), /** The word stays the one from outside, without this end. */ CUT(2..2, taken = { it.take(1) }), O1(2..2, LayerMakes.WORD, taken = { listOf(it.getOrNull(1)) }),
    /** Its rows belong to the check from there on. */ INCLUDE(1..1, lists = { it }), RUN(3..MANY, choice = Choice(2, *programs) { "unknown program $it" }), CHECK(2..MANY, choice = Choice(0, LAYER_GRANTS, *programs) { "unknown program $it" }),
    FAIL(1..1), DIE(1..1), DIE_UNLESS(3..3, taken = { listOf(it.getOrNull(0)) }), DIE_LACKS(3..3, lists = { listOf(it.getOrNull(0)) }), DIE_PREFIX(3..3, lists = { listOf(it.getOrNull(0)) }), DIE_NOPREFIX(3..3, lists = { listOf(it.getOrNull(0)) }),
    BANNED(1..MANY), NAMES(3..3, choice = Choice(0, "end", "file") { "no way $it to look for a name" }), ABSENT(2..MANY), ABSENT_ANY(2..MANY), /** A package of this build has "stage/" in front of its name. */ FILE_IS(3..3, lists = { listOf(it.getOrNull(1)?.takeIf { name -> !name.startsWith("stage/") }) }), LINE_IN(3..MANY, found = keys('=')), LINES_ALL(3..MANY, found = keys('=')), /** The file begins with what the base has there. */ APPEND(1..1), TEXT_HAS(3..MANY), TEXT_ALL(3..MANY), BYTES_RE_ABSENT(3..3),
    FINDALL(5..5, choice = Choice(2, "sorted", "ordered") { "no order $it" }), TEXT_SCAN(4..MANY), RC_ON(4..4, choice = Choice(1, "each", "all") { "no way $it to ask the triggers" }), RC_SERVICES(4..MANY), RC_COUNT(5..5),
    PROP_IS(5..5, choice = way(1), found = key(2)), PROP_NONE(4..MANY, choice = way(1)), PROP_PREFIX_NONE(4..4, choice = way(1)), PROP_IN(5..5, choice = way(1), found = key(2)), PROP_STARTS(5..5, choice = way(1), found = key(2)), PROP_RE(5..5, choice = way(1), found = key(2)), PROP_LINES(4..4, found = key(1)), VENDOR_PROPS(3..3, lists = { listOf(it.getOrNull(2)) }), VERSION_CODE(2..2), ADB_PUBLIC(2..2), /** The first argument is the flag of the one image that may have the files behind it. */ ADB_KEYS(1..MANY, asked = { it.take(1) }), KEY_LINE(3..3), ART(2..MANY), OAT_GC(3..MANY),
    ZIP_NOCODE(2..2), ZIP_NAMES(3..3), ZIP_PEMS(2..2, taken = { listOf(LayerTerm.PCERT.spelled(LayerText.CHECK)) }), BLOB_LIST(2..MANY, lists = { it.drop(1) }), BLOB_RULE(4..4, lists = { listOf(it.getOrNull(0)) }), BLOB(2..2, choice = Choice(0, sha256::matches) { "no digest $it" }), BLOB_SCAN(0..1, choice = Choice(0, "empty") { "no way $it to look at the files" }),
    OWN_APKS(3..3, lists = { listOf(it.getOrNull(1)) }, taken = { listOf(LayerTerm.CODENAME.spelled(LayerText.CHECK)) }, choice = Choice(2, "stage", "signed_stage/apps") { "unknown packages $it" }), APK(3..3), APK_PACKAGE(2..2),
    APK_DEX(3..MANY, choice = Choice(0, "all", "classes.dex") { "no code $it" }), HAL_APP(3..3, lists = { listOf(it.getOrNull(1)) }), HAL_SCAN(2..MANY);

    override val word = word(name)
    override fun names(arguments: List<String>): List<String> = taken(arguments).filterNotNull()
    override fun files(arguments: List<String>): List<String> = lists(arguments).filterNotNull().map { it.substringAfterLast('/') }
    override fun place(arguments: List<String>, key: String): String? = arguments.firstOrNull()?.takeIf { key in found(arguments) }?.removePrefix(LayerEditImage.ROOT)
    override fun flags(arguments: List<String>): List<String> = asked(arguments)
    /** A word that is not filled yet can become a right one. */
    override fun wrong(arguments: List<String>): String? = choice?.run { arguments.getOrNull(at)?.takeIf { !fits(it) && layerNames(it).isEmpty() }?.let(wrong) }

    companion object {
        private val all = entries.associateBy { it.word }
        fun of(word: String): LayerQuestion? = all[word]
    }
}

/** The operations of an image check that ask nothing here. */
internal enum class LayerSilence(val kind: Kind, override val arguments: IntRange? = null) : LayerAsk {
    LABELS(Kind.COMPARED), SCAN(Kind.COMPARED), GONE_LIST(Kind.COMPARED), GONE_PATH(Kind.COMPARED), GONE_AREA(Kind.COMPARED, 1..MANY), GONE_OAT(Kind.COMPARED), SWAP_CAPEX(Kind.COMPARED, 0..0), MODE_FREE(Kind.COMPARED, 1..1), FREE(Kind.COMPARED), ADD(Kind.COMPARED), ADD_PREBUILT(Kind.COMPARED),
    REPLACE(Kind.COMPARED), CHANGE(Kind.COMPARED), UNSIGN(Kind.COMPARED), DIFF(Kind.COMPARED),
    SIGNED(Kind.SIGNED), MUST_SIGN(Kind.SIGNED), CERT(Kind.SIGNED), APK_SIGNER(Kind.SIGNED), SIGNED_BY(Kind.SIGNED), NOT_SIGNED_BY(Kind.SIGNED),
    NOTE(Kind.PRINTED), SECTION(Kind.PRINTED), SECTION_NOTE(Kind.PRINTED), APK_NOTE(Kind.PRINTED),
    RC_BLOCK(Kind.TEST), RC_SERVICE(Kind.TEST), RC_ONLY(Kind.TEST), NO_LINE(Kind.TEST), RC_SCAN(Kind.TEST), BYTES_HAS(Kind.TEST), TEXT_RE(Kind.TEST);

    enum class Kind {
        /** What may differ from the base. The plan says that for every path, and two readers compare every node with it. */ COMPARED,
        /** Who signed what. It waits for the key. */ SIGNED,
        /** It only prints. */ PRINTED,
        /** The recipes ask it of one file that only a test image has, so a row that holds is refused. */ TEST,
    }

    override val word = word(name)
    override val fills get() = false

    companion object {
        private val all = entries.associateBy { it.word }
        fun of(word: String): LayerSilence? = all[word]
    }
}

/** The same for the rows about a public image, see [LayerEditPublic]. From the third one on the first argument is the name of the question. */
internal enum class LayerPublicQuestion(override val arguments: IntRange, override val makes: LayerMakes = LayerMakes.NOTHING, private val lists: Taken = { emptyList() }, private val taken: Taken = { emptyList() }) : LayerAsk {
    NEED(1..MANY, taken = { it }), FLAG(3..3, LayerMakes.FLAG, taken = { listOf(it.getOrNull(1)) }), GREP_NONE(3..MANY), NONE_NAMED(3..MANY), NO_DIR(3..MANY), NO_APP_DIR(5..MANY, lists = { listOf(it.getOrNull(2)) }), NONEMPTY(2..MANY),
    IDENTITY(3..3), ZIP_WORD_NONE(3..3), LAST_PROP(3..MANY), NO_LINE_RE(3..MANY), PROP_FILES_NONE(3..3);

    override val word = word(name)
    override fun names(arguments: List<String>): List<String> = taken(arguments).filterNotNull()
    override fun files(arguments: List<String>): List<String> = lists(arguments).filterNotNull()
    override fun place(arguments: List<String>, key: String): String? = arguments.getOrNull(1)?.takeIf { this == LAST_PROP && key in keys(':')(arguments).map { it?.removePrefix("+") } }

    companion object {
        private val all = entries.associateBy { it.word }
        fun of(word: String): LayerPublicQuestion? = all[word]
    }
}

/** What a row can do in the recipe of a block of properties, see [LayerEditBlock]. */
internal enum class LayerBlockStep(override val arguments: IntRange, override val makes: LayerMakes = LayerMakes.NOTHING, override val fills: Boolean = true, /** Its first argument names an input. */ private val lists: Boolean = false) : LayerAsk {
    LET(1..2, LayerMakes.WORD), ABOUT(2..2, LayerMakes.WORD), LINE(0..1), ROWS(1..2, lists = true), TEXT(1..1, lists = true), OTA(2..2, lists = true), REQUIRE(1..2), FORBID(1..2), UNIQUE(1..2), EMIT(2..2), SETLINE(4..4), FORBID_IN(3..MANY),
    /** No image has experiments. Without them the first two ask nothing, and the last one only talks. */ EXPERIMENTS(0..MANY, fills = false), EXPLINES(0..MANY, fills = false), PRINT(0..MANY, fills = false);

    override val word = word(name)
    override fun files(arguments: List<String>): List<String> = if (lists) arguments.take(1) else emptyList()
    /** A line of the block has no file before the next EMIT, see [LayerTexts]. */
    override fun place(arguments: List<String>, key: String): String? = arguments.firstOrNull()?.takeIf { this == SETLINE && arguments.getOrNull(2)?.substringBefore('=') == key }?.removePrefix(LayerEditBlock.TREE)

    companion object {
        private val all = entries.associateBy { it.word }
        fun of(word: String): LayerBlockStep? = all[word]
    }
}
