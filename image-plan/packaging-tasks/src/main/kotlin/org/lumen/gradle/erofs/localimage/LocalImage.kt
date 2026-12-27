// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.localimage

import org.lumen.imageplan.systemlayer.LayerFact
import org.lumen.imageplan.systemlayer.LayerFacts
import org.lumen.imageplan.systemlayer.LayerModel
import org.lumen.imageplan.systemlayer.LayerRefused
import org.lumen.imageplan.systemlayer.LayerStamp
import org.lumen.imageplan.systemlayer.LayerStamps
import org.lumen.imageplan.systemlayer.LayerTerm
import org.lumen.imageplan.systemlayer.layerReserveFits
import org.lumen.models.FileSystem
import org.lumen.models.Model

/**
 * What the packer of one image is told: what the recipe of the model fixes beside its files. Nobody chooses any of it. It follows from the model, the version, the build id and the base, so the same order
 * has the same image. [base] is the SHA-256 of the recorded image of the base, and [baseFile] that of the file that is read for it, see LayerGround. [signed] says whether the files that came back from the
 * signing computer are in it. [reserve] are the free bytes that an ext4 image keeps for whoever mounts it writable, [budget] the most bytes that the image may have, and [clusters] says that an EROFS image is
 * packed in clusters of 64 KiB. PackCheck asks the finished image about all of it, out of the tables and not out of this.
 */
class LocalImage private constructor(val model: String, val ext4: Boolean, val version: String, val build: String, val base: String, val baseFile: String, val signed: Boolean, internal val stamp: LayerStamp, internal val reserve: Long, val budget: Long, internal val clusters: Boolean) {
    companion object {
        /** Of a system image, for a model that has none of its own. */
        private const val BUDGET = 2_500_000_000L

        /** The name of the base of [model]. */
        fun baseOf(model: Model): String = facts(model)[LayerFact.BASE] ?: refuse(model, "it has no ${LayerFact.BASE.key}")

        fun of(model: Model, version: String, build: String, base: String, baseFile: String = base, signed: Boolean = false): LocalImage {
            val facts = facts(model)
            val stamp = try { LayerStamps.of(model.id, facts).of(version, build, base) } catch (refused: IllegalArgumentException) { refuse(model, "${refused.message}".removePrefix("BLOCKED: "), refused) }
            val ext4 = model.fileSystem == FileSystem.EXT4
            fun need(ok: Boolean, what: String) { if (!ok) refuse(model, what) }
            need(ext4 == (stamp.source == null), "the image has ${model.fileSystem.word}, and its uuid is ${if (ext4) "a text" else "that of an ext4 image"}")
            fun bytes(name: String, value: String?) = value?.let { it.toLongOrNull() ?: refuse(model, "the $name is $it, which is no number of bytes") }
            val reserve = bytes("reserve", facts[LayerTerm.RESERVE])
            if (ext4) {
                need(reserve != null && layerReserveFits(reserve), "the reserve is ${reserve ?: "missing"}, and an ext4 image needs whole blocks of 4 KiB up to 1 GiB")
                need(stamp.hashSeed != null && stamp.hashSeed != stamp.uuid, "an ext4 image needs a hash seed, and another one than the uuid")
                need(stamp.epoch <= Int.MAX_VALUE, "the time needs more than the 32 bits of an old kernel")
            }
            return LocalImage(model.id, ext4, version, build, base, baseFile, signed, stamp, reserve ?: 0, bytes("budget", facts[LayerFact.BUDGET]) ?: BUDGET, facts[LayerFact.CLUSTER] == LayerModel.CLUSTER)
        }

        private fun refuse(model: Model, what: String, cause: Throwable? = null): Nothing = throw IllegalArgumentException("BLOCKED: [${Model.IMAGE}] of ${model.id}: $what", cause)
        /** What [model] says, read by the class that the planner reads it with. The stage checks all of it. */
        private fun facts(model: Model): LayerFacts = try { LayerFacts.of(model) } catch (refused: LayerRefused) { throw IllegalArgumentException("BLOCKED: ${refused.where}", refused) }
    }
}
