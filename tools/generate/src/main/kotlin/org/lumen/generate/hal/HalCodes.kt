// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.generate.hal

import org.lumen.generate.Refused
import org.lumen.generate.Subject
import org.lumen.generate.Tree
import org.lumen.imageplan.appsource.HalClasses
import org.lumen.models.Models
import org.lumen.models.Table

/**
 * The classes with the calls that an app may send to the service of its vendor, out of the lists `calls.tsv`: GmpfCall of an adapter on AIDL, HalCodes of one on HIDL. They lie beside the sources of the
 * adapter for its tests and for whoever writes them. Several firmwares can count the calls of one HIDL adapter in several ways. Then the class in the checkout has the numbers of the firmware that is the
 * first one in the table of the vendor, and the assembler makes the others for their packages (`gen hal-codes` in a recipe).
 */
object HalCodes : Subject {
    override fun make(tree: Tree): Map<String, String?> {
        val files = tree.below("vendors")
        val models = Models(tree.names("devices"), tree::find)
        return files.filter { it.endsWith("/${HalClasses.LIST}") }.associate { name ->
            val list = Table.read(name, tree.text(name))
            val folder = name.substringBeforeLast('/')
            if (HalClasses.isHidl(list)) "$folder/src/org/lumen/projector/hal/HalCodes.java" to HalClasses.hidl(list, reference(models, folder))
            else {
                val ifaces = files.singleOrNull { it.startsWith("$folder/src/") && it.endsWith("/$IFACES") } ?: throw Refused("$name: one $IFACES is needed beside it, with the services of the vendor")
                val place = ifaces.substringBeforeLast('/')
                "$place/GmpfCall.java" to HalClasses.aidl(list, tree.text(ifaces), place.substringAfter("/src/").replace('/', '.'))
            }
        }
    }

    /** What is known of the vendor on the model of the adapter [folder] whose firmware comes first in that table. */
    private fun reference(models: Models, folder: String) = models.all.filter { it.adapter == folder }.mapNotNull { it.hal }.minByOrNull { hal -> hal.tables.first().firmwares.keys.indexOf(hal.firmwares.first().name) }
        ?: throw Refused("$folder: no model has this adapter")

    private const val IFACES = "GmpfIface.java"
}
