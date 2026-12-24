// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

/** Where the value of a term comes from. */
internal enum class LayerOrigin {
    /** A row word.<NAME> of models.tsv. */ FACT,
    /** The model itself: its name and its flags. */ MODEL,
    /** The records of the pair. */ RECORDS,
    /** Worked out of the version or the build id. */ DERIVED,
    /** A tree or a directory that a text speaks about: the finished tree, whatever its name there. */ PLACE,
}

/** The texts among the inputs that hold terms. The columns text, words and asks of layer/texts.tsv speak about them. */
internal enum class LayerText {
    /** A recipe for a block of properties, see LayerEditBlock: {NAME}, as in the tables. */ BLOCK,
    /** An image check or a list that it includes, see LayerEditImage. */ CHECK,
    /** The rows about a public image, see LayerEditPublic. */ PUBLIC,
    /** Edits of a property file, see LayerEditProps: @NAME@. */ EDITS;

    val word = name.lowercase()
    /** It asks a finished tree. The others make something. */
    val looks get() = this == CHECK || this == PUBLIC
}

/**
 * Every word that a table or a text among the inputs may use, once. A word has up to three spellings: [table] in the tables and in
 * the recipe of a block, [check] in an image check and [edit] in the edits of a property file. Null stands for a kind of text that cannot name it.
 * Nothing else in the module has a list of words: an editor names the terms that it hands on, and [LayerWords] has their values.
 */
internal enum class LayerTerm(val origin: LayerOrigin, val table: String?, private val check: String? = null, private val edit: String? = null, /** It names an input. */ val file: Boolean = false) {
    AB_OTA(LayerOrigin.FACT, "AB_OTA", "ab_ota", "AB_OTA"),
    ADD_CODE(LayerOrigin.FACT, "ADD_CODE"),
    ALLOWF(LayerOrigin.FACT, "ALLOWF", file = true),
    BC_SHA(LayerOrigin.FACT, "BC_SHA"),
    BLOBS_CONF(LayerOrigin.FACT, "BLOBS_CONF", file = true),
    BUILD_ID(LayerOrigin.FACT, "build_id", "buildid", "BUILDID"),
    GAPPS_ALLOW(LayerOrigin.FACT, "GAPPS_ALLOW", file = true),
    HASH_SEED(LayerOrigin.FACT, "hash_seed"),
    INCREMENTAL(LayerOrigin.FACT, "INCREMENTAL", "incremental", "INCREMENTAL"),
    LPROPF(LayerOrigin.FACT, "LPROPF", file = true),
    MANIFEST(LayerOrigin.FACT, "MANIFEST", "manifest", "MANIFEST"),
    MANIFEST_BASE(LayerOrigin.FACT, "MANIFEST_BASE"),
    MODEL(LayerOrigin.FACT, "MODEL", "model", "MODEL"),
    /** The lists of all devices that the image serves, with commas between them. */ MODEL_PROPS(LayerOrigin.FACT, "MODEL_PROPS"),
    MPROPF(LayerOrigin.FACT, "MPROPF", "mpropf", file = true),
    NAME(LayerOrigin.FACT, "NAME", "name", "NAME"),
    OTA_CHANNEL(LayerOrigin.FACT, "ota_channel", "otach", "OTACH"),
    OTADEV(LayerOrigin.FACT, "OTADEV", "otadev", "OTADEV"),
    OTA_GATE(LayerOrigin.FACT, "OTA_GATE", file = true),
    PCERT(LayerOrigin.FACT, "PCERT", "pcert"),
    PREFIX(LayerOrigin.FACT, "PREFIX", "prefix"),
    PRODUCT(LayerOrigin.FACT, "PRODUCT"),
    PROPF(LayerOrigin.FACT, "PROPF", "propf", file = true),
    RESERVE(LayerOrigin.FACT, "reserve"),
    SF_GSI_SHA(LayerOrigin.FACT, "SF_GSI_SHA"),
    TAG(LayerOrigin.FACT, "tag", "tag"),
    TAGP(LayerOrigin.FACT, "TAGP", "tagp", "TAGP"),
    VNAME(LayerOrigin.FACT, "vname"),
    VPROPF(LayerOrigin.FACT, "VPROPF", "vpropf", file = true),

    CODENAME(LayerOrigin.MODEL, "codename", "codename", "CODENAME"),
    FLAGS(LayerOrigin.MODEL, "flags", "flags"),

    VERSION(LayerOrigin.RECORDS, "v", "v", "V"),
    BUILD(LayerOrigin.RECORDS, "bid", "bid", "BID"),
    STATS_APPS(LayerOrigin.RECORDS, "stats_apps", "statsapps", "STATSAPPS"),
    BASE_SHA256(LayerOrigin.RECORDS, "base_sha256"),

    /** x.y.z as one number that also orders betas and candidates. */ VERSION_CODE(LayerOrigin.DERIVED, "vcode", edit = "VC"),
    /** The same word in the block of the Play 6, where a beta has the number of its release. */ RELEASE_NUMBER(LayerOrigin.DERIVED, "vcode"),
    SECONDS(LayerOrigin.DERIVED, "bidepoch", edit = "UTC"),
    DATE(LayerOrigin.DERIVED, null, edit = "DATE"),

    INPUTS(LayerOrigin.PLACE, "in", "in"),
    SYSTEM(LayerOrigin.PLACE, "sys", "sys"),
    IMAGE(LayerOrigin.PLACE, null, "new"),
    BASE(LayerOrigin.PLACE, null, "base");

    /** As a cell of a table has it. */
    val cell get() = "{$table}"

    /** How [text] writes it, null if it cannot. */
    fun spelled(text: LayerText): String? = when (text) {
        LayerText.BLOCK -> table
        LayerText.CHECK, LayerText.PUBLIC -> check
        LayerText.EDITS -> edit
    }

    companion object {
        /** What a device calls itself, whose key it trusts, where it asks for updates, and what its image is called and made of: no two models may share one. */
        val ofOneModel = setOf(NAME, MODEL, TAGP, PREFIX, PCERT, OTADEV, OTA_CHANNEL, PRODUCT, TAG, BUILD_ID, INCREMENTAL, ADD_CODE, LPROPF, MPROPF)
        /** The channel of a model without updates. Any number of them can have it. */
        const val NO_CHANNEL = "none"
        /** What stays in a cell until the records are there. */
        val open = setOf(VERSION, BUILD)
        /** What the name of an image, the fact uuid, can rest on beside the words of the model. */
        val image = open + setOf(CODENAME, TAG, BASE_SHA256)
        private val facts = entries.filter { it.origin == LayerOrigin.FACT }.associateBy { it.table!! }

        /** The one with this name in models.tsv. */
        fun fact(name: String): LayerTerm? = facts[name]

        /** The one that a row of a table can hand on to [text] under this name: a fact, or the model itself. */
        fun named(text: LayerText, name: String): LayerTerm? = entries.firstOrNull { (it.origin == LayerOrigin.FACT || it.origin == LayerOrigin.MODEL) && it.spelled(text) == name }
    }
}

private val layerWord = Regex("\\{([A-Za-z_][A-Za-z0-9_]*)}")

/** The names in braces that [text] has, in its order. */
internal fun layerNames(text: String): List<String> = layerWord.findAll(text).map { it.groupValues[1] }.toList()

/** Puts what [value] gives for a name into the place of each {name}. */
internal fun layerPut(text: String, value: (String) -> String): String = layerWord.replace(text) { value(it.groupValues[1]) }

/** The same also inside of what [value] gives. Null if that never ends. */
internal fun layerFill(text: String, value: (String) -> String): String? {
    var left = text
    repeat(8) { left = layerPut(left, value).also { if (it == left) return left } }
    return null
}
