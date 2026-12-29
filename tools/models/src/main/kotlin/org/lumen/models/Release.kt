// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.models

/** What a plan of an image may be used for at most. No value is a permission to install anything. */
enum class Boundary { DECLARATION_ONLY, LIVE_ONLY, HOLD }
/** Whether a model is in a wave of betas. */
enum class Beta { REVIEW_ONLY, OUTSIDE_WAVE, DENY_BETA, HOLD }

/** What the owner has decided about a model, in its table `release`. Everything else asks the words that follow from it and no model by its name. */
enum class Decision(val boundary: Boundary, val beta: Beta) {
    OPEN(Boundary.DECLARATION_ONLY, Beta.REVIEW_ONLY),
    /** Only for Lumen Live, never installed. */
    LIVE_ONLY(Boundary.LIVE_ONLY, Beta.REVIEW_ONLY),
    /** Built, and in no beta. */
    OUTSIDE_WAVE(Boundary.DECLARATION_ONLY, Beta.OUTSIDE_WAVE),
    /** Built, and published nowhere. */
    NEVER_PUBLISHED(Boundary.DECLARATION_ONLY, Beta.DENY_BETA),
    /** Neither built nor planned until its reference is approved. Nothing gets onto such a projector, so its flow is only `live` and its engine `none`. */
    HOLD(Boundary.HOLD, Beta.HOLD)
}

/** What may be written for good on a stock: LIVE is the installation, DRY only a check and a dry run of it. None of them says whether Lumen Live may start there, see [Release.starts]. */
enum class Verdict { LIVE, DRY, REFUSE }

/** A line about one code of a model on one of its stocks, with [word] behind the two. */
data class ReleaseLine(val code: String, val stock: String, val word: String)

/** May Lumen OS be installed for good on [stock] of the model [code]? [why] is what the installer writes into its report where it may not. */
data class InstallLine(val code: String, val stock: String, val verdict: Verdict, val why: String?)

/**
 * What the owner has decided about a model, its table [release][TABLE]: may it be published at all ([decision]), on which stocks may it be installed for good ([install]), where may
 * Lumen Live start it and who says so ([starts]), and which versions may be built ([candidates], each with the decision behind it). Nothing of it follows from a sister or a family, so
 * each model has the table itself, and a stock that is not said to be open is a fault of the table and no silent answer. [profile] is its name in the installer of a trial. Without
 * one the model is only started live, or the owner opens no stock of it.
 */
class Release private constructor(val decision: Decision, val install: List<InstallLine>, val starts: List<ReleaseLine>, val candidates: List<String>, val profile: String?) {
    /** Reads the table of [model], and refuses what does not hold together. */
    private class Reader(private val model: Model) {
        private val own = model.own
        private val live = model.flow == InstallFlow.LIVE
        private val profile = model[Model.INSTALLER, PROFILE]

        private fun wrong(what: String): Nothing = throw ModelRefused(own.file, "[$TABLE] $what")

        fun release(): Release {
            model.families.firstOrNull { it.has(TABLE) }?.let { throw ModelRefused(it.file, "[$TABLE] in a family. Every model has its own decisions") }
            (own.keys(TABLE) - keys).firstOrNull()?.let { wrong("has an unknown key $it") }
            val decided = own[TABLE, "decision"] ?: wrong("has no decision")
            val (install, starts) = install() to lines(STARTS)
            // An installation for good begins in a trial.
            install.firstOrNull { line -> line.verdict != Verdict.REFUSE && starts.none { it.code == line.code && it.stock == line.stock } }?.let { wrong("$INSTALL: ${it.code} ${it.stock} is open, and $STARTS has no line for it") }
            return Release(decision(decided), install, starts, own.items(TABLE, "candidates"), profile)
        }

        private fun decision(said: String): Decision {
            val decision = Decision.entries.singleOrNull { it.name == said } ?: wrong("has the unknown decision $said")
            if (decision == Decision.HOLD && !(live && model.engine == OtaEngine.NONE)) wrong("the model is on hold, so its install_flow is ${InstallFlow.LIVE.word} and its ota_engine ${OtaEngine.NONE.word}")
            return decision
        }

        /** The lines of [key], each about another pair of a code and a stock of the model. */
        private fun lines(key: String): List<ReleaseLine> = own.items(TABLE, key).map { text ->
            val cells = text.split(' ', limit = 3)
            if (cells.size < 3) wrong("$key: \"$text\" is no code, stock and word")
            val (code, stock, word) = cells
            if (code !in model.codes || stock !in model.stocks) wrong("$key: $code $stock is no pair of this model")
            ReleaseLine(code, stock, word)
        }.also { all -> all.groupBy { it.code to it.stock }.values.firstOrNull { it.size > 1 }?.let { wrong("$key: ${it[0].code} ${it[0].stock} is there twice") } }

        /** A verdict for each pair, or none at all for a model that is only started live. */
        private fun install(): List<InstallLine> {
            val install = lines(INSTALL).map { line ->
                val (word, why) = line.word.substringBefore(' ') to line.word.substringAfter(' ', "").trim()
                InstallLine(line.code, line.stock, verdicts[word] ?: wrong("$INSTALL: ${line.code} ${line.stock} is ${verdicts.keys.joinToString(" or ")}, not $word"), why.ifEmpty { null })
            }
            if (live) {
                if (install.isNotEmpty()) wrong("$INSTALL: this model is only started live, so there is nothing to install")
                if (profile != null) wrong("the model is only started live, and [${Model.INSTALLER}] has the $PROFILE $profile")
                return install
            }
            for (code in model.codes) for (stock in model.stocks) if (install.none { it.code == code && it.stock == stock }) wrong("$INSTALL: no line for $code $stock")
            if (profile == null) install.firstOrNull { it.verdict != Verdict.REFUSE }?.let { wrong("$INSTALL: ${it.code} ${it.stock} is open, and [${Model.INSTALLER}] has no $PROFILE") }
            // Whoever has such a projector reads the reason in the report of the installer.
            else install.firstOrNull { it.verdict == Verdict.REFUSE && it.why == null }?.let { wrong("$INSTALL: ${it.code} ${it.stock} is refused, and nothing says why") }
            return install
        }
    }

    companion object {
        const val TABLE = "release"
        const val INSTALL = "install"
        const val STARTS = "starts"
        private const val PROFILE = "profile"
        private val keys = setOf("decision", INSTALL, STARTS, "candidates")
        private val verdicts = Verdict.entries.associateBy { it.name.lowercase() }

        internal fun of(model: Model): Release = Reader(model).release()
    }
}
