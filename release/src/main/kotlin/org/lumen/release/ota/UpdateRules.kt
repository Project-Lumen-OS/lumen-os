// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.ota

import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate
import java.time.format.DateTimeParseException
import org.lumen.models.Model
import org.lumen.models.ReleaseVersion
import org.lumen.models.TrialVersion
import org.lumen.models.VersionCode
import org.lumen.models.words
import org.lumen.release.REPOSITORY
import org.lumen.release.Refused
import org.lumen.release.ReleaseFacts
import org.lumen.release.need

/** What an image with updates says about itself, after it was held to the rules of its model. [channel] is the one that it reads. */
class UpdateImage(val file: Path, val content: Content, val version: ReleaseVersion, /** [version], or the name of a trial of it. */ val name: String, val code: Int, val build: String, val built: Long, val channel: String, val codecs: List<String>)

/**
 * How the updates of a model are made. Most have update_engine. Nothing of it can be asked of a projector that is somewhere else: the group of partitions in super with its size, whether the vendor takes
 * compressed snapshots, the partitions that update_engine copies from the running half. They are data of the model, table `[ota]` of its model.toml. The Z9X had updates before there was such a
 * table, and what it has in other places is read there. A projector with one half ([ReleaseFacts.Updates.areas]) needs none of that: its image writes the system alone.
 */
class UpdateRules(private val root: Path, val facts: ReleaseFacts.Updates) {
    val model: Model = facts.model
    /** The group in super that has the system, without the letter of a slot, and the most that it can hold. */
    val group: Group get() = given ?: throw Refused("${model.id} has one half, and no group of partitions is written there")
    private val given: Group? = if (facts.areas) null else (facts.group ?: model.need(Model.OTA, "super_group")).let { said ->
        val (name, size) = Regex("([A-Za-z0-9_]+)=([0-9]+)").matchEntire(said)?.destructured ?: throw Refused("${model.id}: the group in super is NAME=SIZE, not $said")
        need(!name.endsWith("_a") && !name.endsWith("_b")) { "${model.id}: the group $name in super has the letter of a slot" }
        Group(name, size.toLong(), listOf(Payload.SYSTEM))
    }
    /** Compressed snapshots, or the plain ones of a vendor that says ro.virtual_ab.compression.enabled=false. */
    val compressed: Boolean = if (facts.areas) false else if (facts.hasTable) yes(Model.OTA, "vabc") else true
    /** What update_engine copies from the running half beside the system, and the partitions that the updater copies itself as the last step. */
    private val copied: List<String> = if (facts.areas) emptyList() else if (facts.hasTable) words(model.need(Model.OTA, "ab_ota_partitions")) else model.need(Model.IMAGE, "word.AB_OTA").split(',')
    private val copiedLast: List<String> = words(model[Model.OTA, "last_copy"].orEmpty())
    /** The first build whose updater takes these packages. The Z9X began with smaller numbers. */
    val firstCode: Int = if (facts.hasTable) 1_000_000 else 10_000

    init {
        if (facts.hasTable) (model.table(Model.OTA).keys - words).firstOrNull()?.let { model.refuse(Model.OTA, it, "is no word of this table") }
        need(copied.isNotEmpty() != facts.areas && copied.distinct() == copied) { "${model.id}: the list of the copied partitions is empty or has one twice" }
        copied.firstOrNull { it in never || !Regex("[a-z0-9_]+").matches(it) }?.let { throw Refused("${model.id}: no update ever copies $it") }
        need(!facts.hasTable || facts.wire == model.installerId) { "${model.id}: its updates are called ${facts.wire}, and the installer calls it ${model.installerId}" }
        for (channel in model.channels) if (facts.hasTable) need(channel.startsWith("${facts.wire}-")) { "${model.id}: the channel $channel is none of ${facts.wire}" }
    }

    private fun yes(table: String, key: String) = when (val said = model.need(table, key)) { "yes" -> true; "no" -> false; else -> model.refuse(table, key, "is yes or no, not $said") }

    /** The name of the package that turns the version [from] into this one. */
    fun packageName(from: ReleaseVersion?): String = if (from == null) facts.fullPackage else facts.fullPackage.removeSuffix("-full$ZIP") + "-from-$from$ZIP"

    /** What the package says about itself in META-INF/com/android/metadata. The updater of a projector that is another one refuses it by these words. */
    fun metadata(timestamp: Long): List<String> = listOf("ota-type=AB", "ota-required-cache=0", "pre-device=${facts.wire}", "post-timestamp=$timestamp", "post-build-incremental=lumen-${facts.name}", "lumen-edition=nogms") +
        if (facts.hasTable) listOf("lumen-device=${facts.wire}") else emptyList()

    /** Refuses a payload that does something else to the projector than an update of this model may do. */
    fun hold(payload: Payload) {
        need(payload.partial) { "a payload that would take every partition away that it does not name" }
        need(payload.groups == listOf(group)) { "the payload is for ${payload.groups}, and the model has $group" }
        need(payload.snapshots) { "a payload without snapshots, and the model has no other way back" }
        if (compressed) need(payload.compression == "lz4") { "the payload has snapshots with ${payload.compression}, and the vendor takes lz4" }
        else need(!payload.mentionsCompression) { "the payload asks for compressed snapshots, which the vendor does not take" }
    }

    /** The image as one that takes updates of this model, or a refusal with all that is wrong. [published] is for one that went out already, by an older tree perhaps. */
    internal fun accept(file: Path, content: Content, tree: ImageTree, published: Boolean = false): UpdateImage {
        val said = tree.properties
        val wrong = mutableListOf<String>()
        fun hold(name: String, wanted: String) { if (said[name] != wanted) wrong += "$name=${said[name]}, wanted $wanted" }
        need(content.size % BLOCK == 0L) { "${file.fileName} has no whole blocks" }
        if (facts.hasTable) hold("ro.lumen.ota.device", facts.wire)
        if (facts.areas) hold("ro.lumen.ota.spare", model.need(Model.OTA, "spare"))
        hold("ro.lumen.ota.gate", "1")
        val list = said["ro.product.ab_ota_partitions"].orEmpty().split(',').filter { it.isNotEmpty() }
        // A build from before the updater copied anything itself has the last ones in this list too. Its own update_engine copies them, and the difference between two builds has the system alone.
        if (list != copied && !(published && copiedLast.isNotEmpty() && list == copied + copiedLast)) wrong += "ro.product.ab_ota_partitions=${list.joinToString(",")}, wanted ${copied.joinToString(",")}"
        val address = "https://github.com/$REPOSITORY/releases/download/${facts.channelTag}/update-"
        val channel = said["ro.lumen.ota.manifest_url"].orEmpty().let { url -> if (url.startsWith(address) && url.endsWith(".json")) url.removePrefix(address).removeSuffix(".json") else { wrong += "ro.lumen.ota.manifest_url=$url, wanted $address<channel>.json"; "" } }
        if (channel.isNotEmpty() && channel !in model.channels) wrong += "the image reads the channel $channel, and the model has ${model.channels.joinToString(" ")}"
        val name = said["ro.lumen.version"].orEmpty()
        // A release never has the image of a trial, and a trial none of a release.
        val version = if (facts.trial == null) ReleaseVersion.read(name) else TrialVersion.read(name)?.tries
        val code = version?.let { VersionCode.ORDERED.inside(name) }
        if (code == null) wrong += "ro.lumen.version=$name is no version of a ${if (facts.trial == null) "release" else "trial"}" else hold("ro.lumen.version_code", "$code")
        val build = said["ro.lumen.build_id"].orEmpty()
        if (!Regex("[A-Za-z0-9._-]+").matches(build)) wrong += "no ro.lumen.build_id"
        val built = said["ro.build.date.utc"]?.toLongOrNull()
        if (built == null) wrong += "no ro.build.date.utc"
        need(wrong.isEmpty()) { "${file.fileName} takes no updates of ${model.id}:\n${wrong.joinToString("\n") { "  $it" }}" }
        return UpdateImage(file, content, version!!, name, code!!, build, built!!, channel, codecs(tree, CODECS))
    }

    fun accept(image: FinishedImage): UpdateImage = accept(image.file, image.content, image.tree)

    /**
     * Whether the updates of [channel] may be offered now, or a refusal. The one for tests always may, every other only after somebody has taken a real update from one version to the next on this projector.
     * [field] says whether the projectors of users have done that, see [FieldUpdates]. A row that somebody has written down comes before it: with a failure he closes the channel, whatever others have done.
     * The answer is what the channel is open for, null where nobody asks: the Z9X has had updates since before this rule.
     */
    fun requireOpen(channel: String, field: (Model) -> String? = { null }): String? {
        if (!facts.hasTable || channel == model.need(Model.OTA, "stage_channel")) return null
        val last = trials()[REAL_UPDATE]
        need(last?.passed != false) { "${closed(channel)}: it failed on ${last!!.build}" }
        return if (last != null) "$REAL_UPDATE of $RESULTS passed on ${last.build}" else field(model) ?: throw Refused("${closed(channel)}: nobody has written it down, and the statistics know no update over the air")
    }

    private fun closed(channel: String) = "the channel $channel is for everybody, and stays closed until a projector of ${model.id} has taken a real update, $REAL_UPDATE in $RESULTS of devices/${model.id}"

    private class Trial(val passed: Boolean, val build: String)

    /** The last word about each trial on a projector. Rows are only added, so a later failure closes the channel again. */
    private fun trials(): Map<String, Trial> {
        val name = "devices/${model.id}/$RESULTS"
        val file = root.resolve(name).takeIf(Files::isRegularFile) ?: return emptyMap()
        return Files.readAllLines(file).withIndex().filter { (_, line) -> line.isNotBlank() && !line.startsWith("#") }.associate { (index, line) ->
            val cells = line.split('\t')
            fun sound(good: Boolean, what: String) = need(good) { "$name:${index + 1}: $what" }
            sound(cells.size == 5, "test, result, date, build and note, not ${cells.size} cells")
            val (test, result, day, build) = cells
            sound(Regex("T[1-9]").matches(test), "$test is no test")
            sound(result == "pass" || result == "fail", "$result is not pass or fail")
            sound(try { Regex("20\\d\\d-\\d\\d-\\d\\d").matches(day) && LocalDate.parse(day) <= LocalDate.now() } catch (_: DateTimeParseException) { false }, "$day is no day until today")
            sound(Regex("[A-Za-z0-9._-]+").matches(build), "$build is no build")
            test to Trial(result == "pass", build)
        }
    }

    companion object {
        const val ZIP = "-ota.zip"
        const val RESULTS = "install/OTA_RESULTS.tsv"
        const val REAL_UPDATE = "T7"
        private const val BLOCK = 4096
        /** What the table `[ota]` of a model may say. */
        private val words = setOf("wire_id", "super_group", "vabc", "ab_ota_partitions", "last_copy", "stage_channel", "manifest_tag", "spare")
        /** The root of the verified start is never written by an update, and what lies in super is no partition of a slot. */
        private val never = setOf("vbmeta", "system", "vendor", "product", "system_ext", "odm", "vendor_dlkm", "odm_dlkm", "system_dlkm", "super", "userdata", "metadata", "misc")

        /** Where an image has the list of the codec files that it may take from its projector. */
        private const val FOLDER = "system/etc/lumen"
        const val CODECS = "blobs_allow.txt"

        /** The sets that the list [name] of an image knows, none without such a list. */
        internal fun codecs(tree: ImageTree, name: String): List<String> = tree.text("$FOLDER/$name").orEmpty().lines().filter { it.startsWith("set=") }.map { it.removePrefix("set=").trim() }

        /** The same for whichever list the reader of the image takes: a line of models can have its own one under another name, and its blobs.conf says which. */
        internal fun codecs(tree: ImageTree): List<String> = codecs(tree, CODECS).ifEmpty {
            tree.text("$FOLDER/blobs.conf").orEmpty().lines().filter { it.startsWith("allow=") }.map { it.removePrefix("allow=").trim() }.singleOrNull()?.let { codecs(tree, it) }.orEmpty()
        }
    }
}
