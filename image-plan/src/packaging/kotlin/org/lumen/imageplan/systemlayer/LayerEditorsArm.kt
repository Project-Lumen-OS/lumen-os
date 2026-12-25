// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.nio.file.Files
import org.lumen.imageplan.PrepackTreeAudit.Payload

/** The editors that the 32-bit recipes need beyond the ones of the first layer, between a row and its function. */
internal object LayerEditorsArm {
    /** So many problems of one question are named, so that a person need not repair them one after the other. */
    private const val SAID = 8
    private val overlay = Regex("((product|system_ext)/)?overlay/.+\\.apk")
    /** The value of the row is the code name of the model. */
    val publicHands = LayerHands(LayerText.PUBLIC, setOf(LayerTerm.VERSION, LayerTerm.SYSTEM, LayerTerm.FLAGS, LayerTerm.INPUTS)) { mapOf(LayerTerm.CODENAME to it) }
    /** Every word that is about the model is in the value of the row. */
    val imageHands = LayerHands(LayerText.CHECK, setOf(LayerTerm.BASE, LayerTerm.IMAGE, LayerTerm.INPUTS, LayerTerm.VERSION, LayerTerm.BUILD, LayerTerm.FLAGS, LayerTerm.STATS_APPS), own = LayerHands.pairs(LayerText.CHECK, '|'))
    /** It fills no word. */
    val lineHands = LayerHands(LayerText.BLOCK, emptySet())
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

    fun about(call: LayerCall): Map<String, LayerMade> = answered(LayerEditFinished.about(call.bytes(LayerPlaces.SYSTEM_PROPS), call.bytes(LayerPlaces.PRODUCT_PROPS)))

    /** The animation that a later row places. */
    fun animation(call: LayerCall): Map<String, LayerMade> = answered(LayerEditAnimation.problems(call.source))

    /** What the rows left, the packages of the plan and every directory above them. */
    private fun finished(call: LayerCall): LayerFinished {
        val above = call.apps.keys.flatMap { path -> path.indices.filter { path[it] == '/' }.map { path.substring(0, it) } }
        val paths = call.paths.associateWith { path ->
            when (call.node(path)!!.payload) { is Payload.Regular -> LayerSight.FILE; is Payload.Symlink -> LayerSight.LINK; Payload.Directory -> LayerSight.DIRECTORY }
        } + above.associateWith { LayerSight.DIRECTORY } + call.apps.keys.associateWith { LayerSight.FILE }
        return LayerFinished(paths) { path -> call.apps[path]?.let(Files::readAllBytes) ?: call.bytes(path) }
    }

    fun public(call: LayerCall, given: LayerGiven): Map<String, LayerMade> =
        answered(LayerEditPublic.problems(call.sources[0], mapOf(call.names[1] to call.sources[1]), given.names, finished(call)))

    /** The inputs of the row are the check and every file that the check names. */
    fun image(call: LayerCall, given: LayerGiven): Map<String, LayerMade> = answered(imageProblems(call, given))

    /**
     * The same for an image without updates of the recipe whose check is made for updates: it asks for the gate with the value 0 and for no property of the
     * updates at all. So it always has this one reason to refuse such an image. Here it has to be the only one, and the gate the only such property and 0.
     */
    fun imageClosed(call: LayerCall, given: LayerGiven): Map<String, LayerMade> {
        val (known, others) = imageProblems(call, given).partition { it.endsWith(" ro.lumen.ota.gate") }
        layerDemand(known.size == 1) { "the check has other reasons to refuse an image without updates, so the row has to be image-asked" }
        layerDemand(call.bytes(LayerPlaces.PRODUCT_PROPS).decodeToString().split('\n').filter { it.startsWith("ro.lumen.ota.") } == listOf("ro.lumen.ota.gate=0")) { "an image without updates has more than the closed gate" }
        return answered(others)
    }

    private fun imageProblems(call: LayerCall, given: LayerGiven): List<String> {
        val names = mutableMapOf<String, String?>()
        fun named(path: String): String? = names.getOrPut(path) { var name: String? = null; LayerManifest.read(call.apps[path] ?: call.archive(path)) { if (it.name == "manifest") name = it.text(0, "package") }; name }
        val whole = object : LayerImageFiles {
            override val files by lazy {
                call.paths.mapNotNull { path -> (call.node(path)!!.payload as? Payload.Regular)?.let { path to it } }.toMap() + call.apps.mapValues { (_, file) -> LayerContent { out -> Files.copy(file, out) }.let { Payload.Regular(it.size, it.sha256) } }
            }
            override val changed by lazy { files.filter { (path, file) -> call.baseNode(path)?.payload != file }.keys }
            override fun file(path: String) = call.apps[path] ?: call.archive(path)
            override fun before(path: String) = call.baseBytes(path)
            override val beside by lazy { call.whole.filterKeys { call.prefix.isNotEmpty() && it != call.prefix && !it.startsWith("${call.prefix}/") }.mapValues { it.value.payload } }
        }
        return LayerEditImage.problems(call.sources[0], call.names.zip(call.sources).drop(1).toMap(), given.names, finished(call), call.apps.keys, whole, ::named)
    }

    private fun answered(problems: List<String>): Map<String, LayerMade> {
        layerDemand(problems.isEmpty()) { "${problems.size} problems, first ${problems.take(SAID).joinToString("; ")}" }
        return emptyMap()
    }

    private val named = Regex("\\{sys}/([^\\t\\n]+)")

    /** The one file that the list of the row is about, and no other one may be named there. Its rows change lines and make no block, and no word is filled in. */
    fun propLines(call: LayerCall, given: LayerGiven): Map<String, LayerMade> {
        named.findAll(call.source.decodeToString()).map { it.groupValues[1] }.firstOrNull { it != call.path }?.let { layerRefuse("not one of the files: $it") }
        return LayerEditBlock.apply(LayerBlockInputs(call.source, emptyMap(), given), mapOf(call.path to call.bytes()), call.path).mapValues { LayerMade.File(it.value) }
    }
}
