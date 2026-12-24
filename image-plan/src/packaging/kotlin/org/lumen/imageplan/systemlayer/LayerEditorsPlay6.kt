// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.digest

/** The rows of the Play 6 recipe that no other recipe has. */
internal object LayerEditorsPlay6 {
    /** The only model whose power service presses no key, see [LayerEditResume]. For any other the shared layout is right as it is. */
    private const val FAMILY = "play6"
    val blockHands = LayerHands(LayerText.BLOCK, setOf(LayerTerm.RELEASE_NUMBER, LayerTerm.STATS_APPS), own = LayerHands.pairs(LayerText.BLOCK, ' '))
    val properties = listOf(LayerPlaces.PRODUCT_PROPS, LayerPlaces.EXTENSION_PROPS)
    private val boot = Regex("boot(-[a-z0-9-]+)?\\.(art|oat)")
    private val code = Regex("boot(-[a-z0-9-]+)?\\.vdex")

    fun resume(call: LayerCall): Map<String, LayerMade> {
        layerDemand(call.value == FAMILY) { "resume key: no rule for ${call.value}" }
        val path = "${call.path}/${LayerEditResume.LAYOUT}"
        return mapOf(path to LayerMade.File(LayerEditResume.user(call.bytes(path))))
    }

    /** The recorded base was built with the patch, so no row places the file. */
    fun patched(patch: LayerEditMarks.Patch, call: LayerCall): Map<String, LayerMade> {
        LayerEditMarks.require(patch, call.file(patch.path))
        return emptyMap()
    }

    /**
     * The boot image of the base is the one that the compiler of the kept build tree works against. The row has the digest of the names and contents of all of its files,
     * which are the 45 of dex_bootjars and dex_mainlinejars of the ARM32 base.
     */
    fun bootFiles(call: LayerCall): Map<String, LayerMade> {
        val files = call.files(call.path).filter { boot.matches(it.substringAfterLast('/')) } + call.files(call.path.substringBeforeLast('/')).filter { code.matches(it.substringAfterLast('/')) }
        val found = digest(files.associate { it.substringAfterLast('/') to (call.node(it)!!.payload as Payload.Regular).sha256 }.toSortedMap().entries.joinToString("") { (name, sha256) -> "$name\t$sha256\n" })
        layerDemand(found == call.value) { "boot files: ${files.size} files that are not the ones of the build" }
        return emptyMap()
    }

    /** The editor that places one compiled file. The task imageCode reads from its rows which packages are to be compiled. */
    const val COMPILED = "compiled"
    private val compiled = Regex("((?:priv-)?app/([^/]+)/)oat/arm/\\2\\.(odex|vdex)")

    /** The package that the compiled file at [path] belongs to. */
    fun packageOf(path: String): String = compiled.matchEntire(path)?.destructured?.let { (directory, name) -> "$directory$name.apk" } ?: layerRefuse("$path: no place of compiled code")

    /** The two files of the compiler are inputs, made by the task imageCode, and the row has the compiled package of the base that they are compared with. */
    fun compiled(call: LayerCall): Map<String, LayerMade> {
        val place = packageOf(call.path)
        val apk = call.apps[place] ?: layerRefuse("${call.path}: compiled code without its package")
        val name = call.path.substringAfterLast('/')
        LayerEditCompiled.requireAlone(apk)
        val dexes = LayerEditCompiled.dexes(apk)
        if (name.endsWith(".vdex")) LayerEditCompiled.vdex(name, call.source, dexes)
        else LayerEditCompiled.odex(name, call.source, "/${call.prefix}/$place", dexes, "speed", call.bytes(call.value!!))
        return call.only(call.source)
    }

    /** Takes away what the words of the row name, "*" for any part of a name. It says nothing about one that is not there. */
    fun clear(call: LayerCall): Map<String, LayerMade> = call.value!!.split(' ').flatMap { word ->
        val pattern = Regex(word.split('*').joinToString("[^/]*") { Regex.escape(it) })
        call.paths.filter(pattern::matches)
    }.distinct().associateWith { LayerMade.Gone }

    /** The block for the product file. The recipe also changes three lines of the one of system_ext, so the row speaks about the whole tree. */
    fun block(call: LayerCall, given: LayerGiven): Map<String, LayerMade> {
        val inputs = LayerBlockInputs(call.sources.first(), call.names.zip(call.sources).drop(1).toMap(), given)
        return LayerEditBlock.apply(inputs, properties.associateWith { call.bytes(it) }, properties.first()).mapValues { LayerMade.File(it.value) }
    }
}
