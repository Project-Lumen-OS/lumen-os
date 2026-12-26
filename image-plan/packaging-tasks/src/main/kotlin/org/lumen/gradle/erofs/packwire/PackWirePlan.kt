// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.packwire

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import org.gradle.api.Task
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskProvider
import org.lumen.gradle.suite.Step
import org.lumen.gradle.suite.goesBy
import org.lumen.imageplan.imageanswers.BaseOrigin

/**
 * What the approved plan of one model requires of its layout record: the layout that the registry gives the model, and the
 * base and partition of its reviewed row. Written by PackWirePlanExport of image-plan, never taken from a delivery.
 * Only the layout belongs to a single model: two models may name the same base and may even get equal images.
 * [capabilitiesSha256] is there only for a model with reviewed capabilities. For any other model no file may have one. [recordSha256] is that of the whole record.
 */
internal class PackWirePlan private constructor(
    private val modelId: String, private val layoutId: String, private val base: String, private val partition: String,
    val capabilitiesSha256: String?, val recordSha256: String,
) {
    /** A delivery can agree with itself under the right name and still be the one of another model, base or partition. */
    fun requireLayout(modelId: String, layoutId: String, base: String, partition: String) {
        require(modelId == this.modelId) { "Layout record belongs to another model" }
        fun same(name: String, planned: String, actual: String) =
            require(planned == actual) { "Layout record '$name' does not follow from the approved plan of ${this.modelId}" }
        same("layoutId", this.layoutId, layoutId)
        same("baseArtifactSha256", this.base, base)
        same("partition", this.partition, partition)
    }

    /**
     * [rows] are the permitted masks by path that the document [name] brings. They have to be all of the reviewed ones
     * and no other. The digest is the one of TreeBindDigest.capabilities in image-plan, spelled a second time here.
     */
    fun requireCapabilities(name: String, rows: Map<String, ULong>) {
        val fields = listOf("treebind-v1", "capabilities", partition, layoutId, base) +
            rows.toSortedMap().flatMap { (path, permitted) -> listOf(path, "0x" + permitted.toString(16)) }
        val found = if (rows.isEmpty()) null else sha256(fields.joinToString("") { "${it.length}:$it," }.toByteArray())
        require(found == capabilitiesSha256) { "$name: capabilities are not those of the approved plan" }
    }

    companion object {
        private val RECORD = Regex(
            "schema=packwire-plan-v1\nmodelId=(.+)\nlayoutId=([0-9a-f]{64})\nbaseArtifactSha256=([0-9a-f]{64})\npartition=([a-z][a-z0-9_]*)\n" +
                "(?:capabilitiesSha256=([0-9a-f]{64})\n)?" +
                // Said for whoever reads the plan. A build stage says nothing.
                "(?:baseOrigin=(?:${BaseOrigin.entries.filter { it.said }.joinToString("|")})\n)?"
        )

        /** [modelId] is the model that was selected for packaging. The plan has to be the one of that model. */
        fun read(record: Path, modelId: String): PackWirePlan {
            require(record.isAbsolute && Files.isRegularFile(record, NOFOLLOW_LINKS) && record.toRealPath() == record) {
                "Approved plan is missing or linked"
            }
            val bytes = Files.newInputStream(record, NOFOLLOW_LINKS).use { it.readAllBytes() }
            val (model, layoutId, base, partition, capabilities) = requireNotNull(RECORD.matchEntire(bytes.toString(Charsets.ISO_8859_1))) { "Invalid approved plan" }.destructured
            require(model == modelId) { "Approved plan belongs to another model" }
            return PackWirePlan(model, layoutId, base, partition, capabilities.ifEmpty { null }, sha256(bytes))
        }
    }
}

/** The plan as an input of a check, for a property with @get:Nested. The registration binds it to the step that writes it. */
abstract class PackWirePlanInput {
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE)
    abstract val record: RegularFileProperty

    private var step: Step? = null
    private fun step() = checkNotNull(step) { "Use registerPackWire or registerPaxReceipt" }

    internal fun bind(task: Task, plan: TaskProvider<out Task>) {
        step = task.goesBy(plan)
        record.set(task.project.layout.file(plan.map { it.outputs.files.singleFile }))
        record.disallowChanges()
    }

    /** The plan calculated in this build, by a step that does not see the [layoutRecord] to be checked. Whoever has read it holds it to [requireLeft]. */
    internal fun current(layoutRecord: RegularFileProperty): Path {
        step().requireRan("The plans of two versions have the same size, so an earlier one could pass for this one")
        step().requireBlind(layoutRecord.get().asFile)
        return record.get().asFile.toPath()
    }

    /** [sha256] is that of the plan that was read. */
    internal fun requireLeft(sha256: String) = step().requireLeft(record.get().asFile, sha256)
}
