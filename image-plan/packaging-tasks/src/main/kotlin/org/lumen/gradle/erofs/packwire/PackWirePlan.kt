// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.packwire

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import org.gradle.api.Task
import org.gradle.api.file.ProjectLayout
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskProvider
import org.lumen.imageplan.imageanswers.BaseOrigin

/**
 * What the approved plan of one model requires of its layout record: the layout that the registry gives the model, and the
 * base and partition of its reviewed row. Written by PackWirePlanExport of image-plan, never taken from a delivery.
 * Only the layout belongs to a single model: two models may name the same base and may even get equal images.
 * [capabilitiesSha256] is there only for a model with reviewed capabilities. For any other model no file may have one.
 */
internal class PackWirePlan private constructor(
    private val modelId: String, private val layoutId: String, private val base: String, private val partition: String,
    val capabilitiesSha256: String?,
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
            val text = Files.newInputStream(record, NOFOLLOW_LINKS).use { it.readAllBytes() }.toString(Charsets.ISO_8859_1)
            val (model, layoutId, base, partition, capabilities) = requireNotNull(RECORD.matchEntire(text)) { "Invalid approved plan" }.destructured
            require(model == modelId) { "Approved plan belongs to another model" }
            return PackWirePlan(model, layoutId, base, partition, capabilities.ifEmpty { null })
        }
    }
}

/** The plan as an input of a check, for a property with @get:Nested. The registration binds it to the task that writes it. */
abstract class PackWirePlanInput {
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE)
    abstract val record: RegularFileProperty

    private var producer: TaskProvider<out Task>? = null

    internal fun bind(plan: TaskProvider<out Task>, layout: ProjectLayout) {
        producer = plan
        record.set(layout.file(plan.map { it.outputs.files.singleFile }))
        record.disallowChanges()
    }

    /** The plan calculated in this build, by a task that does not see the [layoutRecord] to be checked. */
    internal fun current(layoutRecord: RegularFileProperty): Path {
        val task = checkNotNull(producer) { "Use registerPackWire or registerPaxReceipt" }.get()
        // Not even UP-TO-DATE: the plans of two versions have the same size, and Gradle trusts size and time of an output.
        check(task.state.executed && task.state.failure == null && !task.state.skipped) {
            "${task.path} did not calculate the plan in this build: ${task.state.skipMessage ?: "not completed"}"
        }
        val delivered = layoutRecord.get().asFile
        check((task.inputs.files.files + task.outputs.files.files).none(delivered::startsWith)) {
            "${task.path} takes the plan from the delivery"
        }
        return record.get().asFile.toPath()
    }
}
