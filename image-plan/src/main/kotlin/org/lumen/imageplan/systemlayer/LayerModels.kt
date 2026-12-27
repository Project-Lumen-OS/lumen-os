// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.nio.ByteBuffer
import java.security.MessageDigest
import java.time.DateTimeException
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.UUID
import org.lumen.models.Model
import org.lumen.models.ModelRefused

/** The format of every table in layer/ and of the texts that are made of them. It stands in their first line. */
internal const val LAYER_FORMAT = "2"

/**
 * One recorded base of bases.tsv: the SHA-256 of its image, its source key and the product of its Android build, as BASE_INFO.txt has them. The [image] is what an image on this base is
 * called after. [file] is the SHA-256 of the one that is published and read. It is another one if the content of some files was blanked for the publication, see PackBase.
 * [abi] are the programs that it runs, arm64 or arm32, and [uffd] is whether its boot classes are compiled for the garbage collector with userfaultfd. Both are null for the base of somebody
 * who builds for himself: his build says them, see SelfBase and the questions of the recipes.
 */
internal data class LayerGround(val name: String, val image: String, val source: String, val product: String, val file: String = image, val abi: String? = null, val uffd: Boolean? = null)

/**
 * What [LayerFacts] say about one model, on its base. [words] have the names of [LayerTerm], [flags] are those of the model, [mark] is the comment line above its properties, [uuid] the template of the old
 * descriptor. It needs the [tag]. [contexts] is true if the labels, modes and owners of the files come from the contexts and the
 * rules of Android and not from the recipe. [uffd] is whether the stock kernel has CONFIG_USERFAULTFD: yes, no, or [UNREAD] if nobody has seen its configuration.
 * [clusters] is true if its EROFS image is packed in clusters of 64 KiB.
 */
internal class LayerModel(val id: String, val recipe: String, val base: LayerGround, val flags: Set<String>, val words: Map<String, String>, val mark: String?, val uuid: String?, val tag: String?, val epoch: String?, val budget: Long?, val contexts: Boolean, val uffd: String? = null, val clusters: Boolean = false, private val source: Model? = null) {
    val facts: List<Pair<String, String>> = listOf("layer-plan" to LAYER_FORMAT, "model" to id, "recipe" to recipe, "base" to base.run { "$name\t$image\t$source" }) + flags.sorted().map { "flag" to it } + words.toSortedMap().map { "word.${it.key}" to it.value } +
        listOfNotNull(mark?.let { "mark" to it }, uuid?.let { "uuid" to it }, tag?.let { "tag" to it }, epoch?.let { "epoch" to it }, budget?.let { "budget" to "$it" }, if (contexts) "labels" to "contexts" else null, if (clusters) "cluster" to CLUSTER else null)

    /** The file of the checkout that says [key] of [Model.IMAGE], or the one where it is missing. Null for a model that comes from no file. */
    fun file(key: String): String? = source?.run { origin(Model.IMAGE, key) ?: own.file }

    /** The mode of a script below `etc/`, for which the tables say [SCRIPT]. init starts each one as `/system/bin/sh FILE`, so it makes no difference on a projector. */
    val script get() = if (contexts) "0644" else "0755"

    /** Its image has ext4, and the model says its UUID. */
    val ext4 get() = stamps.fixed != null

    /** What its images are called and which time they have. */
    val stamps: LayerStamps get() = LayerStamps.of(id, epoch, uuid, tag, words)

    fun holds(condition: String) = layerHolds(condition, flags)

    /** The words in a cell. {v} and {bid} stay: they are values of the records and not of the module. [at] is null where an unknown word may stay too. */
    fun expand(text: String, at: String?, value: (String) -> String = { it }): String =
        layerFill(text) { name -> (if (name == LayerTerm.CODENAME.table) id else words[name])?.let(value) ?: "{$name}".also { layerNeed(at == null || LayerTerm.open.any { it.table == name }, LayerIssue.WORD, "$at {$name}") } }
            ?: throw LayerRefused(LayerIssue.WORD, "${at ?: "a word"} stands for itself")

    companion object {
        const val UNREAD = "unread"
        const val SCRIPT = "script"
        /** The only other size of a cluster than one block, in bytes. */
        const val CLUSTER = "65536"
        val condition = Regex("\\*|!?[a-z][a-z0-9_]*([,|]!?[a-z][a-z0-9_]*)*")

        /** The model on the base that it names, one of [bases]. */
        fun of(model: Model, bases: Map<String, LayerGround>): LayerModel {
            val facts = LayerFacts.of(model)
            fun wrong(fact: LayerFact, what: String): Nothing = throw LayerRefused(LayerIssue.VALUE, "${model.origin(Model.IMAGE, fact.key) ?: model.own.file}: [${Model.IMAGE}] ${fact.key} $what")
            val recipe = facts[LayerFact.RECIPE] ?: wrong(LayerFact.RECIPE, "is missing")
            val base = facts[LayerFact.BASE] ?: wrong(LayerFact.BASE, "is missing")
            return LayerModel(model.id, recipe, bases[base] ?: wrong(LayerFact.BASE, "is $base, and bases.tsv has ${bases.keys.joinToString(" ")}"), facts.flags, facts.words, facts[LayerFact.MARK], facts[LayerFact.UUID], facts[LayerFact.TAG],
                facts[LayerFact.EPOCH], facts[LayerFact.BUDGET]?.toLong(), facts[LayerFact.LABELS] == "contexts", facts[LayerFact.UFFD], facts[LayerFact.CLUSTER] != null, model)
        }
    }
}

/** Whether a condition of a table, or of a text that a row names, holds for a model with these [flags]: * or flags, "!" for not, "," for and, "|" for or, which binds last. */
internal fun layerHolds(condition: String, flags: Set<String>) = condition == "*" || condition.split('|').any { all -> all.split(',').all { if (it.startsWith("!")) it.drop(1) !in flags else it in flags } }

/** The flags that a condition names. */
internal fun layerFlags(condition: String): Set<String> = condition.split(',', '|').map { it.removePrefix("!") }.toSet() - "*"

/** The keys of [Model.IMAGE] that the layer and the packers read, beside the words, with the shape of a value. */
internal enum class LayerFact(shape: String) {
    /** As the records of an image can name them. */ RECIPE("[a-z][a-z0-9-]*"), BASE("[a-z][a-z0-9-]{0,19}"), /** Of the stock kernel. */ UFFD("yes|no|${LayerModel.UNREAD}"), MARK("# .+"), UUID(".+"), TAG(".+"),
    EPOCH("[1-9][0-9]{0,11}|\\{[a-z]+}"), BUDGET("[1-9][0-9]{0,11}"), LABELS("recipe|contexts"), /** Of the packed image. */ CLUSTER(LayerModel.CLUSTER);

    val key = name.lowercase()
    val shape = Regex(shape)

    companion object {
        /** In front of the name of a [LayerTerm]. */
        const val WORD = "word."
    }
}

/** What a model says about its image, the table [Model.IMAGE], and its [flags]. Every program that needs one of these facts has it from here. */
internal class LayerFacts private constructor(private val facts: Map<String, String>, val flags: Set<String>) {
    /** By the name in the tables. */
    val words: Map<String, String> = facts.filterKeys { it.startsWith(LayerFact.WORD) }.mapKeys { it.key.removePrefix(LayerFact.WORD) }
    operator fun get(fact: LayerFact): String? = facts[fact.key]
    operator fun get(term: LayerTerm): String? = words[term.table]

    companion object {
        /** Keys of the same table that others read, see Registry. */
        private val others = setOf("projector", "test_apps", "version_code")
        private val word = Regex(".+")

        /** Refuses a key that nobody reads, and a value that is none. */
        fun of(model: Model): LayerFacts {
            val said = try { model.table(Model.IMAGE) } catch (wrong: ModelRefused) { throw LayerRefused(LayerIssue.VALUE, "${wrong.message}") }
            val facts = said - others
            for ((key, value) in facts) {
                val known = LayerFact.entries.singleOrNull { it.key == key }?.shape ?: word.takeIf { key.startsWith(LayerFact.WORD) && LayerTerm.fact(key.removePrefix(LayerFact.WORD)) != null }
                if (known == null) throw LayerRefused(LayerIssue.VALUE, "${model.origin(Model.IMAGE, key)}: [${Model.IMAGE}] $key is no key, see LayerFact and LayerTerm")
                if (!known.matches(value)) throw LayerRefused(LayerIssue.VALUE, "${model.origin(Model.IMAGE, key)}: [${Model.IMAGE}] $key is $value, and it has the form $known")
            }
            return LayerFacts(facts, model.flags)
        }
    }
}

// What an image is called and which time it has. The plan, the packers and the checks of an image have it from here.

/**
 * What a model gives its image beside its files: the time [epoch], the text [uuid] behind its UUID, which for ext4 is the UUID itself, and
 * there the [hashSeed] of the directory hashes too. Null is what nobody has recorded, and nothing follows from it. A name in braces is one of [words], which can hold
 * others, or a value of the image: its version, its build id and its base. Whoever names an image takes it from here and has no rule of his own.
 */
internal class LayerStamps(private val epoch: String? = null, private val uuid: String? = null, private val words: Map<String, String> = emptyMap(), val hashSeed: String? = null) {
    /** The UUID of every image of a model with ext4. Nothing that changes goes into it. */
    val fixed: String? = uuid?.takeIf(itself::matches)
    /** Whether the UUID is made of a text with values of the image. */
    val named: Boolean = uuid != null && fixed == null

    /** The time in seconds of an image with this [build] id. An epoch of {bidepoch} is the build id, which is a time in UTC. */
    fun seconds(build: String): Long? = when (epoch) {
        null -> null
        LayerTerm.SECONDS.cell -> try { layerSeconds(layerMinute(build)) } catch (refusal: DateTimeException) { throw IllegalArgumentException("BLOCKED: the build id $build is no time", refusal) }
        else -> requireNotNull(epoch.toLongOrNull()) { "BLOCKED: nobody says what the time $epoch is" }
    }

    /** The text that the UUID is made of, null if it is not [named]. */
    fun name(version: String, build: String, base: String): String? {
        if (uuid == null || fixed != null) return null
        val all = words + mapOf(LayerTerm.VERSION.table to version, LayerTerm.BUILD.table to build, LayerTerm.BASE_SHA256.table to base)
        val text = layerFill(uuid) { requireNotNull(all[it]) { "BLOCKED: nobody says what {$it} is in the UUID" } }
        require(text != null && shape.matches(text)) { "BLOCKED: ${text ?: uuid} cannot be the name of an image" }
        return text
    }

    /** Those of one image, whose [base] is named by its SHA-256. Nobody chooses any of them, so the same order has the same image. */
    fun of(version: String, build: String, base: String): LayerStamp {
        val source = name(version, build, base)
        val time = requireNotNull(seconds(build)?.takeIf { it in 1..0xffffffffL }) { "BLOCKED: nobody says which time the image has" }
        return LayerStamp(time, fixed ?: layerImageUuid(requireNotNull(source) { "BLOCKED: nobody says what the uuid of the image is" }), source, hashSeed)
    }

    companion object {
        private val shape = Regex("[A-Za-z0-9._:-]+")
        private val itself = Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")

        /** What the [facts] of [model] say. */
        fun of(model: String, facts: LayerFacts) = of(model, facts[LayerFact.EPOCH], facts[LayerFact.UUID], facts[LayerFact.TAG], facts.words)

        fun of(model: String, epoch: String?, uuid: String?, tag: String?, words: Map<String, String>) =
            LayerStamps(epoch, uuid, words + listOfNotNull(tag?.let { LayerTerm.TAG.table!! to it }, LayerTerm.CODENAME.table!! to model), words[LayerTerm.HASH_SEED.table])
    }
}

/** The time in seconds and the UUID of one image. [source] is the text that the UUID is made of. An ext4 image has none, and the start value of its directory hashes, [hashSeed], beside a UUID that never changes. */
internal class LayerStamp(val epoch: Long, val uuid: String, val source: String?, val hashSeed: String?)

/** The UUID that follows from the [name] of an image, as `uuid.uuid5(uuid.NAMESPACE_OID, name)` of Python gives it. */
internal fun layerImageUuid(name: String): String = layerUuid5(UUID.fromString("6ba7b812-9dad-11d1-80b4-00c04fd430c8"), name)

/** The UUID of [name] in a name [space], version 5 of RFC 4122, as `uuid.uuid5` of Python gives it. */
internal fun layerUuid5(space: UUID, name: String): String {
    val start = ByteBuffer.allocate(16).putLong(space.mostSignificantBits).putLong(space.leastSignificantBits).array()
    val sum = ByteBuffer.wrap(MessageDigest.getInstance("SHA-1").digest(start + name.encodeToByteArray()))
    return UUID(sum.long and 0xf000L.inv() or 0x5000L, sum.long and (-1L ushr 2) or Long.MIN_VALUE).toString()
}

/** A build id is a minute in UTC. Any other text is a DateTimeException. */
internal fun layerMinute(build: String): LocalDateTime = LocalDateTime.parse(build, layerMinutes)
internal fun layerSeconds(minute: LocalDateTime): Long = minute.toEpochSecond(ZoneOffset.UTC)
private val layerMinutes = DateTimeFormatter.ofPattern("uuuuMMddHHmm").withResolverStyle(ResolverStyle.STRICT)

/** No group of an ext4 file system is smaller. mke2fs leaves out a last one that would be. */
internal const val LAYER_LEAST_GROUP = 600L

/** Whether the packer of an ext4 image can keep so many bytes free, `word.reserve` of a model: whole blocks of 4 KiB, no more than 1 GiB. The Android build gives a system image 64 MiB. */
internal fun layerReserveFits(reserve: Long): Boolean = reserve in 0..(1L shl 30) && reserve % 4096 == 0L

/** The free blocks of 4 KiB that an ext4 image with a [reserve] of so many bytes has at least. */
internal fun layerLeastFree(reserve: Long): Long = maxOf(0, reserve / 4096 * 99 / 100 - LAYER_LEAST_GROUP)
