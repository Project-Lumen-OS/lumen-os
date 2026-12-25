// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.profile

import org.lumen.imageplan.Decision
import org.lumen.imageplan.PyText
import org.lumen.imageplan.Verdict

/** A line about one code of a model on one of its stocks, with [word] behind the two. */
internal data class ReleaseLine(val code: String, val stock: String, val word: String)

/** May Lumen OS be installed for good on [stock] of the model [code]? [why] is what the installer writes into its report where it may not. */
internal data class InstallLine(val code: String, val stock: String, val verdict: Verdict, val why: String?)

/**
 * What the owner has decided about a model, its table [release]: may it be published at all ([decision]), on which stocks may it be installed for good ([install]), where may Lumen Live start it
 * and who says so ([starts]), and which versions may be built ([candidates]). Nothing of it follows from a sister or a family, so each model has the table itself, and
 * a stock that is not said to be open is a fault of the table and no silent answer.
 */
internal class ReleasePolicy private constructor(val decision: Decision, val install: List<InstallLine>, val starts: List<ReleaseLine>, val candidates: List<String>, val profile: String?, private val live: Boolean) {
    /** [profile] of the installer as the planner names it. Without one the model is only started live, or the owner opens no stock of it. */
    val revision: String get() = profile ?: if (live) UNMAPPED else REFUSED

    companion object {
        const val TABLE = "release"
        const val UNMAPPED = "unmapped"
        const val REFUSED = "refused"
        const val INSTALL = "install"
        private val keys = setOf("decision", INSTALL, "starts", "candidates")
        private val verdicts = mapOf("live" to Verdict.LIVE, "dry" to Verdict.DRY, "refuse" to Verdict.REFUSE)

        fun of(model: TreeModel): ReleasePolicy {
            val own = model.own
            fun wrong(what: String): Nothing = throw TreeRefused(own.file, "[$TABLE] $what")
            model.families.firstOrNull { it.has(TABLE) }?.let { throw TreeRefused(it.file, "[$TABLE] in a family. Every model has its own decisions") }
            (own.keys(TABLE) - keys).firstOrNull()?.let { wrong("has an unknown key $it") }
            val decision = own[TABLE, "decision"] ?: wrong("has no decision")
            val stocks = PyText.words(model.need(TreeModel.DEVICE, "vendor_firmware"))
            fun lines(key: String): List<ReleaseLine> = own.items(TABLE, key).map { text ->
                val cells = text.split(' ', limit = 3)
                if (cells.size < 3) wrong("$key: \"$text\" is no code, stock and word")
                val (code, stock, word) = cells
                if (code !in model.codes || stock !in stocks) wrong("$key: $code $stock is no pair of this model")
                ReleaseLine(code, stock, word)
            }.also { all -> all.groupBy { it.code to it.stock }.values.firstOrNull { it.size > 1 }?.let { wrong("$key: ${it[0].code} ${it[0].stock} is there twice") } }

            val live = model.need(TreeModel.DEVICE, "install_flow") == "live"
            val install = lines(INSTALL).map { line ->
                val word = line.word.substringBefore(' ')
                InstallLine(line.code, line.stock, verdicts[word] ?: wrong("install: ${line.code} ${line.stock} is ${verdicts.keys.joinToString(" or ")}, not $word"), line.word.substringAfter(' ', "").trim().ifEmpty { null })
            }
            if (live && install.isNotEmpty()) wrong("install: this model is only started live, so there is nothing to install")
            if (!live) for (code in model.codes) for (stock in stocks) if (install.none { it.code == code && it.stock == stock }) wrong("install: no line for $code $stock")
            val profile = model[TreeModel.INSTALLER, "profile"]
            if (profile == null) install.firstOrNull { it.verdict != Verdict.REFUSE }?.let { wrong("install: ${it.code} ${it.stock} is open, and [${TreeModel.INSTALLER}] has no profile") }
            if (profile != null && live) wrong("the model is only started live, and [${TreeModel.INSTALLER}] has the profile $profile")
            // Whoever has such a projector reads the reason in the report of the installer.
            if (profile != null) install.firstOrNull { it.verdict == Verdict.REFUSE && it.why == null }?.let { wrong("install: ${it.code} ${it.stock} is refused, and nothing says why") }
            return ReleasePolicy(Decision.entries.singleOrNull { it.name == decision } ?: wrong("has the unknown decision $decision"), install, lines("starts"), own.items(TABLE, "candidates"), profile, live)
        }
    }
}
