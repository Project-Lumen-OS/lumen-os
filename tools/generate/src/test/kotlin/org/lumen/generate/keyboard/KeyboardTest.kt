// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.generate.keyboard

import com.google.common.truth.Truth.assertThat
import java.io.File
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.generate.Refused
import org.lumen.generate.Tree

class KeyboardTest {
    @TempDir lateinit var root: File
    private val letters = "a b c d e f g h i j k"

    private fun made(vararg rows: String): Map<String, String?> = Keyboard(mapOf("xx" to rows.toList())).make(Tree(root)).mapKeys { it.key.substringAfterLast('/') }
    private fun String.count(what: String) = split(what).size - 1

    @Test fun `a page has its rows, and a long press a page of its own`() {
        val pages = made("#", "a:bc b c d e f g h i j k l", letters, "' ? & d e f g h i j k")
        assertThat(pages.keys).containsExactly("lumen_xx.xml", "lumen_pop_xx_1_0.xml")
        val page = pages.getValue("lumen_xx.xml")!!
        assertThat(page.count("<Key\n")).isEqualTo(11 + 12 + 11 + 11 + 6)
        assertThat(page.count("keyboard_horizontal_gap_12")).isEqualTo(1)
        assertThat(page).contains("android:popupCharacters=\"bc\"\n            android:popupKeyboard=\"@xml/lumen_pop_xx_1_0\"")
        for (label in listOf("\\'", "\\?", "&amp;")) assertThat(page).contains("android:keyLabel=\"$label\"")
        assertThat(Regex("codes=\"(\\d+)\"").findAll(pages.getValue("lumen_pop_xx_1_0.xml")!!).map { it.groupValues[1] }.toList()).containsExactly("97", "98", "99").inOrder()
    }

    @Test fun `the page of a language that is gone goes too`() {
        File(root, "apps/keyboard/res/xml").mkdirs()
        for (name in listOf("lumen_old.xml", "qwerty_us.xml")) File(root, "apps/keyboard/res/xml/$name").writeText("")
        val pages = made("#", letters, letters, letters)
        assertThat(pages).containsEntry("lumen_old.xml", null)
        assertThat(pages).doesNotContainKey("qwerty_us.xml")
    }

    @Test fun `a row of another width and a key of two letters are refused`() {
        for (rows in listOf(arrayOf("#", "a b c", letters, letters), arrayOf(letters, letters, letters, letters), arrayOf("#", "ab b c d e f g h i j k", letters, letters))) {
            assertThat(runCatching { made(*rows) }.exceptionOrNull()).isInstanceOf(Refused::class.java)
        }
    }
}
