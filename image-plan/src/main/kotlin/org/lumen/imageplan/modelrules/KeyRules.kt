// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.modelrules

import org.lumen.imageplan.profile.TreeModel
import org.lumen.imageplan.systemlayer.LayerEditKeys
import org.lumen.imageplan.systemlayer.LayerEditResume
import org.lumen.imageplan.systemlayer.LayerEdits

/**
 * What the buttons of the remotes do in an image, by its key layouts as the build leaves them. A line of a layout has the label of the stock in its note, `# XGIMI: MENU`. How a
 * button goes on from there is asked by RemoteKeys of the app rules.
 *
 * 1. Every remote of the vendor has its layout: a remote of one projector works on all others.
 * 2. The gear opens the quick menu, and the gear held the game menu. The remote itself sees that it is held and sends the button MENU of the stock.
 * 3. A power button is a power key and wakes the projector. As the one of the system it works only if Android sleeps at a short press, which the overlay of the framework says.
 * 4. The key [RESUME] of the infrared receiver only wakes. The power service of the vendor presses it after every sleep (log of an X50 Ultra, 7.3 s behind the wake by the remote),
 *    and a projector that took it for a power button went to sleep again. The Play 6 has a service that presses none, and there the edit `resume-key` leaves it to the user.
 */
internal class KeyRules(private val files: RuleFiles) {
    private class Key(val name: String, val wakes: Boolean, val label: String?)

    fun faults(model: TreeModel, plan: PlanFile): List<String> {
        val remotes = "vendors/${model.need(TreeModel.DEVICE, "vendor")}/remotes/remotes.tsv".takeIf { files.text(it) != null }?.let(files::rows) ?: return emptyList()
        val layouts = finished(plan).mapValues { (_, text) -> keys(text) }
        val sleeps = short.find(files.nearest(model, FRAMEWORK)?.let(files::need).orEmpty())?.groupValues?.get(1) == "1"
        val head = remotes.first()
        val own = remotes.drop(1).filter { it[head.indexOf("lumen_kl")] == "1" }.associate { row -> "Vendor_${row[head.indexOf("vid_pid")].replace(":", "_Product_")}.kl" to row[head.indexOf("kind")] }
        val lost = own.keys.filter { it !in layouts }.map { "no key layout $it, so the buttons of that remote are lost" }
        val dead = own.filterValues { it != "generic" }.keys.flatMap { name -> layouts[name].orEmpty().map { (code, key) -> wrong(key, sleeps)?.let { "$name: button $code (${key.label ?: key.name}) $it" } } }.filterNotNull()
        val resume = layouts[RECEIVER]?.get(RESUME)
        val woken = if (plan.edited("resume-key")) resume?.name == USER && resume.wakes else resume?.name == "WAKEUP"
        return (lost + dead + if (woken || resume == null) emptyList() else listOf("$RECEIVER: key $RESUME is ${resume.name}. The vendor presses it after every sleep, so it may only wake")).map { "${plan.model}: $it" }
    }

    private fun wrong(key: Key, sleeps: Boolean): String? = when {
        key.label == "MENU" && key.name != "TV_MEDIA_CONTEXT_MENU" -> "is the gear held and makes ${key.name}, not the game menu"
        key.label == "MOVE_HOME" && key.name != "SETTINGS" -> "is the gear and makes ${key.name}, not the quick menu"
        key.label in power && key.name !in setOf(USER, SYSTEM) -> "is a power button and makes ${key.name}"
        key.name in setOf(USER, SYSTEM) && !key.wakes -> "does not wake the projector"
        key.name == SYSTEM && !sleeps -> "is the power key of the system, and a short press of that does nothing here ($FRAMEWORK)"
        else -> null
    }

    private fun finished(plan: PlanFile): Map<String, String> {
        val shared = plan.files.filterKeys { it.startsWith(FOLDER) && it.endsWith(".kl") }.entries.associate { (path, source) -> path.removePrefix(FOLDER) to files.need(source).encodeToByteArray() }
        val placed = shared + plan.rows.filter { it.operation == "edit" && it.by == "patch" && it.path.startsWith(FOLDER) }.map { it.path.removePrefix(FOLDER) to it.sources.single() }.associate { (name, diff) -> name to LayerEdits.patched(shared.getValue(name), files.need(diff).encodeToByteArray()) }
        val powered = if (plan.edited("power-keys")) placed + LayerEditKeys.apply(placed) else placed
        return (if (plan.edited("resume-key")) powered + (RECEIVER to LayerEditResume.user(powered.getValue(RECEIVER))) else powered).mapValues { it.value.decodeToString() }
    }

    private fun keys(layout: String): Map<String, Key> = layout.lines().mapNotNull(line::matchEntire).associate { found ->
        val (code, name, flags, note) = found.destructured
        code to Key(name, "WAKE" in flags.split(' ', '\t'), label.find(note)?.groupValues?.get(1))
    }

    private companion object {
        const val FOLDER = "product/usr/keylayout/"
        const val RECEIVER = "Vendor_3697_Product_0001.kl"
        const val RESUME = "116"
        const val USER = "STB_POWER"
        const val SYSTEM = "POWER"
        const val FRAMEWORK = "overlays/framework/res/values/config.xml"
        /** The second one is the double press, the third the sleep button of the infrared remote. */
        val power = setOf("KPPOWER", "SECONDARY_POWER", "DORMANCY")
        val line = Regex("key[ \\t]+(\\d+)[ \\t]+(\\S+)([^#]*)(.*)")
        val label = Regex("# XGIMI: ([A-Z_0-9]+)")
        val short = Regex("<integer name=\"config_shortPressOnPowerBehavior\">(\\d+)</integer>")
    }
}
