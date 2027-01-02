// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.modelrules

import org.lumen.imageplan.systemlayer.LayerModelProps
import org.lumen.models.Model
import org.lumen.models.OtaEngine
import org.lumen.models.PlanFile
import org.lumen.models.Release
import org.lumen.models.Slots
import org.lumen.models.Verdict

/**
 * The build proves that a plan is what its recipe gives, and asks the finished image many things. These are about what a plan forgets.
 *
 * 1. A path below /system/etc that an init file of the plan names is made by the plan. An image without /system/etc/empty_dir once started and went back to the other half of the
 *    storage after 45 seconds, because a bind mount failed. So is a part that a script of the plan reads (`. "$R/system/etc/lumen/lumen_ota_hal.sh"`).
 * 2. An image has what every image has, the rows of the parts [COMMON], whichever recipe it follows.
 * 3. One that Lumen OS Live can install for good can also get the Google services and has the net under its first start: the watch over a start that never completes, and the
 *    gate with its data that takes the projector back. A projector with one half has nothing to be taken back to by its first start. Its image leaves out the mount of the partition that it can lie
 *    on, and if it updates itself, it has the gate too, with the count of its starts at init: that is all that brings the version before back. Its Google services lie in a file on the data that the
 *    installed system makes ([ON_DATA]), so it has the whole reader and the services of that file, or none of them.
 * 4. One that is only started from Lumen OS Live has nothing of the updates, nothing of the installation, and nothing for the Google services, which only an installation can bring.
 * 5. Nothing takes compiled files of the framework away. Android would compile them at the first start, before the watchdog of the projector is fed.
 * 6. The properties of the stock model are those of their table, for every code and stock on which Lumen OS may be installed.
 * 7. The largest image that the build lets through, `budget` in `[image]`, can be installed from Lumen OS Live: beside the system of the projector, which stays, it has the space
 *    `super_room` in `[installer]`, and the files of the stock and the Google services go there too. An image that grows over its budget stops its own build.
 * 8. The list of the files that the image takes from the stock knows every original that somebody has read there. XGIMI changed one with v1.6.52 of the RS 20, and its owners were the
 *    first to find out: the installation for good refused them.
 */
internal class ImageRules(private val files: RuleFiles) {
    /** Operation, by, path and source of each row. */
    private val common: List<List<String>> by lazy { COMMON.flatMap { files.rows("image-plan/layer/parts/$it.tsv") }.filter { it.size > 5 && it[0] == "*" && it[1] != "include" }.map { it.subList(1, 5) }.also { if (it.isEmpty()) throw RuleBroken("the parts ${COMMON.joinToString(" and ")} have no row") } }

    fun faults(model: Model, plan: PlanFile): List<String> = (paths(plan) + everywhere(plan) + installation(model, plan) + compiled(plan) + room(model, plan) + originals(model, plan)).map { "${plan.model}: $it" } + properties(model, plan)

    private fun paths(plan: PlanFile): List<String> {
        val made = plan.rows.filter { it.operation in makers }.map { it.path }.toSet()
        return plan.inits.flatMap { source ->
            // Behind a condition about a property the image decides.
            InitFile(source, files.need(source)).sections.filterNot { it.head.startsWith("on ") && "property:" in it.head }.flatMap { listOf(it.head) + it.lines }.flatMap { line -> named.findAll(line).map { it.groupValues[1].trimEnd('/') } }
                .filter { path -> path !in made && made.none { it.startsWith("$path/") } }.map { "$source names /system/$it, and no row of the plan makes it" }
        } + plan.files.values.filter { it.endsWith(".sh") }.flatMap { source -> part.findAll(files.text(source).orEmpty()).map { it.groupValues[1] }.filter { it !in made }.map { "$source reads /system/$it, and no row of the plan makes it" } }
    }

    private fun everywhere(plan: PlanFile): List<String> = plan.rows.map { it.first }.toSet().let { own -> common.map { row -> row.map { it.replace("{codename}", plan.model) } }.filter { it !in own } }.map { "the plan has no row \"${it.joinToString(" ")}\", which every image has" }

    private fun installation(model: Model, plan: PlanFile): List<String> {
        val placed = plan.rows.filter { it.operation in setOf("file", "empty", "link") }.map { it.path }
        val lost = if (INSTALL !in placed) emptyList() else if (model.slots == Slots.SINGLE) beside(model, plan, placed) else (google + net).filter { it !in placed }.map { "it can be installed for good and has no $it" }
        return lost + if (LIVE in plan.flags) placed.filter { it in google || update.containsMatchIn(it) }.map { "it is only started from Lumen OS Live and has $it" } else emptyList()
    }

    private fun beside(model: Model, plan: PlanFile, placed: List<String>): List<String> {
        val spare = model[Model.OTA, "spare"]
        val left = plan.rows.filter { it.operation == "append" && it.path == SKIPPED }.flatMap { it.sources }.flatMap { files.need(it).lines() }
        return listOfNotNull("it is installed on a partition of the stock, and $SKIPPED does not leave out its mount".takeIf { if (spare == null) left.isEmpty() else "/$spare" !in left }) + onData(plan, placed) +
            if (model.engine != OtaEngine.TWO_AREAS || UPDATER !in plan.flags) emptyList() else (net + EARLY).filter { it !in placed }.map { "it updates itself and has no $it" } +
                listOfNotNull("its gate does not count by the tables of super (hal=areas)".takeIf { plan.files[GATE]?.let(files::need)?.lines().orEmpty().none { it == "hal=areas" } })
    }

    private fun onData(plan: PlanFile, placed: List<String>): List<String> {
        if (isOnData(plan)) return (reader + SERVICES).filter { it !in placed }.map { "its Google services lie on the data ($ON_DATA), and it has no $it" }
        val some = (reader + SERVICES).filter { it in placed }
        return if (some.isEmpty()) emptyList() else listOf("it has ${some.joinToString()} and no $ON_DATA, and its one half has no partition for Google services")
    }

    private fun isOnData(plan: PlanFile) = plan.rows.filter { it.path == PROPERTIES }.flatMap { it.sources }.any { source -> files.text(source)?.lines().orEmpty().any { it == ON_DATA } }

    private fun compiled(plan: PlanFile): List<String> = plan.rows.filter { it.operation == "remove" }.flatMap { row -> listOf(row.path) + row.sources.flatMap { files.need(it).lines() }.map { it.substringBefore('\t').trim() } }
        .filter(framework::containsMatchIn).map { "it takes compiled files of the framework away: $it" }

    private fun properties(model: Model, plan: PlanFile): List<String> = plan.rows.filter { it.operation == "check" && it.by == "model-props" }.flatMap { row ->
        // The table comes first and the init file last, as in the build.
        val texts = row.sources.associate { it.substringAfterLast('/') to files.need(it).encodeToByteArray() }
        LayerModelProps.check(texts)
        val table = row.sources.first()
        val known = files.rows(table).map { it[0] to it[1] }.toSet()
        (if (plan.files.values.none { it == row.sources.last() }) listOf("${plan.model}: the image does not have ${row.sources.last()}") else emptyList()) +
            model.release.install.filter { it.verdict != Verdict.REFUSE && (it.code to it.stock) !in known }.map { "$table has no row for ${it.code} on ${it.stock}" }
    }

    private fun room(model: Model, plan: PlanFile): List<String> {
        if (plan.rows.none { it.path == INSTALL }) return emptyList()
        val room = model[Model.INSTALLER, "super_room"]?.toLongOrNull() ?: return listOf("[installer] super_room is the space of super beside its stock in bytes, and nobody has said it")
        val budget = model.image("budget")?.toLongOrNull() ?: return listOf("[image] budget is a number of bytes")
        // The trial adds the hash tree to the image, and each partition begins at a whole MiB.
        val need = budget + budget / 127 + STOCK_FILES + google(plan) + 4 * MIB
        return if (need <= room) emptyList() else listOf("an image of its budget needs $need bytes of super for the install from Lumen OS Live, and beside its stock there are $room")
    }

    /** In `stock.tsv` the fact `blobs` is the name of a list with which every file was compared, and `blob_<name>` the SHA-256 of one original. */
    private fun originals(model: Model, plan: PlanFile): List<String> {
        val list = plan.files[READER]?.let(files::need)?.lines()?.firstOrNull { it.startsWith("allow=") }?.let { plan.files["etc/lumen/${it.substringAfter('=')}"] } ?: return emptyList()
        val said = files.need(list).lines().filterNot { it.startsWith("#") }.flatMap { it.split(' ') }.map { if (it.startsWith("from=")) it.substringBefore(':') else it }.toSet()
        return StockFacts(files, model).firmware.flatMap { (stock, facts) ->
            fun known(what: String, value: String) = if (what == "blobs") "set=$value" in said else listOf(value, "from=$value", "alt=$stock:$value").any { it in said }
            facts.filter { (what, value) -> (what == "blobs" || what.startsWith("blob_")) && !known(what, value) }.map { (what, value) -> "$list does not know $what of the stock $stock, $value" }
        }
    }

    /** The files of the largest package in the list of the add-on, in whole blocks, and their folders. On the data they take nothing of super. */
    private fun google(plan: PlanFile): Long {
        val list = plan.files[ADD_ON]?.takeUnless { isOnData(plan) }?.let(files::need) ?: return 0
        var sum = 0L
        return MIB + (list.lines().filter { it.isNotBlank() && !it.startsWith("#") }.maxOfOrNull { line ->
            sum = if (line.startsWith("zip=")) 0 else sum + (line.split(' ')[1].toLong() + BLOCK - 1) / BLOCK * BLOCK
            sum
        } ?: 0)
    }

    private companion object {
        const val MIB = 1L shl 20
        const val BLOCK = 4096L
        /** The partition with the codec and sound files of the stock, at its largest (Profile.java). */
        const val STOCK_FILES = 16 * MIB
        const val ADD_ON = "etc/lumen/gapps_allow.txt"
        /** The settings of lumen_blobs.sh, which name the list. */
        const val READER = "etc/lumen/blobs.conf"
        val COMMON = listOf("every_image", "every_image_end")
        const val INSTALL = "etc/lumen/lumen_dsu_install.sh"
        const val SKIPPED = "system_ext/etc/init/config/skip_mount.cfg"
        const val LIVE = "liveonly"
        const val UPDATER = "ota"
        /** What counts the starts of a new version on a projector with one half, at init. */
        const val EARLY = "etc/init/lumen_areas.rc"
        const val GATE = "etc/lumen/ota_gate.conf"
        const val PROPERTIES = "product/etc/build.prop"
        /** What says to the reader and to the app that the add-on is no partition. */
        const val ON_DATA = "ro.lumen.gapps.place=data"
        const val SERVICES = "etc/init/lumen_gapps_data.rc"
        val reader = listOf("etc/init/lumen_gapps_addon.rc", "etc/lumen/lumen_gapps_addon.sh", "etc/lumen/gapps_allow.txt", "etc/lumen/gapps/sysconfig/lumen-gapps-addon.xml")
        val google = reader + listOf("bin/lumen_gmsprops", "etc/init/lumen_gmsprops.rc", "etc/lumen/gms_props.conf")
        val net = listOf("etc/init/lumen_escape.rc", "etc/lumen/lumen_escape.sh", "etc/init/lumen_ota.rc", "etc/lumen/lumen_ota.sh", "etc/lumen/ota_gate.conf")
        val makers = setOf("file", "empty", "directory", "link", "edit", "present")
        val named = Regex("/system/(etc/[^\\s;]+)")
        val part = Regex("(?m)^\\s*\\. \"[^\"/]*/system/(etc/[^\"]+)\"")
        val update = Regex("(^|/)(lumen_ota[^/]*|ota_gate\\.conf|otacerts\\.zip|bootctl|lumen_dsu_install[^/]*|LumenUpdater|LumenDsuInstall)(/|$)")
        val framework = Regex("(^|/)framework/oat(/|$)")
    }
}
