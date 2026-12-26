// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.profile

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.models.Model
import org.lumen.models.ModelRefused
import org.lumen.models.Models

/** The files that the image of a model takes out of the description of the model. The tables of the images name them `made/devices/<model>/image/<name>`. */
internal object ModelFiles {
    const val CERTIFICATES = "otacerts.zip"
    const val CAPABILITIES = "capabilities_prop.txt"

    /** Every file of [models] by its place. [read] gives a file of the checkout. */
    fun all(models: List<Model>, read: (String) -> String?): Map<String, ByteArray> {
        val owners = HashMap<String, String>()
        return models.flatMap { model ->
            val certificates = model.certificates.map { it to (read(it) ?: throw ModelRefused(model.own.file, "no certificate $it")) }
            // Nobody's updates are taken by the projector of another model.
            certificates.firstOrNull()?.let { (name, text) -> owners.put(text, model.id)?.let { throw ModelRefused(model.own.file, "$it has the certificate $name too") } }
            listOfNotNull(CAPABILITIES to Capability.properties(model).encodeToByteArray(), certificates.takeIf { it.isNotEmpty() }?.let { CERTIFICATES to OtaCerts.zip(it) })
                .map { (name, bytes) -> "devices/${model.id}/image/$name" to bytes }
        }.toMap()
    }

    /** Arguments: the checkout and the directory for the files. */
    @JvmStatic
    fun main(args: Array<String>) {
        val (root, out) = args.map(Path::of)
        val read = Models.reader(root)
        val made = all(Models.of(root).built, read)
        // A model that is gone leaves nothing.
        out.resolve("devices").toFile().deleteRecursively()
        for ((name, bytes) in made) out.resolve(name).let { Files.createDirectories(it.parent); Files.write(it, bytes) }
        println("MODEL FILES ${made.keys.count { it.endsWith("/$CAPABILITIES") }} models, ${made.keys.count { it.endsWith("/$CERTIFICATES") }} with certificates")
    }
}
