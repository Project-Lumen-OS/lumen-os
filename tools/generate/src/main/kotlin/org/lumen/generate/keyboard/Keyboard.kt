// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.generate.keyboard

import org.lumen.generate.Refused
import org.lumen.generate.Subject
import org.lumen.generate.Tree

/** One key: OK types [sign], a long OK opens [more] with it. */
private class Sign(val sign: Char, val more: String)

/**
 * The pages of Lumen Keyboard for the languages that the Latin pages of Android do not write, res/xml/lumen_<language>.xml, and a page lumen_pop_* for each key with a long press.
 *
 * Every page is as wide as those of Android: four rows of 11 keys, then the bottom row with mode, shift, language (2 columns), space (5 columns), left and right. A row of 12 letters
 * gets a narrower gap, so it ends where the others end. The keys are walked by their places on the screen (KeyGrid).
 */
class Keyboard(private val languages: Map<String, List<String>> = LANGUAGES) : Subject {
    override fun make(tree: Tree): Map<String, String?> =
        tree.names(PLACE).filter { it.startsWith("lumen_") }.associate { "$PLACE/$it" to null } +
            languages.flatMap { (language, rows) -> pages(language, rows).toList() }.associate { (name, text) -> "$PLACE/$name.xml" to "$HEAD$text</Keyboard>\n" }

    private fun pages(language: String, rows: List<String>): Map<String, String> {
        val pages = linkedMapOf<String, String>()
        val body = rows.withIndex().joinToString("") { (row, said) ->
            val signs = if (said == DIGITS) emptyList() else said.split(' ').map { word -> if (word.length > 1 && word[1] != ':') throw Refused("$language: \"$word\" is no key") else Sign(word[0], word.drop(2)) }
            val keys = if (said == DIGITS) "1234567890".map { key(it, edge = "left".takeIf { _ -> it == '1' }, popup = "@xml/shift_$it") }
            else signs.mapIndexed { column, one ->
                val popup = if (one.more.isEmpty()) null else "lumen_pop_${language}_${row}_$column".also { pages[it] = "    <Row>\n${(one.sign + one.more).map { sign -> key(sign) }.joinToString("")}    </Row>\n" }
                key(one.sign, edge = if (column == 0) "left" else "right".takeIf { row > 0 && column == signs.lastIndex }, hint = one.more, popup = popup?.let { "@xml/$it" })
            }
            val all = if (row == 0) keys + DELETE else keys
            if (all.size != WIDTH && (row == 0 || all.size != WIDTH + 1)) throw Refused("$language: row $row has ${all.size} keys, and a row has $WIDTH, one of letters $WIDTH or ${WIDTH + 1}")
            val narrow = if (all.size > WIDTH) " android:horizontalGap=\"@dimen/keyboard_horizontal_gap_12\"" else ""
            "    <Row${if (row == 0) " android:rowEdgeFlags=\"top\"" else ""}$narrow>\n${all.joinToString("")}    </Row>\n"
        }
        return pages + ("lumen_$language" to body + BOTTOM)
    }

    private fun key(sign: Char, edge: String? = null, hint: String = "", popup: String? = null): String =
        key("codes" to "${sign.code}", "keyEdgeFlags" to edge, "keyLabel" to label(sign), "popupCharacters" to hint.map(::label).joinToString("").ifEmpty { null }, "popupKeyboard" to popup)

    companion object {
        private const val PLACE = "apps/keyboard/res/xml"
        private const val WIDTH = 11
        /** The row of the digits, with the long presses of Android. */
        private const val DIGITS = "#"

        /**
         * Four rows for each language, by the standard layouts. `х:yz` is a key whose long press opens х, y and z, and y stands small in its corner. ё is a long press on е as in Gboard for
         * Android TV. Kazakh needs the row of the digits for its nine letters and ё, and has the digits on a long press, as the keyboards of a phone. Arabic is the layout of a PC without its key
         * of two letters, the forms of alef on a long press.
         */
        private val LANGUAGES = mapOf(
            "ru" to listOf(DIGITS, "й ц у к е:ё н г ш щ з х ъ", "ф ы в а п р о л д ж э", "я ч с м и т ь б ю , ."),
            "uk" to listOf(DIGITS, "й ц у к е н г:ґ ш щ з х ї", "ф і в а п р о л д ж є", "я ч с м и т ь б ю ' .:,?!"),
            "be" to listOf(DIGITS, "й ц у к е:ё н г ш ў з х '", "ф ы в а п р о л д ж э", "я ч с м і т ь б ю , ."),
            "kk" to listOf("ә:1 і:2 ң:3 ғ:4 ү:5 ұ:6 қ:7 ө:8 һ:9 ё:0", "й ц у к е н г ш щ з х ъ", "ф ы в а п р о л д ж э", "я ч с м и т ь б ю , ."),
            "ar" to listOf(DIGITS, "ض ص ث ق ف غ ع ه خ ح ج", "ش س ي ب ل ا:أإآ ت ن م ك ط", "ذ ئ ء ؤ ر ى ة و ز ظ د"))

        private fun label(sign: Char): String = when (sign) {
            in "@?#'\\" -> "\\$sign"
            '&' -> "&amp;"
            '<' -> "&lt;"
            '>' -> "&gt;"
            '"' -> "&quot;"
            else -> "$sign"
        }

        private fun key(vararg said: Pair<String, String?>): String = "        <Key${said.filter { it.second != null }.joinToString("") { (name, value) -> "\n            android:$name=\"$value\"" }} />\n"

        private val DELETE = key("codes" to "-5", "keyEdgeFlags" to "right", "keyIcon" to "@drawable/ic_ime_delete", "keyLabel" to "@string/keyboardview_keycode_delete")

        /** The same as on the pages of Android (KeyboardTest compares them). */
        private val BOTTOM = "    <Row android:rowEdgeFlags=\"bottom\" >\n" +
            key("codes" to "-2", "keyEdgeFlags" to "left", "keyLabel" to "@string/keyboardview_keycode_mode_change", "keyIcon" to "@drawable/ic_ime_symbols") +
            key("codes" to "-1", "keyLabel" to "@string/keyboardview_keycode_shift", "keyIcon" to "@drawable/ic_ime_shift_off") +
            key("codes" to "-9", "keyIcon" to "@drawable/ic_ime_language", "keyLabel" to "@string/keyboardview_keycode_language", "keyWidth" to "@dimen/language_key_width") +
            key("codes" to "32", "keyIcon" to "@drawable/ic_ime_space", "keyLabel" to "@string/keyboardview_keycode_space", "keyWidth" to "@dimen/space_key_width") +
            key("codes" to "-3", "keyLabel" to "@string/keyboardview_keycode_left", "keyIcon" to "@drawable/ic_ime_left_arrow") +
            key("codes" to "-4", "keyEdgeFlags" to "right", "keyLabel" to "@string/keyboardview_keycode_right", "keyIcon" to "@drawable/ic_ime_right_arrow") + "    </Row>\n"

        private val HEAD = """
            <?xml version="1.0" encoding="utf-8"?>
            <!-- Generated by ./gradlew generateKeyboard from Keyboard.kt in tools/generate: edit the languages there. -->
            <Keyboard xmlns:android="http://schemas.android.com/apk/res/android"
                android:keyHeight="@dimen/key_height"
                android:keyWidth="@dimen/key_width"
                android:verticalGap="@dimen/keyboard_vertical_gap"
                android:horizontalGap="@dimen/keyboard_horizontal_gap" >

        """.trimIndent()
    }
}
