// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.nio.file.Files
import org.lumen.imageplan.PrepackTreeAudit.Payload

/** The editors that the 32-bit recipes need beyond the ones of the first layer, between a row and its function. */
internal object LayerEditorsArm {
    /** So many problems of one question are named, so that a person need not repair them one after the other. */
    private const val SAID = 8
    private val overlay = Regex("((product|system_ext)/)?overlay/.+\\.apk")
    /** Every fact of the model that a check speaks about is in the value of its row. */
    val imageHands = LayerHands(LayerText.CHECK, setOf(LayerTerm.VERSION, LayerTerm.CODENAME), own = LayerHands.pairs(LayerText.CHECK, '|'))
    private val properties = setOf(LayerPlaces.SYSTEM_PROPS, LayerPlaces.EXTENSION_PROPS, LayerPlaces.PRODUCT_PROPS)

    /** Every packed module of a directory becomes the plain one, or only those that the text of the row names. The big contents are unpacked again when they are staged. */
    fun unpack(call: LayerCall): Map<String, LayerMade> = LayerEditApex.places(call.path, call.paths, call.value?.split(' ')).flatMap { (packed, plain) ->
        val file = call.file(packed)
        val attributes = call.node(packed)!!.attributes.copy(mode = "0644")
        listOf(packed to LayerMade.Gone, plain to LayerMade.File(LayerContent { LayerEditApex.unpack(file, it) }, attributes))
    }.toMap()

    /** The inputs of the row are the table of the fixes, the classes and the manifest that a task has made with them, and the digests of that manifest if a fix changes it. */
    fun fixes(call: LayerCall): Map<String, LayerMade> {
        val made = LayerEditFixes.Made(call.sources[0], call.sources[1], call.sources[2], call.sources.getOrNull(3))
        return mapOf(call.path to LayerMade.File(LayerContent(LayerEditFixes.apply(call.path, call.file(call.path), made))))
    }

    /** The text of the row names what has to be there beside the question about the list. */
    fun keep(call: LayerCall): Map<String, LayerMade> {
        LayerEditKeep.check(call.source, call.file(call.path))
        for (path in call.value?.split(' ').orEmpty()) layerDemand(call.node(path) != null) { "$path is missing in the base" }
        return emptyMap()
    }

    /** The text of the row is one note as key=value. */
    fun compiled(call: LayerCall): Map<String, LayerMade> {
        val (key, value) = call.value!!.split('=', limit = 2)
        val found = LayerEditOat.note(call.file(call.path), key)
        layerDemand(found == value) { "${call.path.substringAfterLast('/')}: $key is $found, not $value" }
        return emptyMap()
    }

    fun addOn(call: LayerCall): Map<String, LayerMade> {
        LayerEditAddOn.check(call.source, call.whole.mapValues { it.value.payload }, call.prefix, call.apps.keys)
        return emptyMap()
    }

    /** The text of the row has one place:package:role for every own app. */
    fun roles(call: LayerCall): Map<String, LayerMade> {
        val named = call.value!!.split(' ').map { text ->
            val words = text.removeSuffix("?").split(':')
            LayerRoleRow(words[0], words.getOrElse(1) { "" }, LayerRole.entries.singleOrNull { words.size == 3 && it.word == words[2] } ?: layerRefuse("roles: $text")) to text.endsWith("?")
        }
        // An app with a question mark is not in every image of the recipe.
        val rows = named.filter { (row, maybe) -> !maybe || row.place in call.apps || row.place in call.paths }.map { it.first }
        val apps = call.paths.filter { LayerPlaces.privileged.matches(it) && it !in call.apps }.associateWith { call.archive(it) } + call.apps
        return answered(LayerEditRoles.problems(rows, apps))
    }

    /** Every property file, .rc file, script and overlay package of the tree is asked, the packages of the plan too. */
    fun start(call: LayerCall): Map<String, LayerMade> {
        val texts = call.paths.filter { call.node(it)!!.payload is Payload.Regular && (it in properties || it.endsWith(".rc") || it.endsWith(".sh")) }.associateWith { call.bytes(it) }
        val overlays = call.paths.filter { overlay.matches(it) && it !in call.apps }.associateWith { call.archive(it) } + call.apps.filterKeys(overlay::matches)
        return answered(LayerEditFinished.start(call.source, texts, overlays))
    }

    /** The animation that a later row places. */
    fun animation(call: LayerCall): Map<String, LayerMade> = answered(LayerEditAnimation.problems(call.source))

    /** The inputs of the row are the check and every file that the check names. */
    fun image(call: LayerCall, given: LayerGiven): Map<String, LayerMade> = answered(LayerEditImage.problems(call.sources[0], call.names.zip(call.sources).drop(1).toMap(), given, finished(call)))

    /** What the rows left, the packages of the plan and every directory above them. */
    private fun finished(call: LayerCall) = object : LayerFinished {
        private val owners = mutableMapOf<String, String?>()
        private val placed = call.paths.mapNotNull { path -> (call.node(path)!!.payload as? Payload.Regular)?.let { path to it } }.toMap()
        override val files = placed.mapValues { it.value.length } + call.apps.mapValues { Files.size(it.value) }
        override val paths = call.paths + call.apps.keys.flatMap { path -> path.indices.filter { path[it] == '/' }.map { path.substring(0, it) } + path }
        override val changed by lazy { placed.filter { (path, file) -> call.baseNode(path)?.payload != file }.keys + call.apps.keys }
        override val packages = call.apps.keys
        override fun bytes(path: String) = call.apps[path]?.let(Files::readAllBytes) ?: call.bytes(path)
        override fun file(path: String) = call.apps[path] ?: call.archive(path)
        override fun before(path: String) = call.baseBytes(path)
        override fun owner(path: String) = owners.getOrPut(path) { var name: String? = null; LayerManifest.read(file(path)) { if (it.name == "manifest") name = it.text(0, "package") }; name }
        override val beside by lazy { call.whole.filterKeys { call.prefix.isNotEmpty() && it != call.prefix && !it.startsWith("${call.prefix}/") }.mapValues { it.value.payload } }
    }

    private fun answered(problems: List<String>): Map<String, LayerMade> {
        layerDemand(problems.isEmpty()) { "${problems.size} problems, first ${problems.take(SAID).joinToString("; ")}" }
        return emptyMap()
    }
}
