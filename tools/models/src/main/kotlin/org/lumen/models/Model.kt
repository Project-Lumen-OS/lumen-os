// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.models

/**
 * One projector model with everything that its folder and its families say. Each key has the word of the nearest folder that knows it. An empty one takes away what a wider
 * folder says, and [Folder.without] does it for a whole table. [id] is the name of its folder, and everywhere the name of the model. [knownAs] is what units and servers have
 * called it since before the folder had the model code. It is never changed, and mostly the same as [id].
 */
class Model internal constructor(val id: String, private val chain: List<Folder>, val knownAs: String, private val read: (String) -> String?, private val has: (String) -> Boolean, private val table: (String) -> HalTable) {
    /** Its own folder. */
    val own: Folder get() = chain.first()
    val families: List<Folder> get() = chain.drop(1)

    /** What users see. */
    val name: String get() = device("name")
    /** The codes that a projector of this model can report, the main one first. */
    val codes: List<String> by lazy { words(device("models")) }
    /** ro.product.device of the stock. Several models of one build say the same, so only the pair with a code says who a projector is. */
    val deviceName: String get() = get(DEVICE, "family") ?: id
    val vendor: String get() = device("vendor")
    /** Who sells the projector, which is not always who makes its firmware. */
    val brand: String get() = get(DEVICE, "brand") ?: vendor
    /** The supported versions of the stock, as the stock writes them, the recommended one first. */
    val stocks: List<String> get() = words(device("vendor_firmware"))
    /** The apps of its image, in the order in which they are placed. */
    val apps: List<String> get() = words(device("apps"))
    /** Those of them that only a test image has. */
    val testApps: List<String> get() = words(image("test_apps").orEmpty())
    /** Its line, a family `vendors/<vendor>/lines/<line>`, null for a model of none. */
    val line: String? get() = families.firstNotNullOfOrNull { family -> family.path.split('/').takeIf { it.size == 4 && it[2] == "lines" }?.last() }
    /**
     * What a row about its image can ask, the column `when` in image-plan/layer/FORMAT.md: the name of its [vendor], `ota` if the image has the app for updates, `install` if it has the one that installs Lumen OS
     * for good, and `liveonly` if the projector takes no updates, because such an image is only started from Lumen Live. All of it follows from the other words, so nobody writes it down.
     */
    val flags: Set<String> get() = (apps - testApps.toSet()).let { own -> setOfNotNull(vendor, "ota".takeIf { "LumenUpdater" in own }, "install".takeIf { "LumenDsuInstall" in own }, "liveonly".takeIf { engine == OtaEngine.NONE }) }
    /** False for a model that is only described. */
    val hasImage: Boolean get() = get(DEVICE, "image") != NONE

    val abi: Abi get() = one("abi")
    val fileSystem: FileSystem get() = one("image_fs")
    val slots: Slots get() = one("slots")
    val transport: Transport get() = one("hal_transport")
    /** What is known of the service of its vendor, null if there is no table of it here. */
    val hal: Hal? by lazy { Hal.of(this, table) }
    /** The folder of the adapter, the part of the projector app that speaks to that service. */
    val adapter: String get() = "vendors/$vendor/hal/${device("hal_family")}"
    val flow: InstallFlow get() = one("install_flow")
    val engine: OtaEngine get() = one("ota_engine")

    /** Its name in downloads and updates, which is never changed once it was shipped. */
    val installerId: String get() = device("installer_id")
    /** The update channels, the first one is for everybody. */
    val channels: List<String> get() = words(device("channel")).filter { it != NONE }
    /** The folder of its private keys below the directory of the keys, whose place only the computer that has them knows. `.` is that directory itself. */
    val keys: String get() = device(KEYS).let { said ->
        val below = said.split('/').drop(1)
        if (said.substringBefore('/') != KEYS_DIRECTORY || below.any { it.isEmpty() || it == ".." }) refuse(DEVICE, KEYS, "is $KEYS_DIRECTORY or a folder in it, not $said")
        below.joinToString("/").ifEmpty { "." }
    }
    /** The public certificates whose updates its system takes, by their names in the checkout. None for a model that has no keys of its own yet. */
    val certificates: List<String> get() = words(listOf(INSTALLER, CATALOG).firstNotNullOfOrNull { get(it, "certs") }.orEmpty())
    /** What the owner has decided about it. One without an image has no decisions. */
    val release: Release by lazy { Release.of(this) }

    /** The name of one of its [codes] alone. The stock can be another edition with a name of its own. */
    fun editionName(code: String): String = byCode(DEVICE, "model_names")[code] ?: name
    /** The name that users see for one of its [codes]: `XGIMI Z9X HB` for the main one, `XGIMI Z9X HB (G0148)` and `XGIMI Z9X Flagship (G0118)` for the others. */
    fun nameOf(code: String): String = editionName(code).let { if (code == codes.first() && it == name) it else "$it ($code)" }
    /** The names that people see for some of its codes, each with the codes that have it. */
    fun editions(of: Collection<String> = codes): Map<String, List<String>> = codes.filter { it in of }.groupBy(::editionName)
    /** The model as every page shows it, or some of its codes: `XGIMI Z9X HB (G0130, G0148), XGIMI Z9X Flagship (G0118)`. */
    fun label(of: Collection<String> = codes): String = editions(of).entries.joinToString(", ") { (name, codes) -> "$name (${codes.joinToString(", ")})" }
    /**
     * What the tags of its releases begin with, the one of new releases first, none for a model that has no releases. A tag that is out never changes, so what the model was called
     * before stays its own.
     */
    val slugs: List<String> get() = listOfNotNull(get(CATALOG, "tag")).plus(words(get(CATALOG, "tags_before").orEmpty())).map { tag ->
        tag.removeSuffix(VERSION).also { if (it == tag || '{' in it) refuse(CATALOG, "tag", "is a name and then $VERSION, not $tag") }
    }
    /**
     * The official file that each stock goes back with, `CODE:STOCK>VERSION,STOCK>VERSION ...`, empty if there is none: each stock with its own version, if `restore_files` has it. Where a stock
     * goes back with another version, or a code has other ways than the rest, `restore_stock` says them all.
     */
    val waysBack: String get() = get(CATALOG, "restore_stock") ?: words(get(CATALOG, "restore_files").orEmpty()).map { it.substringBefore(':').lowercase() }.let { files ->
        stocks.filter { it.lowercase() in files }.takeIf { it.isNotEmpty() }?.joinToString(",") { "$it>$it" }?.let { own -> codes.joinToString(" ") { "$it:$own" } }.orEmpty()
    }
    /** What the stock of [code] calls itself, null if nobody has written it down. */
    fun product(code: String): String? = byCode(DEVICE, "model_products")[code] ?: get(DEVICE, "product").takeIf { code == codes.first() }
    /** What [key] of [table] says about some codes of the model, `CODE:text,CODE:text`. */
    fun byCode(table: String, key: String): Map<String, String> = get(table, key).orEmpty().split(',').filter { it.isNotBlank() }.associate { item ->
        val (code, said) = item.split(':', limit = 2).map { it.trim() }.takeIf { it.size == 2 && it.none(String::isEmpty) } ?: refuse(table, key, "\"$item\" is no code and name")
        if (code !in codes) refuse(table, key, "$code is no code of this model")
        code to said
    }

    /** The file [name] of the nearest folder that has one. */
    fun file(name: String): String? = chain.map { "${it.path}/$name" }.firstOrNull(has)

    /** The folders whose words about [table] count, the nearest first. */
    fun about(table: String): List<Folder> = chain.indexOfFirst { table in it.without }.let { if (it < 0) chain else chain.take(it + 1) }
    private fun source(table: String, key: String) = about(table).firstOrNull { key in it.keys(table) }

    /** The file that has the word about [key]. */
    fun origin(table: String, key: String): String? = source(table, key)?.file
    /** Every key of which a folder says something, also that there is no word for it. */
    fun keys(table: String): Set<String> = about(table).flatMapTo(sortedSetOf()) { it.keys(table) }
    /** The words of [table] by their keys, none if the model has no such table. */
    fun table(table: String): Map<String, String> = keys(table).mapNotNull { key -> get(table, key)?.let { key to it } }.toMap()
    operator fun get(table: String, key: String): String? = source(table, key)?.let { said(it, table, key) }
    /** What [folder] says to this model about [key], null if it takes the word away. */
    fun said(folder: Folder, table: String, key: String): String? = folder[table, key]?.ifEmpty { null }?.let { meant(it, folder.file, table, key) }
    fun need(table: String, key: String): String = get(table, key) ?: throw ModelRefused(own.file, "neither this file nor a family of it has [$table] $key")
    fun device(key: String): String = need(DEVICE, key)
    fun image(key: String): String? = get(IMAGE, key)

    /** Refuses what the nearest file says about [key]. */
    fun refuse(table: String, key: String, what: String): Nothing = throw ModelRefused(origin(table, key) ?: own.file, "[$table] $key $what")

    private inline fun <reified T> one(key: String): T where T : Enum<T>, T : Word = device(key).let { said ->
        enumValues<T>().singleOrNull { it.word == said } ?: refuse(DEVICE, key, "is one of ${enumValues<T>().joinToString(", ") { it.word }}, not $said")
    }

    /**
     * [text] with what its names in braces stand for: a key of the table [FACTS] of the model, or one of the words here. Any other name belongs to the reader of the text,
     * as `{version}` does, and stays.
     */
    private fun meant(text: String, file: String, table: String, key: String): String = braces.replace(text) { found ->
        val name = found.groupValues[1]
        own[FACTS, name] ?: when (name) {
            "codename" -> id
            "product" -> get(DEVICE, name)
            "platform_cert" -> "devices/$id/certs/platform.x509.pem".let { place -> read(place)?.let { certificateDigest(it) ?: throw ModelRefused(place, "no certificate") } }
            !in facts -> found.value
            else -> null
        } ?: throw ModelRefused(file, "[$table] $key has ${found.value}, and $id has no such word")
    }

    override fun toString() = id

    companion object {
        /** The projector itself, see [DeviceKey]. */
        const val DEVICE = "device"
        /** What a program has to know about the projector and cannot see there. */
        const val CAPABILITIES = "capabilities"
        const val IMAGE = "image"
        const val BUILD = "build"
        const val CATALOG = "catalog"
        const val INSTALLER = "installer"
        const val OTA = "ota"
        /** How Lumen OS Live starts a trial where the stock cannot do it, see CatalogueMaker of the project release. */
        const val START = "start"
        const val CAST = "cast"
        const val WALL_COLOR = "wallcolor"
        /** Who the model is. No family has this table. */
        const val FACTS = "facts"
        /** What every model says there. */
        val facts = listOf("code", "name", "id", "slug")
        /** The tables whose words come from the nearest folder. */
        val inherited = listOf(DEVICE, CAPABILITIES, IMAGE, BUILD, CATALOG, INSTALLER, OTA, START, CAST, WALL_COLOR)
        private const val VERSION = "-{version}"
        private const val KEYS = "keys_dir"
        private const val KEYS_DIRECTORY = "{keys}"
        internal const val NONE = "none"
        private val braces = Regex("\\{([a-z_]+)}")
    }
}

/** One of a few things that a key can say, by the [word] in the files. */
interface Word { val word: String }

/** What the programs of the system are built for. */
enum class Abi(override val word: String) : Word { ARM64("arm64"), ARM32("arm32") }
enum class FileSystem(override val word: String) : Word { EROFS("erofs"), EXT4("ext4") }
enum class Slots(override val word: String) : Word { SINGLE("single"), AB("ab"), AB_VIRTUAL("ab-virtual") }
/** How the service of the vendor for light, motors, picture and power is spoken to. */
enum class Transport(override val word: String) : Word { HIDL("hidl"), AIDL("aidl") }

/** The way in which Lumen OS gets onto the projector. */
enum class InstallFlow(override val word: String) : Word {
    /** Lumen OS Live alone: a test image that is started from /data and never installed for good. */
    LIVE("live"),
    /** Lumen OS Live, and out of a trial it is installed for good into the other half, or beside the stock of a projector that has one half. */
    LIVE_INSTALL("live-install"),
    /** No way is open yet. The image is only built and checked. */
    NONE("none"),
}

enum class OtaEngine(override val word: String) : Word {
    UPDATE_ENGINE("update_engine"),
    /** A projector with one half: the image itself writes its next version into the one of two areas that does not run (apps/core/lumen-areas). */
    TWO_AREAS("two-areas"),
    NONE("none"),
}
