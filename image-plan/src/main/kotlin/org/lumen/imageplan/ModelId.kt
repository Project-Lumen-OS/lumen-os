// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

/**
 * The id of a model as every table, form, tag and file name writes it. The form is no list of brands: which models there are
 * say the folders below devices/ alone, so a name of this form can still be unknown.
 */
@JvmInline
value class ModelId private constructor(val text: String) {
    override fun toString() = text

    companion object {
        /** Small letters, then digits and letters. A word without a digit is a brand, a family or a mode. */
        const val FORM = "[a-z]{1,8}[0-9][a-z0-9]{2,8}"
        private val form = Regex(FORM)
        fun read(text: String): ModelId? = if (form.matches(text)) ModelId(text) else null
    }
}

/** The version of a stock system exactly as its maker writes it: v and three numbers, or four numbers. It is never normalized. */
@JvmInline
value class Stock private constructor(val text: String) {
    override fun toString() = text

    companion object {
        const val FORM = "(?:v[0-9]+(?:[.][0-9]+){2}|[0-9]+(?:[.][0-9]+){3})"
        private val form = Regex(FORM)
        fun read(text: String): Stock? = if (text.length <= 48 && form.matches(text)) Stock(text) else null
    }
}
