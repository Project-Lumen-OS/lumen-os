// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import org.lumen.imageplan.jsonObject
import org.lumen.models.InstallFlow
import org.lumen.models.Model
import org.lumen.models.OtaEngine
import org.lumen.models.ReleaseVersion
import org.lumen.models.TrialVersion
import org.lumen.models.VersionCode

const val REPOSITORY = "Project-Lumen-OS/lumen-os"
const val SUMS = "SHA256SUMS"
private const val IMAGE = "-nogms-system.img"

/** Where everybody gets the file [name] of the release [tag]. */
fun publicAddress(tag: String, name: String, repository: String = REPOSITORY): String = "https://github.com/$repository/releases/download/$tag/$name"

/** The page of the release [tag]. */
fun pageAddress(tag: String, repository: String = REPOSITORY): String = "https://github.com/$repository/releases/tag/$tag"

/**
 * What the release of a [version] of a [model] is called and what is in it. All of it follows from the files of the model. These names stand in addresses, in the lists of Lumen OS
 * Live and in every installed system, so a rule here never changes for what is out.
 */
sealed class ReleaseFacts(val model: Model, val version: ReleaseVersion, /** What the image calls itself and the files are named after: the [version], or a trial of it. */ val name: String = "$version") {
    val tag: String = "${model.slugs.first()}-$name"
    /** The name of the image among the files of the release. */
    abstract val image: String
    /** What is there beside the signed sums, the largest file last. */
    protected abstract val files: List<String>
    /** The files of the release in the order in which they go up. */
    val assets: List<String> get() = listOf(SUMS, "$SUMS.sig") + files
    /** The public certificate that the signatures of the release are held to, by its name in the checkout. */
    val certificate: String get() = model.certificates.firstOrNull() ?: throw IllegalArgumentException("${model.id} has no certificate for its releases")
    open val title: String get() = "Lumen OS $name \u00b7 ${model.label().replace("XGIMI ", "")}"

    /** One of Lumen OS Live alone: the image with the script that starts it. That of a [trial] goes nowhere. */
    class Live internal constructor(model: Model, version: ReleaseVersion, trial: TrialVersion? = null) : ReleaseFacts(model, version, "${trial ?: version}") {
        override val image = "system_dsu.img"
        override val files = listOf("trial.sh", image)
        override val title get() = "${super.title} \u00b7 Live"
    }

    /** The image and the package of the update. Installed systems hear of it by the files of its [channels]. A [trial] of the version is no release: nothing of it goes out, see OwnUpdates. */
    class Updates internal constructor(model: Model, version: ReleaseVersion, val trial: TrialVersion? = null) : ReleaseFacts(model, version, "${trial ?: version}") {
        /** What the model is called in its updates. */
        val wire = model.installerId
        /** The projector has one half, and its image writes the next version itself: the package is the image, see AreaPackage. Nothing in it waits for a signature. */
        val areas = model.engine == OtaEngine.TWO_AREAS
        /** Whether its updates are made by a table of its own, `[ota]`. The Z9X, which had updates before there was one, takes the [group] of its partitions from `[build]`. */
        val hasTable = model.table(Model.OTA).isNotEmpty()
        val group: String? = if (hasTable) null else model.need(Model.BUILD, "var.SUPER_GROUP").also { if (!Regex("[A-Za-z0-9_]+=[0-9]+").matches(it)) model.refuse(Model.BUILD, "var.SUPER_GROUP", "is NAME=SIZE, not $it") }
        override val image = model.need(Model.CATALOG, "image").also { if (!it.endsWith(IMAGE) || "{version}" !in it) model.refuse(Model.CATALOG, "image", "is lumen-os-...{version}$IMAGE, not $it") }.replace("{version}", name)
        val fullPackage = if (hasTable) "lumen-os-$wire-$name-nogms-full-ota.zip" else image.removeSuffix("-system.img") + "-full-ota.zip"
        /** What an updater with update_engine loads before the package. */
        val metadata: String? = if (areas) null else fullPackage.removeSuffix("-ota.zip") + "-payload_metadata.bin"
        override val files = listOfNotNull(metadata, fullPackage, image)
        /** The number of the version, which its channels offer. The image of a trial has a lower one inside, so that the version itself is an update for it. */
        val code: Int = requireNotNull(VersionCode.ORDERED.inside(version)) { "$version has no version code" }

        private val beta = channel("beta_manifest")
        /** The release that has the files of the channels. */
        val channelTag: String = beta.first
        /** The channels that a beta writes. */
        val channels: List<Channel> = if (!hasTable) listOf(Channel(beta.second, true)) else {
            if (model.need(Model.OTA, "manifest_tag") != channelTag) model.refuse(Model.OTA, "manifest_tag", "is another one than the $channelTag of [${Model.CATALOG}] beta_manifest")
            val updater = model.need(Model.OTA, "stage_channel")
            listOfNotNull(Channel(beta.second, false).takeIf { it.name != updater }, Channel(updater, true))
        }
        /** The channel for everybody. No beta writes it. */
        val stable: Channel = channel("stable_manifest").let { (tag, name) ->
            if (tag != channelTag || channels.any { it.name == name }) model.refuse(Model.CATALOG, "stable_manifest", "is a channel of its own on $channelTag")
            Channel(name, true)
        }

        /** What [said], the file of a [channel], says in another way than this release: the key with the right value. */
        fun differs(channel: String, said: JsonObject): Map<String, JsonElement> =
            jsonObject("device" to wire, "channel" to channel, "version" to "$version", "version_code" to code).asMap().filter { (key, value) -> said[key] != value }

        private fun channel(key: String): Pair<String, String> = model.need(Model.CATALOG, key).let { said ->
            address.matchEntire(said)?.destructured?.let { (tag, name) -> tag to name } ?: model.refuse(Model.CATALOG, key, "is ${publicAddress("<tag>", "update-<channel>.json")}, not $said")
        }

        private companion object { val address = Regex("https://github[.]com/$REPOSITORY/releases/download/([^/]+)/update-([a-z0-9-]+)[.]json") }
    }

    companion object {
        /** A trial of a [model] whose installed systems update themselves. Only OwnUpdates asks for one, and no step of a release. */
        fun trial(model: Model, trial: TrialVersion): Updates {
            if (model.engine == OtaEngine.NONE || !model.hasImage) model.refuse(Model.DEVICE, "ota_engine", "is ${model.engine.word}, so a trial of ${model.id} is started by Lumen OS Live and is no update (trialLive)")
            return Updates(model, trial.tries, trial)
        }

        /** The same started by Lumen OS Live, on any model that has a way onto its projector. */
        fun trialLive(model: Model, trial: TrialVersion): Live {
            if (!model.hasImage || model.flow == InstallFlow.NONE) model.refuse(Model.DEVICE, "install_flow", "is ${model.flow.word}: no way onto the projector is open")
            return Live(model, trial.tries, trial)
        }

        /** [wave] can give out a version of a model with updates as one of Lumen OS Live alone. */
        fun of(model: Model, version: ReleaseVersion, wave: Wave): ReleaseFacts {
            require(model.hasImage) { "${model.id} has no image, so there is nothing to release" }
            require(model.flow != InstallFlow.NONE) { "${model.id}: no way onto the projector is open, so there is nothing to release" }
            val alone = wave[model.id]?.let { it.next == version && it.way == Way.LIVE } == true
            return when (model.engine) {
                OtaEngine.NONE -> Live(model, version)
                OtaEngine.UPDATE_ENGINE, OtaEngine.TWO_AREAS -> if (alone) Live(model, version) else Updates(model, version)
            }
        }
    }
}

/** A channel of updates. Its file has the [packages] for the updater of an installed system, or only the image for Lumen OS Live. */
data class Channel(val name: String, val packages: Boolean) { val file: String get() = "update-$name.json" }
