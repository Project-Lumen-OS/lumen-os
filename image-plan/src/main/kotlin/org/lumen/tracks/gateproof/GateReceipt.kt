// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.gateproof

import java.net.URLDecoder

/**
 * The reviewed names of the cases of one suite, for the last act of that suite. Only the check itself knows which cases it has. A finished task, exit 0 and
 * console text do not say that. The names stand in ci/suite-cases.tsv, a person reviews them there, and every run of the suite compares them, also when only
 * some of the cases ran. So a case that a merge or an edit has lost is noticed.
 */
class GateReceipt private constructor(private val suite: String, private val reviewed: List<String>) {

    /** [declared] are all cases of the check, [passed] those that this run has completed. It leaves nothing behind but a refusal. */
    fun write(declared: Collection<String>, passed: Collection<String>) {
        require(declared.containsAll(passed)) { "BLOCKED: passed but not declared ${passed - declared.toSet()}" }
        check(declared.isNotEmpty()) { "BLOCKED: $suite has no case at all" }
        fun rows(cases: Collection<String>) = cases.joinToString("") { "\n$suite\t$it" }
        val lost = reviewed - declared.toSet() - FROM_DATA
        val new = if (FROM_DATA in reviewed) emptyList() else declared - reviewed.toSet()
        check(lost.isEmpty() && new.isEmpty()) {
            "BLOCKED: the cases of $suite are not those of ci/suite-cases.tsv." + (if (lost.isEmpty()) "" else " Lost, or take the row away:${rows(lost)}") + if (new.isEmpty()) "" else "\nNew, add the row:${rows(new)}"
        }
    }

    companion object {
        /** Stands for more cases beside the named ones, for a suite that has one for each pair or model of the registry. Those are the matter of the suite. */
        const val FROM_DATA = "*"

        /**
         * What suite-cases.gradle.kts has handed on, or null for a check that was started by hand. It is a system property because that ends with this JVM. An
         * environment variable would go on to the nested builds that some checks start.
         */
        fun asked(): GateReceipt? = asked(System.getProperty("gatecases"))

        /** [cases] is the name of the suite and after it those of its cases, as they stand in the list but each one encoded like a part of a URL. */
        fun asked(cases: String?): GateReceipt? =
            cases?.split('\t')?.map { URLDecoder.decode(it, Charsets.UTF_8) }?.let { GateReceipt(it.first(), it.drop(1)) }
    }
}
