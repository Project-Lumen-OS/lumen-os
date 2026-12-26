// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.modelrules

import org.lumen.imageplan.Verdict
import org.lumen.imageplan.profile.ReleasePolicy
import org.lumen.imageplan.profile.TreeModel
import org.lumen.imageplan.systemlayer.LayerModelProps

/**
 * The build proves that a plan is what its recipe gives, and asks the finished image many things. These are about what a plan forgets.
 *
 * 1. A path below /system/etc that an init file of the plan names is made by the plan. An image without /system/etc/empty_dir once started and went back to the other half of the
 *    storage after 45 seconds, because a bind mount failed.
 * 2. An image has what every image has, the rows of the parts [COMMON], whichever recipe it follows.
 * 3. One that Lumen OS Live can install for good can also get the Google services and has the net under its first start: the watch over a start that never completes, and the
 *    gate with its data that takes the projector back.
 * 4. One that is only started from Lumen OS Live has nothing of the updates, nothing of the installation, and nothing for the Google services, which only an installation can bring.
 * 5. Nothing takes compiled files of the framework away. Android would compile them at the first start, before the watchdog of the projector is fed.
 * 6. The properties of the stock model are those of their table, for every code and stock on which Lumen OS may be installed.
 */
internal class ImageRules(private val files: RuleFiles) {
    /** Operation, by, path and source of each row. */
    private val common: List<List<String>> by lazy { COMMON.flatMap { files.rows("image-plan/layer/parts/$it.tsv") }.filter { it.size > 5 && it[0] == "*" && it[1] != "include" }.map { it.subList(1, 5) }.also { if (it.isEmpty()) throw RuleBroken("the parts ${COMMON.joinToString(" and ")} have no row") } }

    fun faults(model: TreeModel, plan: PlanFile): List<String> = (paths(plan) + everywhere(plan) + installation(plan) + compiled(plan)).map { "${plan.model}: $it" } + properties(model, plan)

    private fun paths(plan: PlanFile): List<String> {
        val made = plan.rows.filter { it.operation in makers }.map { it.path }.toSet()
        return plan.inits.flatMap { source ->
            // Behind a condition about a property the image decides.
            InitFile(source, files.need(source)).sections.filterNot { it.head.startsWith("on ") && "property:" in it.head }.flatMap { listOf(it.head) + it.lines }.flatMap { line -> named.findAll(line).map { it.groupValues[1].trimEnd('/') } }
                .filter { path -> path !in made && made.none { it.startsWith("$path/") } }.map { "$source names /system/$it, and no row of the plan makes it" }
        }
    }

    private fun everywhere(plan: PlanFile): List<String> = plan.rows.map { it.first }.toSet().let { own -> common.map { row -> row.map { it.replace("{codename}", plan.model) } }.filter { it !in own } }.map { "the plan has no row \"${it.joinToString(" ")}\", which every image has" }

    private fun installation(plan: PlanFile): List<String> {
        val placed = plan.rows.filter { it.operation in setOf("file", "empty", "link") }.map { it.path }
        val lost = if (INSTALL in placed) (google + net).filter { it !in placed }.map { "it can be installed for good and has no $it" } else emptyList()
        return lost + if (LIVE in plan.flags) placed.filter { it in google || update.containsMatchIn(it) }.map { "it is only started from Lumen OS Live and has $it" } else emptyList()
    }

    private fun compiled(plan: PlanFile): List<String> = plan.rows.filter { it.operation == "remove" }.flatMap { row -> listOf(row.path) + row.sources.flatMap { files.need(it).lines() }.map { it.substringBefore('\t').trim() } }
        .filter(framework::containsMatchIn).map { "it takes compiled files of the framework away: $it" }

    private fun properties(model: TreeModel, plan: PlanFile): List<String> = plan.rows.filter { it.operation == "check" && it.by == "model-props" }.flatMap { row ->
        // The table comes first and the init file last, as in the build.
        val texts = row.sources.associate { it.substringAfterLast('/') to files.need(it).encodeToByteArray() }
        LayerModelProps.check(texts)
        val table = row.sources.first()
        val known = files.rows(table).map { it[0] to it[1] }.toSet()
        (if (plan.files.values.none { it == row.sources.last() }) listOf("${plan.model}: the image does not have ${row.sources.last()}") else emptyList()) +
            ReleasePolicy.of(model).install.filter { it.verdict != Verdict.REFUSE && (it.code to it.stock) !in known }.map { "$table has no row for ${it.code} on ${it.stock}" }
    }

    private companion object {
        val COMMON = listOf("every_image", "every_image_end")
        const val INSTALL = "etc/lumen/lumen_dsu_install.sh"
        const val LIVE = "liveonly"
        val google = listOf("etc/init/lumen_gapps_addon.rc", "etc/lumen/lumen_gapps_addon.sh", "etc/lumen/gapps_allow.txt", "etc/lumen/gapps/sysconfig/lumen-gapps-addon.xml",
            "bin/lumen_gmsprops", "etc/init/lumen_gmsprops.rc", "etc/lumen/gms_props.conf")
        val net = listOf("etc/init/lumen_escape.rc", "etc/lumen/lumen_escape.sh", "etc/init/lumen_ota.rc", "etc/lumen/lumen_ota.sh", "etc/lumen/ota_gate.conf")
        val makers = setOf("file", "empty", "directory", "link", "edit", "present")
        val named = Regex("/system/(etc/[^\\s;]+)")
        val update = Regex("(^|/)(lumen_ota[^/]*|ota_gate\\.conf|otacerts\\.zip|bootctl|lumen_dsu_install[^/]*|LumenUpdater|LumenDsuInstall)(/|$)")
        val framework = Regex("(^|/)framework/oat(/|$)")
    }
}
