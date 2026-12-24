// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.util.zip.ZipFile

/**
 * Whether a file of the base was built with a patch that an older recipe had to put into the finished image. A patch is known by the
 * texts that it alone brings. This is no proof of its code, it tells a base with the patch from one without.
 */
internal object LayerEditMarks {
    /** One replaced file: the name of the set, where it lies, and the texts. */
    internal enum class Patch(val word: String, val path: String, val texts: List<String>) {
        /** lineage/patches/hdmi 0001 to 0003, in the place of the services.jar of tools/base_patch. */
        SERVICES("p6", "framework/services.jar", listOf("HdmiVendorEarc", "sys.lumen.vendor_earc_glue", "don't disconnect ARC while eARC mode",
            "ro.lumen.cec.standby_rule", "adjust-only absolute volume")),
        /** lineage/patches/sf 0001, in the place of a binary of its own. */
        KEYSTONE("surfaceflinger", "bin/surfaceflinger", listOf("Lumen keystone %s: lt %d:%d", "Lumen keystone: no %dx MSAA output surface", "vendor.mstar.trapezoid.trigger.osd.offset")),
    }

    /** Refuses a file that lacks one of the texts of the [patch]. In an archive only the code counts. */
    fun require(patch: Patch, file: Path) {
        val parts = Files.newInputStream(file, NOFOLLOW_LINKS).use { it.readNBytes(2) }.decodeToString().let { start ->
            if (start != "PK") sequenceOf(Files.readAllBytes(file)) else ZipFile(file.toFile()).use { zip ->
                zip.entries().asSequence().filter { it.name.endsWith(".dex") }.map { entry -> zip.getInputStream(entry).use { it.readAllBytes() } }.toList().asSequence()
            }
        }
        val missing = patch.texts.toMutableSet()
        for (bytes in parts) String(bytes, Charsets.ISO_8859_1).let { text -> missing.removeAll { it in text } }
        layerDemand(missing.isEmpty()) { "${patch.path}: built without the patch, no '${missing.first()}'" }
    }
}
